package com.nimbus.finance.sync

import com.nimbus.finance.data.PendingOperation
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupSyncIsolationTest {
    @Test
    fun invitePreparationSelectsOnlyRequestedGroup() {
        val personal = operation("profile", "PERSONAL", "SELF")
        val invited = operation("expense-a", "GROUP", "group-a")
        val other = operation("expense-b", "GROUP", "group-b")

        assertEquals(listOf(invited), pendingForGroup(listOf(personal, invited, other), "group-a"))
    }

    @Test
    fun attachmentHeavyOperationsAreSplitIntoBoundedPushBatches() {
        val pending = listOf(
            operation("one", "GROUP", "g1").copy(payloadJson = "x".repeat(18)),
            operation("two", "GROUP", "g1").copy(payloadJson = "x".repeat(18))
        )
        assertEquals(listOf("one"), pendingBatch(pending, maxPayloadChars = 24).map { it.entityId })
    }

    @Test
    fun pendingBatchOrdersReferenceParentsBeforeChildrenAndReversesDeletes() {
        val transaction = operation("transaction", "PERSONAL", "SELF").copy(entityType = "TRANSACTION")
        val schedule = operation("schedule", "PERSONAL", "SELF").copy(entityType = "SCHEDULED_PAYMENT")
        val account = operation("account", "PERSONAL", "SELF").copy(entityType = "FINANCIAL_ACCOUNT")
        val deleteAccount = operation("delete-account", "PERSONAL", "SELF").copy(entityType = "FINANCIAL_ACCOUNT", action = "DELETE")
        val deleteTransaction = operation("delete-transaction", "PERSONAL", "SELF").copy(entityType = "TRANSACTION", action = "DELETE")

        assertEquals(
            listOf(account, schedule, transaction, deleteTransaction, deleteAccount),
            pendingBatch(listOf(transaction, deleteAccount, schedule, deleteTransaction, account))
        )
    }

    private fun operation(id: String, scopeType: String, scopeId: String) = PendingOperation(
        operationId = id,
        entityType = "GROUP_EXPENSE",
        entityId = id,
        action = "UPSERT",
        scopeType = scopeType,
        scopeId = scopeId,
        payloadJson = null
    )
}
