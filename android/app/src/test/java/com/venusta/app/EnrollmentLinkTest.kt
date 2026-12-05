package com.venusta.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnrollmentLinkTest {
    @Test
    fun enrollmentQrPrefillsHttpsServerAndInvite() {
        val parsed = parseEnrollmentLink(
            "venusta://connect?server=https%3A%2F%2Fvenusta.example.ts.net&invite=ABCDEF234567"
        )
        assertEquals("https://venusta.example.ts.net", parsed?.serverUrl)
        assertEquals("ABCDEF234567", parsed?.inviteCode)
    }

    @Test
    fun signInQrNeedsOnlyServer() {
        val parsed = parseEnrollmentLink("venusta://connect?server=https%3A%2F%2Ffinance.example.ts.net")
        assertEquals("https://finance.example.ts.net", parsed?.serverUrl)
        assertNull(parsed?.inviteCode)
    }

    @Test
    fun rejectsCleartextOrUnrelatedLinks() {
        assertNull(parseEnrollmentLink("venusta://connect?server=http%3A%2F%2Ffinance.example.ts.net"))
        assertNull(parseEnrollmentLink("https://finance.example.ts.net"))
    }

    @Test
    fun groupQrRoutesToExactlyOneInvite() {
        val link = groupInviteDeepLink("https://finance.example.ts.net", "GROUPABC234")
        val parsed = parseVenustaLink(link) as GroupInviteLink
        assertEquals("https://finance.example.ts.net", parsed.serverUrl)
        assertEquals("GROUPABC234", parsed.inviteCode)
        assertNull(parseEnrollmentLink(link))
    }

    @Test
    fun buildersRejectCleartextServers() {
        assertNull(parseVenustaLink("venusta://join-group?server=http%3A%2F%2Ffinance.example.ts.net&code=GROUPABC234"))
        assertNull(parseVenustaLink("venusta://join-group?server=https%3A%2F%2Fuser%40finance.example.ts.net%2Fapi&code=GROUPABC234"))
    }
}
