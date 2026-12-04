package com.nimbus.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InvoiceParserFixesTest {
    private val today = LocalDate.of(2026, 6, 30)
    private val categories = listOf("Food", "Shopping", "Other")

    private fun parse(text: String, currency: String? = "EUR", monthFirst: Boolean = false) =
        InvoiceIntelligence.parse(text, categories, today = today, currencyCode = currency, monthFirst = monthFirst)

    @Test
    fun `grand total wins over a later loyalty or savings line`() {
        val result = parse("SHOP\n12/03/2026\nMilk 2.50\nBread 1.50\nGRAND TOTAL 4.00\nTotal savings 0.80\nPoints balance total 1234")
        assertEquals(400L, result.totalMinor)
        assertTrue(result.balancesExactly)
    }

    @Test
    fun `a zero total is ignored`() {
        assertEquals(1_250L, InvoiceIntelligence.findTotal(listOf("Amount due 12.50", "Total 0.00")))
    }

    @Test
    fun `quantity before price is not glued into the amount`() {
        val result = parse("CAFE\n12/03/2026\nCoffee 2 3.50\nTOTAL 3.50")
        assertEquals(listOf(350L), result.lines.map { it.amountMinor })
    }

    @Test
    fun `a three letter word before the price stays in the description`() {
        val result = parse("CAFE\n12/03/2026\nGreen tea 300\nTOTAL JPY 300", currency = "JPY")
        assertEquals(listOf("Green tea"), result.lines.map { it.description })
    }

    @Test
    fun `identifiers and phone numbers are not items`() {
        val result = parse("SHOP\n12/03/2026\nTel 0123456789\nOrder # 5521\nMilk 2.50\nTOTAL 2.50")
        assertEquals(listOf("Milk"), result.lines.map { it.description })
    }

    @Test
    fun `three decimal currency reads the third digit as decimals`() {
        assertEquals(125L, InvoiceIntelligence.parseAmountMinor("1.250", fractionDigits = 3))
        assertEquals(125_000L, InvoiceIntelligence.parseAmountMinor("1,250"))
        assertEquals(1_250L, InvoiceIntelligence.parseAmountMinor("12,50"))
    }

    @Test
    fun `a different printed currency is flagged`() {
        val result = parse("SHOP\n12/03/2026\nMilk GBP 2.50\nTOTAL GBP 2.50", currency = "INR")
        assertTrue(result.warnings.any { "GBP" in it && "not converted" in it })
    }

    @Test
    fun `year first dates with slashes are read`() {
        assertEquals(LocalDate.of(2026, 3, 12), InvoiceIntelligence.findDate(listOf("2026/03/12"))!!.date)
    }

    @Test
    fun `impossible dates are rejected rather than rolled over`() {
        assertNull(InvoiceIntelligence.findDate(listOf("31/02/2026")))
    }

    @Test
    fun `ambiguous day and month gives a warning`() {
        val result = parse("SHOP\n03/04/2026\nMilk 2.50\nTOTAL 2.50")
        assertEquals(LocalDate.of(2026, 4, 3), result.date)
        assertTrue(result.warnings.any { "could be" in it })
    }

    @Test
    fun `month first locale reads US dates`() {
        val result = parse("SHOP\n04/23/2026\nMilk 2.50\nTOTAL 2.50", monthFirst = true)
        assertEquals(LocalDate.of(2026, 4, 23), result.date)
    }

    @Test
    fun `a future printed date falls back to today with a warning`() {
        val result = parse("SHOP\n12/03/2027\nMilk 2.50\nTOTAL 2.50")
        assertEquals(today, result.date)
        assertTrue(result.warnings.any { "future" in it })
    }

    @Test
    fun `a printed time wins over the model's time`() {
        val base = parse("SHOP\n12/03/2026 12:41\nMilk 2.50\nTOTAL 2.50")
        val result = InvoiceIntelligence.applyLlmResponse(base, """{"assignments":[],"transaction_time":"14:32"}""", categories)
        assertEquals(12 * 60 + 41, result.transactionMinuteOfDay)
    }

    @Test
    fun `the model cannot preselect income`() {
        val base = parse("SHOP\n12/03/2026\nMilk 2.50\nTOTAL 2.50")
        val result = InvoiceIntelligence.applyLlmResponse(base, """{"assignments":[],"record_type":"INCOME","record_type_confidence":0.9}""", categories)
        assertEquals(ScannedRecordType.EXPENSE, result.suggestedRecordType)
        assertTrue(result.warnings.any { "income" in it })
    }

    @Test
    fun `cross check marks agreeing totals and flags different ones`() {
        val first = parse("SHOP\n12/03/2026\nMilk 2.50\nTOTAL 2.50")
        val agreed = InvoiceIntelligence.crossCheck(first, parse("SHOP\n12/03/2026\nMilk 2.50\nTOTAL 2.50"))
        assertTrue(agreed.totalCrossChecked)
        val differs = InvoiceIntelligence.crossCheck(first, parse("SHOP\n12/03/2026\nMilk 2.80\nTOTAL 2.80"))
        assertTrue(!differs.totalCrossChecked && differs.warnings.any { "different totals" in it })
    }
}
