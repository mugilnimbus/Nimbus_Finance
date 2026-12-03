package com.nimbus.finance

import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.DEFAULT_BANK_ACCOUNT_ID
import com.nimbus.finance.data.FriendGroup
import com.nimbus.finance.data.Loan
import com.nimbus.finance.data.LoanDirection
import com.nimbus.finance.data.SharedExpense
import com.nimbus.finance.data.TransactionType
import com.nimbus.finance.data.AccountNature
import com.nimbus.finance.data.AccountLiquidity
import com.nimbus.finance.data.accountName
import java.time.LocalDate

enum class FinanceActivityKind {
    PERSONAL_EXPENSE, PERSONAL_INCOME, GROUP_EXPENSE, GROUP_INCOME, GROUP_SETTLEMENT, TRANSFER,
    LOAN_STARTED, LOAN_PAYMENT, INVESTMENT
}

data class FinanceActivity(
    val id: String,
    val epochDay: Long,
    val kind: FinanceActivityKind,
    val title: String,
    val subtitle: String,
    val signedAmountMinor: Long,
    val searchableText: String,
    val personalTransactionId: String? = null,
    val sharedGroupId: String? = null,
    val sharedEntryId: String? = null,
    val settlementId: String? = null,
    val transferId: String? = null,
    val loanId: String? = null,
    val loanPaymentId: String? = null,
    val investmentId: String? = null,
    val investmentEntryId: String? = null
)

fun personalLedgerBalance(state: FinanceState): Long = state.transactions.sumOf {
    if (it.type == TransactionType.INCOME) it.amountMinor else -it.amountMinor
}

/** Cash actually paid or received by this profile through shared groups. */
fun groupCashBalance(state: FinanceState): Long = state.groups.sumOf { group ->
    group.expenses.sumOf { entry ->
        if (entry.paidBy != state.ownerName) 0L
        else if (entry.type == TransactionType.INCOME) entry.amountMinor else -entry.amountMinor
    } + group.settlements.sumOf { settlement ->
        when (state.ownerName) {
            settlement.from -> -settlement.amountMinor
            settlement.to -> settlement.amountMinor
            else -> 0L
        }
    }
}

fun totalGroupPosition(state: FinanceState): Long = state.groups.sumOf { group ->
    groupBalances(group)[state.ownerName] ?: 0L
}

fun totalGroupReceivables(state: FinanceState): Long = state.groups.sumOf { group ->
    (groupBalances(group)[state.ownerName] ?: 0L).coerceAtLeast(0L)
}

fun totalGroupPayables(state: FinanceState): Long = state.groups.sumOf { group ->
    (-(groupBalances(group)[state.ownerName] ?: 0L)).coerceAtLeast(0L)
}

/** Available money is the current balance of liquid asset accounts only. */
fun loanCashBalance(state: FinanceState): Long {
    val receivedOrGiven = state.loans.sumOf { it.initialAccountChangeMinor }
    val repayments = state.loanPayments.filter { it.affectsCashBalance }.sumOf { payment ->
        val loan = state.loans.firstOrNull { it.id == payment.loanId } ?: return@sumOf 0L
        if (loan.direction == LoanDirection.BORROWED) -payment.amountMinor else payment.amountMinor
    }
    return receivedOrGiven + repayments
}

fun loanOutstanding(loan: Loan, state: FinanceState): Long = loanOutstandingPrincipal(loan, state)

fun totalLoanLiabilities(state: FinanceState, asOf: LocalDate = LocalDate.now()): Long =
    state.loans.filter { it.direction == LoanDirection.BORROWED }.sumOf { loanBalanceWithAccruedInterest(it, state, asOf) }

fun totalLoanReceivables(state: FinanceState, asOf: LocalDate = LocalDate.now()): Long =
    state.loans.filter { it.direction == LoanDirection.LENT }.sumOf { loanBalanceWithAccruedInterest(it, state, asOf) }

