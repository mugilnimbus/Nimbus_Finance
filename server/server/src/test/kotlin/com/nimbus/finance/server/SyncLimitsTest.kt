package com.nimbus.finance.server

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncLimitsTest {
    private fun change(seq: Long, size: Int) = SyncChange(
        serverSeq = seq, scopeType = "PERSONAL", scopeId = "u", entityType = "TRANSACTION",
        entityId = "e$seq", action = "UPSERT", serverVersion = 1,
        payload = buildJsonObject { put("note", JsonPrimitive("x".repeat(size))) }
    )

    @Test
    fun pageStopsBeforeTheByteCap() {
        val page = withinPageBytes(listOf(change(1, 40), change(2, 40), change(3, 40)), maxChars = 120)
        assertEquals(listOf(1L, 2L), page.map { it.serverSeq })
    }

    @Test
    fun pageKeepsOneLargeRecordSoTheCursorAdvances() {
        val page = withinPageBytes(listOf(change(1, 500), change(2, 10)), maxChars = 100)
        assertEquals(listOf(1L), page.map { it.serverSeq })
    }

    @Test
    fun onlySyncPushAcceptsLargeBodies() {
        assertEquals(MAX_SYNC_REQUEST_BYTES, requestBodyLimit("/v1/sync/push"))
        assertEquals(64L * 1024L, requestBodyLimit("/v1/auth/login"))
        assertEquals(64L * 1024L, requestBodyLimit("/v1/responses?x=1"))
    }
}
