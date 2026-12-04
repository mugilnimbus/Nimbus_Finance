package com.nimbus.finance

import com.nimbus.finance.data.ScheduleIntervalUnit
import com.nimbus.finance.data.ScheduledPayment
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ScheduleRebaseTest {
    private val jan1 = LocalDate.of(2026, 1, 1)
    private val paid = ScheduledPayment(
        "s", "Rent", 100_00, "Housing", "bank", jan1.toEpochDay(), 1, ScheduleIntervalUnit.MONTHS,
        completedDueEpochDays = listOf(jan1, jan1.plusMonths(1), jan1.plusMonths(2)).map { it.toEpochDay() },
        lastCompletedDueEpochDay = jan1.plusMonths(2).toEpochDay()
    )

    @Test
    fun movingTheStartDateKeepsPaidMonthsPaid() {
        val edited = rebaseScheduledCompletions(paid, paid.copy(startEpochDay = LocalDate.of(2026, 1, 5).toEpochDay(), completedDueEpochDays = emptyList(), lastCompletedDueEpochDay = null))
        assertEquals(LocalDate.of(2026, 4, 5), nextScheduledDue(edited))
    }

    @Test
    fun keepingTheTimingKeepsTheExactPaidDates() {
        val edited = rebaseScheduledCompletions(paid, paid.copy(title = "Flat rent", completedDueEpochDays = emptyList(), lastCompletedDueEpochDay = null))
        assertEquals(paid.completedDueEpochDays, edited.completedDueEpochDays)
    }
}
