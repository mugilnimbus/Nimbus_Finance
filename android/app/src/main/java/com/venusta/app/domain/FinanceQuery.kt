package com.venusta.app.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.WeekFields

@Serializable
enum class FinanceFactType {
    PERSONAL_EXPENSE, PERSONAL_INCOME, SHARED_EXPENSE, SHARED_INCOME, GROUP_SETTLEMENT,
    TRANSFER, LOAN_STARTED, LOAN_PAYMENT, CREDIT_CARD_PURCHASE, CREDIT_CARD_PAYMENT,
    SCHEDULED_PAYMENT, INVESTMENT_CONTRIBUTION, INVESTMENT_DISTRIBUTION,
    INVESTMENT_VALUATION, BUSINESS_INCOME, BUSINESS_EXPENSE, BUSINESS_TRANSFER,
    OPENING_BALANCE, ADJUSTMENT, REVERSAL
}

@Serializable
data class FinanceFactReferences(
    val accountId: CanonicalId? = null,
    val relatedAccountIds: Set<CanonicalId> = emptySet(),
    val categoryId: CanonicalId? = null,
    val counterpartyId: CanonicalId? = null,
    val transactionId: CanonicalId? = null,
    val transferId: CanonicalId? = null,
    val loanId: CanonicalId? = null,
    val creditCardAccountId: CanonicalId? = null,
    val scheduleId: CanonicalId? = null,
    val scheduleOccurrenceId: CanonicalId? = null,
    val investmentId: CanonicalId? = null,
    val groupId: CanonicalId? = null,
    val expenseSetId: CanonicalId? = null
) {
    val allAccountIds: Set<CanonicalId>
        get() = accountId?.let { relatedAccountIds + it } ?: relatedAccountIds
}

/**
 * One deterministic, queryable projection row. Magnitude measures are positive;
 * accountDelta is signed from the selected account's perspective.
 */
@Serializable
data class FinanceFact(
    val id: CanonicalId,
    val evidenceJournalEntryIds: List<CanonicalId> = emptyList(),
    val bookId: CanonicalId,
    val scope: ScopeRef,
    val type: FinanceFactType,
    val moment: BusinessMoment,
    val currency: CurrencyUnit,
    val grossMinor: Long,
    val economicIncomeMinor: Long = 0L,
    val economicExpenseMinor: Long = 0L,
    val cashInMinor: Long = 0L,
    val cashOutMinor: Long = 0L,
    val accountDeltaMinor: Long = 0L,
    val title: String,
    val merchantOrCounterparty: String = "",
    val categoryLabel: String = "",
    val accountLabel: String = "",
    val references: FinanceFactReferences = FinanceFactReferences(),
    val tags: Set<String> = emptySet(),
    val searchableTerms: Set<String> = emptySet(),
    val evidenceRecordIds: List<CanonicalId> = emptyList(),
    /** The record behind this fact, such as "transfer:ID", which the assistant quotes to edit or delete it. */
    val sourceRef: String = ""
) {
    init {
        require(evidenceJournalEntryIds.isNotEmpty() || evidenceRecordIds.isNotEmpty()) {
            "a finance fact requires journal or domain-record evidence"
        }
        require(evidenceJournalEntryIds.distinct().size == evidenceJournalEntryIds.size) { "journal evidence IDs must be unique" }
        require(evidenceRecordIds.distinct().size == evidenceRecordIds.size) { "record evidence IDs must be unique" }
        require(grossMinor >= 0L && economicIncomeMinor >= 0L && economicExpenseMinor >= 0L && cashInMinor >= 0L && cashOutMinor >= 0L) {
            "finance fact magnitudes cannot be negative"
        }
        require(title.isNotBlank() && title.length <= 160) { "finance fact title is required" }
        require(merchantOrCounterparty.length <= 160 && categoryLabel.length <= 80 && accountLabel.length <= 120) {
            "finance fact display text exceeds its bound"
        }
        require(tags.size <= 40 && searchableTerms.size <= 80) { "finance fact indexes exceed their bounds" }
        require((tags + searchableTerms).all { it.length in 1..120 }) { "finance fact index term is invalid" }
        require(accountDeltaMinor == 0L || references.accountId != null) {
            "a signed account delta requires a primary account"
        }
    }
}

