package com.nimbus.finance

import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.LoanDirection
import com.nimbus.finance.data.TransactionType
import com.nimbus.finance.data.LoanPurpose
import com.nimbus.finance.data.AccountLiquidity
import com.nimbus.finance.data.AccountNature
import com.nimbus.finance.data.accountName
import java.time.LocalDate

enum class ReportScopeType { ALL, PERSONAL, SHARED_GROUP, EXPENSE_SET }
enum class ReportMeasure { ECONOMIC, CASH_FLOW }

data class ReportQuery(
    val start: LocalDate,
    val endInclusive: LocalDate,
    val scopeType: ReportScopeType = ReportScopeType.ALL,
    val scopeId: String? = null,
    val category: String? = null,
    val measure: ReportMeasure = ReportMeasure.ECONOMIC
)

enum class ReportLineType { EXPENSE, INCOME, SETTLEMENT, TRANSFER, LOAN_STARTED, LOAN_PAYMENT, INVESTMENT }

data class ReportLine(
    val id: String,
    val date: LocalDate,
    val scope: String,
    val type: ReportLineType,
    val category: String,
    val accountOrPayer: String,
    val amountMinor: Long,
    val incomeImpactMinor: Long = 0,
    val expenseImpactMinor: Long = 0,
    /** Home Spent excludes report-only losses such as a realised investment loss. */
    val spendingImpactMinor: Long = expenseImpactMinor,
    /** External movement into/out of liquid asset accounts; internal transfers stay zero. */
    val cashInImpactMinor: Long = 0,
    val cashOutImpactMinor: Long = 0,
    val cashFlowCategory: String = category,
    val note: String,
    val attachmentNames: List<String> = emptyList(),
    val minuteOfDay: Int? = null,
    val paymentMethod: String = "",
    val parentTransactionId: String? = null,
    val lineItemDescription: String = ""
)

fun ReportLine.categoryFor(measure: ReportMeasure): String = if (measure == ReportMeasure.CASH_FLOW) cashFlowCategory else category
fun ReportLine.inflowFor(measure: ReportMeasure): Long = if (measure == ReportMeasure.CASH_FLOW) cashInImpactMinor else incomeImpactMinor
fun ReportLine.outflowFor(measure: ReportMeasure): Long = if (measure == ReportMeasure.CASH_FLOW) cashOutImpactMinor else expenseImpactMinor

