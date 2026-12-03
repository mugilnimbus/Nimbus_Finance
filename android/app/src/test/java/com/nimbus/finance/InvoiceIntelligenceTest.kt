package com.nimbus.finance

import com.nimbus.finance.data.Budget
import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.Transaction
import com.nimbus.finance.data.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InvoiceIntelligenceTest {
    @Test
    fun `ocr quality prefers receipt-like text over noisy characters`() {
        val noisy = "ABCD xyz 1\nblurred line"
        val receipt = "CORNER SHOP\n24/08/2026\nMilk 2.50\nBread 1.20\nTOTAL 3.70"

        assertTrue(invoiceOcrQuality(receipt) > invoiceOcrQuality(noisy))
    }

    @Test
    fun `separate OCR description and price columns are rebuilt into receipt rows`() {
        val rebuilt = reconstructInvoiceRows(
            listOf(
                PositionedInvoiceText("Whole Milk", 20, 100, 140, 124),
                PositionedInvoiceText("EUR 2.40", 260, 101, 350, 125),
                PositionedInvoiceText("Brown Bread", 20, 140, 155, 164),
                PositionedInvoiceText("EUR 1.80", 260, 141, 350, 165),
                PositionedInvoiceText("TOTAL", 20, 220, 100, 248),
                PositionedInvoiceText("EUR 4.20", 260, 221, 350, 249)
            )
        )

        assertEquals("Whole Milk EUR 2.40\nBrown Bread EUR 1.80\nTOTAL EUR 4.20", rebuilt)
    }

    @Test
    fun `invoice items use only existing categories and reconcile to total`() {
        val result = InvoiceIntelligence.parse(
            rawText = """
                CORNER CAFE
                24/08/2026
                Coffee 3.50
                Bus ticket 2.40
                TOTAL 6.50
            """.trimIndent(),
            categories = listOf("Food", "Transport", "Other"),
            today = LocalDate.of(2026, 8, 24)
        )

        assertEquals("CORNER CAFE", result.merchant)
        assertEquals(LocalDate.of(2026, 8, 24), result.date)
        assertEquals(650, result.totalMinor)
        assertEquals(650, result.allocatedMinor)
        assertTrue(result.balancesExactly)
        assertEquals(listOf("Food", "Transport", "Other"), result.lines.map { it.category }.distinct())
        assertEquals("Tax, tip or unitemised amount", result.lines.last().description)
    }

    @Test
    fun `category catalogue includes custom and previously used names without duplicates`() {
        val state = FinanceState(
            budgets = listOf(Budget("Pets", 5_000), Budget("food", 10_000)),
            transactions = listOf(Transaction("t1", 100, TransactionType.EXPENSE, "Education", "Bank", 1, "Book"))
        )

        val categories = state.availableExpenseCategories()

        assertTrue("Pets" in categories)
        assertTrue("Education" in categories)
        assertEquals(1, categories.count { it.equals("Food", true) })
    }

    @Test
    fun `local model can only propose a new category until user accepts it`() {
        val original = InvoiceAnalysis(
            merchant = "Shop", date = LocalDate.of(2026, 8, 24), totalMinor = 500,
            lines = listOf(InvoiceLineCandidate(description = "Mystery item", amountMinor = 500, category = "Other", confidence = .2f, categoryReason = "fallback", source = CategorySuggestionSource.LOCAL_RULE)),
            rawText = "Shop\nMystery item 5.00\nTotal 5.00"
        )
        val response = """{"record_type":"EXPENSE","assignments":[{"index":0,"category":"Other","suggested_new_category":"Pet care","confidence":0.99,"reason":"no existing category fits"}]}"""

        val updated = InvoiceIntelligence.applyLlmResponse(original, response, listOf("Food", "Other"))

        assertEquals("Other", updated.lines.single().category)
        assertEquals("Pet care", updated.lines.single().suggestedNewCategory)
    }

    @Test
    fun `local model may choose a canonical existing custom category`() {
        val original = InvoiceAnalysis(
            merchant = "Vet", date = LocalDate.of(2026, 8, 24), totalMinor = 500,
            lines = listOf(InvoiceLineCandidate(description = "Dog medicine", amountMinor = 500, category = "Other", confidence = .2f, categoryReason = "fallback", source = CategorySuggestionSource.LOCAL_RULE)),
            rawText = ""
        )
        val response = """```json
            {"assignments":[{"index":0,"category":"pets","confidence":0.93,"reason":"veterinary item"}]}
            ```""".trimIndent()

        val updated = InvoiceIntelligence.applyLlmResponse(original, response, listOf("Food", "Pets", "Other"))

        assertEquals("Pets", updated.lines.single().category)
        assertEquals(CategorySuggestionSource.ON_DEVICE_LLM, updated.lines.single().source)
    }

    @Test
    fun `amount parser accepts comma decimal and thousands separators`() {
        assertEquals(123_456L, InvoiceIntelligence.parseAmountMinor("€1.234,56"))
        assertEquals(123_456L, InvoiceIntelligence.parseAmountMinor("1,234.56"))
        assertEquals(250L, InvoiceIntelligence.parseAmountMinor("2,50"))
    }

    @Test
    fun `prompt makes the closed category contract explicit`() {
        val prompt = InvoiceIntelligence.categoryPrompt(
            "Market", listOf(InvoiceLineCandidate(description = "Milk", amountMinor = 200, category = "Food", confidence = .7f, categoryReason = "rule", source = CategorySuggestionSource.LOCAL_RULE)),
            listOf("Food", "Pets", "Other"), emptyList()
        )

        assertTrue(prompt.contains("Prefer exactly one category"))
        assertTrue(prompt.contains("suggested_new_category"))
        assertTrue(prompt.contains("ALLOWED_CATEGORIES"))
        assertTrue(prompt.contains("Pets"))
    }

    @Test
    fun `sample photographed invoice format parses ISO currency and written date`() {
        val result = InvoiceIntelligence.parse(
            rawText = """
                NIMBUS TEST MARKET
                12 ORBIT STREET
                DUBLIN
                Invoice: SJ-2026-0825
                25 Aug 2026 14:32
                Whole Milk EUR 2.40
                Brown Bread EUR 1.80
                Bus Ticket EUR 3.50
                USB-C Cable EUR 8.30
                VAT EUR 1.60
                TOTAL EUR 17.60
                CARD PAYMENT
            """.trimIndent(),
            categories = listOf("Food", "Transport", "Shopping", "Other"),
            today = LocalDate.of(2026, 8, 25)
        )

        assertEquals("NIMBUS TEST MARKET", result.merchant)
        assertEquals(LocalDate.of(2026, 8, 25), result.date)
        assertEquals(1_760L, result.totalMinor)
        assertEquals(1_760L, result.allocatedMinor)
        assertTrue(result.balancesExactly)
        assertEquals(listOf(240L, 180L, 350L, 830L, 160L), result.lines.map { it.amountMinor })
        assertEquals(listOf("Food", "Food", "Transport", "Shopping", "Other"), result.lines.map { it.category })
        assertEquals(14 * 60 + 32, result.transactionMinuteOfDay)
        assertTrue(result.paymentMethod.contains("CARD", true))
    }

}