/** Cash available now. Group receivables and outstanding loan principal are shown separately. */
fun overallBalance(state: FinanceState): Long {
    val balances = accountBalances(state)
    return state.financialAccounts.filter { it.nature == AccountNature.ASSET && it.liquidity == AccountLiquidity.LIQUID }
        .sumOf { balances[it.id] ?: 0L }
}

/** Assets minus liabilities, including group balances and outstanding private loans. */
fun netPosition(state: FinanceState, asOf: LocalDate = LocalDate.now()): Long {
    val balances = accountBalances(state, asOf)
    val accountPosition = state.financialAccounts.sumOf { account ->
        val balance = balances[account.id] ?: 0L
        if (account.nature == AccountNature.ASSET) balance else -balance
    }
    return accountPosition + totalGroupPosition(state) + totalLoanReceivables(state, asOf) -
        totalLoanLiabilities(state, asOf) + investmentSummaries(state, asOf).sumOf { it.currentValueMinor }
}

/**
 * Home's Personal figure follows the product definition: lifetime earned income
 * minus the user's own spending share, plus lending receivables, minus borrowing
 * liabilities. Loan principal cash remains in Overall and is not counted here as
 * newly earned wealth.
 */
fun personalNetWorth(state: FinanceState, asOf: LocalDate = LocalDate.now()): Long {
    fun afterOpening(accountReference: String?, epochDay: Long): Boolean {
        if (accountReference == null) return true
        val account = state.financialAccounts.firstOrNull { it.id == accountReference || it.name.equals(accountReference, true) }
        return account?.openingEpochDay?.let { epochDay >= it } ?: true
    }
    val reportState = state.copy(
        transactions = state.transactions.filter { afterOpening(it.account, it.epochDay) },
        loanPayments = state.loanPayments.filter { afterOpening(it.account, it.epochDay) },
        loans = state.loans.filter { afterOpening(it.account, it.startEpochDay) },
        investmentEntries = state.investmentEntries.filter { afterOpening(it.personalAccountId, it.epochDay) }
    )
    val lifetime = reportLines(reportState, ReportQuery(LocalDate.of(1900, 1, 1), asOf))
    val openingPosition = state.financialAccounts.sumOf { account ->
        if (account.nature == AccountNature.ASSET) account.openingBalanceMinor else -account.openingBalanceMinor
    }
    return openingPosition + lifetime.sumOf { it.incomeImpactMinor - it.expenseImpactMinor } +
        totalLoanReceivables(state, asOf) - totalLoanLiabilities(state, asOf) + totalInvestmentUnrealizedGain(state, asOf)
}

/** Money other people or organisations owe this user, without offsetting their separate debts. */
fun amountOwedToUser(state: FinanceState, asOf: LocalDate = LocalDate.now()): Long =
    totalGroupReceivables(state) + totalLoanReceivables(state, asOf)

/** Gross debits posted to user-owned asset accounts in a period. This is a
 * bank/account-flow number, not consumption spending: it intentionally includes
 * transfers, principal repayments, lending, and investment contributions. */
