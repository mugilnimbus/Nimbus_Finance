package com.nimbus.finance.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class FinanceQueryEngineTest {
    private val eur = CurrencyUnit.iso("EUR")
    private val usd = CurrencyUnit.iso("USD")
    private fun id(name: String) = CanonicalId(UUID.nameUUIDFromBytes(name.toByteArray()).toString())
    private fun moment(day: String, minute: Int = 600) = BusinessMoment(LocalDate.parse(day).toEpochDay(), minute, 1_777_000_000_000L + minute, "Europe/Dublin")
    private val owner = id("owner")
    private val book = id("book")
    private val bank = id("bank")
    private val cash = id("cash")
    private val groceries = id("groceries")
    private val bills = id("bills")

    private fun fact(
        name: String,
        day: String,
        amount: Long,
        category: CanonicalId,
        categoryName: String,
        account: CanonicalId = bank,
        currency: CurrencyUnit = eur,
        economicExpense: Long = amount,
        cashOut: Long = amount,
        type: FinanceFactType = FinanceFactType.PERSONAL_EXPENSE
    ) = FinanceFact(
        id(name), listOf(id("journal-$name")), book, ScopeRef(ScopeType.PERSONAL, owner), type, moment(day), currency,
        grossMinor = amount, economicExpenseMinor = economicExpense, cashOutMinor = cashOut,
        accountDeltaMinor = -cashOut, title = name, categoryLabel = categoryName, accountLabel = if (account == bank) "Bank" else "Cash",
        references = FinanceFactReferences(accountId = account, categoryId = category, transactionId = id("transaction-$name")),
        tags = setOf("posted"), searchableTerms = setOf(name.lowercase(), categoryName.lowercase())
    )

    @Test
    fun `query totals include every match even when returned entries are paginated`() {
        val facts = listOf(
            fact("Market", "2026-08-25", 2_100, groceries, "Groceries"),
            fact("Bakery", "2026-08-25", 900, groceries, "Groceries", account = cash),
            fact("Internet", "2026-08-26", 5_000, bills, "Bills")
        )
        val query = FinanceQuery(
            dateRange = QueryDateRange(LocalDate.parse("2026-08-25").toEpochDay(), LocalDate.parse("2026-08-25").toEpochDay()),
            categoryIds = setOf(groceries),
            limit = 1
        )

        val result = FinanceQueryEngine.query(facts, query)

        assertEquals(2, result.totalMatchingCount)
        assertEquals(3_000L, result.totals.economicExpense.amount(eur).minor)
        assertEquals(3_000L, result.totals.cashOut.amount(eur).minor)
        assertEquals(1, result.entries.size)
        assertTrue(result.truncated)
        assertEquals(1, result.nextOffset)
        assertEquals(2, result.evidenceJournalEntryIds.size)
    }

    @Test
    fun `economic and cash measures remain distinct`() {
        val cardPurchase = fact(
            "Card groceries", "2026-08-26", 7_500, groceries, "Groceries",
            economicExpense = 7_500, cashOut = 0, type = FinanceFactType.CREDIT_CARD_PURCHASE
        )
        val cardPayment = fact(
            "Card repayment", "2026-08-27", 7_500, bills, "Card repayment",
            economicExpense = 0, cashOut = 7_500, type = FinanceFactType.CREDIT_CARD_PAYMENT
        )

        val result = FinanceQueryEngine.query(listOf(cardPurchase, cardPayment), FinanceQuery())

        assertEquals(7_500L, result.totals.economicExpense.amount(eur).minor)
        assertEquals(7_500L, result.totals.cashOut.amount(eur).minor)
        assertEquals(1, FinanceQueryEngine.query(listOf(cardPurchase, cardPayment), FinanceQuery(directions = setOf(QueryDirection.ECONOMIC_EXPENSE))).totalMatchingCount)
        assertEquals(1, FinanceQueryEngine.query(listOf(cardPurchase, cardPayment), FinanceQuery(directions = setOf(QueryDirection.CASH_OUT))).totalMatchingCount)
    }

    @Test
    fun `currencies stay in separate buckets and are never silently netted`() {
        val facts = listOf(
            fact("Euro", "2026-08-26", 1_000, groceries, "Groceries"),
            fact("Dollar", "2026-08-26", 2_000, groceries, "Groceries", currency = usd)
        )

        val result = FinanceQueryEngine.query(facts, FinanceQuery(groupBy = QueryGroupBy.CURRENCY))

        assertEquals(1_000L, result.totals.gross.amount(eur).minor)
        assertEquals(2_000L, result.totals.gross.amount(usd).minor)
        assertEquals(setOf("EUR", "USD"), result.buckets.map { it.label }.toSet())
    }

    @Test
    fun `filters compose across account category amount text and fact type`() {
        val facts = listOf(
            fact("Corner Market", "2026-08-25", 2_100, groceries, "Groceries", account = bank),
            fact("Bakery", "2026-08-25", 900, groceries, "Groceries", account = cash),
            fact("Internet", "2026-08-26", 5_000, bills, "Bills", account = bank)
        )
        val result = FinanceQueryEngine.query(
            facts,
            FinanceQuery(
                factTypes = setOf(FinanceFactType.PERSONAL_EXPENSE),
                accountIds = setOf(bank),
                categoryIds = setOf(groceries),
                text = "market",
                minimumGrossMinor = 2_000,
                maximumGrossMinor = 3_000
            )
        )

        assertEquals(1, result.totalMatchingCount)
        assertEquals("Corner Market", result.entries.single().title)
        assertFalse(result.truncated)
    }

    @Test
    fun `account filtering matches either side of a transfer`() {
        val transfer = FinanceFact(
            id = id("transfer-fact"),
            evidenceJournalEntryIds = listOf(id("transfer-journal")),
            bookId = book,
            scope = ScopeRef(ScopeType.PERSONAL, owner),
            type = FinanceFactType.TRANSFER,
            moment = moment("2026-08-26"),
            currency = eur,
            grossMinor = 4_000,
            accountDeltaMinor = -4_000,
            title = "Bank to cash",
            references = FinanceFactReferences(accountId = bank, relatedAccountIds = setOf(cash), transferId = id("transfer"))
        )

        assertEquals(1, FinanceQueryEngine.query(listOf(transfer), FinanceQuery(accountIds = setOf(bank))).totalMatchingCount)
        assertEquals(1, FinanceQueryEngine.query(listOf(transfer), FinanceQuery(accountIds = setOf(cash))).totalMatchingCount)
    }

    @Test
    fun `non cash measurements use domain evidence without inventing a journal`() {
        val valuationId = id("valuation")
        val valuation = FinanceFact(
            id = id("valuation-fact"),
            bookId = book,
            scope = ScopeRef(ScopeType.PERSONAL, owner),
            type = FinanceFactType.INVESTMENT_VALUATION,
            moment = moment("2026-08-26"),
            currency = eur,
            grossMinor = 125_000,
            title = "Business valuation",
            references = FinanceFactReferences(investmentId = id("investment")),
            evidenceRecordIds = listOf(valuationId)
        )

        val result = FinanceQueryEngine.query(listOf(valuation), FinanceQuery())

        assertTrue(result.evidenceJournalEntryIds.isEmpty())
        assertEquals(listOf(valuationId), result.evidenceRecordIds)
    }

    @Test
    fun `status snapshot rejects totals that do not reconcile`() {
        fun money(value: Long) = Money(value, eur)
        CurrentFinancialStatus(
            asOfEpochDay = LocalDate.parse("2026-08-26").toEpochDay(),
            cycleStartEpochDay = LocalDate.parse("2026-08-05").toEpochDay(),
            cycleEndInclusiveEpochDay = LocalDate.parse("2026-09-04").toEpochDay(),
            overallAvailable = money(100_000), personalEconomicPosition = money(80_000), owedToUser = money(5_000), owedByUser = money(0),
            lifetimeIncome = money(500_000), cycleIncome = money(100_000), cycleEconomicSpending = money(20_000), cycleAccountOut = money(30_000),
            paidSoFar = money(30_000), loanPaymentsDue = money(10_000), schedulesDue = money(5_000), groupPayablesDue = money(0),
            stillDue = money(15_000), expectedOutgo = money(45_000), availableAfterCommitments = money(85_000), upcoming = emptyList()
        )
        assertTrue(runCatching {
            CurrentFinancialStatus(
                asOfEpochDay = LocalDate.parse("2026-08-26").toEpochDay(),
                cycleStartEpochDay = LocalDate.parse("2026-08-05").toEpochDay(),
                cycleEndInclusiveEpochDay = LocalDate.parse("2026-09-04").toEpochDay(),
                overallAvailable = money(100_000), personalEconomicPosition = money(80_000), owedToUser = money(5_000), owedByUser = money(0),
                lifetimeIncome = money(500_000), cycleIncome = money(100_000), cycleEconomicSpending = money(20_000), cycleAccountOut = money(30_000),
                paidSoFar = money(30_000), loanPaymentsDue = money(10_000), schedulesDue = money(5_000), groupPayablesDue = money(0),
                stillDue = money(15_000), expectedOutgo = money(44_999), availableAfterCommitments = money(85_000), upcoming = emptyList()
            )
        }.isFailure)
    }
}
