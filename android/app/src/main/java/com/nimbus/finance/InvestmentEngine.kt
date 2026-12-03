package com.nimbus.finance

import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.Investment
import com.nimbus.finance.data.InvestmentEntry
import com.nimbus.finance.data.InvestmentEntryType
import com.nimbus.finance.data.InvestmentKind
import com.nimbus.finance.data.BusinessLedgerScope
import java.time.LocalDate
import java.math.BigInteger

data class InvestmentSummary(
    val investment: Investment,
    val costBasisMinor: Long,
    val currentValueMinor: Long,
    val unrealizedGainMinor: Long,
    val realizedGainMinor: Long,
    val dividendsAndSalaryMinor: Long,
    val businessCashMinor: Long,
    val businessProfitMinor: Long,
    val businessAssetsMinor: Long,
    val businessLiabilitiesMinor: Long,
    val paidInCapitalMinor: Long,
    val distributionsMinor: Long,
    val ownerSalaryMinor: Long
) {
    /** Standard investment return excludes owner salary, which is compensation rather than a distribution. */
    val totalReturnMinor: Long get() = currentValueMinor + distributionsMinor - paidInCapitalMinor
    val roiPercent: Double get() = if (paidInCapitalMinor == 0L) 0.0 else totalReturnMinor * 100.0 / paidInCapitalMinor
    val moic: Double get() = if (paidInCapitalMinor == 0L) 0.0 else (currentValueMinor + distributionsMinor).toDouble() / paidInCapitalMinor
}

/** Signed change to the user's spendable personal account. */
fun investmentPersonalCashImpact(entry: InvestmentEntry): Long = when (entry.type) {
    InvestmentEntryType.CONTRIBUTION, InvestmentEntryType.INVESTMENT_FEE -> -entry.amountMinor
    InvestmentEntryType.DIVIDEND, InvestmentEntryType.OWNER_SALARY,
    InvestmentEntryType.CAPITAL_RETURN, InvestmentEntryType.INVESTMENT_SALE -> entry.amountMinor
    else -> 0L
}

fun investmentAccountBalances(state: FinanceState, investmentId: String): Map<String, Long> {
    val balances = linkedMapOf<String, Long>()
    state.investmentEntries.filter { it.investmentId == investmentId }.forEach { entry ->
        val source = entry.investmentAccountId
        val change = when (entry.type) {
            InvestmentEntryType.CONTRIBUTION, InvestmentEntryType.OPERATING_INCOME,
            InvestmentEntryType.ASSET_SALE, InvestmentEntryType.BUSINESS_LOAN_RECEIVED -> entry.amountMinor
            InvestmentEntryType.OPERATING_EXPENSE, InvestmentEntryType.DIVIDEND,
            InvestmentEntryType.OWNER_SALARY, InvestmentEntryType.CAPITAL_RETURN,
            InvestmentEntryType.ASSET_PURCHASE, InvestmentEntryType.BUSINESS_LOAN_PAYMENT -> -entry.amountMinor
            InvestmentEntryType.BUSINESS_TRANSFER -> -entry.amountMinor
            InvestmentEntryType.INVESTMENT_SALE, InvestmentEntryType.INVESTMENT_FEE -> 0L
        }
        if (source != null && change != 0L) balances[source] = balances.getOrDefault(source, 0L) + change
        if (entry.type == InvestmentEntryType.BUSINESS_TRANSFER && entry.toInvestmentAccountId != null) {
            balances[entry.toInvestmentAccountId] = balances.getOrDefault(entry.toInvestmentAccountId, 0L) + entry.amountMinor
        }
    }
    return balances
}