fun reportLines(state: FinanceState, query: ReportQuery): List<ReportLine> = buildList {
    fun inRange(epochDay: Long): Boolean {
        val date = LocalDate.ofEpochDay(epochDay)
        return !date.isBefore(query.start) && !date.isAfter(query.endInclusive)
    }
    fun account(reference: String) = state.financialAccounts.firstOrNull { it.id == reference }
        ?: state.financialAccounts.firstOrNull { it.name.equals(reference, ignoreCase = true) }
    fun isLiquidAsset(reference: String): Boolean {
        val item = account(reference)
        return (item?.nature ?: AccountNature.ASSET) == AccountNature.ASSET &&
            (item?.liquidity ?: AccountLiquidity.LIQUID) == AccountLiquidity.LIQUID
    }

    if (query.scopeType in setOf(ReportScopeType.ALL, ReportScopeType.PERSONAL, ReportScopeType.EXPENSE_SET)) {
        state.transactions.filter { item ->
            inRange(item.epochDay) && when (query.scopeType) {
                ReportScopeType.EXPENSE_SET -> item.expenseSetId == query.scopeId
                ReportScopeType.PERSONAL -> item.expenseSetId == null
                else -> true
            }
        }.forEach { item ->
            val setName = item.expenseSetId?.let { id -> state.expenseSets.firstOrNull { it.id == id }?.name }
            val allocations = item.lineItems.takeIf { lines ->
                lines.isNotEmpty() && lines.all { it.amountMinor > 0 } && lines.sumOf { it.amountMinor } == item.amountMinor
            }
            if (allocations == null) add(
                ReportLine(
                    id = "personal:${item.id}", date = LocalDate.ofEpochDay(item.epochDay), scope = setName ?: "Personal",
                    type = if (item.type == TransactionType.EXPENSE) ReportLineType.EXPENSE else ReportLineType.INCOME,
                    category = item.category, accountOrPayer = state.accountName(item.account), amountMinor = item.amountMinor,
                    incomeImpactMinor = if (item.type == TransactionType.INCOME) item.amountMinor else 0,
                    expenseImpactMinor = if (item.type == TransactionType.EXPENSE) item.amountMinor else 0,
                    cashInImpactMinor = if (item.type == TransactionType.INCOME && isLiquidAsset(item.account)) item.amountMinor else 0,
                    cashOutImpactMinor = if (item.type == TransactionType.EXPENSE && isLiquidAsset(item.account)) item.amountMinor else 0,
                    note = item.note, attachmentNames = item.attachments.map { it.fileName }, minuteOfDay = item.minuteOfDay,
                    paymentMethod = item.paymentMethod, parentTransactionId = item.id
                )
            ) else allocations.forEachIndexed { index, line ->
                add(
                    ReportLine(
                        id = "personal:${item.id}:item:${line.id}",
                        date = LocalDate.ofEpochDay(item.epochDay),
                        scope = setName ?: "Personal",
                        type = if (item.type == TransactionType.EXPENSE) ReportLineType.EXPENSE else ReportLineType.INCOME,
                        category = line.category,
                        accountOrPayer = state.accountName(item.account),
                        amountMinor = line.amountMinor,
                        incomeImpactMinor = if (item.type == TransactionType.INCOME) line.amountMinor else 0,
                        expenseImpactMinor = if (item.type == TransactionType.EXPENSE) line.amountMinor else 0,
                        cashInImpactMinor = if (item.type == TransactionType.INCOME && isLiquidAsset(item.account)) line.amountMinor else 0,
                        cashOutImpactMinor = if (item.type == TransactionType.EXPENSE && isLiquidAsset(item.account)) line.amountMinor else 0,
                        note = "${item.note.ifBlank { item.category }} • ${line.description}",
                        attachmentNames = if (index == 0) item.attachments.map { it.fileName } else emptyList(),
                        minuteOfDay = item.minuteOfDay, paymentMethod = item.paymentMethod,
                        parentTransactionId = item.id, lineItemDescription = line.description
                    )
                )
            }
        }
        if (query.scopeType != ReportScopeType.EXPENSE_SET) {
            state.investmentEntries.filter { inRange(it.epochDay) }.forEach { entry ->
                val investment = state.investments.firstOrNull { it.id == entry.investmentId } ?: return@forEach
                val realised = when (entry.type) {
                    com.nimbus.finance.data.InvestmentEntryType.INVESTMENT_SALE -> entry.amountMinor - entry.basisMinor
                    com.nimbus.finance.data.InvestmentEntryType.CAPITAL_RETURN -> entry.amountMinor - entry.basisMinor
                    else -> 0L
                }
                val income = when (entry.type) {
                    com.nimbus.finance.data.InvestmentEntryType.DIVIDEND,
                    com.nimbus.finance.data.InvestmentEntryType.OWNER_SALARY -> entry.amountMinor
                    else -> realised.coerceAtLeast(0)
                }
                val expense = when (entry.type) {
                    com.nimbus.finance.data.InvestmentEntryType.INVESTMENT_FEE -> entry.amountMinor
                    else -> (-realised).coerceAtLeast(0)
                }
                val personalCash = entry.personalAccountId?.takeIf(::isLiquidAsset)?.let { investmentPersonalCashImpact(entry) } ?: 0L
                if (income != 0L || expense != 0L || entry.type == com.nimbus.finance.data.InvestmentEntryType.CONTRIBUTION) add(
                    ReportLine(
                        id = "investment:${entry.id}", date = LocalDate.ofEpochDay(entry.epochDay), scope = investment.name,
                        type = ReportLineType.INVESTMENT, category = entry.type.label,
                        accountOrPayer = entry.personalAccountId?.let(state::accountName).orEmpty(), amountMinor = entry.amountMinor,
                        incomeImpactMinor = income, expenseImpactMinor = expense,
                        spendingImpactMinor = if (entry.type == com.nimbus.finance.data.InvestmentEntryType.INVESTMENT_FEE) entry.amountMinor else 0,
                        cashInImpactMinor = personalCash.coerceAtLeast(0L),
                        cashOutImpactMinor = (-personalCash).coerceAtLeast(0L),
                        note = entry.note, attachmentNames = entry.attachments.map { it.fileName }
                    )
                )
            }
            state.transfers.filter { inRange(it.epochDay) }.forEach { transfer ->
                val fromLiquid = isLiquidAsset(transfer.fromAccount)
                val toLiquid = isLiquidAsset(transfer.toAccount)
                add(
                    ReportLine(
                        id = "transfer:${transfer.id}", date = LocalDate.ofEpochDay(transfer.epochDay), scope = "Personal",
                        type = ReportLineType.TRANSFER, category = "Transfer", accountOrPayer = "${state.accountName(transfer.fromAccount)} → ${state.accountName(transfer.toAccount)}",
                        amountMinor = transfer.amountMinor,
                        cashInImpactMinor = if (!fromLiquid && toLiquid) transfer.amountMinor else 0,
                        cashOutImpactMinor = if (fromLiquid && !toLiquid) transfer.amountMinor else 0,
                        cashFlowCategory = when {
                            fromLiquid && !toLiquid -> "Transfer from available cash"
                            !fromLiquid && toLiquid -> "Transfer into available cash"
                            else -> "Internal transfer"
                        },
                        note = transfer.note
                    )
                )
            }
            state.loans.filter { inRange(it.startEpochDay) }.forEach { loan ->
                val initialCash = loan.initialAccountChangeMinor.takeIf { isLiquidAsset(loan.account) } ?: 0L
                add(
                    ReportLine(
                        id = "loan:${loan.id}", date = LocalDate.ofEpochDay(loan.startEpochDay), scope = "Loans",
                        type = ReportLineType.LOAN_STARTED,
                        category = if (loan.purpose == LoanPurpose.CASH) {
                            if (loan.direction == LoanDirection.BORROWED) "Borrowed principal" else "Lent principal"
                        } else loan.purpose.label,
                        accountOrPayer = "${state.accountName(loan.account)} • ${loan.counterparty}", amountMinor = loan.principalMinor,
                        cashInImpactMinor = initialCash.coerceAtLeast(0L),
                        cashOutImpactMinor = (-initialCash).coerceAtLeast(0L),
                        cashFlowCategory = when {
                            initialCash > 0L && loan.direction == LoanDirection.BORROWED -> "Loan proceeds"
                            initialCash < 0L && loan.direction == LoanDirection.LENT -> "Principal lent"
                            initialCash < 0L -> "${loan.purpose.label} initial payment"
                            else -> "Loan setup"
                        },
                        note = if (loan.purpose == LoanPurpose.CASH) "Principal only; not income or spending. ${loan.note}".trim()
                        else "Financed principal became debt and was not added as cash. ${loan.note}".trim()
                    )
                )
                if (loan.purpose != LoanPurpose.CASH && loan.downPaymentMinor > 0 && loan.initialAccountChangeMinor < 0) {
                    add(
                        ReportLine(
                            id = "loan-down-payment:${loan.id}", date = LocalDate.ofEpochDay(loan.startEpochDay), scope = "Loans",
                            type = ReportLineType.EXPENSE, category = "${loan.purpose.label} down payment",
                            accountOrPayer = "${state.accountName(loan.account)} • ${loan.counterparty}", amountMinor = loan.downPaymentMinor,
                            expenseImpactMinor = loan.downPaymentMinor,
                            note = "Initial payment recorded when this financed purchase was added."
                        )
                    )
                }
            }
            state.loanPayments.filter { inRange(it.epochDay) }.forEach { payment ->
                val loan = state.loans.firstOrNull { it.id == payment.loanId } ?: return@forEach
                add(
                    ReportLine(
                        id = "loan-payment:${payment.id}", date = LocalDate.ofEpochDay(payment.epochDay), scope = "Loans",
                        type = ReportLineType.LOAN_PAYMENT,
                        category = if (loan.direction == LoanDirection.BORROWED) "Loan interest" else "Interest received",
                        accountOrPayer = "${state.accountName(payment.account)} • ${loan.counterparty}", amountMinor = payment.amountMinor,
                        incomeImpactMinor = if (loan.direction == LoanDirection.LENT) payment.interestMinor else 0,
                        expenseImpactMinor = if (loan.direction == LoanDirection.BORROWED) payment.interestMinor else 0,
                        cashInImpactMinor = if (payment.affectsCashBalance && loan.direction == LoanDirection.LENT && isLiquidAsset(payment.account)) payment.amountMinor else 0,
                        cashOutImpactMinor = if (payment.affectsCashBalance && loan.direction == LoanDirection.BORROWED && isLiquidAsset(payment.account)) payment.amountMinor else 0,
                        cashFlowCategory = if (loan.direction == LoanDirection.BORROWED) "Loan repayment" else "Loan repayment received",
                        note = "Principal ${minorDecimal(payment.principalMinor)} • Interest ${minorDecimal(payment.interestMinor)}${payment.note.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()}",
                        lineItemDescription = "Principal ${minorDecimal(payment.principalMinor)} • Interest ${minorDecimal(payment.interestMinor)}"
                    )
                )
            }
        }
    }

    if (query.scopeType in setOf(ReportScopeType.ALL, ReportScopeType.SHARED_GROUP)) {
        state.groups.filter { query.scopeType == ReportScopeType.ALL || it.id == query.scopeId }.forEach { group ->
            val ownerUserId = group.memberAccounts.firstOrNull { it.displayName == state.ownerName }?.userId
            group.expenses.filter { inRange(it.epochDay) }.forEach { entry ->
                val include = query.scopeType == ReportScopeType.SHARED_GROUP || state.ownerName in entry.participants
                if (include) {
                    val reportAmount = if (query.scopeType == ReportScopeType.SHARED_GROUP) entry.amountMinor else sharedEntryShare(entry, state.ownerName, group)
                    val ownerPaid = entry.paidByUserId?.let { it == ownerUserId } ?: (entry.paidBy == state.ownerName)
                    val cashAmount = when {
                        query.scopeType == ReportScopeType.SHARED_GROUP -> entry.amountMinor
                        ownerPaid -> entry.amountMinor
                        else -> 0L
                    }
                    add(
                        ReportLine(
                            id = "group:${group.id}:${entry.id}", date = LocalDate.ofEpochDay(entry.epochDay), scope = group.name,
                            type = if (entry.type == TransactionType.EXPENSE) ReportLineType.EXPENSE else ReportLineType.INCOME,
                            category = entry.category, accountOrPayer = "${state.accountName(entry.account)} • ${entry.paidBy}", amountMinor = reportAmount,
                            incomeImpactMinor = if (entry.type == TransactionType.INCOME) reportAmount else 0,
                            expenseImpactMinor = if (entry.type == TransactionType.EXPENSE) reportAmount else 0,
                            cashInImpactMinor = if (entry.type == TransactionType.INCOME && cashAmount > 0L && isLiquidAsset(entry.account)) cashAmount else 0,
                            cashOutImpactMinor = if (entry.type == TransactionType.EXPENSE && cashAmount > 0L && isLiquidAsset(entry.account)) cashAmount else 0,
                            cashFlowCategory = if (entry.type == TransactionType.EXPENSE) "Shared payment" else "Shared income received",
                            note = entry.note, attachmentNames = entry.attachments.map { it.fileName }
                        )
                    )
                }
            }
            group.settlements.filter { inRange(it.epochDay) }.forEach { settlement ->
                if (query.scopeType == ReportScopeType.SHARED_GROUP || state.ownerName in setOf(settlement.from, settlement.to)) {
                    val ownerSent = settlement.fromUserId?.let { it == ownerUserId } ?: (settlement.from == state.ownerName)
                    val ownerReceived = settlement.toUserId?.let { it == ownerUserId } ?: (settlement.to == state.ownerName)
                    val liquid = isLiquidAsset(settlementAccountId(state, settlement))
                    add(
                        ReportLine(
                            id = "settlement:${group.id}:${settlement.id}", date = LocalDate.ofEpochDay(settlement.epochDay), scope = group.name,
                            type = ReportLineType.SETTLEMENT, category = "Settlement", accountOrPayer = "${settlement.from} → ${settlement.to}",
                            amountMinor = settlement.amountMinor,
                            cashInImpactMinor = if (query.scopeType == ReportScopeType.ALL && ownerReceived && liquid) settlement.amountMinor else 0,
                            cashOutImpactMinor = if (query.scopeType == ReportScopeType.ALL && ownerSent && liquid) settlement.amountMinor else 0,
                            cashFlowCategory = when {
                                query.scopeType == ReportScopeType.SHARED_GROUP -> "Internal settlement"
                                ownerReceived -> "Settlement received"
                                else -> "Settlement paid"
                            },
                            note = ""
                        )
                    )
                }
            }
        }
    }
}.asSequence()
    .filter { line -> query.category.isNullOrBlank() || line.categoryFor(query.measure).equals(query.category, ignoreCase = true) }
    .sortedWith(compareBy<ReportLine> { it.date }.thenBy { it.id })
    .toList()

