package com.nimbus.finance

import com.nimbus.finance.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReportEngineTest {
    private val january = LocalDate.of(2025, 1, 15)
    private val february = LocalDate.of(2025, 2, 15)

    @Test
    fun dateAndExpenseSetFiltersSelectOnlyMatchingRows() {
        val set = ExpenseSet("set-1", "Solo trip")
        val state = FinanceState(
            expenseSets = listOf(set),
            transactions = listOf(
                Transaction("included", 1_000, TransactionType.EXPENSE, "Travel", "Cash", january.toEpochDay(), expenseSetId = set.id),
                Transaction("wrong-set", 2_000, TransactionType.EXPENSE, "Food", "Cash", january.toEpochDay()),
                Transaction("wrong-date", 3_000, TransactionType.EXPENSE, "Travel", "Cash", february.toEpochDay(), expenseSetId = set.id)
            )
        )

        val lines = reportLines(state, ReportQuery(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 31), ReportScopeType.EXPENSE_SET, set.id))
        assertEquals(listOf("personal:included"), lines.map { it.id })
    }

    @Test
    fun scopedCsvContainsOnlyDisplayedGroupAndEscapesNotes() {
        val state = FinanceState(
            ownerName = "You",
            groups = listOf(
                FriendGroup("g1", "Holiday", listOf("You", "Friend"), expenses = listOf(SharedExpense("e1", "Dinner", 1_500, "You", listOf("You", "Friend"), january.toEpochDay(), "Nice, place", category = "Food"))),
                FriendGroup("g2", "Home", listOf("You"), expenses = listOf(SharedExpense("e2", "Bill", 5_000, "You", listOf("You"), january.toEpochDay())))
            )
        )
        val lines = reportLines(state, ReportQuery(january.minusDays(1), january.plusDays(1), ReportScopeType.SHARED_GROUP, "g1"))
        val csv = reportCsv(lines, "EUR")

        assertEquals(1, lines.size)
        assertTrue("Holiday" in csv && "Nice, place" in csv)
        assertFalse("Home" in csv)
    }

    @Test
    fun accountTransferMovesBalancesWithoutChangingOverallBalance() {
        val state = FinanceState(
            transactions = listOf(Transaction("income", 10_000, TransactionType.INCOME, "Salary", "Bank", january.toEpochDay())),
            transfers = listOf(AccountTransfer("withdrawal", 2_500, "Bank", "Cash", january.toEpochDay(), "Withdrew cash"))
        )

        assertEquals(10_000L, overallBalance(state))
        assertEquals(7_500L, accountBalances(state)["Bank"])
        assertEquals(2_500L, accountBalances(state)["Cash"])
        assertEquals(ReportLineType.TRANSFER, reportLines(state, ReportQuery(january, january)).single { it.id.startsWith("transfer") }.type)
    }

    @Test
    fun groupIncomeCreatesLiabilityForReceiverAndEntitlementForFriend() {
        val group = FriendGroup(
            "g", "Side project", listOf("You", "Friend"),
            expenses = listOf(SharedExpense("income", "Client payment", 2_000, "You", listOf("You", "Friend"), january.toEpochDay(), type = TransactionType.INCOME, category = "Freelance"))
        )
        assertEquals(-1_000L, groupBalances(group)["You"])
        assertEquals(1_000L, groupBalances(group)["Friend"])
    }

    @Test
    fun allFinanceReportUsesUsersGroupShareWhileGroupReportUsesFullAmount() {
        val group = FriendGroup(
            "g", "Dinner", listOf("You", "Friend"),
            expenses = listOf(SharedExpense("meal", "Meal", 1_500, "You", listOf("You", "Friend"), january.toEpochDay(), category = "Food"))
        )
        val state = FinanceState(ownerName = "You", groups = listOf(group))

        assertEquals(750L, reportLines(state, ReportQuery(january, january)).single().amountMinor)
        assertEquals(1_500L, reportLines(state, ReportQuery(january, january, ReportScopeType.SHARED_GROUP, group.id)).single().amountMinor)
    }

    @Test
    fun allFinanceSpendingAddsPersonalExpenseAndUsersSharedShare() {
        val state = FinanceState(
            ownerName = "You",
            transactions = listOf(Transaction("transport", 5_000, TransactionType.EXPENSE, "Transport", "Bank", january.toEpochDay())),
            groups = listOf(FriendGroup("g", "Dinner", listOf("You", "Friend"), expenses = listOf(
                SharedExpense("meal", "Dinner", 3_000, "You", listOf("You", "Friend"), january.toEpochDay(), category = "Food")
            )))
        )

        val lines = reportLines(state, ReportQuery(january, january))
        assertEquals(6_500L, lines.sumOf { it.expenseImpactMinor })
    }

    @Test
    fun loanPrincipalIsNeutralAndOnlyInterestChangesReportNet() {
        val loan = Loan("loan", "Bank", LoanDirection.BORROWED, 5_000, "Bank", january.toEpochDay())
        val state = FinanceState(
            loans = listOf(loan),
            loanPayments = listOf(LoanPayment("payment", loan.id, 1_100, 1_000, 100, "Bank", january.toEpochDay()))
        )

        val lines = reportLines(state, ReportQuery(january, january))
        assertEquals(0L, lines.sumOf { it.incomeImpactMinor })
        assertEquals(100L, lines.sumOf { it.expenseImpactMinor })
        assertTrue(reportCsv(lines, "EUR").contains("cash_amount_minor,income_impact_minor,expense_impact_minor"))
    }

    @Test
    fun cashFlowIncludesFullLoanPaymentWhileEconomicReportIncludesOnlyInterest() {
        val loan = Loan("loan", "Bank", LoanDirection.BORROWED, 50_000, "Bank", january.minusDays(1).toEpochDay())
        val payment = LoanPayment("payment", loan.id, 11_035, 9_652, 1_383, "Bank", january.toEpochDay())
        val state = FinanceState(loans = listOf(loan), loanPayments = listOf(payment))

        val economic = reportLines(state, ReportQuery(january, january, measure = ReportMeasure.ECONOMIC)).single()
        val cashFlow = reportLines(state, ReportQuery(january, january, measure = ReportMeasure.CASH_FLOW)).single()

        assertEquals(1_383L, economic.outflowFor(ReportMeasure.ECONOMIC))
        assertEquals(11_035L, cashFlow.outflowFor(ReportMeasure.CASH_FLOW))
        assertEquals("Loan interest", economic.categoryFor(ReportMeasure.ECONOMIC))
        assertEquals("Loan repayment", cashFlow.categoryFor(ReportMeasure.CASH_FLOW))
        assertTrue(cashFlow.note.contains("Principal 96.52 • Interest 13.83"))
    }

    @Test
    fun liabilityOnlyLoanDoesNotInventHistoricalCashButFuturePaymentIsCashOut() {
        val loan = Loan(
            "loan", "Bank", LoanDirection.BORROWED, 50_000, "Bank", january.toEpochDay(),
            cashTreatment = LoanCashTreatment.LIABILITY_ONLY,
            initialCashImpactMinor = 0,
            initialAccountChangeMinor = 0
        )
        val historical = LoanPayment("old", loan.id, 10_000, 9_000, 1_000, "Bank", january.toEpochDay(), affectsCashBalance = false)
        val current = LoanPayment("current", loan.id, 11_000, 10_000, 1_000, "Bank", january.plusDays(1).toEpochDay())
        val state = FinanceState(loans = listOf(loan), loanPayments = listOf(historical, current))

        val lines = reportLines(state, ReportQuery(january, january.plusDays(1), measure = ReportMeasure.CASH_FLOW))

        assertEquals(0L, lines.single { it.id == "loan:loan" }.cashInImpactMinor)
        assertEquals(0L, lines.single { it.id == "loan-payment:old" }.cashOutImpactMinor)
        assertEquals(11_000L, lines.single { it.id == "loan-payment:current" }.cashOutImpactMinor)
    }

    @Test
    fun cashFlowCategoryFilterAndCsvUseCashColumns() {
        val loan = Loan("loan", "Bank", LoanDirection.BORROWED, 50_000, "Bank", january.minusDays(1).toEpochDay())
        val state = FinanceState(
            loans = listOf(loan),
            loanPayments = listOf(LoanPayment("payment", loan.id, 11_035, 9_652, 1_383, "Bank", january.toEpochDay()))
        )

        val lines = reportLines(state, ReportQuery(january, january, category = "Loan repayment", measure = ReportMeasure.CASH_FLOW))
        val csv = reportCsv(lines, "EUR")

        assertEquals(listOf("loan-payment:payment"), lines.map { it.id })
        assertTrue(csv.contains("cash_flow_category"))
        assertTrue(csv.contains("cash_in_impact_minor,cash_out_impact_minor"))
        assertTrue(csv.contains("Loan repayment"))
    }

    @Test
    fun categoryFilterAppliesToDisplayedLinesAndCsvSource() {
        val state = FinanceState(
            transactions = listOf(
                Transaction("food", 1_200, TransactionType.EXPENSE, "Food", "Bank", january.toEpochDay(), note = "Groceries"),
                Transaction("travel", 3_400, TransactionType.EXPENSE, "Travel", "Bank", january.toEpochDay(), note = "Train")
            )
        )

        val lines = reportLines(state, ReportQuery(january, january, category = "food"))
        val csv = reportCsv(lines, "EUR")

        assertEquals(listOf("personal:food"), lines.map { it.id })
        assertTrue("Groceries" in csv)
        assertFalse("Train" in csv)
    }
}
