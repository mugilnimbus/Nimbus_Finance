package com.nimbus.finance.ui

import com.nimbus.finance.data.Transaction
import com.nimbus.finance.data.TransactionType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class ReportsAggregationTest {
    private val today = LocalDate.of(2026, 8, 9)

    @Test
    fun categoryChartIncludesOnlyExpensesInSelectedMonth() {
        val transactions = listOf(
            expense("food-1", 2_000, "Food", today),
            expense("food-2", 1_000, "Food", today.minusDays(2)),
            expense("travel", 4_500, "Travel", today.minusMonths(1)),
            Transaction("income", 10_000, TransactionType.INCOME, "Salary", "Bank", today.toEpochDay())
        )

        assertEquals(
            listOf(CategorySpend("Food", 3_000)),
            expenseCategories(transactions, ReportPeriod.MONTHLY, today)
        )
    }

    @Test
    fun dailyBucketsCoverLastSevenDaysInOrder() {
        val buckets = makeBuckets(listOf(expense("today", 525, "Food", today)), ReportPeriod.DAILY, today)
        assertEquals(7, buckets.size)
        assertEquals("Mon", buckets.first().label)
        assertEquals("Sun", buckets.last().label)
        assertEquals(525, buckets.last().expense)
    }

    @Test
    fun zeroInterestEmiDividesPrincipalAcrossTerm() {
        assertEquals(1_000L, calculateEmiPaymentMinor(12_000, 0, 12))
    }

    private fun expense(id: String, amount: Long, category: String, date: LocalDate) =
        Transaction(id, amount, TransactionType.EXPENSE, category, "Bank", date.toEpochDay())
}
