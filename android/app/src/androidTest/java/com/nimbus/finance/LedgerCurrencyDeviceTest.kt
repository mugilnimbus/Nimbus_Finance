package com.nimbus.finance

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nimbus.finance.domain.CurrencyUnit
import com.nimbus.finance.domain.ledgerCurrencyCodeOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android's java.util.Currency is backed by ICU, not the desktop JDK, so the
 * ISO 4217 check must be proven on a device as well as in JVM unit tests.
 */
@RunWith(AndroidJUnit4::class)
class LedgerCurrencyDeviceTest {
    @Test
    fun androidRejectsCodesThatAreNotIso4217Money() {
        assertNull(ledgerCurrencyCodeOrNull("ABC"))
        assertNull(ledgerCurrencyCodeOrNull("QQQ"))
        assertNull(ledgerCurrencyCodeOrNull("XXX"))
    }

    @Test
    fun androidAcceptsRealCurrenciesAtTheLedgerScale() {
        assertEquals("EUR", ledgerCurrencyCodeOrNull(" eur "))
        assertEquals("INR", ledgerCurrencyCodeOrNull("INR"))
        assertEquals(2, CurrencyUnit.ledger("JPY").minorUnitDigits)
        assertEquals(2, CurrencyUnit.ledger("KWD").minorUnitDigits)
    }
}
