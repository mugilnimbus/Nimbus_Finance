package com.nimbus.finance.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmountFormatTest {
    @Test
    fun editFieldsShowExactAmountsNeverScientificNotation() {
        assertEquals("10000000.00", minorInput(1_000_000_000L))
        assertEquals("1234.50", minorInput(123_450L))
        assertEquals("9.00", minorInput(900))
    }

    /** Issue #9: extra decimals are rejected, not rounded. */
    @Test
    fun enteredAmountsRejectMoreThanTwoDecimals() {
        assertNull(parseMinor("10.005"))
        assertEquals(1_050L, parseMinor("10.5"))
        assertEquals(1_000_000_000L, parseMinor(minorInput(1_000_000_000L)))
    }

    @Test
    fun yenShowsDecimalsOnlyWhenTheAmountHasThem() {
        val whole = money(100_000L, "JPY")
        assertTrue(whole, whole.contains("1,000") && !whole.contains(".00"))
        assertTrue(money(100_050L, "JPY").contains(".50"))
        assertTrue(money(100_000L, "INR").contains(".00"))
    }
}
