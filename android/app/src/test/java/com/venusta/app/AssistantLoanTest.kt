package com.venusta.app

import com.venusta.app.data.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** propose_loan: money borrowed or lent becomes a loan card, never income or spending. */
class AssistantLoanTest {
    private val today = LocalDate.now()
    private val state = FinanceState(
        currencyCode = "EUR",
        financialAccounts = listOf(
            FinancialAccount(DEFAULT_BANK_ACCOUNT_ID, "Bank", FinancialAccountType.BANK),
            FinancialAccount(DEFAULT_CASH_ACCOUNT_ID, "Cash", FinancialAccountType.CASH)
        )
    )
    private val tools = FinanceAssistantTools({ state })

    private fun propose(args: String) = tools.execute("c", "propose_loan", JSONObject(args))

    @Test
    fun moneyBorrowedFromAFriendBecomesALoanCard() {
        val result = propose("""{"direction":"borrowed","counterparty":"A","amount":400,"account":"Bank","months":6}""")
        val draft = result.draft!!
        val loan = draft.loan!!
        assertEquals(LoanDirection.BORROWED, loan.direction)
        assertEquals("A", loan.counterparty)
        assertEquals(today.plusMonths(6), loan.dueDate)
        assertEquals(40_000L, draft.amountMinor)
        assertEquals(DEFAULT_BANK_ACCOUNT_ID, draft.accountId)
        assertTrue(draft.canSaveDirectly)
        assertFalse(JSONObject(result.resultJson).getBoolean("saved"))
    }

    @Test
    fun aDueDateCanBeGivenInsteadOfMonths() {
        val due = today.plusDays(45)
        val loan = propose("""{"direction":"lent","counterparty":"Sam","amount":50,"account":"Cash","due":"$due"}""").draft!!.loan!!
        assertEquals(LoanDirection.LENT, loan.direction)
        assertEquals(due, loan.dueDate)
    }

    @Test
    fun badLoanArgumentsAreRefusedWithoutADraft() {
        listOf(
            """{"direction":"borrowed","counterparty":"A","amount":400,"account":"Bank"}""",
            """{"direction":"gift","counterparty":"A","amount":400,"months":6}""",
            """{"direction":"borrowed","amount":400,"months":6}""",
            """{"direction":"borrowed","counterparty":"A","amount":0,"months":6}""",
            """{"direction":"borrowed","counterparty":"A","amount":400,"months":0}""",
            """{"direction":"borrowed","counterparty":"A","amount":400,"due":"${today.minusDays(1)}"}""",
            """{"direction":"borrowed","counterparty":"A","amount":400,"months":6,"date":"${today.plusDays(1)}"}"""
        ).forEach { args ->
            val result = propose(args)
            assertNull(args, result.draft)
            assertEquals(args, "ERROR", JSONObject(result.resultJson).getString("status"))
        }
    }

    @Test
    fun theReadyMessageNamesALoanNotIncome() {
        val draft = propose("""{"direction":"borrowed","counterparty":"A","amount":400,"account":"Bank","months":6}""").draft!!
        val message = entryReadyMessage(draft) { "€${it / 100}" }
        assertTrue(message, "loan" in message.lowercase())
        assertFalse(message, "income" in message.lowercase())
        assertTrue(message, "nothing is saved" in message.lowercase())
    }

    @Test
    fun theSavedMessageSaysWhatWentIntoTheLedger() {
        val draft = propose("""{"direction":"borrowed","counterparty":"A","amount":400,"account":"Bank","months":6}""").draft!!
        val message = savedSummary(draft) { "€${it / 100}" }
        assertTrue(message, message.startsWith("Saved a loan: you borrowed €400 from A into Bank on $today, due ${today.plusMonths(6)}."))
        assertTrue(message, "Edit" in message)
    }

    @Test
    fun theEntryToolPointsBorrowedMoneyToTheLoanTool() {
        val prompt = FinanceAssistantTools.systemPrompt()
        assertTrue(prompt.contains("add_loan("))
        assertTrue(prompt.contains("Never for borrowed money"))
    }
}

/** ledger_overview: the first call names every account, loan and investment with app-calculated amounts. */
class LedgerOverviewTest {
    private val today = LocalDate.now()
    private val state = FinanceState(
        currencyCode = "EUR",
        financialAccounts = listOf(
            FinancialAccount(DEFAULT_BANK_ACCOUNT_ID, "Bank", FinancialAccountType.BANK),
            FinancialAccount(DEFAULT_CASH_ACCOUNT_ID, "Cash", FinancialAccountType.CASH),
            FinancialAccount("card", "Visa", FinancialAccountType.CREDIT_CARD, nature = AccountNature.LIABILITY)
        ),
        transactions = listOf(
            Transaction("pay", 120_000, TransactionType.INCOME, "Salary", DEFAULT_BANK_ACCOUNT_ID, today.toEpochDay()),
            Transaction("shop", 5_000, TransactionType.EXPENSE, "Shopping", "card", today.toEpochDay())
        ),
        loans = listOf(Loan("l", "A", LoanDirection.BORROWED, 40_000, DEFAULT_BANK_ACCOUNT_ID, today.toEpochDay(), firstDueEpochDay = today.plusMonths(6).toEpochDay()))
    )

    @Test
    fun theOverviewListsAccountsLoansAndCategoriesWithExactAmounts() {
        val overview = FinanceAssistantTools.ledgerOverview(state, today)
        assertTrue(overview, "Bank (bank account) EUR 1600.00" in overview)
        assertTrue(overview, "Visa (credit card) owes EUR 50.00" in overview)
        assertTrue(overview, "owe A EUR 400.00" in overview)
        assertTrue(overview, overview.lines().first { it.startsWith("Expense categories:") }.contains("Food"))
    }

    @Test
    fun theOverviewStaysSmall() {
        assertTrue(FinanceAssistantTools.ledgerOverview(state, today).length < 1_500)
    }
}
