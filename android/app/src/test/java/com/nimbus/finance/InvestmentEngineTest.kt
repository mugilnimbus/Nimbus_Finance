package com.nimbus.finance

import com.nimbus.finance.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InvestmentEngineTest {
    private val today = LocalDate.of(2026, 8, 24)
    private val investment = Investment("inv", "Tiny Co", InvestmentKind.STARTUP, 10_000, today.toEpochDay())
    private val businessBank = InvestmentAccount("biz", investment.id, "Tiny Co current", InvestmentAccountType.BANK)

    private fun entry(
        id: String, type: InvestmentEntryType, amount: Long, basis: Long = 0, principal: Long = 0,
        personal: String? = DEFAULT_BANK_ACCOUNT_ID, business: String? = businessBank.id
    ) = InvestmentEntry(id, investment.id, type, amount, type.label, personal, business, null, basis, principal, epochDay = today.toEpochDay())

    @Test fun contributionMovesCashButIsNotSpendingOrIncome() {
        val state = FinanceState(investments = listOf(investment), investmentAccounts = listOf(businessBank), investmentEntries = listOf(entry("c", InvestmentEntryType.CONTRIBUTION, 100_000)))
        assertEquals(-100_000, overallBalance(state))
        assertEquals(100_000, investmentSummary(state, investment, today).costBasisMinor)
        val line = reportLines(state, ReportQuery(today, today)).single()
        assertEquals(0, line.incomeImpactMinor)
        assertEquals(0, line.expenseImpactMinor)
        assertEquals(0, line.spendingImpactMinor)
    }

    @Test fun companyOperationsStayOutOfPersonalCashAndReports() {
        val state = FinanceState(
            investments = listOf(investment), investmentAccounts = listOf(businessBank),
            investmentEntries = listOf(
                entry("c", InvestmentEntryType.CONTRIBUTION, 100_000),
                entry("r", InvestmentEntryType.OPERATING_INCOME, 40_000, personal = null),
                entry("e", InvestmentEntryType.OPERATING_EXPENSE, 10_000, personal = null)
            )
        )
        assertEquals(-100_000, overallBalance(state))
        assertEquals(30_000, investmentSummary(state, investment, today).businessProfitMinor)
        assertEquals(130_000, investmentSummary(state, investment, today).currentValueMinor)
        assertEquals(1, reportLines(state, ReportQuery(today, today)).size)
    }

    @Test fun dividendMovesPersonalCashAndCountsAsIncomeWithoutDoubleCountingValue() {
        val state = FinanceState(
            investments = listOf(investment), investmentAccounts = listOf(businessBank),
            investmentEntries = listOf(
                entry("c", InvestmentEntryType.CONTRIBUTION, 100_000),
                entry("r", InvestmentEntryType.OPERATING_INCOME, 20_000, personal = null),
                entry("d", InvestmentEntryType.DIVIDEND, 10_000)
            )
        )
        assertEquals(-90_000, overallBalance(state))
        val lines = reportLines(state, ReportQuery(today, today))
        assertEquals(10_000, lines.sumOf { it.incomeImpactMinor })
        assertEquals(110_000, investmentSummary(state, investment, today).currentValueMinor)
    }

    @Test fun saleUsesDisposedBasisAndLossDoesNotInflateHomeSpent() {
        val passive = investment.copy(kind = InvestmentKind.PASSIVE)
        val state = FinanceState(
            investments = listOf(passive),
            investmentEntries = listOf(
                entry("c", InvestmentEntryType.CONTRIBUTION, 100_000, business = null),
                entry("s", InvestmentEntryType.INVESTMENT_SALE, 80_000, basis = 100_000, business = null)
            )
        )
        val sale = reportLines(state, ReportQuery(today, today)).first { it.id == "investment:s" }
        assertEquals(20_000, sale.expenseImpactMinor)
        assertEquals(0, sale.spendingImpactMinor)
        assertEquals(0, investmentSummary(state, passive, today).costBasisMinor)
        assertEquals(-20_000, investmentSummary(state, passive, today).realizedGainMinor)
    }

    @Test fun businessLoanAndAssetPurchaseDoNotCreatePersonalWealth() {
        val state = FinanceState(
            investments = listOf(investment), investmentAccounts = listOf(businessBank),
            investmentEntries = listOf(
                entry("loan", InvestmentEntryType.BUSINESS_LOAN_RECEIVED, 50_000, personal = null),
                entry("asset", InvestmentEntryType.ASSET_PURCHASE, 50_000, personal = null)
            )
        )
        val summary = investmentSummary(state, investment, today)
        assertEquals(0, summary.businessCashMinor)
        assertEquals(50_000, summary.businessAssetsMinor)
        assertEquals(50_000, summary.businessLiabilitiesMinor)
        assertEquals(0, summary.currentValueMinor)
        assertEquals(0, overallBalance(state))
    }

    @Test fun latestManualValuationChangesOnlyUnrealisedGain() {
        val passive = investment.copy(kind = InvestmentKind.PASSIVE)
        val state = FinanceState(
            investments = listOf(passive),
            investmentEntries = listOf(entry("c", InvestmentEntryType.CONTRIBUTION, 100_000, business = null)),
            investmentValuations = listOf(InvestmentValuation("v", passive.id, 140_000, today.toEpochDay(), "Founder update"))
        )
        val summary = investmentSummary(state, passive, today)
        assertEquals(140_000, summary.currentValueMinor)
        assertEquals(40_000, summary.unrealizedGainMinor)
        assertEquals(-100_000, overallBalance(state))
        assertTrue(personalNetWorth(state, today) >= 40_000)
    }

    @Test fun ownershipIsAppliedToProfitButNotAgainToOwnersOwnCostBasis() {
        val halfOwned = investment.copy(ownershipBps = 5_000)
        val state = FinanceState(
            investments = listOf(halfOwned), investmentAccounts = listOf(businessBank),
            investmentEntries = listOf(
                entry("c", InvestmentEntryType.CONTRIBUTION, 100_000),
                entry("r", InvestmentEntryType.OPERATING_INCOME, 20_000, personal = null)
            )
        )
        assertEquals(110_000, investmentSummary(state, halfOwned, today).currentValueMinor)
    }

    @Test fun fullSaleHasZeroRemainingValueAndStandardReturnMetrics() {
        val passive = investment.copy(kind = InvestmentKind.PASSIVE)
        val state = FinanceState(
            investments = listOf(passive),
            investmentEntries = listOf(
                entry("c", InvestmentEntryType.CONTRIBUTION, 100_000, business = null),
                entry("s", InvestmentEntryType.INVESTMENT_SALE, 120_000, basis = 100_000, business = null)
            )
        )
        val summary = investmentSummary(state, passive, today)
        assertEquals(0L, summary.currentValueMinor)
        assertEquals(20_000L, summary.totalReturnMinor)
        assertEquals(20.0, summary.roiPercent, 0.001)
        assertEquals(1.2, summary.moic, 0.001)
    }

    @Test fun partialSaleReducesEarlierValuationProportionally() {
        val start = today.minusDays(2)
        val passive = investment.copy(kind = InvestmentKind.PASSIVE, startEpochDay = start.toEpochDay())
        val contribution = entry("c", InvestmentEntryType.CONTRIBUTION, 100_000, business = null).copy(epochDay = start.toEpochDay())
        val sale = entry("s", InvestmentEntryType.INVESTMENT_SALE, 80_000, basis = 50_000, business = null).copy(epochDay = today.toEpochDay())
        val state = FinanceState(
            investments = listOf(passive), investmentEntries = listOf(contribution, sale),
            investmentValuations = listOf(InvestmentValuation("v", passive.id, 150_000, start.plusDays(1).toEpochDay()))
        )
        val summary = investmentSummary(state, passive, today)
        assertEquals(75_000L, summary.currentValueMinor)
        assertEquals(55_000L, summary.totalReturnMinor)
        assertEquals(1.55, summary.moic, 0.001)
    }

    @Test fun ownerSalaryIsShownSeparatelyFromInvestmentReturn() {
        val state = FinanceState(
            investments = listOf(investment), investmentAccounts = listOf(businessBank),
            investmentEntries = listOf(
                entry("c", InvestmentEntryType.CONTRIBUTION, 100_000),
                entry("r", InvestmentEntryType.OPERATING_INCOME, 20_000, personal = null),
                entry("salary", InvestmentEntryType.OWNER_SALARY, 10_000)
            )
        )
        val summary = investmentSummary(state, investment, today)
        assertEquals(10_000L, summary.ownerSalaryMinor)
        assertEquals(0L, summary.distributionsMinor)
        assertEquals(10_000L, summary.totalReturnMinor)
    }

    /** Issue #14: a capital return below its cost basis is a realised loss. */
    @Test fun capitalReturnBelowBasisReportsTheLoss() {
        val state = FinanceState(
            investments = listOf(investment), investmentAccounts = listOf(businessBank),
            investmentEntries = listOf(
                entry("c", InvestmentEntryType.CONTRIBUTION, 100_000),
                entry("r", InvestmentEntryType.CAPITAL_RETURN, 60_000, basis = 100_000)
            )
        )
        assertEquals(-40_000L, investmentSummary(state, investment, today).realizedGainMinor)
        assertEquals(-40_000L, personalNetWorth(state, today))
        val line = reportLines(state, ReportQuery(today, today)).single { it.type == ReportLineType.INVESTMENT && it.amountMinor == 60_000L }
        assertEquals(40_000L, line.expenseImpactMinor)
    }
}
