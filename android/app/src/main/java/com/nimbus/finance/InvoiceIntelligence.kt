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
import java.time.format.ResolverStyle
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
    val paymentMethod: String = "",
    /** The vision model and OCR read the photo independently and found the same total. */
    val totalCrossChecked: Boolean = false,
    val dateDetected: Boolean = true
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
    /** Codes recognised next to a price. Only real codes: "tea" in "Green tea 300" is not a currency. */
    private val currencyCodes = listOf("EUR", "USD", "GBP", "INR", "AUD", "CAD", "NZD", "SGD", "AED", "SAR", "JPY", "CNY", "CHF", "KWD", "BHD", "OMR", "QAR", "LKR", "MYR", "HKD")
    private val codeGroup = currencyCodes.joinToString("|", "(?:", ")")
    private val itemPattern = Regex(
        "^(.+?)\\s+(?:(?:[€£$₹¥]|(?i:$codeGroup)\\b)\\s*)?([-+]?(?:\\d{1,3}(?:[,.]\\d{3})+|\\d+)(?:[.,]\\d{1,3})?)(?:\\s*(?i:$codeGroup))?$"
    )
    private val ignoredItemWords = listOf(
        "subtotal", "sub total", "total", "amount due", "balance", "change", "cash", "card",
        "visa", "mastercard", "vat", "tax", "gst", "tender", "payment", "discount", "saving",
        "eur", "usd", "gbp", "aud", "cad", "inr", "points", "tel", "phone", "vat no", "gst no", "gstin",
        "invoice no", "receipt no", "bill no", "qty", "auth", "ref", "terminal",
        "tid", "mid", "approval", "a/c", "round off", "rounding", "you saved"
    )
    /** Strongest label first; a later line wins only within the same label. */
    private val totalLabels = listOf(
        listOf("grand total", "total amount", "net payable", "amount payable"),
        listOf("amount due", "balance due", "total due", "to pay"),
        listOf("total")
    )
    /** Lines that contain "total" but are not the amount paid. */
    private val notTotalWords = listOf(
        "subtotal", "sub total", "sub-total", "total items", "total qty", "total quantity", "total savings", "total saved",
        "total discount", "total tax", "total vat", "total gst", "points", "before tax", "excl", "excluding"
    )
    private fun strict(pattern: String) = DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern)
        .toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val yearFirst = strict("uuuu/M/d")
    private val dayFirst = listOf(strict("d/M/uuuu"), strict("d/M/uu"))
    private val monthFirstFormats = listOf(strict("M/d/uuuu"), strict("M/d/uu"))
    private val namedMonth = listOf(strict("d MMM uuuu"), strict("d MMMM uuuu"))
    /** Countries that write the month first in numeric dates. */
    private val monthFirstCountries = setOf("US", "PH", "FM", "MH", "PW")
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
        today: LocalDate = LocalDate.now(),
        currencyCode: String? = null,
        monthFirst: Boolean = Locale.getDefault().country in monthFirstCountries
    ): InvoiceAnalysis {
        val fractionDigits = currencyCode?.let { code -> runCatching { java.util.Currency.getInstance(code).defaultFractionDigits }.getOrNull() } ?: 2
        val allowed = normalizedCategories(categories)
        val cleanLines = rawText.lineSequence().map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotBlank() }.toList()
        val merchant = cleanLines.firstOrNull { line ->
            line.any(Char::isLetter) && line.length in 2..100 && ignoredItemWords.none { line.equals(it, true) }
        }?.take(100) ?: "Scanned invoice"
        val foundDate = findDate(cleanLines, monthFirst)
        val detectedDate = foundDate?.date?.takeUnless { it.isAfter(today) }
        val invoiceDate = detectedDate ?: today
        val total = findTotal(cleanLines, fractionDigits)
        val parsedItems = cleanLines.mapNotNull { parseItemLine(it, fractionDigits) }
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
        when {
            foundDate != null && detectedDate == null -> warnings += "The printed date ${foundDate.date} is in the future. Today is selected; check the date."
            detectedDate == null -> warnings += "No reliable invoice date was found. Today is selected; change it if needed."
            foundDate?.alternative != null -> warnings += "The date could be ${foundDate.date} or ${foundDate.alternative}. Check the invoice date."
        }
        printedCurrencies(rawText).takeIf { it.isNotEmpty() && currencyCode != null && currencyCode.uppercase() !in it }?.let { printed ->
            warnings += "The invoice looks like it is in ${printed.sorted().joinToString(" or ")}, not $currencyCode. Amounts are not converted."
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
        return InvoiceAnalysis(
            merchant, invoiceDate, resolvedTotal, candidates, rawText, warnings,
            transactionMinuteOfDay = transactionTime, paymentMethod = paymentMethod, dateDetected = detectedDate != null
        )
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
            appendLine("Return JSON only: {\"record_type\":\"EXPENSE\",\"record_type_confidence\":0.9,\"record_type_reason\":\"merchant purchase\",\"transaction_date\":\"YYYY-MM-DD or null\",\"transaction_time\":\"HH:MM or null\",\"payment_method\":\"as printed or null\",\"assignments\":[{\"index\":0,\"category\":\"Food\",\"suggested_new_category\":null,\"confidence\":0.82,\"reason\":\"short explanation\"}]}")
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
        val modelType = root["record_type"]?.jsonPrimitive?.content?.trim()?.uppercase()
            ?.let { value -> ScannedRecordType.entries.firstOrNull { it.name == value } }
        // Most scanned documents are expenses. Saving one as income would be a silent, costly mistake,
        // so the model may never preselect Income; it can only point it out.
        val recordType = if (modelType == ScannedRecordType.INCOME) analysis.suggestedRecordType else modelType ?: analysis.suggestedRecordType
        val typeWarning = if (modelType == ScannedRecordType.INCOME && analysis.suggestedRecordType != ScannedRecordType.INCOME)
            "The local model thinks this may be income. Choose Income if that is right." else null
        val typeConfidence = root["record_type_confidence"]?.jsonPrimitive?.content?.toFloatOrNull()?.coerceIn(0f, 1f)
            ?: analysis.recordTypeConfidence
        val typeReason = root["record_type_reason"]?.jsonPrimitive?.content?.trim()?.take(160)
            ?.ifBlank { null } ?: analysis.recordTypeReason
        // A date printed on the invoice wins. The model's date fills a gap only, and never a future date.
        val modelDate = root["transaction_date"]?.jsonPrimitive?.content?.trim()
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.takeUnless { it.isAfter(LocalDate.now()) }
        val detectedDate = modelDate?.takeIf { !analysis.dateDetected }
        val detectedTime = root["transaction_time"]?.jsonPrimitive?.content?.trim()?.let(::parseTimeMinute)
        val paymentMethod = root["payment_method"]?.jsonPrimitive?.content?.trim()?.take(80)
            ?.takeUnless { it.equals("null", true) || it.equals("unknown", true) || it.contains(" or null") }.orEmpty()
        return analysis.copy(
            warnings = analysis.warnings + listOfNotNull(typeWarning),
            lines = updated,
            suggestedRecordType = recordType,
            recordTypeConfidence = typeConfidence,
            recordTypeReason = typeReason,
            date = detectedDate ?: analysis.date,
            // Like the date: a printed time wins; the model's time fills a gap only.
            transactionMinuteOfDay = analysis.transactionMinuteOfDay ?: detectedTime,
            paymentMethod = analysis.paymentMethod.ifBlank { paymentMethod }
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

    private fun parseItemLine(line: String, fractionDigits: Int = 2): Pair<String, Long>? {
        val match = itemPattern.matchEntire(line) ?: return null
        val description = match.groupValues[1].trim(' ', '-', ':', '.')
        if (description.length < 2 || description.none(Char::isLetter)) return null
        val lower = description.lowercase()
        if (ignoredItemWords.any { lower == it || lower.startsWith("$it ") || lower.startsWith("$it:") }) return null
        if (notTotalWords.any(lower::contains) || totalLabels.flatten().any(lower::contains)) return null
        // "Order #1234", "Bill No 5521": the number is an identifier.
        if (Regex("(#|\\bno\\.?|\\bnumber|\\bid)$").containsMatchIn(lower)) return null
        // Long digit runs without separators are IDs, phone or card numbers, not prices.
        if (match.groupValues[2].count(Char::isDigit) > 9 && match.groupValues[2].none { it == '.' || it == ',' }) return null
        val amount = parseAmountMinor(match.groupValues[2], fractionDigits) ?: return null
        return if (amount > 0) description to amount else null
    }

    internal fun findTotal(lines: List<String>, fractionDigits: Int = 2): Long? {
        totalLabels.forEach { labels ->
            lines.asReversed().firstNotNullOfOrNull { line ->
                val lower = line.lowercase()
                if (notTotalWords.any(lower::contains) || labels.none(lower::contains)) null
                else itemPattern.matchEntire(line)?.groupValues?.getOrNull(2)
                    ?.let { parseAmountMinor(it, fractionDigits) }?.takeIf { it > 0 }
            }?.let { return it }
        }
        return null
    }

    internal data class FoundDate(val date: LocalDate, val alternative: LocalDate?)

    internal fun findDate(lines: List<String>, monthFirst: Boolean = false): FoundDate? = lines.firstNotNullOfOrNull { line ->
        dateRegex.find(line)?.value?.let { token -> readDate(token, monthFirst) }
    }

    private fun readDate(token: String, monthFirst: Boolean): FoundDate? {
        fun tryAll(text: String, formats: List<DateTimeFormatter>) = formats.firstNotNullOfOrNull { format ->
            try { LocalDate.parse(text, format) } catch (_: DateTimeParseException) { null }
        }
        if (token.any(Char::isLetter)) return tryAll(token.replace(Regex("\\s+"), " "), namedMonth)?.let { FoundDate(it, null) }
        val normalized = token.replace('.', '/').replace('-', '/')
        if (Regex("^\\d{4}/").containsMatchIn(normalized)) return tryAll(normalized, listOf(yearFirst))?.let { FoundDate(it, null) }
        val preferred = tryAll(normalized, if (monthFirst) monthFirstFormats else dayFirst)
        val other = tryAll(normalized, if (monthFirst) dayFirst else monthFirstFormats)
        return when {
            preferred != null -> FoundDate(preferred, other?.takeIf { it != preferred })
            other != null -> FoundDate(other, null)
            else -> null
        }
    }

    /** ISO codes and unambiguous symbols printed on the invoice. "$" matches every dollar currency. */
    internal fun printedCurrencies(text: String): Set<String> = buildSet {
        val upper = text.uppercase()
        currencyCodes.filter { Regex("\\b$it\\b").containsMatchIn(upper) }.forEach(::add)
        if ('€' in text) add("EUR")
        if ('£' in text) add("GBP")
        if ('₹' in text || Regex("\\bRS\\.?\\s?\\d").containsMatchIn(upper)) add("INR")
        if ('$' in text && none { it.endsWith("D") }) addAll(listOf("USD", "AUD", "CAD", "NZD", "SGD", "HKD"))
    }

    /**
     * Compares two independent reads of one invoice. The read whose items balance wins; a different
     * total or date between the reads becomes a warning, so the user must review before saving.
     */
    fun crossCheck(primary: InvoiceAnalysis, second: InvoiceAnalysis): InvoiceAnalysis {
        val chosen = if (!primary.balancesExactly && second.balancesExactly) second else primary
        val other = if (chosen === second) primary else second
        val warnings = chosen.warnings.toMutableList()
        var agreed = false
        if (chosen.totalMinor > 0 && other.totalMinor > 0) {
            if (chosen.totalMinor == other.totalMinor) agreed = true
            else warnings += "Two reads found different totals (${minorText(chosen.totalMinor)} and ${minorText(other.totalMinor)}). Check the printed total."
        }
        if (chosen.dateDetected && other.dateDetected && chosen.date != other.date) {
            warnings += "Two reads found different dates (${chosen.date} and ${other.date}). Check the invoice date."
        }
        return chosen.copy(warnings = warnings, totalCrossChecked = agreed)
    }

    /**
     * Reads a printed amount into ledger hundredths. With [fractionDigits] 3 (for example KWD),
     * a separator followed by exactly three digits is a decimal point, not a thousands separator.
     */
    internal fun parseAmountMinor(raw: String, fractionDigits: Int = 2): Long? {
        var clean = raw.replace(Regex("[^0-9,.-]"), "")
        if (clean.isBlank()) return null
        val comma = clean.lastIndexOf(',')
        val dot = clean.lastIndexOf('.')
        val decimals = if (fractionDigits >= 3) 1..3 else 1..2
        val single = if (comma >= 0 && dot < 0) comma else if (dot >= 0 && comma < 0) dot else -1
        clean = when {
            comma >= 0 && dot >= 0 -> {
                val decimal = maxOf(comma, dot)
                clean.substring(0, decimal).replace(".", "").replace(",", "") + "." + clean.substring(decimal + 1)
            }
            single >= 0 && clean.count { it == clean[single] } == 1 && clean.length - single - 1 in decimals ->
                clean.substring(0, single) + "." + clean.substring(single + 1)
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
