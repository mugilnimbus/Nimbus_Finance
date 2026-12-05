package com.venusta.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category

class EntryEditorPartsTest {
    @Test
    fun theAmountKeepsDigitsAndOnePointWithTwoDecimals() {
        assertEquals("12.50", cleanAmountInput("12,50"))
        assertEquals("12.5", cleanAmountInput("12.5."))
        assertEquals("12.57", cleanAmountInput("12.5.7"))
        assertEquals("3.99", cleanAmountInput("€3.999"))
        assertEquals("", cleanAmountInput("abc"))
    }

    @Test
    fun datesReadAsPlainWords() {
        val today = LocalDate.of(2026, 12, 5)
        assertEquals("Today", friendlyDate(today, today))
        assertEquals("Yesterday", friendlyDate(today.minusDays(1), today))
        assertEquals("2026-04-22", LocalDate.of(2026, 4, 22).toString())
        assertEquals(false, friendlyDate(LocalDate.of(2026, 4, 22), today).contains("2026"))
        assertEquals(true, friendlyDate(LocalDate.of(2025, 4, 22), today).contains("2025"))
    }

    @Test
    fun aTimeWorksWithOrWithoutTheColon() {
        assertEquals(13 * 60 + 30, parseMinuteOfDay("13:30"))
        assertEquals(13 * 60 + 30, parseMinuteOfDay("1330"))
        assertEquals(9 * 60 + 5, parseMinuteOfDay("905"))
        assertEquals(null, parseMinuteOfDay("2561"))
        assertEquals(null, parseMinuteOfDay("abc"))
    }

    private fun choices(vararg names: String) = names.map { PickerChoice(it, it, Icons.Default.Category) }

    @Test
    fun recentChoicesComeFirstAndAreNotRepeated() {
        val all = choices("Food", "Transport", "Housing", "Bills", "Gifts")
        val (recent, rest) = pickerSections(all, listOf("Gifts", "Food", "Unknown"), "")
        assertEquals(listOf("Gifts", "Food"), recent.map { it.label })
        assertEquals(listOf("Transport", "Housing", "Bills"), rest.map { it.label })
    }

    @Test
    fun aSearchShowsOnlyMatchesInOneList() {
        val all = choices("Food", "Fuel", "Housing")
        val (recent, rest) = pickerSections(all, listOf("Food"), "fu")
        assertEquals(emptyList<PickerChoice>(), recent)
        assertEquals(listOf("Fuel"), rest.map { it.label })
    }
}
