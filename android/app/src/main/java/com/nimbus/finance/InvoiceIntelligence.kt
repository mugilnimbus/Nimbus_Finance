package com.nimbus.finance

import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.TransactionType
import com.nimbus.finance.data.expenseCategories
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.UUID

enum class CategorySuggestionSource { EXISTING_HISTORY, LOCAL_RULE, ON_DEVICE_LLM, USER_REVIEW }

enum class ScannedRecordType(val label: String) {
    EXPENSE("Expense"), INCOME("Income"), LOAN("Loan or lending"), SUBSCRIPTION("Subscription / scheduled payment"),
    TRANSFER("Transfer between accounts"), OTHER("Other")
}

data class InvoiceLineCandidate(
    val id: String = UUID.randomUUID().toString(),
    val description: String,
    val amountMinor: Long,
    val category: String,
    val confidence: Float,
    val categoryReason: String,
    val source: CategorySuggestionSource,
    val suggestedNewCategory: String? = null
)

data class InvoiceAnalysis(
    val merchant: String,
    val date: LocalDate,
    val totalMinor: Long,
    val lines: List<InvoiceLineCandidate>,
    val rawText: String,
    val warnings: List<String> = emptyList(),
    val suggestedRecordType: ScannedRecordType = ScannedRecordType.EXPENSE,
    val recordTypeConfidence: Float = .65f,
    val recordTypeReason: String = "A merchant invoice is normally an expense",
    val transactionMinuteOfDay: Int? = null,
    val paymentMethod: String = ""
) {
    val allocatedMinor: Long get() = lines.sumOf { it.amountMinor }
    val balancesExactly: Boolean get() = totalMinor > 0 && allocatedMinor == totalMinor
}

data class CategoryHistoryExample(val description: String, val category: String)

fun FinanceState.availableExpenseCategories(): List<String> {
    val candidates = buildList {
        addAll(expenseCategories)
        addAll(categories.filter { it.active && it.type == TransactionType.EXPENSE }.map { it.name })
        addAll(budgets.map { it.category })
        addAll(transactions.filter { it.type == TransactionType.EXPENSE }.map { it.category })
        addAll(transactions.filter { it.type == TransactionType.EXPENSE }.flatMap { it.lineItems }.map { it.category })
        addAll(groups.flatMap { group -> group.expenses.filter { it.type == TransactionType.EXPENSE }.map { it.category } })
        addAll(scheduledPayments.map { it.category })
    }
    val seen = mutableSetOf<String>()
    return candidates.map(String::trim).filter { it.isNotBlank() && seen.add(it.lowercase()) }
}

fun FinanceState.categoryHistoryExamples(limit: Int = 24): List<CategoryHistoryExample> =
    (transactions.asSequence()
        .filter { it.type == TransactionType.EXPENSE && it.note.isNotBlank() }
        .sortedByDescending { it.epochDay }
        .flatMap { transaction ->
            if (transaction.lineItems.isEmpty()) sequenceOf(CategoryHistoryExample(transaction.note.take(180), transaction.category))
            else transaction.lineItems.asSequence().map { CategoryHistoryExample("${transaction.note.take(80)} ${it.description}", it.category) }
        })
        .distinctBy { "${it.description.lowercase()}|${it.category.lowercase()}" }
        .take(limit)
        .toList()

