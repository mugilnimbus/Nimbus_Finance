package com.venusta.app.eval

import com.venusta.app.data.*
import java.time.LocalDate

/**
 * A fixed, made-up ledger for the assistant eval. It never touches a real ledger.
 * "Today" is 15 December 2026, so this month and last month both have entries.
 */
object EvalLedger {
    val today: LocalDate = LocalDate.of(2026, 12, 15)

    private const val VISA = "eval-visa"
    private fun day(month: Int, dayOfMonth: Int) = LocalDate.of(2026, month, dayOfMonth).toEpochDay()
    private fun tx(id: String, euros: Double, type: TransactionType, category: String, account: String, month: Int, d: Int, note: String = "") =
        Transaction(id, Math.round(euros * 100), type, category, account, day(month, d), note)

    val state = FinanceState(
        ownerName = "Robin",
        currencyCode = "EUR",
        financialAccounts = listOf(
            FinancialAccount(DEFAULT_BANK_ACCOUNT_ID, "Bank", FinancialAccountType.BANK, openingBalanceMinor = 200_000),
            FinancialAccount(DEFAULT_CASH_ACCOUNT_ID, "Cash", FinancialAccountType.CASH, openingBalanceMinor = 15_000),
            FinancialAccount(VISA, "Visa", FinancialAccountType.CREDIT_CARD),
            FinancialAccount(DEFAULT_SAVINGS_ACCOUNT_ID, "Savings", FinancialAccountType.SAVINGS, openingBalanceMinor = 500_000)
        ),
        transactions = listOf(
            tx("n1", 2500.0, TransactionType.INCOME, "Salary", DEFAULT_BANK_ACCOUNT_ID, 11, 1),
            tx("n2", 900.0, TransactionType.EXPENSE, "Housing", DEFAULT_BANK_ACCOUNT_ID, 11, 3, "Rent"),
            tx("n3", 210.0, TransactionType.EXPENSE, "Food", DEFAULT_BANK_ACCOUNT_ID, 11, 10, "Groceries"),
            tx("n4", 60.0, TransactionType.EXPENSE, "Transport", DEFAULT_CASH_ACCOUNT_ID, 11, 12, "Bus pass"),
            tx("d1", 2500.0, TransactionType.INCOME, "Salary", DEFAULT_BANK_ACCOUNT_ID, 12, 1),
            tx("d2", 900.0, TransactionType.EXPENSE, "Housing", DEFAULT_BANK_ACCOUNT_ID, 12, 2, "Rent"),
            tx("d3", 15.99, TransactionType.EXPENSE, "Bills", DEFAULT_BANK_ACCOUNT_ID, 12, 5, "Netflix"),
            tx("d4", 85.40, TransactionType.EXPENSE, "Food", VISA, 12, 6, "Groceries"),
            tx("d5", 32.0, TransactionType.EXPENSE, "Food", DEFAULT_CASH_ACCOUNT_ID, 12, 10, "Lunch"),
            tx("d6", 120.0, TransactionType.EXPENSE, "Shopping", VISA, 12, 12, "Shoes")
        ),
        loans = listOf(
            Loan("loan-a", "A", LoanDirection.BORROWED, 40_000, DEFAULT_BANK_ACCOUNT_ID, day(11, 20),
                dueDay = 20, firstDueEpochDay = LocalDate.of(2027, 5, 20).toEpochDay()),
            Loan("loan-sam", "Sam", LoanDirection.LENT, 5_000, DEFAULT_CASH_ACCOUNT_ID, day(12, 1),
                dueDay = 1, firstDueEpochDay = LocalDate.of(2027, 1, 1).toEpochDay())
        ),
        investments = listOf(Investment("inv-index", "Index fund", InvestmentKind.PASSIVE, startEpochDay = day(6, 1))),
        investmentEntries = listOf(
            InvestmentEntry("ie1", "inv-index", InvestmentEntryType.CONTRIBUTION, 100_000, "Contribution",
                personalAccountId = DEFAULT_BANK_ACCOUNT_ID, epochDay = day(6, 1))
        ),
        groups = listOf(FriendGroup("grp-flat", "Flatmates", listOf("You", "Alex"))),
        scheduledPayments = listOf(
            ScheduledPayment("sch-netflix", "Netflix", 1_599, "Bills", DEFAULT_BANK_ACCOUNT_ID, day(1, 5), lastCompletedDueEpochDay = day(12, 5))
        )
    )
}