fun investmentSummary(state: FinanceState, investment: Investment, asOf: LocalDate = LocalDate.now()): InvestmentSummary {
    val entries = state.investmentEntries.filter { it.investmentId == investment.id && it.epochDay <= asOf.toEpochDay() }
    val contributed = entries.filter { it.type == InvestmentEntryType.CONTRIBUTION }.sumOf { it.amountMinor }
    val fees = entries.filter { it.type == InvestmentEntryType.INVESTMENT_FEE }.sumOf { it.amountMinor }
    val disposedBasis = entries.filter { it.type in setOf(InvestmentEntryType.INVESTMENT_SALE, InvestmentEntryType.CAPITAL_RETURN) }.sumOf { it.basisMinor }
    val basis = (contributed - disposedBasis).coerceAtLeast(0)
    val realized = entries.filter { it.type == InvestmentEntryType.INVESTMENT_SALE }.sumOf { it.amountMinor - it.basisMinor } +
        entries.filter { it.type == InvestmentEntryType.CAPITAL_RETURN }.sumOf { (it.amountMinor - it.basisMinor).coerceAtLeast(0) } -
        entries.filter { it.type == InvestmentEntryType.INVESTMENT_FEE }.sumOf { it.amountMinor }
    val dividends = entries.filter { it.type == InvestmentEntryType.DIVIDEND }.sumOf { it.amountMinor }
    val ownerSalary = entries.filter { it.type == InvestmentEntryType.OWNER_SALARY }.sumOf { it.amountMinor }
    val payouts = dividends + ownerSalary
    val distributions = dividends + entries.filter { it.type in setOf(InvestmentEntryType.CAPITAL_RETURN, InvestmentEntryType.INVESTMENT_SALE) }.sumOf { it.amountMinor }
    val revenue = entries.filter { it.type == InvestmentEntryType.OPERATING_INCOME }.sumOf { it.amountMinor }
    val operatingCosts = entries.filter { it.type == InvestmentEntryType.OPERATING_EXPENSE }.sumOf { it.amountMinor }
    val salaries = entries.filter { it.type == InvestmentEntryType.OWNER_SALARY }.sumOf { it.amountMinor }
    val loanInterest = entries.filter { it.type == InvestmentEntryType.BUSINESS_LOAN_PAYMENT }.sumOf { (it.amountMinor - it.principalMinor).coerceAtLeast(0) }
    val assetGain = entries.filter { it.type == InvestmentEntryType.ASSET_SALE }.sumOf { it.amountMinor - it.basisMinor }
    val profit = revenue + assetGain - operatingCosts - salaries - loanInterest
    val assets = (entries.filter { it.type == InvestmentEntryType.ASSET_PURCHASE }.sumOf { it.amountMinor } -
        entries.filter { it.type == InvestmentEntryType.ASSET_SALE }.sumOf { it.basisMinor }).coerceAtLeast(0)
    val liabilities = (entries.filter { it.type == InvestmentEntryType.BUSINESS_LOAN_RECEIVED }.sumOf { it.amountMinor } -
        entries.filter { it.type == InvestmentEntryType.BUSINESS_LOAN_PAYMENT }.sumOf { it.principalMinor }).coerceAtLeast(0)
    val cash = investmentAccountBalances(state, investment.id).values.sum()
    val latestValuation = state.investmentValuations
        .filter { it.investmentId == investment.id && it.epochDay <= asOf.toEpochDay() }
        .maxByOrNull { it.epochDay }
    val derived = if (investment.kind == InvestmentKind.STARTUP) {
        // Cost basis is already this user's capital. Apply ownership only to whole-company profit,
        // then remove distributions already paid to this user. This avoids multiplying the user's
        // own contribution by their ownership percentage a second time.
        val ownersProfit = if (investment.ledgerScope == BusinessLedgerScope.WHOLE_COMPANY) profit * investment.ownershipBps / 10_000L else profit
        (basis + ownersProfit - dividends).coerceAtLeast(0)
    } else basis
    val currentValue = latestValuation?.let { valuation ->
        val entriesAtValuation = entries.filter { it.epochDay <= valuation.epochDay }
        val basisAtValuation = (
            entriesAtValuation.filter { it.type == InvestmentEntryType.CONTRIBUTION }.sumOf { it.amountMinor } -
                entriesAtValuation.filter { it.type in setOf(InvestmentEntryType.INVESTMENT_SALE, InvestmentEntryType.CAPITAL_RETURN) }.sumOf { it.basisMinor }
            ).coerceAtLeast(0)
        val later = entries.filter { it.epochDay > valuation.epochDay }
        val laterContributions = later.filter { it.type == InvestmentEntryType.CONTRIBUTION }.sumOf { it.amountMinor }
        val laterDisposedBasis = later.filter { it.type in setOf(InvestmentEntryType.INVESTMENT_SALE, InvestmentEntryType.CAPITAL_RETURN) }.sumOf { it.basisMinor }
        val valuedHoldingLeft = (basisAtValuation - laterDisposedBasis).coerceAtLeast(0)
        val adjustedValuation = if (basisAtValuation == 0L) 0L else BigInteger.valueOf(valuation.valueMinor)
            .multiply(BigInteger.valueOf(valuedHoldingLeft))
            .divide(BigInteger.valueOf(basisAtValuation))
            // The ratio is bounded by the validated non-negative valuation, so this conversion
            // cannot overflow and remains available on every supported Android API level.
            .toLong()
        adjustedValuation + laterContributions
    } ?: derived
    return InvestmentSummary(
        investment, basis, currentValue, currentValue - basis, realized, payouts, cash, profit, assets, liabilities,
        contributed + fees, distributions, ownerSalary
    )
}

fun investmentSummaries(state: FinanceState, asOf: LocalDate = LocalDate.now()): List<InvestmentSummary> =
    state.investments.map { investmentSummary(state, it, asOf) }

fun totalInvestmentUnrealizedGain(state: FinanceState, asOf: LocalDate = LocalDate.now()): Long =
    investmentSummaries(state, asOf).sumOf { it.unrealizedGainMinor }

fun investmentCategoryTotals(state: FinanceState, investmentId: String, start: LocalDate, end: LocalDate): Map<String, Long> =
    state.investmentEntries.filter {
        it.investmentId == investmentId && it.type == InvestmentEntryType.OPERATING_EXPENSE &&
            it.epochDay in start.toEpochDay()..end.toEpochDay()
    }.groupBy { it.category.ifBlank { "Other" } }.mapValues { (_, values) -> values.sumOf { it.amountMinor } }

fun investmentCsv(state: FinanceState, investmentId: String, start: LocalDate, end: LocalDate): String = buildString {
    appendLine("date,type,category,amount_minor,basis_minor,principal_minor,personal_account,business_account,counterparty,note,attachments")
    state.investmentEntries.filter { it.investmentId == investmentId && it.epochDay in start.toEpochDay()..end.toEpochDay() }
        .sortedBy { it.epochDay }.forEach { entry ->
            fun cell(value: Any?): String = "\"${value?.toString().orEmpty().replace("\"", "\"\"")}\""
            appendLine(listOf(
                LocalDate.ofEpochDay(entry.epochDay), entry.type.name, entry.category, entry.amountMinor,
                entry.basisMinor, entry.principalMinor, entry.personalAccountId.orEmpty(), entry.investmentAccountId.orEmpty(),
                entry.counterparty, entry.note, entry.attachments.joinToString("; ") { it.fileName }
            ).joinToString(",") { cell(it) })
        }
}
