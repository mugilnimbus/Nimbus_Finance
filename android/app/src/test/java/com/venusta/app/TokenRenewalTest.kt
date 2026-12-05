package com.venusta.app

import com.venusta.app.sync.ApiException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** An expired access token is renewed once and the call runs again; other errors are not retried. */
class TokenRenewalTest {
    private fun server(valid: String, calls: MutableList<String>): suspend (String) -> String = { token ->
        calls += token
        if (token != valid) throw ApiException(401, "A valid access token is required")
        "ok"
    }

    @Test
    fun anExpiredTokenIsRenewedOnceAndTheCallRunsAgain() = runBlocking {
        val calls = mutableListOf<String>()
        val renewed = mutableListOf<String>()
        val result = withRenewedTokenOn401({ "old" }, { rejected -> renewed += rejected; "new" }, server("new", calls))
        assertEquals("ok", result)
        assertEquals(listOf("old", "new"), calls)
        assertEquals(listOf("old"), renewed)
    }

    @Test
    fun aValidTokenIsNotRenewed() = runBlocking {
        val calls = mutableListOf<String>()
        withRenewedTokenOn401({ "good" }, { error("must not renew") }, server("good", calls))
        assertEquals(listOf("good"), calls)
    }

    @Test
    fun aSecond401IsNotRetriedAgain() {
        val calls = mutableListOf<String>()
        val error = assertThrows(ApiException::class.java) {
            runBlocking { withRenewedTokenOn401({ "old" }, { "still-bad" }, server("never", calls)) }
        }
        assertEquals(401, error.statusCode)
        assertEquals(listOf("old", "still-bad"), calls)
    }

    @Test
    fun otherErrorsPassThroughWithoutRenewing() {
        val error = assertThrows(ApiException::class.java) {
            runBlocking { withRenewedTokenOn401({ "t" }, { error("must not renew") }) { throw ApiException(503, "preparing") } }
        }
        assertEquals(503, error.statusCode)
    }
}
