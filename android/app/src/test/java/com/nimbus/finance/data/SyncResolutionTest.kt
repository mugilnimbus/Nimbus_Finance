package com.nimbus.finance.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncResolutionTest {
    private fun op(id: String, entity: String = "e$id", action: String = "UPSERT", base: Long? = 1) =
        PendingOperation(id, "TRANSACTION", entity, action, "PERSONAL", "SELF", "{}", base)

    private fun result(id: String, status: String, version: Long? = null, code: String? = null) =
        SyncOperationResult(id, status, serverVersion = version, errorCode = code)

    @Test
    fun acceptedChangesLeaveTheQueue() {
        val outcome = resolvePush(LocalSyncState(pending = listOf(op("1"))), listOf(result("1", "ACCEPTED", 2)))
        assertTrue(outcome.sync.pending.isEmpty())
        assertEquals(2L, outcome.sync.entityVersions["PERSONAL:SELF:TRANSACTION:e1"])
    }

    @Test
    fun staleVersionIsRebasedAndSentAgain() {
        val outcome = resolvePush(LocalSyncState(pending = listOf(op("1"))), listOf(result("1", "CONFLICT", 5, "STALE_VERSION")))
        assertEquals(5L, outcome.sync.pending.single().baseVersion)
        assertTrue(outcome.progressed)
    }

    @Test
    fun missingEntityBecomesACreateAndADeleteIsDropped() {
        val outcome = resolvePush(
            LocalSyncState(pending = listOf(op("1"), op("2", action = "DELETE"))),
            listOf(result("1", "CONFLICT", code = "ENTITY_MISSING"), result("2", "CONFLICT", code = "ENTITY_MISSING"))
        )
        assertEquals(listOf("1"), outcome.sync.pending.map { it.operationId })
        assertEquals(null, outcome.sync.pending.single().baseVersion)
    }

    @Test
    fun aRefusedChangeIsHeldAndInnocentChangesStayQueued() {
        val outcome = resolvePush(
            LocalSyncState(pending = listOf(op("bad"), op("ok"))),
            listOf(result("bad", "REJECTED", code = "NOT_GROUP_ADMIN"), result("ok", "REJECTED", code = "BATCH_ROLLED_BACK"))
        )
        assertEquals(listOf("ok"), outcome.sync.pending.map { it.operationId })
        assertEquals("NOT_GROUP_ADMIN", outcome.sync.held.single().errorCode)
        assertFalse(outcome.progressed)
        assertEquals(1, outcome.newlyHeld.size)
    }
}
