package com.venusta.app

import com.venusta.app.data.Budget
import com.venusta.app.data.FinanceRepository
import com.venusta.app.data.SharedExpense
import com.venusta.app.eval.EvalLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Undo puts back exactly the records a change replaced, and refuses when they changed again since. */
class LedgerRecordsTest {
    private val before = EvalLedger.state.copy(budgets = listOf(Budget("Food", 30_000)))

    @Test
    fun anEditADeleteAndAnAddAllComeBack() {
        val after = before.copy(
            transactions = before.transactions.map { if (it.id == "d5") it.copy(amountMinor = 2_800) else it }.filterNot { it.id == "d6" },
            budgets = before.budgets + Budget("Transport", 8_000)
        )
        val changes = LedgerRecords.diff(before, after)
        assertEquals(setOf("TRANSACTION" to "d5", "TRANSACTION" to "d6", "BUDGET" to FinanceRepository.stableId("budget:Transport")), changes.map { it.type to it.id }.toSet())

        val restore = LedgerRecords.restore(LedgerRecords.decode(LedgerRecords.encode(changes)), after)!!
        assertEquals(3, restore.operations.size)
        assertTrue(LedgerRecords.diff(before, restore.transform(after)).isEmpty())
    }

    @Test
    fun aSharedExpenseComesBackInsideItsGroup() {
        val expense = SharedExpense("e1", "Pizza", 2_000, "You", listOf("You", "Alex"), EvalLedger.today.toEpochDay())
        val after = before.copy(groups = before.groups.map { it.copy(expenses = listOf(expense)) })
        val changes = LedgerRecords.diff(before, after)
        assertEquals(listOf("GROUP_EXPENSE"), changes.map { it.type })
        assertEquals("grp-flat", changes.single().scopeId)
        val undone = LedgerRecords.restore(changes, after)!!.transform(after)
        assertTrue(undone.groups.single().expenses.isEmpty())
    }

    @Test
    fun aRecordChangedAgainSinceIsNeverOverwritten() {
        val after = before.copy(transactions = before.transactions.map { if (it.id == "d5") it.copy(amountMinor = 2_800) else it })
        val changes = LedgerRecords.diff(before, after)
        val later = after.copy(transactions = after.transactions.map { if (it.id == "d5") it.copy(note = "edited later") else it })
        assertNull(LedgerRecords.restore(changes, later))
    }
}
