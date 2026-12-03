package com.nimbus.finance.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class SyncApiUrlTest {
    @Test
    fun productionRequiresHttpsAndRemovesTrailingSlash() {
        assertEquals("https://finance.example.ts.net", normalizeServerBaseUrl(" HTTPS://Finance.Example.ts.net/ ", false))
        assertRejected { normalizeServerBaseUrl("http://finance.example.ts.net", false) }
    }

    @Test
    fun debugHttpIsRestrictedToLoopbackAndEmulatorHost() {
        assertEquals("http://10.0.2.2:8080", normalizeServerBaseUrl("http://10.0.2.2:8080", true))
        assertRejected { normalizeServerBaseUrl("http://192.168.1.20:8080", true) }
        assertRejected { normalizeServerBaseUrl("https://host/path?token=secret", true) }
    }

    private fun assertRejected(block: () -> Unit) {
        try {
            block()
            fail("Expected the server address to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