fun reportCsv(lines: List<ReportLine>, currencyCode: String): String = buildString {
    appendLine("date,time,scope,type,category,cash_flow_category,account_or_payer,parent_transaction_id,line_item,cash_amount_minor,income_impact_minor,expense_impact_minor,spending_impact_minor,cash_in_impact_minor,cash_out_impact_minor,currency,payment_method,note,attachments")
    lines.forEach { line ->
        appendLine(
            listOf(
                line.date.toString(), line.minuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty(), line.scope, line.type.name, line.category, line.cashFlowCategory, line.accountOrPayer,
                line.parentTransactionId.orEmpty(), line.lineItemDescription,
                line.amountMinor.toString(), line.incomeImpactMinor.toString(), line.expenseImpactMinor.toString(), line.spendingImpactMinor.toString(),
                line.cashInImpactMinor.toString(), line.cashOutImpactMinor.toString(),
                currencyCode, line.paymentMethod, line.note, line.attachmentNames.joinToString("; ")
            ).joinToString(",") { csvCell(it) }
        )
    }
}

private fun minorDecimal(minor: Long): String = java.math.BigDecimal.valueOf(minor, 2).setScale(2).toPlainString()
private fun csvCell(value: String): String = "\"${value.replace("\"", "\"\"")}\""