fun accountOutflowMinor(state: FinanceState, start: LocalDate, endInclusive: LocalDate): Long {
    fun inRange(epochDay: Long) = epochDay in start.toEpochDay()..endInclusive.toEpochDay()
    fun account(reference: String) = state.financialAccounts.firstOrNull { it.id == reference }
        ?: state.financialAccounts.firstOrNull { it.name.equals(reference, true) }
    fun isAsset(reference: String) = (account(reference)?.nature ?: AccountNature.ASSET) == AccountNature.ASSET
    var total = state.transactions.filter { inRange(it.epochDay) && it.type == TransactionType.EXPENSE && isAsset(it.account) }
        .sumOf { it.amountMinor }
    total += state.transfers.filter { inRange(it.epochDay) && isAsset(it.fromAccount) }.sumOf { it.amountMinor }
    state.groups.forEach { group ->
        val ownerUserId = group.memberAccounts.firstOrNull { it.displayName == state.ownerName }?.userId
        total += group.expenses.filter { entry ->
            inRange(entry.epochDay) && entry.type == TransactionType.EXPENSE && isAsset(entry.account) &&
                (entry.paidByUserId?.let { it == ownerUserId } ?: (entry.paidBy == state.ownerName))
        }.sumOf { it.amountMinor }
        total += group.settlements.filter { settlement ->
            inRange(settlement.epochDay) && (settlement.fromUserId?.let { it == ownerUserId } ?: (settlement.from == state.ownerName))
        }.sumOf { it.amountMinor }
    }
    total += state.loans.filter { inRange(it.startEpochDay) && it.initialAccountChangeMinor < 0 && isAsset(it.account) }
        .sumOf { -it.initialAccountChangeMinor }
    total += state.loanPayments.filter { payment ->
        inRange(payment.epochDay) && payment.affectsCashBalance && isAsset(payment.account) &&
            state.loans.firstOrNull { it.id == payment.loanId }?.direction == LoanDirection.BORROWED
    }.sumOf { it.amountMinor }
    total += state.investmentEntries.filter { entry ->
        inRange(entry.epochDay) && entry.personalAccountId?.let(::isAsset) == true && investmentPersonalCashImpact(entry) < 0
    }.sumOf { -investmentPersonalCashImpact(it) }
    return total
}

/**
 * External cash paid from owned asset accounts during a planning cycle.
 * Asset-to-asset transfers are deliberately removed: they change where money is
 * held but do not increase the cash the user needed for the cycle. Transfers
 * from an asset to a liability remain included because they consume available
 * cash to repay an amount owed.
 */
fun cashRequirementPaidMinor(state: FinanceState, start: LocalDate, endInclusive: LocalDate): Long {
    fun accountNature(reference: String) = state.financialAccounts.firstOrNull { it.id == reference }?.nature
        ?: state.financialAccounts.firstOrNull { it.name.equals(reference, true) }?.nature
        ?: AccountNature.ASSET
    val internalAssetTransfers = state.transfers.filter { transfer ->
        transfer.epochDay in start.toEpochDay()..endInclusive.toEpochDay() &&
            accountNature(transfer.fromAccount) == AccountNature.ASSET &&
            accountNature(transfer.toAccount) == AccountNature.ASSET
    }.sumOf { it.amountMinor }
    return (accountOutflowMinor(state, start, endInclusive) - internalAssetTransfers).coerceAtLeast(0L)
}

