package com.nimbus.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnrollmentLinkTest {
    @Test
    fun enrollmentQrPrefillsHttpsServerAndInvite() {
        val parsed = parseEnrollmentLink(
            "nimbus://connect?server=https%3A%2F%2Fnimbus-finance.example.ts.net&invite=ABCDEF234567"
        )
        assertEquals("https://nimbus-finance.example.ts.net", parsed?.serverUrl)
        assertEquals("ABCDEF234567", parsed?.inviteCode)
    }

    @Test
    fun signInQrNeedsOnlyServer() {
        val parsed = parseEnrollmentLink("nimbus://connect?server=https%3A%2F%2Ffinance.example.ts.net")
        assertEquals("https://finance.example.ts.net", parsed?.serverUrl)
        assertNull(parsed?.inviteCode)
    }

    @Test
    fun rejectsCleartextOrUnrelatedLinks() {
        assertNull(parseEnrollmentLink("nimbus://connect?server=http%3A%2F%2Ffinance.example.ts.net"))
        assertNull(parseEnrollmentLink("https://finance.example.ts.net"))
    }

    @Test
    fun groupQrRoutesToExactlyOneInvite() {
        val link = groupInviteDeepLink("https://finance.example.ts.net", "GROUPABC234")
        val parsed = parseNimbusLink(link) as GroupInviteLink
        assertEquals("https://finance.example.ts.net", parsed.serverUrl)
        assertEquals("GROUPABC234", parsed.inviteCode)
        assertNull(parseEnrollmentLink(link))
    }

    @Test
    fun buildersRejectCleartextServers() {
        assertNull(parseNimbusLink("nimbus://join-group?server=http%3A%2F%2Ffinance.example.ts.net&code=GROUPABC234"))
        assertNull(parseNimbusLink("nimbus://join-group?server=https%3A%2F%2Fuser%40finance.example.ts.net%2Fapi&code=GROUPABC234"))
    }
}