@Serializable
data class QueryDateRange(val startEpochDay: Long, val endInclusiveEpochDay: Long) {
    init {
        require(endInclusiveEpochDay >= startEpochDay) { "query date range is invalid" }
        require(endInclusiveEpochDay - startEpochDay <= 36_600L) { "query date range exceeds 100 years" }
    }
}

@Serializable
enum class QueryDirection { ECONOMIC_INCOME, ECONOMIC_EXPENSE, CASH_IN, CASH_OUT, ANY_MOVEMENT }

@Serializable
enum class QueryGroupBy { NONE, DAY, ISO_WEEK, MONTH, YEAR, ACCOUNT, CATEGORY, FACT_TYPE, BOOK, CURRENCY }

@Serializable
enum class QuerySort { NEWEST_FIRST, OLDEST_FIRST, LARGEST_GROSS_FIRST, SMALLEST_GROSS_FIRST }

/** All sets use OR within one field and AND across different fields. */
@Serializable
data class FinanceQuery(
    val dateRange: QueryDateRange? = null,
    val scopeTypes: Set<ScopeType> = emptySet(),
    val bookIds: Set<CanonicalId> = emptySet(),
    val factTypes: Set<FinanceFactType> = emptySet(),
    val directions: Set<QueryDirection> = emptySet(),
    val accountIds: Set<CanonicalId> = emptySet(),
    val categoryIds: Set<CanonicalId> = emptySet(),
    val counterpartyIds: Set<CanonicalId> = emptySet(),
    val loanIds: Set<CanonicalId> = emptySet(),
    val creditCardAccountIds: Set<CanonicalId> = emptySet(),
    val scheduleIds: Set<CanonicalId> = emptySet(),
    val investmentIds: Set<CanonicalId> = emptySet(),
    val groupIds: Set<CanonicalId> = emptySet(),
    val expenseSetIds: Set<CanonicalId> = emptySet(),
    val tags: Set<String> = emptySet(),
    val text: String? = null,
    val minimumGrossMinor: Long? = null,
    val maximumGrossMinor: Long? = null,
    val currencies: Set<CurrencyUnit> = emptySet(),
    val groupBy: QueryGroupBy = QueryGroupBy.NONE,
    val sort: QuerySort = QuerySort.NEWEST_FIRST,
    val offset: Int = 0,
    val limit: Int = 50
) {
    init {
        require(offset >= 0) { "query offset cannot be negative" }
        require(limit in 1..200) { "query limit must be between 1 and 200" }
        require(minimumGrossMinor == null || minimumGrossMinor >= 0L) { "minimum amount cannot be negative" }
        require(maximumGrossMinor == null || maximumGrossMinor >= 0L) { "maximum amount cannot be negative" }
        require(minimumGrossMinor == null || maximumGrossMinor == null || minimumGrossMinor <= maximumGrossMinor) {
            "minimum amount exceeds maximum amount"
        }
        require(text == null || text.length <= 160) { "query text is too long" }
        require(tags.size <= 20 && tags.all { it.length in 1..120 }) { "query tags are invalid" }
    }
}

@Serializable
data class FinanceTotals(
    val gross: MoneyBag = MoneyBag(),
    val economicIncome: MoneyBag = MoneyBag(),
    val economicExpense: MoneyBag = MoneyBag(),
    val cashIn: MoneyBag = MoneyBag(),
    val cashOut: MoneyBag = MoneyBag(),
    val accountDelta: MoneyBag = MoneyBag()
) {
    val economicNet: MoneyBag get() = economicIncome - economicExpense
    val cashNet: MoneyBag get() = cashIn - cashOut

    fun plus(fact: FinanceFact): FinanceTotals = copy(
        gross = gross.plus(Money(fact.grossMinor, fact.currency)),
        economicIncome = economicIncome.plus(Money(fact.economicIncomeMinor, fact.currency)),
        economicExpense = economicExpense.plus(Money(fact.economicExpenseMinor, fact.currency)),
        cashIn = cashIn.plus(Money(fact.cashInMinor, fact.currency)),
        cashOut = cashOut.plus(Money(fact.cashOutMinor, fact.currency)),
        accountDelta = accountDelta.plus(Money(fact.accountDeltaMinor, fact.currency))
    )
}

