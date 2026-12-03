package com.nimbus.finance

import com.nimbus.finance.data.AccountTransfer
import com.nimbus.finance.data.ExpenseSet
import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.FinancialAccount
import com.nimbus.finance.data.FinancialAccountType
import com.nimbus.finance.data.AccountNature
import com.nimbus.finance.data.AccountLiquidity
import com.nimbus.finance.data.Loan
import com.nimbus.finance.data.LoanCashTreatment
import com.nimbus.finance.data.LoanDirection
import com.nimbus.finance.data.LoanPurpose
import com.nimbus.finance.data.ScheduleIntervalUnit
import com.nimbus.finance.data.ScheduledPayment
import com.nimbus.finance.data.Transaction
import com.nimbus.finance.data.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class FeatureCorrectionsTest {
    private val bankId = "11111111-1111-4111-8111-111111111111"
    private val cashId = "22222222-2222-4222-8222-222222222222"

    @Test
    fun multipleAccountsKeepIndependentBalances() {
        val state = FinanceState(
            financialAccounts = listOf(
                FinancialAccount(bankId, "AIB current", FinancialAccountType.BANK),
                FinancialAccount(cashId, "Wallet cash", FinancialAccountType.CASH)
            ),
            transactions = listOf(
                Transaction("income", 10_000, TransactionType.INCOME, "Salary", bankId, 1),
                Transaction("expense", 1_000, TransactionType.EXPENSE, "Food", cashId, 2)
            ),
            transfers = listOf(AccountTransfer("move", 3_000, bankId, cashId, 2))
        )

        assertEquals(7_000L, accountBalances(state)[bankId])
        assertEquals(2_000L, accountBalances(state)[cashId])
        assertEquals(9_000L, overallBalance(state))
    }

    @Test
    fun openingBalancesAndCreditCardsProduceCashAndNetWorthSeparately() {
        val day = LocalDate.of(2026, 8, 24).toEpochDay()
        val cardId = "33333333-3333-4333-8333-333333333333"
        val state = FinanceState(
            financialAccounts = listOf(
                FinancialAccount(bankId, "Current", FinancialAccountType.BANK, openingBalanceMinor = 100_000, openingEpochDay = day),
                FinancialAccount(cardId, "Card", FinancialAccountType.CREDIT_CARD, openingBalanceMinor = 20_000, openingEpochDay = day, nature = AccountNature.LIABILITY, liquidity = AccountLiquidity.NON_LIQUID)
            ),
            transactions = listOf(
                Transaction("bank-spend", 10_000, TransactionType.EXPENSE, "Food", bankId, day),
                Transaction("card-spend", 5_000, TransactionType.EXPENSE, "Travel", cardId, day),
                Transaction("old", 50_000, TransactionType.INCOME, "Old history", bankId, day - 1)
            ),
            transfers = listOf(AccountTransfer("card-payment", 5_000, bankId, cardId, day))
        )

        assertEquals(85_000L, accountBalances(state, LocalDate.ofEpochDay(day))[bankId])
        assertEquals(20_000L, accountBalances(state, LocalDate.ofEpochDay(day))[cardId])
        assertEquals(85_000L, overallBalance(state))
        assertEquals(65_000L, personalNetWorth(state, LocalDate.ofEpochDay(day)))
        assertEquals(65_000L, netPosition(state, LocalDate.ofEpochDay(day)))
    }

    @Test
    fun financedPurchaseAddsDebtButNeverPrincipalCash() {
        val start = LocalDate.of(2026, 8, 1)
        val loan = Loan(
            id = "loan", counterparty = "Car lender", direction = LoanDirection.BORROWED,
            principalMinor = 1_000_000, account = bankId, startEpochDay = start.toEpochDay(),
            cashTreatment = LoanCashTreatment.FULL_HISTORY, initialCashImpactMinor = 0,
            purpose = LoanPurpose.VEHICLE, downPaymentMinor = 200_000,
            initialAccountChangeMinor = -200_000
        )
        val state = FinanceState(
            financialAccounts = listOf(FinancialAccount(bankId, "AIB current", FinancialAccountType.BANK)),
            loans = listOf(loan)
        )

        assertEquals(-200_000L, accountBalances(state)[bankId])
        assertEquals(-200_000L, overallBalance(state))
        assertEquals(1_000_000L, totalLoanLiabilities(state, start))
        assertEquals(-1_200_000L, personalNetWorth(state, start))
    }

    @Test
    fun reopeningPaidScheduleReturnsExactOccurrence() {
        val first = LocalDate.of(2026, 1, 5)
        val schedule = ScheduledPayment(
            id = "schedule", title = "Rent", amountMinor = 50_000, category = "Housing", account = bankId,
            startEpochDay = first.toEpochDay(), intervalUnit = ScheduleIntervalUnit.MONTHS
        )
        val paidFirst = completeScheduledOccurrence(schedule, first.toEpochDay())
        val paidSecond = completeScheduledOccurrence(paidFirst, first.plusMonths(1).toEpochDay())
        assertEquals(first.plusMonths(2), nextScheduledDue(paidSecond))

        val reopened = reopenScheduledOccurrence(paidSecond, first.toEpochDay())
        assertEquals(first, nextScheduledDue(reopened))
    }

    @Test
    fun deletingExpenseSetCascadesOrExplicitlyKeepsEntries() {
        val set = ExpenseSet("trip", "Solo trip")
        val member = Transaction("inside", 1_000, TransactionType.EXPENSE, "Travel", bankId, 1, expenseSetId = set.id)
        val unrelated = Transaction("outside", 500, TransactionType.EXPENSE, "Food", bankId, 1)
        val state = FinanceState(expenseSets = listOf(set), transactions = listOf(member, unrelated))

        val cascaded = deleteExpenseSetFromState(state, set.id, true)
        assertEquals(listOf("outside"), cascaded.transactions.map { it.id })
        assertNull(cascaded.expenseSets.firstOrNull())

        val preserved = deleteExpenseSetFromState(state, set.id, false)
        assertEquals(2, preserved.transactions.size)
        assertNull(preserved.transactions.first { it.id == "inside" }.expenseSetId)
    }
}