fun accountBalances(state: FinanceState, asOf: LocalDate = LocalDate.now()): Map<String, Long> {
    val balances = linkedMapOf<String, Long>()
    state.financialAccounts.forEach { balances[it.id] = it.openingBalanceMinor }
    fun canonical(reference: String): String = state.financialAccounts.firstOrNull { it.id == reference }?.id
        ?: state.financialAccounts.firstOrNull { it.name.equals(reference, true) }?.id
        ?: reference
    fun applies(accountId: String, epochDay: Long): Boolean = epochDay <= asOf.toEpochDay() &&
        (state.financialAccounts.firstOrNull { it.id == canonical(accountId) }?.openingEpochDay?.let { epochDay >= it } ?: true)
    fun nature(accountId: String) = state.financialAccounts.firstOrNull { it.id == canonical(accountId) }?.nature ?: AccountNature.ASSET
    fun transactionChange(accountId: String, income: Boolean, amount: Long): Long = when (nature(accountId)) {
        AccountNature.ASSET -> if (income) amount else -amount
        AccountNature.LIABILITY -> if (income) -amount else amount
    }
    state.transactions.filter { applies(it.account, it.epochDay) }.forEach { item -> val id = canonical(item.account); balances[id] = balances.getOrDefault(id, 0L) + transactionChange(id, item.type == TransactionType.INCOME, item.amountMinor) }
    state.transfers.forEach { transfer ->
        val from = canonical(transfer.fromAccount); val to = canonical(transfer.toAccount)
        if (applies(from, transfer.epochDay)) balances[from] = balances.getOrDefault(from, 0L) + if (nature(from) == AccountNature.ASSET) -transfer.amountMinor else transfer.amountMinor
        if (applies(to, transfer.epochDay)) balances[to] = balances.getOrDefault(to, 0L) + if (nature(to) == AccountNature.ASSET) transfer.amountMinor else -transfer.amountMinor
    }
    state.groups.forEach { group ->
        val ownerUserId = group.memberAccounts.firstOrNull { it.displayName == state.ownerName }?.userId
        group.expenses.filter { entry -> (entry.paidByUserId?.let { it == ownerUserId } ?: (entry.paidBy == state.ownerName)) && applies(entry.account, entry.epochDay) }.forEach { entry ->
            val id = canonical(entry.account); balances[id] = balances.getOrDefault(id, 0L) + transactionChange(id, entry.type == TransactionType.INCOME, entry.amountMinor)
        }
        group.settlements.forEach { settlement ->
            val change = when {
                settlement.fromUserId?.let { it == ownerUserId } ?: (settlement.from == state.ownerName) -> -settlement.amountMinor
                settlement.toUserId?.let { it == ownerUserId } ?: (settlement.to == state.ownerName) -> settlement.amountMinor
                else -> 0L
            }
            if (change != 0L && applies(DEFAULT_BANK_ACCOUNT_ID, settlement.epochDay)) balances[DEFAULT_BANK_ACCOUNT_ID] = balances.getOrDefault(DEFAULT_BANK_ACCOUNT_ID, 0L) + change
        }
    }
    state.loans.forEach { loan ->
        if (!applies(loan.account, loan.startEpochDay)) return@forEach
        val change = loan.initialAccountChangeMinor
        val posted = if (change >= 0) transactionChange(loan.account, true, change) else transactionChange(loan.account, false, -change)
        val id = canonical(loan.account); balances[id] = balances.getOrDefault(id, 0L) + posted
    }
    state.loanPayments.filter { it.affectsCashBalance && applies(it.account, it.epochDay) }.forEach { payment ->
        val loan = state.loans.firstOrNull { it.id == payment.loanId } ?: return@forEach
        val change = transactionChange(payment.account, loan.direction != LoanDirection.BORROWED, payment.amountMinor)
        val id = canonical(payment.account); balances[id] = balances.getOrDefault(id, 0L) + change
    }
    state.investmentEntries.forEach { entry ->
        val account = entry.personalAccountId?.let(::canonical) ?: return@forEach
        if (!applies(account, entry.epochDay)) return@forEach
        val raw = investmentPersonalCashImpact(entry)
        val change = if (raw >= 0) transactionChange(account, true, raw) else transactionChange(account, false, -raw)
        if (change != 0L) balances[account] = balances.getOrDefault(account, 0L) + change
    }
    val aliases = buildList {
        state.transactions.forEach { add(it.account) }
        state.transfers.forEach { add(it.fromAccount); add(it.toAccount) }
        state.loans.forEach { add(it.account) }
        state.loanPayments.forEach { add(it.account) }
    }.distinct().filter { it != canonical(it) }
    aliases.forEach { balances[it] = balances[canonical(it)] ?: 0L }
    return balances.toList().sortedBy { it.first }.toMap()
}

private fun FriendGroup.currentName(cachedName: String, userId: String?): String =
    userId?.let { id -> memberAccounts.firstOrNull { it.userId == id }?.displayName } ?: cachedName

private fun FriendGroup.participantNames(entry: SharedExpense): List<String> =
    if (entry.participantUserIds.size == entry.participants.size) {
        entry.participants.indices.map { index -> currentName(entry.participants[index], entry.participantUserIds[index]) }
    } else entry.participants

