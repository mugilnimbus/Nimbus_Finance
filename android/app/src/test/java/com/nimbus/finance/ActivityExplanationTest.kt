package com.nimbus.finance

import com.nimbus.finance.data.AccountTransfer
import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.FriendGroup
import com.nimbus.finance.data.SharedExpense
import com.nimbus.finance.data.Transaction
import com.nimbus.finance.data.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ActivityExplanationTest {
    private val today = LocalDate.of(2026, 8, 18)

    @Test
    fun expenseExplainsRealWorldResultAndCurrentCycle() {
        val expense = Transaction(
            id = "expense-1",
            amountMinor = 200,
            type = TransactionType.EXPENSE,
            category = "Fun",
            account = "Bank",
            epochDay = LocalDate.of(2026, 8, 14).toEpochDay(),
            note = "Arcade"
        )
        val state = FinanceState(monthStartDay = 5, transactions = listOf(expense))
        val details = explainActivity(financeActivity(state).single(), state, today)

        assertTrue(details.summary.contains("paid for this from Bank"))
        assertEquals("Cash change", details.headlineLabel)
        assertEquals(-200L, details.headlineAmountMinor)
        assertTrue(details.sections.any { it.title == "What changed on Home" })
        assertTrue(details.sections.flatMap { it.lines }.any { it.label == "Current Spent" && it.amountMinor == 200L })
        assertFalse(details.sections.flatMap { it.lines }.first { it.label == "Current Spent" }.showSign)
    }

    @Test
    fun transactionDetailShowsExactRecordedTime() {
        val expense = Transaction(
            id = "timed",
            amountMinor = 500,
            type = TransactionType.EXPENSE,
            category = "Food",
            account = "Bank",
            epochDay = today.toEpochDay(),
            minuteOfDay = 17 * 60 + 42
        )

        val details = explainActivity(financeActivity(FinanceState(transactions = listOf(expense))).single(), FinanceState(transactions = listOf(expense)), today)

        assertTrue(details.subtitle.endsWith("• 17:42"))
        assertEquals("17:42", details.sections.flatMap { it.lines }.first { it.label == "Time" }.explanation)
    }

    @Test
    fun transferExplainsWhyTotalsDoNotChange() {
        val transfer = AccountTransfer(
            id = "transfer-1",
            amountMinor = 5_000,
            fromAccount = "Bank",
            toAccount = "Cash",
            epochDay = today.toEpochDay()
        )
        val state = FinanceState(transfers = listOf(transfer))
        val details = explainActivity(financeActivity(state).single(), state, today)

        assertTrue(details.summary.contains("did not change"))
        assertEquals("Amount moved", details.headlineLabel)
        assertFalse(details.headlineShowSign)
        assertTrue(details.sections.flatMap { it.lines }.any { it.label == "Overall balance" && it.amountMinor == 0L })
    }

    @Test
    fun paidSharedExpenseSeparatesCashShareAndGroupBalance() {
        val entry = SharedExpense(
            id = "dinner-1",
            title = "Dinner",
            amountMinor = 3_000,
            paidBy = "You",
            participants = listOf("You", "Friend"),
            epochDay = today.toEpochDay(),
            category = "Food",
            account = "Bank"
        )
        val state = FinanceState(
            ownerName = "You",
            groups = listOf(FriendGroup("group-1", "Trip", listOf("You", "Friend"), expenses = listOf(entry)))
        )
        val details = explainActivity(financeActivity(state).single(), state, today)
        val lines = details.sections.flatMap { it.lines }

        assertTrue(details.summary.contains("paid the full group expense"))
        assertEquals(-1_500L, details.headlineAmountMinor)
        assertTrue(lines.any { it.label == "Overall balance" && it.amountMinor == -3_000L })
        assertTrue(lines.any { it.label == "Group balance" && it.amountMinor == 1_500L })
        assertTrue(lines.any { it.label == "Personal" && it.amountMinor == -1_500L })
    }
}