@Serializable
data class FinanceQueryBucket(
    val key: String,
    val label: String,
    val matchingCount: Int,
    val totals: FinanceTotals,
    val evidenceJournalEntryIds: List<CanonicalId>
)

@Serializable
data class FinanceQueryResult(
    val query: FinanceQuery,
    val totalMatchingCount: Int,
    val totalMatchingRecordCount: Int,
    val totals: FinanceTotals,
    val buckets: List<FinanceQueryBucket>,
    val entries: List<FinanceFact>,
    val nextOffset: Int?,
    val evidenceJournalEntryIds: List<CanonicalId>,
    val evidenceRecordIds: List<CanonicalId>
) {
    val truncated: Boolean get() = nextOffset != null
}

object FinanceQueryEngine {
    fun query(source: Iterable<FinanceFact>, query: FinanceQuery): FinanceQueryResult {
        val matching = source.asSequence().filter { it.matches(query) }.toList()
        val totals = matching.fold(FinanceTotals()) { value, fact -> value.plus(fact) }
        val ordered = matching.sortedWith(query.comparator())
        val page = ordered.drop(query.offset).take(query.limit)
        val consumed = query.offset + page.size
        val nextOffset = consumed.takeIf { it < ordered.size }
        val evidence = matching.asSequence().flatMap { it.evidenceJournalEntryIds.asSequence() }.distinct().take(500).toList()
        val allRecordEvidence = matching.asSequence().flatMap { it.evidenceRecordIds.asSequence() }.distinct().toList()
        val recordEvidence = allRecordEvidence.take(500)
        val buckets = if (query.groupBy == QueryGroupBy.NONE) emptyList() else matching
            .groupBy { it.groupKey(query.groupBy) }
            .map { (key, facts) ->
                FinanceQueryBucket(
                    key = key.first,
                    label = key.second,
                    matchingCount = facts.size,
                    totals = facts.fold(FinanceTotals()) { value, fact -> value.plus(fact) },
                    evidenceJournalEntryIds = facts.asSequence().flatMap { it.evidenceJournalEntryIds.asSequence() }.distinct().take(200).toList()
                )
            }
            .sortedBy { it.key }
        return FinanceQueryResult(query, matching.size, allRecordEvidence.size, totals, buckets, page, nextOffset, evidence, recordEvidence)
    }

    private fun FinanceFact.matches(query: FinanceQuery): Boolean {
        val refs = references
        if (query.dateRange?.let { moment.epochDay !in it.startEpochDay..it.endInclusiveEpochDay } == true) return false
        if (query.scopeTypes.isNotEmpty() && scope.type !in query.scopeTypes) return false
        if (query.bookIds.isNotEmpty() && bookId !in query.bookIds) return false
        if (query.factTypes.isNotEmpty() && type !in query.factTypes) return false
        if (query.currencies.isNotEmpty() && currency !in query.currencies) return false
        if (query.accountIds.isNotEmpty() && refs.allAccountIds.intersect(query.accountIds).isEmpty()) return false
        if (query.categoryIds.isNotEmpty() && refs.categoryId !in query.categoryIds) return false
        if (query.counterpartyIds.isNotEmpty() && refs.counterpartyId !in query.counterpartyIds) return false
        if (query.loanIds.isNotEmpty() && refs.loanId !in query.loanIds) return false
        if (query.creditCardAccountIds.isNotEmpty() && refs.creditCardAccountId !in query.creditCardAccountIds) return false
        if (query.scheduleIds.isNotEmpty() && refs.scheduleId !in query.scheduleIds) return false
        if (query.investmentIds.isNotEmpty() && refs.investmentId !in query.investmentIds) return false
        if (query.groupIds.isNotEmpty() && refs.groupId !in query.groupIds) return false
        if (query.expenseSetIds.isNotEmpty() && refs.expenseSetId !in query.expenseSetIds) return false
        if (query.tags.isNotEmpty() && tags.intersect(query.tags).isEmpty()) return false
        if (query.minimumGrossMinor?.let { grossMinor < it } == true) return false
        if (query.maximumGrossMinor?.let { grossMinor > it } == true) return false
        if (query.directions.isNotEmpty() && query.directions.none { direction -> hasDirection(direction) }) return false
        val needle = query.text?.trim()?.lowercase().orEmpty()
        if (needle.isNotEmpty()) {
            val haystack = sequenceOf(title, merchantOrCounterparty, categoryLabel, accountLabel)
                .plus(searchableTerms.asSequence()).joinToString("\n").lowercase()
            // "2.40" finds the entry of that amount, since a note may be in another language.
            val amount = needle.replace(',', '.').toBigDecimalOrNull()?.takeIf { needle.matches(Regex("""\d+([.,]\d{1,2})?""")) }
            val amountMatches = amount != null && runCatching { amount.movePointRight(currency.minorUnitDigits).longValueExact() == grossMinor }.getOrDefault(false)
            if (needle !in haystack && !amountMatches) return false
        }
        return true
    }