fun sharedEntryShare(entry: SharedExpense, member: String, group: FriendGroup? = null): Long {
    val sorted = (group?.participantNames(entry) ?: entry.participants).sorted()
    val currentMember = group?.memberAccounts?.firstOrNull { it.displayName == member }?.displayName ?: member
    val index = sorted.indexOf(currentMember)
    if (index < 0 || sorted.isEmpty()) return 0L
    val base = entry.amountMinor / sorted.size
    val remainder = entry.amountMinor % sorted.size
    return base + if (index < remainder) 1L else 0L
}

fun financeActivity(state: FinanceState): List<FinanceActivity> = buildList {
    state.transactions.forEach { item ->
        val income = item.type == TransactionType.INCOME
        val setName = item.expenseSetId?.let { id -> state.expenseSets.firstOrNull { it.id == id }?.name }
        add(
            FinanceActivity(
                id = "personal:${item.id}",
                epochDay = item.epochDay,
                kind = if (income) FinanceActivityKind.PERSONAL_INCOME else FinanceActivityKind.PERSONAL_EXPENSE,
                title = item.note.ifBlank { item.category },
                subtitle = listOfNotNull(setName, item.category, state.accountName(item.account), item.lineItems.takeIf { it.isNotEmpty() }?.let { "${it.size} items" }).joinToString(" • "),
                signedAmountMinor = if (income) item.amountMinor else -item.amountMinor,
                searchableText = "${item.note} ${item.category} ${state.accountName(item.account)} ${setName.orEmpty()} ${item.attachments.joinToString { it.fileName }} ${item.lineItems.joinToString { "${it.description} ${it.category}" }}",
                personalTransactionId = item.id
            )
        )
    }
    state.transfers.forEach { transfer ->
        add(
            FinanceActivity(
                id = "transfer:${transfer.id}",
                epochDay = transfer.epochDay,
                kind = FinanceActivityKind.TRANSFER,
                title = "${state.accountName(transfer.fromAccount)} → ${state.accountName(transfer.toAccount)}",
                subtitle = transfer.note.ifBlank { "Account transfer" },
                signedAmountMinor = 0L,
                searchableText = "${state.accountName(transfer.fromAccount)} ${state.accountName(transfer.toAccount)} ${transfer.note} transfer withdrew deposited",
                transferId = transfer.id
            )
        )
    }
    state.loans.forEach { loan ->
        val borrowed = loan.direction == LoanDirection.BORROWED
        val cashImpact = loan.initialAccountChangeMinor
        add(
            FinanceActivity(
                id = "loan:${loan.id}", epochDay = loan.startEpochDay, kind = FinanceActivityKind.LOAN_STARTED,
                title = if (loan.purpose != com.nimbus.finance.data.LoanPurpose.CASH) "${loan.purpose.label} with ${loan.counterparty}" else if (borrowed) "Borrowed from ${loan.counterparty}" else "Lent to ${loan.counterparty}",
                subtitle = "${loan.planType.label} • ${state.accountName(loan.account)} • ${loan.purpose.label}",
                signedAmountMinor = cashImpact,
                searchableText = "${loan.counterparty} ${loan.note} ${loan.planType.label} ${loan.purpose.label} loan borrowed lent ${state.accountName(loan.account)}",
                loanId = loan.id
            )
        )
    }
    state.loanPayments.forEach { payment ->
        val loan = state.loans.firstOrNull { it.id == payment.loanId } ?: return@forEach
        val borrowed = loan.direction == LoanDirection.BORROWED
        add(
            FinanceActivity(
                id = "loan-payment:${payment.id}", epochDay = payment.epochDay, kind = FinanceActivityKind.LOAN_PAYMENT,
                title = if (borrowed) "Repaid ${loan.counterparty}" else "Payment from ${loan.counterparty}",
                subtitle = "Principal + interest • ${state.accountName(payment.account)}${if (!payment.affectsCashBalance) " • historical, no cash effect" else ""}",
                signedAmountMinor = if (!payment.affectsCashBalance) 0L else if (borrowed) -payment.amountMinor else payment.amountMinor,
                searchableText = "${loan.counterparty} ${payment.note} loan repayment principal interest ${state.accountName(payment.account)}",
                loanId = loan.id, loanPaymentId = payment.id
            )
        )
    }
    state.investmentEntries.forEach { entry ->
        val investment = state.investments.firstOrNull { it.id == entry.investmentId } ?: return@forEach
        val cash = investmentPersonalCashImpact(entry)
        add(
            FinanceActivity(
                id = "investment:${entry.id}", epochDay = entry.epochDay, kind = FinanceActivityKind.INVESTMENT,
                title = entry.type.label, subtitle = "${investment.name} • ${entry.category}",
                signedAmountMinor = cash,
                searchableText = "${investment.name} ${entry.type.label} ${entry.category} ${entry.counterparty} ${entry.note}",
                investmentId = investment.id, investmentEntryId = entry.id
            )
        )
    }
    state.groups.forEach { group ->
        group.expenses.forEach { entry ->
            val share = sharedEntryShare(entry, state.ownerName, group)
            val signedShare = if (entry.type == TransactionType.INCOME) share else -share
            add(
                FinanceActivity(
                    id = "group-entry:${group.id}:${entry.id}",
                    epochDay = entry.epochDay,
                    kind = if (entry.type == TransactionType.INCOME) FinanceActivityKind.GROUP_INCOME else FinanceActivityKind.GROUP_EXPENSE,
                    title = entry.title,
                    subtitle = "${group.name} • ${entry.paidBy} ${if (entry.type == TransactionType.INCOME) "received" else "paid"} • your share",
                    signedAmountMinor = signedShare,
                    searchableText = "${entry.title} ${entry.note} ${entry.category} ${entry.paidBy} ${group.name} ${entry.participants.joinToString()} ${entry.attachments.joinToString { it.fileName }}",
                    sharedGroupId = group.id,
                    sharedEntryId = entry.id
                )
            )
        }
        group.settlements.forEach { settlement ->
            val signed = when (state.ownerName) {
                settlement.from -> -settlement.amountMinor
                settlement.to -> settlement.amountMinor
                else -> 0L
            }
            add(
                FinanceActivity(
                    id = "group-settlement:${group.id}:${settlement.id}",
                    epochDay = settlement.epochDay,
                    kind = FinanceActivityKind.GROUP_SETTLEMENT,
                    title = "${settlement.from} paid ${settlement.to}",
                    subtitle = "${group.name} • settlement",
                    signedAmountMinor = signed,
                    searchableText = "${settlement.from} ${settlement.to} ${group.name} settlement",
                    sharedGroupId = group.id,
                    settlementId = settlement.id
                )
            )
        }
    }
}.sortedWith(compareByDescending<FinanceActivity> { it.epochDay }.thenByDescending { it.id })

fun groupBalances(group: FriendGroup): Map<String, Long> {
    val balances = group.members.associateWith { 0L }.toMutableMap()
    group.expenses.forEach { entry ->
        if (entry.participants.isEmpty()) return@forEach
        val direction = if (entry.type == TransactionType.EXPENSE) 1L else -1L
        val paidBy = group.currentName(entry.paidBy, entry.paidByUserId)
        val participants = group.participantNames(entry)
        balances[paidBy] = balances.getOrDefault(paidBy, 0L) + direction * entry.amountMinor
        val base = entry.amountMinor / participants.size
        var remainder = entry.amountMinor % participants.size
        participants.sorted().forEach { member ->
            val extra = if (remainder > 0) { remainder--; 1L } else 0L
            balances[member] = balances.getOrDefault(member, 0L) - direction * (base + extra)
        }
    }
    group.settlements.forEach { settlement ->
        val from = group.currentName(settlement.from, settlement.fromUserId)
        val to = group.currentName(settlement.to, settlement.toUserId)
        balances[from] = balances.getOrDefault(from, 0L) + settlement.amountMinor
        balances[to] = balances.getOrDefault(to, 0L) - settlement.amountMinor
    }
    return balances
}
