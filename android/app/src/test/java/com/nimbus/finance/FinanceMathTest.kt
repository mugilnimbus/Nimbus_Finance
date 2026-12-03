package com.nimbus.finance

import com.nimbus.finance.data.FriendGroup
import com.nimbus.finance.data.AppBaseTheme
import com.nimbus.finance.data.AppColorTheme
import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.Settlement
import com.nimbus.finance.data.SharedExpense
import com.nimbus.finance.data.Transaction
import com.nimbus.finance.data.TransactionType
import com.nimbus.finance.data.TransactionLineItem
import com.nimbus.finance.data.AccountTransfer
import com.nimbus.finance.data.Loan
import com.nimbus.finance.data.LoanDirection
import com.nimbus.finance.data.LoanPayment
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate

class FinanceMathTest {
    @Test
    fun itemizedPaymentMovesCashOnceButAllocatesEveryCategory() {
        val day = LocalDate.of(2026, 8, 25)
        val transaction = Transaction(
            "invoice", 1_760, TransactionType.EXPENSE, "Mixed", "Bank", day.toEpochDay(), "Test market",
            lineItems = listOf(
                TransactionLineItem("11111111-1111-4111-8111-111111111111", "Milk and bread", 420, "Food"),
                TransactionLineItem("22222222-2222-4222-8222-222222222222", "Bus ticket", 350, "Transport"),
                TransactionLineItem("33333333-3333-4333-8333-333333333333", "Cable and tax", 990, "Shopping")
            )
        )
        val state = FinanceState(transactions = listOf(transaction))
        val lines = reportLines(state, ReportQuery(day, day))

        assertEquals(-1_760L, accountBalances(state)["Bank"])
        assertEquals(1_760L, lines.sumOf { it.expenseImpactMinor })
        assertEquals(mapOf("Food" to 420L, "Transport" to 350L, "Shopping" to 990L), lines.associate { it.category to it.expenseImpactMinor })
        assertEquals(1, financeActivity(state).size)
    }

    @Test
    fun spentAndGrossAccountOutAreSeparatedWithoutLosingMoney() {
        val day = LocalDate.of(2026, 8, 25)
        val state = FinanceState(
            ownerName = "You",
            transactions = listOf(
                Transaction("income", 10_000, TransactionType.INCOME, "Salary", "Bank", day.toEpochDay()),
                Transaction("personal", 5_000, TransactionType.EXPENSE, "Transport", "Bank", day.toEpochDay())
            ),
            groups = listOf(FriendGroup(
                "group", "Dinner", listOf("You", "Friend"),
                expenses = listOf(SharedExpense("shared", "Dinner", 3_000, "You", listOf("You", "Friend"), day.toEpochDay()))
            )),
            transfers = listOf(AccountTransfer("cash", 2_000, "Bank", "Cash", day.toEpochDay()))
        )
        val reports = reportLines(state, ReportQuery(day, day))

        assertEquals(6_500L, reports.sumOf { it.spendingImpactMinor })
        assertEquals(10_000L, accountOutflowMinor(state, day, day))
        assertEquals(2_000L, overallBalance(state))
    }

    @Test
    fun equalSplitProducesExpectedDebts() {
        val group = FriendGroup(
            id = "g", name = "Trip", members = listOf("You", "Maya", "Alex"),
            expenses = listOf(SharedExpense("e", "Dinner", 9_000, "You", listOf("You", "Maya", "Alex"), 0))
        )
        assertEquals(
            listOf("Maya" to 3_000L, "Alex" to 3_000L).toSet(),
            simplifyDebts(group).map { it.from to it.amountMinor }.toSet()
        )
        assertEquals(setOf("You"), simplifyDebts(group).map { it.to }.toSet())
    }

    @Test
    fun settlementReducesDebt() {
        val group = FriendGroup(
            id = "g", name = "Trip", members = listOf("You", "Maya"),
            expenses = listOf(SharedExpense("e", "Taxi", 5_000, "You", listOf("You", "Maya"), 0)),
            settlements = listOf(Settlement("s", "Maya", "You", 1_000, 1))
        )
        assertEquals(1_500L, simplifyDebts(group).single().amountMinor)
    }

    @Test
    fun remainderIsConserved() {
        val group = FriendGroup(
            id = "g", name = "Trip", members = listOf("A", "B", "C"),
            expenses = listOf(SharedExpense("e", "Snack", 100, "A", listOf("A", "B", "C"), 0))
        )
        assertEquals(0L, groupBalances(group).values.sum())
    }

