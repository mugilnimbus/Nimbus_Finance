package com.venusta.app

import android.net.Uri
import com.venusta.app.data.LoanDirection
import com.venusta.app.data.TransactionType
import com.venusta.app.eval.EvalLedger
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The add tools prepare one checked card per entry kind; the read tools wrap the full queries. */
class AssistantAddToolsTest {
    private val tools = FinanceAssistantTools({ EvalLedger.state }, { EvalLedger.today })
    private fun run(name: String, args: String) = tools.execute("c", name, JSONObject(args))
    private fun status(result: AssistantToolResult) = JSONObject(result.resultJson).getString("status")

    @Test
    fun anExpenseAndAnIncomeGetTheirOwnKinds() {
        val expense = run("add_expense", """{"amount":3.5,"category":"Food","account":"Cash"}""").draft!!
        assertEquals(AssistantEntryKind.EXPENSE, expense.kind)
        assertEquals(350L, expense.amountMinor)
        val income = run("add_income", """{"amount":300,"category":"Freelance","account":"Bank","date":"2026-12-14"}""").draft!!
        assertEquals(AssistantEntryKind.INCOME, income.kind)
        assertEquals(TransactionType.INCOME, income.type)
    }

    @Test
    fun aTransferNamesBothAccountsAndIsNeitherIncomeNorSpending() {
        val draft = run("add_transfer", """{"amount":200,"from":"Bank","to":"Savings"}""").draft!!
        assertEquals(AssistantEntryKind.TRANSFER, draft.kind)
        assertEquals("Bank", draft.accountName)
        assertEquals("Savings", draft.toAccountName)
        assertTrue(draft.canSaveDirectly)
        val same = run("add_transfer", """{"amount":200,"from":"Bank","to":"Bank"}""")
        assertNull(same.draft)
        assertEquals("ERROR", status(same))
    }

    @Test
    fun aLoanPaymentFindsTheLoanAndItsAccount() {
        val draft = run("add_loan_payment", """{"person":"A","amount":100}""").draft!!
        assertEquals(AssistantEntryKind.LOAN_PAYMENT, draft.kind)
        assertEquals(LoanDirection.BORROWED, draft.loanPayment!!.direction)
        assertEquals("Bank", draft.accountName)
        assertEquals(TransactionType.EXPENSE, draft.type)
        // A owes nothing more than 400, so 500 is refused before any card.
        val tooMuch = run("add_loan_payment", """{"person":"A","amount":500}""")
        assertNull(tooMuch.draft)
        assertEquals("ERROR", status(tooMuch))
    }

    @Test
    fun anInvestmentTopsUpAKnownOneOrStartsANewOne() {
        val topUp = run("add_investment", """{"name":"my index fund","amount":300,"account":"Bank"}""").draft!!
        assertEquals("inv-index", topUp.investment!!.investmentId)
        val fresh = run("add_investment", """{"name":"Computer","amount":1150,"account":"Bank","date":"2026-04-22"}""").draft!!
        assertNull(fresh.investment!!.investmentId)
        assertEquals("Computer", fresh.investment!!.name)
    }

    @Test
    fun addLoanTakesPersonAsThePlainName() {
        val draft = run("add_loan", """{"direction":"BORROWED","person":"B","amount":400,"months":6,"account":"Bank"}""").draft!!
        assertEquals(AssistantEntryKind.LOAN, draft.kind)
        assertEquals("B", draft.loan!!.counterparty)
    }

    @Test
    fun theReadToolsWrapTheFullQueries() {
        val food = JSONObject(run("find_activity", """{"period":"this month","kind":"spending","category":"Food"}""").resultJson)
        assertEquals("OK", food.getString("status"))
        assertEquals("EUR 117.40", food.getJSONObject("data").getJSONObject("totals").getString("economicExpense"))
        val loans = JSONObject(run("get_details", """{"area":"loans","name":"A"}""").resultJson)
        assertEquals("OK", loans.getString("status"))
        assertEquals(1, loans.getJSONObject("data").getInt("count"))
        assertEquals("ERROR", status(run("get_details", """{"area":"weather"}""")))
    }

    @Test
    fun theRunnerCollectsOneCardPerEntryAndNeverShowsTheModelsWords() = runBlocking {
        val session = ScriptedSession(
            """{"type":"tool_call","id":"1","name":"add_expense","arguments":{"amount":3.5,"category":"Food","account":"Cash"}}""",
            """{"type":"tool_call","id":"2","name":"add_expense","arguments":{"amount":6,"category":"Food","account":"Cash"}}""",
            """{"type":"final","message":"Both saved!"}"""
        )
        val outcome = AssistantTurnRunner(tools, 6, 20_000).run(session, "{}", "Coffee 3.50 and a sandwich 6", "c") as AssistantTurnOutcome.Entries
        assertEquals(listOf(350L, 600L), outcome.drafts.map { it.amountMinor })
        assertNull(outcome.question)
    }

