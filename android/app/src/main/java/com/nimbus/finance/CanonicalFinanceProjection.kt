package com.nimbus.finance

import com.nimbus.finance.data.AccountNature
import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.FinancialAccount
import com.nimbus.finance.data.FinancialAccountType
import com.nimbus.finance.domain.BusinessMoment
import com.nimbus.finance.domain.CanonicalId
import com.nimbus.finance.domain.CurrencyUnit
import com.nimbus.finance.domain.FinanceFact
import com.nimbus.finance.domain.FinanceFactReferences
import com.nimbus.finance.domain.FinanceFactType
import com.nimbus.finance.domain.ScopeRef
import com.nimbus.finance.domain.ScopeType
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Read-only bridge from the encrypted legacy aggregate to the canonical query model.
 * The projection is held only in memory and is rebuilt when the immutable state changes.
 */
class CanonicalFinanceProjection {
    private var cachedState: FinanceState? = null
    private var cachedFacts: List<FinanceFact> = emptyList()

    @Synchronized
    fun facts(state: FinanceState): List<FinanceFact> {
        if (cachedState === state) return cachedFacts
        val next = buildFacts(state)
        cachedState = state
        cachedFacts = next
        return next
    }

    private fun buildFacts(state: FinanceState): List<FinanceFact> {
        val currency = CurrencyUnit.ledger(state.currencyCode)
        val zoneId = ZoneId.systemDefault().id
        val allLines = reportLines(
            state,
            ReportQuery(LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31))
        )
        return allLines.map { line ->
            // Match by record ID, not by display name: a group or investment may be
            // named "Personal" or "Loans", like the scopes of other report lines.
            val group = if (line.id.startsWith("group:") || line.id.startsWith("settlement:")) {
                val groupId = line.id.substringAfter(':').substringBefore(':')
                state.groups.firstOrNull { it.id == groupId }
            } else null
            val investment = if (line.id.startsWith("investment:")) {
                val entryId = line.id.substringAfter("investment:")
                state.investmentEntries.firstOrNull { it.id == entryId }
                    ?.let { entry -> state.investments.firstOrNull { it.id == entry.investmentId } }
            } else null
            val sharedTitle = group?.expenses?.firstOrNull { line.id == "group:${group.id}:${it.id}" }?.title
            val scopeType = when {
                group != null -> ScopeType.GROUP
                investment != null -> ScopeType.BUSINESS
                else -> ScopeType.PERSONAL
            }
            val scopeId = canonicalId("scope:${scopeType.name}", group?.id ?: investment?.id ?: "owner")
            val bookId = canonicalId("book:${scopeType.name}", group?.id ?: investment?.id ?: "personal")
            val account = resolveAccount(state, line.accountOrPayer)
            val relatedAccounts = if (line.type == ReportLineType.TRANSFER) {
                state.financialAccounts.filter { candidate -> line.accountOrPayer.contains(candidate.name, ignoreCase = true) }
            } else emptyList()
            val category = state.categories.firstOrNull { it.name.equals(line.category, ignoreCase = true) }
            val sourceTransaction = line.parentTransactionId?.let { id -> state.transactions.firstOrNull { it.id == id } }
            val loanId = when {
                line.id.startsWith("loan-payment:") -> line.id.substringAfter("loan-payment:").let { paymentId ->
                    state.loanPayments.firstOrNull { it.id == paymentId }?.loanId
                }
                line.id.startsWith("loan-down-payment:") -> line.id.substringAfter("loan-down-payment:")
                line.id.startsWith("loan:") -> line.id.substringAfter("loan:").substringBefore(':')
                else -> null
            }
            val recordKey = evidenceKey(line)
            val factType = factType(line, scopeType, account, relatedAccounts)
            FinanceFact(
                id = canonicalId("fact", line.id),
                bookId = bookId,
                scope = ScopeRef(scopeType, scopeId),
                type = factType,
                moment = BusinessMoment(
                    epochDay = line.date.toEpochDay(),
                    minuteOfDay = line.minuteOfDay,
                    recordedAtEpochMillis = line.date.toEpochDay() * 86_400_000L,
                    zoneId = zoneId
                ),
                currency = currency,
                grossMinor = line.amountMinor,
                economicIncomeMinor = line.incomeImpactMinor,
                economicExpenseMinor = line.expenseImpactMinor,
                cashInMinor = line.cashInImpactMinor,
                cashOutMinor = line.cashOutImpactMinor,
                accountDeltaMinor = accountDelta(line, account),
                title = (sharedTitle ?: line.lineItemDescription.ifBlank { line.category }).take(160),
                merchantOrCounterparty = line.accountOrPayer.take(160),
                categoryLabel = line.category.take(80),
                accountLabel = account?.name.orEmpty().take(120),
                references = FinanceFactReferences(
                    accountId = account?.let { canonicalId("account", it.id) },
                    relatedAccountIds = relatedAccounts.mapTo(linkedSetOf()) { canonicalId("account", it.id) },
                    categoryId = category?.let { canonicalId("category", it.id) },
                    transactionId = line.parentTransactionId?.let { canonicalId("transaction", it) },
                    loanId = loanId?.let { canonicalId("loan", it) },
                    creditCardAccountId = (account?.takeIf { it.type == FinancialAccountType.CREDIT_CARD }
                        ?: relatedAccounts.firstOrNull { it.type == FinancialAccountType.CREDIT_CARD })
                        ?.let { canonicalId("account", it.id) },
                    investmentId = investment?.let { canonicalId("investment", it.id) },
                    groupId = group?.let { canonicalId("group", it.id) },
                    scheduleId = sourceTransaction?.scheduledPaymentId?.let { canonicalId("schedule", it) }
                ),
                tags = setOf(line.scope, line.type.name, factType.name).filter { it.isNotBlank() }.toSet(),
                // Notes are searchable inside Finance but are never serialized to the model.
                searchableTerms = setOf(line.note, line.paymentMethod, line.scope).filter { it.isNotBlank() }.map { it.take(120) }.toSet(),
                evidenceRecordIds = listOf(canonicalId("record", recordKey))
            )
        }
    }

    private fun evidenceKey(line: ReportLine): String = line.parentTransactionId?.let { "transaction:$it" }
        ?: when {
            line.id.startsWith("personal:") -> line.id.substringBefore(":item:")
            line.id.startsWith("loan-down-payment:") -> "loan:${line.id.substringAfter("loan-down-payment:")}"
            else -> line.id
        }

    private fun resolveAccount(state: FinanceState, text: String): FinancialAccount? =
        state.financialAccounts.firstOrNull { it.id == text }
            ?: state.financialAccounts.firstOrNull { account -> text.contains(account.name, ignoreCase = true) }

    private fun factType(
        line: ReportLine,
        scopeType: ScopeType,
        account: FinancialAccount?,
        relatedAccounts: List<FinancialAccount>
    ): FinanceFactType = when (line.type) {
        ReportLineType.EXPENSE -> when {
            scopeType == ScopeType.GROUP -> FinanceFactType.SHARED_EXPENSE
            account?.type == FinancialAccountType.CREDIT_CARD -> FinanceFactType.CREDIT_CARD_PURCHASE
            else -> FinanceFactType.PERSONAL_EXPENSE
        }
        ReportLineType.INCOME -> if (scopeType == ScopeType.GROUP) FinanceFactType.SHARED_INCOME else FinanceFactType.PERSONAL_INCOME
        ReportLineType.SETTLEMENT -> FinanceFactType.GROUP_SETTLEMENT
        ReportLineType.TRANSFER -> if (relatedAccounts.any { it.type == FinancialAccountType.CREDIT_CARD }) {
            FinanceFactType.CREDIT_CARD_PAYMENT
        } else FinanceFactType.TRANSFER
        ReportLineType.LOAN_STARTED -> FinanceFactType.LOAN_STARTED
        ReportLineType.LOAN_PAYMENT -> FinanceFactType.LOAN_PAYMENT
        ReportLineType.INVESTMENT -> when {
            line.category.contains("contribut", true) -> FinanceFactType.INVESTMENT_CONTRIBUTION
            line.incomeImpactMinor > 0 || line.cashInImpactMinor > 0 -> FinanceFactType.INVESTMENT_DISTRIBUTION
            else -> FinanceFactType.BUSINESS_EXPENSE
        }
    }

    private fun accountDelta(line: ReportLine, account: FinancialAccount?): Long {
        account ?: return 0L
        return when (line.type) {
            ReportLineType.EXPENSE -> if (account.nature == AccountNature.ASSET) -line.amountMinor else line.amountMinor
            ReportLineType.INCOME -> if (account.nature == AccountNature.ASSET) line.amountMinor else -line.amountMinor
            else -> line.cashInImpactMinor - line.cashOutImpactMinor
        }
    }
}

internal fun canonicalId(namespace: String, raw: String): CanonicalId {
    val existing = runCatching { UUID.fromString(raw) }.getOrNull()
    return CanonicalId((existing ?: UUID.nameUUIDFromBytes("$namespace:$raw".toByteArray(StandardCharsets.UTF_8))).toString())
}