    @Test
    fun olderBackupGetsSystemAndPurpleDefaults() {
        val restored = Json.decodeFromString<FinanceState>("""{"schemaVersion":1,"ownerName":"You","currencyCode":"EUR"}""")
        assertEquals(AppBaseTheme.SYSTEM, restored.baseTheme)
        assertEquals(AppColorTheme.PURPLE, restored.colorTheme)
    }

    @Test
    fun selectedThemeSurvivesBackupRoundTrip() {
        val original = FinanceState(baseTheme = AppBaseTheme.DARK, colorTheme = AppColorTheme.OCEAN)
        val restored = Json.decodeFromString<FinanceState>(Json.encodeToString(original))
        assertEquals(AppBaseTheme.DARK, restored.baseTheme)
        assertEquals(AppColorTheme.OCEAN, restored.colorTheme)
    }

    @Test
    fun overallBalanceDoesNotDoubleCountGroupReceivablesOrPayables() {
        val state = FinanceState(
            ownerName = "You",
            transactions = listOf(
                Transaction("income", 10_000, TransactionType.INCOME, "Salary", "Bank", 1),
                Transaction("expense", 2_000, TransactionType.EXPENSE, "Food", "Bank", 2)
            ),
            groups = listOf(
                FriendGroup(
                    id = "group",
                    name = "Home",
                    members = listOf("You", "Maya"),
                    expenses = listOf(SharedExpense("rent", "Rent", 5_000, "Maya", listOf("You", "Maya"), 3))
                )
            )
        )

        assertEquals(8_000L, personalLedgerBalance(state))
        assertEquals(-2_500L, totalGroupPosition(state))
        assertEquals(8_000L, overallBalance(state))
    }

    @Test
    fun ownerPaidSharedExpenseReducesCashByFullPaymentAndTracksReceivableSeparately() {
        val state = FinanceState(
            ownerName = "You",
            transactions = listOf(Transaction("opening", 8_500, TransactionType.INCOME, "Opening", "Bank", 1)),
            groups = listOf(
                FriendGroup(
                    id = "trip", name = "Trip", members = listOf("You", "Friend"),
                    expenses = listOf(SharedExpense("meal", "Meal", 1_500, "You", listOf("You", "Friend"), 2))
                )
            )
        )

        assertEquals(7_000L, overallBalance(state))
        assertEquals(750L, totalGroupPosition(state))
        assertEquals(7_000L, accountBalances(state)["Bank"])
    }

    @Test
    fun unifiedActivityIncludesPersonalAndSharedEntries() {
        val state = FinanceState(
            ownerName = "You",
            transactions = listOf(Transaction("meal", 1_000, TransactionType.EXPENSE, "Food", "Cash", 1)),
            groups = listOf(
                FriendGroup(
                    id = "group",
                    name = "Trip",
                    members = listOf("You", "Maya"),
                    expenses = listOf(SharedExpense("hotel", "Hotel", 6_000, "Maya", listOf("You", "Maya"), 2)),
                    settlements = listOf(Settlement("paid", "You", "Maya", 2_000, 3))
                )
            )
        )

        val activity = financeActivity(state)
        assertEquals(3, activity.size)
        assertEquals(
            setOf(FinanceActivityKind.PERSONAL_EXPENSE, FinanceActivityKind.GROUP_EXPENSE, FinanceActivityKind.GROUP_SETTLEMENT),
            activity.map { it.kind }.toSet()
        )
        assertEquals(-3_000L, activity.single { it.kind == FinanceActivityKind.GROUP_EXPENSE }.signedAmountMinor)
    }

    @Test
    fun borrowedPrincipalChangesCashButNotNetPositionAndRepaymentInterestIsSeparated() {
        val loan = Loan("loan", "Bank", LoanDirection.BORROWED, 5_000, "Bank", 1)
        val state = FinanceState(
            loans = listOf(loan),
            loanPayments = listOf(LoanPayment("payment", loan.id, 1_100, 1_000, 100, "Bank", 2))
        )

        assertEquals(3_900L, overallBalance(state))
        assertEquals(4_000L, totalLoanLiabilities(state))
        assertEquals(-100L, netPosition(state))
        assertEquals(3_900L, accountBalances(state)["Bank"])
    }

    @Test
    fun olderBackupGetsMonthlyCycleAndScheduleDefaults() {
        val restored = Json.decodeFromString<FinanceState>("""{"schemaVersion":1,"ownerName":"You","currencyCode":"EUR"}""")
        assertEquals(1, restored.monthStartDay)
        assertEquals(emptyList<com.nimbus.finance.data.ScheduledPayment>(), restored.scheduledPayments)
    }
}