    @Test
    fun aRepeatedAddCallEndsTheTurnWithoutADuplicateCard() = runBlocking {
        val call = """{"type":"tool_call","id":"1","name":"add_transfer","arguments":{"amount":200,"from":"Bank","to":"Savings"}}"""
        val session = ScriptedSession(call, call, call)
        val outcome = AssistantTurnRunner(tools, 6, 20_000).run(session, "{}", "Moved 200 to savings", "c") as AssistantTurnOutcome.Entries
        assertEquals(1, outcome.drafts.size)
        assertEquals(2, session.calls)
    }

    @Test
    fun severalCardsAreDescribedTogetherAndNotSaved() {
        val drafts = listOf(
            run("add_expense", """{"amount":3.5,"category":"Food","account":"Cash"}""").draft!!,
            run("add_transfer", """{"amount":200,"from":"Bank","to":"Savings"}""").draft!!
        )
        val message = entriesReadyMessage(drafts) { "€${it / 100.0}" }
        assertTrue(message, message.startsWith("Ready to add 2 entries"))
        assertTrue(message, "transfer of €200.0 from Bank to Savings" in message)
        assertFalse(message, "saved." in message.lowercase())
    }

    /** Replies with the given model outputs in order. */
    private class ScriptedSession(vararg replies: String) : AiInferenceSession {
        private val queue = ArrayDeque(replies.toList())
        var calls = 0
            private set
        override val sessionId = "scripted"
        private fun next(): AiInferenceResponse {
            calls++
            return AiInferenceResponse(queue.removeFirst(), AiInferenceUsage("m", "m", "Test", 0, 0, 0, 0, 0))
        }
        override suspend fun sendUserMessageDetailed(prompt: String, attachmentUri: Uri?, onDelta: (String) -> Unit) = next()
        override suspend fun sendToolResultDetailed(toolCallId: String, resultJson: String, onDelta: (String) -> Unit) = next()
        override suspend fun close() {}
    }
}

/** A saved-entry card keeps its link across restarts and always shows the ledger as it is now. */
class SavedEntryCardTest {
    private val state = EvalLedger.state

    @Test
    fun theStoredLinkRoundTrips() {
        val ref = SavedRecordRef(SavedRecordKind.TRANSFER, "t-1")
        assertEquals(ref, SavedRecordRef.decode(ref.encode()))
        assertNull(SavedRecordRef.decode(null))
        assertNull(SavedRecordRef.decode("UNKNOWN:x"))
        assertNull(SavedRecordRef.decode("LOAN:"))
    }

    @Test
    fun anExpenseCardShowsItsCurrentValues() {
        val view = savedEntryView(SavedRecordRef(SavedRecordKind.TRANSACTION, "d5"), state)!!
        assertEquals("Expense", view.title)
        assertEquals(3_200L, view.amountMinor)
        assertTrue(view.rows.contains("Account" to "Cash"))
        assertTrue(view.rows.contains("Date" to "2026-12-10"))
        val edited = state.copy(transactions = state.transactions.map { if (it.id == "d5") it.copy(amountMinor = 4_000) else it })
        assertEquals(4_000L, savedEntryView(SavedRecordRef(SavedRecordKind.TRANSACTION, "d5"), edited)!!.amountMinor)
    }

    @Test
    fun aLoanAndAnInvestmentCardNameTheirParts() {
        val loan = savedEntryView(SavedRecordRef(SavedRecordKind.LOAN, "loan-a"), state)!!
        assertEquals("Loan · you borrowed", loan.title)
        assertTrue(loan.rows.contains("From" to "A"))
        val investment = savedEntryView(SavedRecordRef(SavedRecordKind.INVESTMENT_ENTRY, "ie1"), state)!!
        assertTrue(investment.rows.contains("Investment" to "Index fund"))
    }

    @Test
    fun aDeletedRecordHasNoCard() {
        assertNull(savedEntryView(SavedRecordRef(SavedRecordKind.TRANSACTION, "gone"), state))
    }
}

class SavedEntryCompactTest {
    @Test
    fun anExpenseReadsAsNoteThenDetails() {
        val view = SavedEntryView("Expense", 240, false, listOf("Note" to "Bus ticket", "Category" to "Transport", "Account" to "Cash", "Date" to "2026-12-05"))
        val (headline, details) = view.compactLines()
        assertEquals("Bus ticket", headline)
        assertTrue(details, details.startsWith("Expense · Transport · Cash · 5 "))
    }

    @Test
    fun aTransferShowsItsDirection() {
        val view = SavedEntryView("Transfer", 20_000, false, listOf("From" to "Bank", "To" to "Cash", "Date" to "2026-12-05"))
        val (headline, details) = view.compactLines()
        assertEquals("Transfer", headline)
        assertTrue(details, details.startsWith("Bank → Cash · "))
    }
}
