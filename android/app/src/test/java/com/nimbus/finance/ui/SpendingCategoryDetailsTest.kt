package com.nimbus.finance.ui

import com.nimbus.finance.ReportLine
import com.nimbus.finance.ReportLineType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SpendingCategoryDetailsTest {
    @Test
    fun groupsCategoryTotalsAndKeepsIndividualInvoiceItems() {
        val date = LocalDate.of(2026, 8, 25)
        val lines = listOf(
            ReportLine("one", date, "Personal", ReportLineType.EXPENSE, "Food", "Bank", 820, expenseImpactMinor = 820, note = "Tesco", lineItemDescription = "Milk"),
            ReportLine("two", date, "Personal", ReportLineType.EXPENSE, "Food", "Bank", 180, expenseImpactMinor = 180, note = "Cafe", lineItemDescription = "Coffee"),
            ReportLine("three", date, "Personal", ReportLineType.EXPENSE, "Travel", "Bank", 650, expenseImpactMinor = 650, note = "Bus")
        )

        val groups = spendingCategoryDetails(lines) { it.expenseImpactMinor }

        assertEquals(listOf("Food", "Travel"), groups.map { it.category })
        assertEquals(1_000L, groups.first().totalMinor)
        assertEquals(listOf("Milk", "Coffee"), groups.first().entries.map(::reportLineDisplayName))
    }
}
