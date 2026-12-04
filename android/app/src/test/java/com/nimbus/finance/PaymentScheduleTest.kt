package com.nimbus.finance

import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.AccountTransfer
import com.nimbus.finance.data.FriendGroup
import com.nimbus.finance.data.Loan
import com.nimbus.finance.data.LoanDirection
import com.nimbus.finance.data.LoanPayment
import com.nimbus.finance.data.LoanPlanType
import com.nimbus.finance.data.ScheduleIntervalUnit
import com.nimbus.finance.data.ScheduledPayment
import com.nimbus.finance.data.SharedExpense
import com.nimbus.finance.data.Transaction
import com.nimbus.finance.data.TransactionType
import com.nimbus.finance.data.DEFAULT_BANK_ACCOUNT_ID
import com.nimbus.finance.data.DEFAULT_CASH_ACCOUNT_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PaymentScheduleTest {
    @Test
    fun customMonthlyCycleUsesPreviousMonthBeforeResetDay() {
        val cycle = monthlyCycle(LocalDate.of(2026, 8, 10), 15)
        assertEquals(LocalDate.of(2026, 7, 15), cycle.start)
        assertEquals(LocalDate.of(2026, 8, 14), cycle.endInclusive)
    }

    @Test
    fun monthEndCycleClampsSafelyForShortMonths() {
        val cycle = monthlyCycle(LocalDate.of(2027, 2, 28), 31)
        assertEquals(LocalDate.of(2027, 2, 28), cycle.start)
        assertEquals(LocalDate.of(2027, 3, 30), cycle.endInclusive)
    }

    @Test
    fun borrowedCashRaisesOverallButLeavesPersonalUntilInterestAccrues() {
        val start = LocalDate.of(2026, 1, 1)
        val loan = Loan(
            id = "loan", counterparty = "Bank", direction = LoanDirection.BORROWED,
            principalMinor = 50_000, account = "Bank", startEpochDay = start.toEpochDay(),
            annualInterestBps = 1_200
        )
        val state = FinanceState(loans = listOf(loan))

        assertEquals(50_000L, overallBalance(state))
        assertEquals(0L, personalNetWorth(state, start))
        assertTrue(personalNetWorth(state, start.plusDays(30)) < 0L)
    }

    /** Issue #12: spending borrowed cash must not count the debt twice. */
    @Test
    fun spendingBorrowedCashCountsTheDebtOnce() {
        val start = LocalDate.of(2026, 1, 1)
        val loan = Loan(
            id = "loan", counterparty = "Friend", direction = LoanDirection.BORROWED,
            principalMinor = 50_000, account = "Bank", startEpochDay = start.toEpochDay()
        )
        val food = Transaction("t", 50_000, TransactionType.EXPENSE, "Food", "Bank", start.toEpochDay())
        val state = FinanceState(loans = listOf(loan), transactions = listOf(food))

        assertEquals(0L, overallBalance(state))
        assertEquals(-50_000L, personalNetWorth(state, start))
    }

    /** Issue #15: a settlement posts to the account the owner chose. */
    @Test
    fun settlementPostsToTheChosenOwnedAccount() {
        val day = LocalDate.of(2026, 1, 1).toEpochDay()
        fun state(account: String?) = FinanceState(groups = listOf(FriendGroup(
            id = "g", name = "Trip", members = listOf("You", "Asha"),
            settlements = listOf(com.nimbus.finance.data.Settlement("s", "Asha", "You", 10_000, day, account = account))
        )))
        val toCash = accountBalances(state(DEFAULT_CASH_ACCOUNT_ID), LocalDate.ofEpochDay(day))
        assertEquals(10_000L, toCash[DEFAULT_CASH_ACCOUNT_ID])
        assertEquals(0L, toCash[DEFAULT_BANK_ACCOUNT_ID])
        // Old records and accounts that belong to another member fall back to Bank.
        assertEquals(10_000L, accountBalances(state(null), LocalDate.ofEpochDay(day))[DEFAULT_BANK_ACCOUNT_ID])
        assertEquals(10_000L, accountBalances(state("someone-elses-account"), LocalDate.ofEpochDay(day))[DEFAULT_BANK_ACCOUNT_ID])
    }

    /** Issue #13: lending moves cash into a receivable and earns nothing. */
    @Test
    fun lendingCashLeavesPersonalUnchanged() {
        val start = LocalDate.of(2026, 1, 1)
        val loan = Loan(
            id = "loan", counterparty = "Friend", direction = LoanDirection.LENT,
            principalMinor = 50_000, account = "Bank", startEpochDay = start.toEpochDay()
        )
        val state = FinanceState(loans = listOf(loan))

        assertEquals(-50_000L, overallBalance(state))
        assertEquals(50_000L, totalLoanReceivables(state, start))
        assertEquals(0L, personalNetWorth(state, start))
    }

    @Test
    fun confirmedPastEmisReduceCurrentOutstanding() {
        val start = LocalDate.of(2025, 1, 1)
        val loan = Loan(
            id = "loan", counterparty = "Bank", direction = LoanDirection.BORROWED,
            principalMinor = 120_000, account = "Bank", startEpochDay = start.toEpochDay(),
            planType = LoanPlanType.EMI, annualInterestBps = 600, termMonths = 24,
            firstDueEpochDay = start.plusMonths(1).toEpochDay()
        )
        val payments = historicalLoanPayments(loan, 12, LocalDate.of(2026, 1, 2))
        val state = FinanceState(loans = listOf(loan), loanPayments = payments)

        assertEquals(12, payments.size)
        assertTrue(loanOutstandingPrincipal(loan, state) in 50_000L..70_000L)
        assertEquals(start.plusMonths(13), nextLoanDue(loan, state))
    }

    @Test
    fun quarterlyScheduleAdvancesFromLastCompletedDueDate() {
        val first = LocalDate.of(2026, 1, 5)
        val payment = ScheduledPayment(
            id = "sub", title = "Insurance", amountMinor = 9_000, category = "Bills", account = "Bank",
            startEpochDay = first.toEpochDay(), intervalCount = 3, intervalUnit = ScheduleIntervalUnit.MONTHS,
            lastCompletedDueEpochDay = first.toEpochDay()
        )
        assertEquals(LocalDate.of(2026, 4, 5), nextScheduledDue(payment))
    }

    @Test
    fun monthEndScheduleKeepsOriginalDayAnchor() {
        val start = LocalDate.of(2026, 1, 31)
        val afterFebruary = ScheduledPayment(
            id = "sub", title = "Rent", amountMinor = 100, category = "Bills", account = "Bank",
            startEpochDay = start.toEpochDay(), intervalUnit = ScheduleIntervalUnit.MONTHS,
            lastCompletedDueEpochDay = LocalDate.of(2026, 2, 28).toEpochDay()
        )
        assertEquals(LocalDate.of(2026, 3, 31), nextScheduledDue(afterFebruary))
    }

    @Test
    fun cycleCashRequirementSeparatesPaidCashFromRemainingCommitments() {
        val today = LocalDate.of(2026, 8, 10)
        val loan = Loan(
            id = "loan", counterparty = "Bank", direction = LoanDirection.BORROWED,
            principalMinor = 40_000, account = DEFAULT_BANK_ACCOUNT_ID,
            startEpochDay = LocalDate.of(2026, 7, 1).toEpochDay(),
            planType = LoanPlanType.MONTHLY, termMonths = 1, monthlyPaymentMinor = 10_000,
            firstDueEpochDay = LocalDate.of(2026, 8, 15).toEpochDay()
        )
        val schedule = ScheduledPayment(
            id = "subscription", title = "Software", amountMinor = 2_300,
            category = "Bills", account = DEFAULT_BANK_ACCOUNT_ID,
            startEpochDay = LocalDate.of(2026, 8, 12).toEpochDay()
        )
        val group = FriendGroup(
            id = "group", name = "Home", members = listOf("You", "Friend"),
            expenses = listOf(
                SharedExpense(
                    id = "shared", title = "Dinner", amountMinor = 4_000,
                    paidBy = "Friend", participants = listOf("You", "Friend"),
                    epochDay = today.toEpochDay()
                )
            )
        )
        val state = FinanceState(
            transactions = listOf(
                Transaction("expense", 5_000, TransactionType.EXPENSE, "Food", DEFAULT_BANK_ACCOUNT_ID, today.toEpochDay())
            ),
            transfers = listOf(
                AccountTransfer("move", 2_000, DEFAULT_BANK_ACCOUNT_ID, DEFAULT_CASH_ACCOUNT_ID, today.toEpochDay())
            ),
            loans = listOf(loan), scheduledPayments = listOf(schedule), groups = listOf(group)
        )

        val requirement = cycleCashRequirement(state, today)

        assertEquals(5_000L, requirement.paidSoFarMinor)
        assertEquals(10_000L, requirement.loanPaymentsDueMinor)
        assertEquals(2_300L, requirement.scheduledPaymentsDueMinor)
        assertEquals(2_000L, requirement.groupAmountsOwedMinor)
        assertEquals(14_300L, requirement.stillDueMinor)
        assertEquals(19_300L, requirement.expectedOutgoMinor)
        assertEquals(20_700L, requirement.availableAfterCommitmentsMinor)
        assertEquals(3, requirement.dueOccurrenceCount)
    }

    @Test
    fun paidScheduleMovesFromStillDueToPaidWithoutDoubleCounting() {
        val due = LocalDate.of(2026, 8, 12)
        val schedule = ScheduledPayment(
            id = "subscription", title = "Software", amountMinor = 2_300,
            category = "Bills", account = DEFAULT_BANK_ACCOUNT_ID,
            startEpochDay = due.toEpochDay(), completedDueEpochDays = listOf(due.toEpochDay()),
            lastCompletedDueEpochDay = due.toEpochDay()
        )
        val paid = Transaction(
            id = "paid", amountMinor = 2_300, type = TransactionType.EXPENSE,
            category = "Bills", account = DEFAULT_BANK_ACCOUNT_ID, epochDay = due.toEpochDay(),
            scheduledPaymentId = schedule.id, scheduledDueEpochDay = due.toEpochDay()
        )
        val completed = cycleCashRequirement(FinanceState(transactions = listOf(paid), scheduledPayments = listOf(schedule)), due)
        assertEquals(2_300L, completed.paidSoFarMinor)
        assertEquals(0L, completed.stillDueMinor)
        assertEquals(2_300L, completed.expectedOutgoMinor)

        val reopened = cycleCashRequirement(
            FinanceState(scheduledPayments = listOf(reopenScheduledOccurrence(schedule, due.toEpochDay()))),
            due
        )
        assertEquals(0L, reopened.paidSoFarMinor)
        assertEquals(2_300L, reopened.stillDueMinor)
        assertEquals(2_300L, reopened.expectedOutgoMinor)
    }

    @Test
    fun fullLoanInstalmentIsCashRequiredWhileOnlyInterestIsSpent() {
        val due = LocalDate.of(2026, 8, 10)
        val loan = Loan(
            id = "loan", counterparty = "Bank", direction = LoanDirection.BORROWED,
            principalMinor = 50_000, account = DEFAULT_BANK_ACCOUNT_ID,
            startEpochDay = LocalDate.of(2026, 7, 1).toEpochDay(),
            planType = LoanPlanType.MONTHLY, termMonths = 1, monthlyPaymentMinor = 11_000,
            firstDueEpochDay = due.toEpochDay(), initialCashImpactMinor = 0,
            initialAccountChangeMinor = 0
        )
        val payment = LoanPayment(
            id = "payment", loanId = loan.id, amountMinor = 11_000,
            principalMinor = 10_000, interestMinor = 1_000, account = DEFAULT_BANK_ACCOUNT_ID,
            epochDay = due.toEpochDay(), scheduledDueEpochDay = due.toEpochDay()
        )
        val state = FinanceState(loans = listOf(loan), loanPayments = listOf(payment))
        val requirement = cycleCashRequirement(state, due)
        val cycle = monthlyCycle(due, state.monthStartDay)
        val spent = reportLines(state, ReportQuery(cycle.start, due)).sumOf { it.spendingImpactMinor }

        assertEquals(11_000L, requirement.paidSoFarMinor)
        assertEquals(11_000L, requirement.expectedOutgoMinor)
        assertEquals(1_000L, spent)
    }
}