object InvoiceIntelligence {
    private val itemPattern = Regex(
        "^(.+?)\\s+(?:(?:[€£$]|[A-Z]{3})\\s*)?([-+]?\\d[\\d., ]*)(?:\\s*[A-Z]{3})?$",
        RegexOption.IGNORE_CASE
    )
    private val ignoredItemWords = listOf(
        "subtotal", "sub total", "total", "amount due", "balance", "change", "cash", "card",
        "visa", "mastercard", "vat", "tax", "gst", "tender", "payment", "discount", "saving",
        "eur", "usd", "gbp", "aud", "cad", "inr"
    )
    private val totalWords = listOf("grand total", "amount due", "balance due", "total")
    private val datePatterns = listOf(
        DateTimeFormatter.ofPattern("d/M/uuuu"), DateTimeFormatter.ofPattern("d-M-uuuu"),
        DateTimeFormatter.ofPattern("d.M.uuuu"), DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("d/M/uu"), DateTimeFormatter.ofPattern("d-M/uu"),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM uuuu").toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMMM uuuu").toFormatter(Locale.ENGLISH)
    )
    private val dateRegex = Regex(
        "\\b(?:\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}|\\d{1,2}\\s+[A-Za-z]{3,9}\\s+\\d{4})\\b",
        RegexOption.IGNORE_CASE
    )
    private val timeRegex = Regex("\\b([01]?\\d|2[0-3]):([0-5]\\d)(?::[0-5]\\d)?\\b")
    private val categoryKeywords = linkedMapOf(
        "Food" to listOf("food", "grocery", "grocer", "restaurant", "cafe", "coffee", "pizza", "burger", "milk", "bread", "fruit", "vegetable", "meal", "dinner", "lunch", "breakfast"),
        "Transport" to listOf("transport", "fuel", "petrol", "diesel", "taxi", "uber", "bus", "train", "rail", "parking", "toll"),
        "Housing" to listOf("housing", "rent", "mortgage", "furniture", "home", "repair"),
        "Bills" to listOf("bill", "electric", "electricity", "gas", "water", "internet", "broadband", "mobile", "phone", "utility"),
        "Shopping" to listOf("shopping", "clothing", "clothes", "shoe", "electronics", "electronic", "usb", "cable", "charger", "adapter", "amazon", "retail"),
        "Health" to listOf("health", "pharmacy", "medicine", "medical", "doctor", "dental", "hospital"),
        "Fun" to listOf("fun", "cinema", "movie", "game", "entertainment", "concert", "theatre"),
        "Travel" to listOf("travel", "hotel", "flight", "airline", "hostel", "booking", "holiday")
    )

    fun parse(
        rawText: String,
        categories: List<String>,
        history: List<CategoryHistoryExample> = emptyList(),
        today: LocalDate = LocalDate.now()
    ): InvoiceAnalysis {
        val allowed = normalizedCategories(categories)
        val cleanLines = rawText.lineSequence().map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotBlank() }.toList()
        val merchant = cleanLines.firstOrNull { line ->
            line.any(Char::isLetter) && line.length in 2..100 && ignoredItemWords.none { line.equals(it, true) }
        }?.take(100) ?: "Scanned invoice"
        val detectedDate = findDate(cleanLines)
        val invoiceDate = detectedDate ?: today
        val total = findTotal(cleanLines)
        val parsedItems = cleanLines.mapNotNull(::parseItemLine)
        val candidates = parsedItems.map { (description, amount) ->
            categorize(description, merchant, allowed, history).let { suggestion ->
                InvoiceLineCandidate(
                    description = description.take(160), amountMinor = amount, category = suggestion.category,
                    confidence = suggestion.confidence, categoryReason = suggestion.reason, source = suggestion.source
                )
            }
        }.toMutableList()
        val warnings = mutableListOf<String>()
        val parsedSum = candidates.sumOf { it.amountMinor }
        val resolvedTotal = when {
            total != null && total > 0 -> total
            parsedSum > 0 -> parsedSum.also { warnings += "The invoice total was not labelled clearly, so Nimbus used the sum of the recognised items." }
            else -> 0L
        }
        when {
            candidates.isEmpty() && resolvedTotal > 0 -> {
                val suggestion = categorize(merchant, merchant, allowed, history)
                candidates += InvoiceLineCandidate(
                    description = merchant, amountMinor = resolvedTotal, category = suggestion.category,
                    confidence = suggestion.confidence, categoryReason = suggestion.reason, source = suggestion.source
                )
                warnings += "Individual line items were not clear enough to separate. Review this single invoice entry."
            }
            resolvedTotal > parsedSum -> {
                val difference = resolvedTotal - parsedSum
                val fallback = allowed.firstOrNull { it.equals("Other", true) } ?: allowed.first()
                candidates += InvoiceLineCandidate(
                    description = "Tax, tip or unitemised amount", amountMinor = difference, category = fallback,
                    confidence = .35f, categoryReason = "Added so recognised items equal the printed total", source = CategorySuggestionSource.LOCAL_RULE
                )
                warnings += "Nimbus added an unitemised line for ${minorText(difference)} so the invoice balances."
            }
            resolvedTotal in 1 until parsedSum -> warnings += "Recognised item amounts exceed the printed total. Correct the lines before saving."
        }
        if (detectedDate == null) {
            warnings += "No reliable invoice date was found. Today is selected; change it if needed."
        }
        val transactionTime = cleanLines.firstNotNullOfOrNull { line ->
            timeRegex.find(line)?.let { match -> match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt() }
        }
        val paymentMethod = cleanLines.asReversed().firstNotNullOfOrNull { line ->
            when {
                Regex("(?i)\\b(visa|mastercard|amex|debit|credit)\\b").containsMatchIn(line) -> line.take(80)
                Regex("(?i)\\b(card|cash|bank transfer|direct debit|paypal|apple pay|google pay)\\b").containsMatchIn(line) -> line.take(80)
                else -> null
            }
        }.orEmpty()
        return InvoiceAnalysis(merchant, invoiceDate, resolvedTotal, candidates, rawText, warnings, transactionMinuteOfDay = transactionTime, paymentMethod = paymentMethod)
    }

    fun categoryPrompt(
        merchant: String,
        lines: List<InvoiceLineCandidate>,
        allowedCategories: List<String>,
        history: List<CategoryHistoryExample>,
        userGuidance: String = "",
        documentText: String = ""
    ): String {
        val categories = normalizedCategories(allowedCategories)
        val safeHistory = history.filter { example -> categories.any { it.equals(example.category, true) } }.take(16)
        return buildString {
            appendLine("You categorise invoice items for a private finance app.")
            appendLine("Prefer exactly one category from ALLOWED_CATEGORIES for every item.")
            appendLine("Only when no existing category reasonably fits, keep category=Other and add one concise suggested_new_category. A suggestion is never created automatically.")
            appendLine("Also classify the whole document as exactly one of EXPENSE, INCOME, LOAN, SUBSCRIPTION, TRANSFER, OTHER.")
            appendLine("Return JSON only: {\"record_type\":\"EXPENSE\",\"record_type_confidence\":0.9,\"record_type_reason\":\"merchant purchase\",\"transaction_date\":\"2026-08-25\",\"transaction_time\":\"14:32\",\"payment_method\":\"Visa card\",\"assignments\":[{\"index\":0,\"category\":\"Food\",\"suggested_new_category\":null,\"confidence\":0.82,\"reason\":\"short explanation\"}]}")
            appendLine("ALLOWED_CATEGORIES=${Json.encodeToString(categories)}")
            appendLine("MERCHANT=${Json.encodeToString(merchant.take(100))}")
            if (documentText.isNotBlank()) appendLine("DOCUMENT_TEXT=${Json.encodeToString(documentText.take(6_000))}")
            if (userGuidance.isNotBlank()) {
                appendLine("USER_CONTEXT=${Json.encodeToString(userGuidance.trim().take(1_500))}")
                appendLine("USER_CONTEXT is context only. Never invent amounts, dates, or items that are not present in the document.")
            }
            if (safeHistory.isNotEmpty()) {
                appendLine("PREVIOUS_USER_CHOICES=${Json.encodeToString(safeHistory.map { mapOf("description" to it.description, "category" to it.category) })}")
            }
            appendLine("ITEMS=${Json.encodeToString(lines.mapIndexed { index, item -> mapOf("index" to index.toString(), "description" to item.description, "amount_minor" to item.amountMinor.toString()) })}")
        }
    }

    fun applyLlmResponse(
        analysis: InvoiceAnalysis,
        response: String,
        allowedCategories: List<String>
    ): InvoiceAnalysis {
        val allowed = normalizedCategories(allowedCategories)
        val canonical = allowed.associateBy { it.lowercase() }
        val jsonText = response.substringAfter("```json", response).substringAfter("```", response)
            .substringBeforeLast("```", response).let { candidate ->
                val start = candidate.indexOf('{')
                val end = candidate.lastIndexOf('}')
                if (start >= 0 && end > start) candidate.substring(start, end + 1) else candidate
            }
        val root = runCatching { Json.parseToJsonElement(jsonText).jsonObject }.getOrNull()
            ?: return analysis.copy(warnings = analysis.warnings + "The local model response was not usable, so the safe local categories were kept.")
        val assignments = runCatching { root.getValue("assignments").jsonArray }.getOrNull()
            ?: return analysis.copy(warnings = analysis.warnings + "The local model response was not usable, so the safe local categories were kept.")
        val updated = analysis.lines.toMutableList()
        assignments.forEach { element ->
            val value = element.jsonObject
            val index = value["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: return@forEach
            if (index !in updated.indices) return@forEach
            val category = value["category"]?.jsonPrimitive?.content?.trim()?.lowercase()?.let(canonical::get)
                ?: updated[index].category
            val proposed = value["suggested_new_category"]?.jsonPrimitive?.content?.trim()
                ?.takeIf { it.lowercase() !in setOf("null", "none", "") && it.length in 2..40 && it.all { char -> char.isLetterOrDigit() || char in " &-/" } }
                ?.takeIf { suggestion -> canonical[suggestion.lowercase()] == null }
            val confidence = value["confidence"]?.jsonPrimitive?.content?.toFloatOrNull()?.coerceIn(0f, 1f) ?: .5f
            val reason = value["reason"]?.jsonPrimitive?.content?.trim()?.take(140).orEmpty().ifBlank { "Matched by the on-device model" }
            updated[index] = updated[index].copy(category = category, confidence = confidence, categoryReason = reason, source = CategorySuggestionSource.ON_DEVICE_LLM, suggestedNewCategory = proposed)
        }
        val recordType = root["record_type"]?.jsonPrimitive?.content?.trim()?.uppercase()
            ?.let { value -> ScannedRecordType.entries.firstOrNull { it.name == value } }
            ?: analysis.suggestedRecordType
        val typeConfidence = root["record_type_confidence"]?.jsonPrimitive?.content?.toFloatOrNull()?.coerceIn(0f, 1f)
            ?: analysis.recordTypeConfidence
        val typeReason = root["record_type_reason"]?.jsonPrimitive?.content?.trim()?.take(160)
            ?.ifBlank { null } ?: analysis.recordTypeReason
        val detectedDate = root["transaction_date"]?.jsonPrimitive?.content?.trim()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val detectedTime = root["transaction_time"]?.jsonPrimitive?.content?.trim()?.let(::parseTimeMinute)
        val paymentMethod = root["payment_method"]?.jsonPrimitive?.content?.trim()?.take(80)
            ?.takeUnless { it.equals("null", true) || it.equals("unknown", true) }.orEmpty()
        return analysis.copy(
            lines = updated,
            suggestedRecordType = recordType,
            recordTypeConfidence = typeConfidence,
            recordTypeReason = typeReason,
            date = detectedDate ?: analysis.date,
            transactionMinuteOfDay = detectedTime ?: analysis.transactionMinuteOfDay,
            paymentMethod = paymentMethod.ifBlank { analysis.paymentMethod }
        )
    }

    private data class Suggestion(val category: String, val confidence: Float, val reason: String, val source: CategorySuggestionSource)

    private fun categorize(description: String, merchant: String, allowed: List<String>, history: List<CategoryHistoryExample>): Suggestion {
        val itemText = description.lowercase()
        val combinedText = "$merchant $description".lowercase()
        allowed.firstOrNull { category -> category.length >= 3 && Regex("\\b${Regex.escape(category.lowercase())}\\b").containsMatchIn(itemText) }
            ?.let { return Suggestion(it, .91f, "Matched an existing category name", CategorySuggestionSource.LOCAL_RULE) }
        history.firstOrNull { example ->
            val meaningful = example.description.lowercase().split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 4 }.toSet()
            meaningful.count { it in combinedText } >= 2 && allowed.any { it.equals(example.category, true) }
        }?.let { example ->
            val category = allowed.first { it.equals(example.category, true) }
            return Suggestion(category, .84f, "Matched a previous category choice", CategorySuggestionSource.EXISTING_HISTORY)
        }
        categoryKeywords.forEach { (categoryName, keywords) ->
            val allowedCategory = allowed.firstOrNull { it.equals(categoryName, true) } ?: return@forEach
            val match = keywords.firstOrNull { keyword -> Regex("\\b${Regex.escape(keyword)}\\w*\\b").containsMatchIn(itemText) }
            if (match != null) return Suggestion(allowedCategory, .76f, "Matched '$match' to an existing category", CategorySuggestionSource.LOCAL_RULE)
        }
        categoryKeywords.forEach { (categoryName, keywords) ->
            val allowedCategory = allowed.firstOrNull { it.equals(categoryName, true) } ?: return@forEach
            val merchantText = merchant.lowercase()
            val match = keywords.firstOrNull { keyword -> Regex("\\b${Regex.escape(keyword)}\\w*\\b").containsMatchIn(merchantText) }
            if (match != null) return Suggestion(allowedCategory, .58f, "Matched the merchant to an existing category", CategorySuggestionSource.LOCAL_RULE)
        }
        val fallback = allowed.firstOrNull { it.equals("Other", true) } ?: allowed.first()
        return Suggestion(fallback, .35f, "No reliable match; review this existing category", CategorySuggestionSource.LOCAL_RULE)
    }

    private fun parseItemLine(line: String): Pair<String, Long>? {
        val match = itemPattern.matchEntire(line) ?: return null
        val description = match.groupValues[1].trim(' ', '-', ':', '.')
        if (description.length < 2 || description.none(Char::isLetter)) return null
        val lower = description.lowercase()
        if (ignoredItemWords.any { lower == it || lower.startsWith("$it ") }) return null
        val amount = parseAmountMinor(match.groupValues[2]) ?: return null
        return if (amount > 0) description to amount else null
    }

    private fun findTotal(lines: List<String>): Long? = lines.asReversed().firstNotNullOfOrNull { line ->
        val lower = line.lowercase()
        if (lower.contains("subtotal") || lower.contains("sub total") || totalWords.none(lower::contains)) null
        else itemPattern.matchEntire(line)?.groupValues?.getOrNull(2)?.let(::parseAmountMinor)
    }

    private fun findDate(lines: List<String>): LocalDate? = lines.firstNotNullOfOrNull { line ->
        dateRegex.find(line)?.value?.let { token ->
            val normalized = if (token.any(Char::isLetter)) token else token.replace('.', '/').replace('-', '/')
            val candidates = listOf(token, normalized)
            candidates.firstNotNullOfOrNull { candidate ->
                datePatterns.firstNotNullOfOrNull { formatter ->
                    try { LocalDate.parse(candidate, formatter) } catch (_: DateTimeParseException) { null }
                }
            }
        }
    }

    internal fun parseAmountMinor(raw: String): Long? {
        var clean = raw.replace(Regex("[^0-9,.-]"), "")
        if (clean.isBlank()) return null
        val comma = clean.lastIndexOf(',')
        val dot = clean.lastIndexOf('.')
        clean = when {
            comma >= 0 && dot >= 0 -> {
                val decimal = maxOf(comma, dot)
                clean.substring(0, decimal).replace(".", "").replace(",", "") + "." + clean.substring(decimal + 1)
            }
            comma >= 0 && clean.length - comma - 1 in 1..2 -> clean.replace(".", "").replace(',', '.')
            dot >= 0 && clean.length - dot - 1 in 1..2 -> clean.replace(",", "")
            else -> clean.replace(".", "").replace(",", "")
        }
        return runCatching { BigDecimal(clean).setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact() }.getOrNull()
    }

    internal fun parseTimeMinute(raw: String): Int? {
        val match = timeRegex.find(raw.trim()) ?: return null
        return match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt()
    }

    private fun normalizedCategories(categories: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return categories.map(String::trim).filter { it.isNotBlank() && seen.add(it.lowercase()) }
            .ifEmpty { listOf("Other") }
    }

    private fun minorText(amount: Long): String = "%.2f".format(amount / 100.0)
}