    private fun FinanceFact.hasDirection(direction: QueryDirection): Boolean = when (direction) {
        QueryDirection.ECONOMIC_INCOME -> economicIncomeMinor > 0L
        QueryDirection.ECONOMIC_EXPENSE -> economicExpenseMinor > 0L
        QueryDirection.CASH_IN -> cashInMinor > 0L
        QueryDirection.CASH_OUT -> cashOutMinor > 0L
        QueryDirection.ANY_MOVEMENT -> grossMinor > 0L || accountDeltaMinor != 0L
    }

    private fun FinanceQuery.comparator(): Comparator<FinanceFact> = when (sort) {
        QuerySort.NEWEST_FIRST -> compareByDescending<FinanceFact> { it.moment.epochDay }
            .thenByDescending { it.moment.minuteOfDay ?: -1 }.thenByDescending { it.moment.recordedAtEpochMillis }.thenBy { it.id.value }
        QuerySort.OLDEST_FIRST -> compareBy<FinanceFact> { it.moment.epochDay }
            .thenBy { it.moment.minuteOfDay ?: -1 }.thenBy { it.moment.recordedAtEpochMillis }.thenBy { it.id.value }
        QuerySort.LARGEST_GROSS_FIRST -> compareByDescending<FinanceFact> { it.grossMinor }
            .thenByDescending { it.moment.epochDay }.thenBy { it.id.value }
        QuerySort.SMALLEST_GROSS_FIRST -> compareBy<FinanceFact> { it.grossMinor }
            .thenByDescending { it.moment.epochDay }.thenBy { it.id.value }
    }

    private fun FinanceFact.groupKey(groupBy: QueryGroupBy): Pair<String, String> {
        val date = LocalDate.ofEpochDay(moment.epochDay)
        return when (groupBy) {
            QueryGroupBy.NONE -> "all" to "All"
            QueryGroupBy.DAY -> date.toString() to date.toString()
            QueryGroupBy.ISO_WEEK -> {
                val fields = WeekFields.ISO
                val year = date.get(fields.weekBasedYear())
                val week = date.get(fields.weekOfWeekBasedYear())
                "%04d-W%02d".format(year, week).let { it to it }
            }
            QueryGroupBy.MONTH -> YearMonth.from(date).toString().let { it to it }
            QueryGroupBy.YEAR -> date.year.toString().let { it to it }
            QueryGroupBy.ACCOUNT -> (references.accountId?.value ?: "unassigned") to accountLabel.ifBlank { "Unassigned" }
            QueryGroupBy.CATEGORY -> (references.categoryId?.value ?: "uncategorized") to categoryLabel.ifBlank { "Uncategorized" }
            QueryGroupBy.FACT_TYPE -> type.name to type.name
            QueryGroupBy.BOOK -> bookId.value to bookId.value
            QueryGroupBy.CURRENCY -> "${currency.code}:${currency.minorUnitDigits}" to currency.code
        }
    }
}
