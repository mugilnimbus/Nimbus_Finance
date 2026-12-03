package com.nimbus.finance

import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.Loan
import com.nimbus.finance.data.LoanCashTreatment
import com.nimbus.finance.data.LoanDirection
import com.nimbus.finance.data.LoanPlanType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LoanReconciliationTest {
    private val today = LocalDate.of(2026, 8, 16)

    private fun oldEmi(
        treatment: LoanCashTreatment = LoanCashTreatment.LIABILITY_ONLY,
        cashMinor: Long = 0,
        reconciledMinor: Long? = 93_017
    ) = Loan(
        id = "old-emi", counterparty = "Bank", direction = LoanDirection.BORROWED,
        principalMinor = 400_000, account = "Bank", startEpochDay = LocalDate.of(2025, 2, 1).toEpochDay(),
        planType = LoanPlanType.EMI, annualInterestBps = 840, termMonths = 23, dueDay = 1,
        monthlyPaymentMinor = 18_879, firstDueEpochDay = LocalDate.of(2025, 3, 1).toEpochDay(),
        cashTreatment = treatment, initialCashImpactMinor = cashMinor,
        reconciledBalanceMinor = reconciledMinor, reconciledEpochDay = reconciledMinor?.let { today.toEpochDay() }
    )

    @Test
    fun oldLoanTracksRemainingDebtWithoutInventingCash() {
        val loan = oldEmi()
        val payments = historicalLoanPayments(loan, 18, today)
        val state = FinanceState(loans = listOf(loan), loanPayments = payments)

        assertEquals(18, payments.size)
        assertTrue(payments.none { it.affectsCashBalance })
        assertEquals(0, overallBalance(state))
        assertEquals(93_017, loanBalanceWithAccruedInterest(loan, state, today))
        assertEquals(LocalDate.of(2026, 9, 1), nextLoanDue(loan, state))
        assertEquals(18_879, expectedLoanPayment(loan, state, LocalDate.of(2026, 9, 1)))
    }

    @Test
    fun currentRemainderAddsOnlyCashStillAvailable() {
        val loan = oldEmi(LoanCashTreatment.CURRENT_REMAINDER, cashMinor = 20_000)
        val state = FinanceState(loans = listOf(loan), loanPayments = historicalLoanPayments(loan, 18, today))

        assertEquals(20_000, overallBalance(state))
        assertEquals(20_000L, accountBalances(state)["Bank"])
        assertEquals(93_017, totalLoanLiabilities(state, today))
    }

    @Test
    fun fullHistoryReconstructsDisbursementAndPastCashPayments() {
        val loan = oldEmi(LoanCashTreatment.FULL_HISTORY, cashMinor = 400_000, reconciledMinor = null)
        val payments = historicalLoanPayments(loan, 18, today)
        val state = FinanceState(loans = listOf(loan), loanPayments = payments)

        assertTrue(payments.all { it.affectsCashBalance })
        assertEquals(400_000 - payments.sumOf { it.amountMinor }, overallBalance(state))
    }

    @Test
    fun activityExplanationShowsDebtOnlyCashBoundary() {
        val loan = oldEmi()
        val state = FinanceState(loans = listOf(loan), loanPayments = historicalLoanPayments(loan, 18, today))
        val activity = financeActivity(state).first { it.loanId == loan.id && it.loanPaymentId == null }
        val details = explainActivity(activity, state, today)

        assertTrue(details.sections.flatMap { it.lines }.any { it.label == "Overall balance" && it.amountMinor == 0L })
        assertTrue(details.summary.contains("without adding old borrowed money"))
        assertTrue(details.sections.flatMap { it.lines }.any { it.label == "Still owed" && it.amountMinor == 93_017L })
    }
}
