package com.venusta.app

import com.venusta.app.data.AccountTransfer
import com.venusta.app.data.Budget
import com.venusta.app.data.ExpenseSet
import com.venusta.app.data.FinanceRepository
import com.venusta.app.data.FinanceState
import com.venusta.app.data.FinancialAccount
import com.venusta.app.data.FriendGroup
import com.venusta.app.data.Investment
import com.venusta.app.data.InvestmentAccount
import com.venusta.app.data.InvestmentEntry
import com.venusta.app.data.InvestmentValuation
import com.venusta.app.data.Loan
import com.venusta.app.data.LoanPayment
import com.venusta.app.data.PendingOperation
import com.venusta.app.data.ScheduledPayment
import com.venusta.app.data.Settlement
import com.venusta.app.data.SharedExpense
import com.venusta.app.data.Transaction
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One ledger record as it was before and after a change. A null [before] means the change created it;
 * a null [after] means the change deleted it. Records are compared and restored as their sync JSON.
 */
@Serializable
data class RecordChange(val type: String, val scopeId: String, val id: String, val before: String?, val after: String?)

/** What Undo writes: the sync operations and the matching change to the local ledger. */
class RecordRestore(val operations: List<PendingOperation>, val transform: (FinanceState) -> FinanceState)

/**
 * Every kind of ledger record, with how to read, write and remove it. The assistant's Undo uses this
 * to put back exactly what a change replaced, including side effects such as a reopened schedule.
 */
object LedgerRecords {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private class Kind<T>(
        val type: String,
        val group: Boolean,
        val serializer: KSerializer<T>,
        /** Each record with its group id ("SELF" for personal records) and its sync id. */
        val list: (FinanceState) -> List<Triple<String, String, T>>,
        val put: (FinanceState, String, T) -> FinanceState,
        val remove: (FinanceState, String, String) -> FinanceState
    ) {
        fun snapshot(state: FinanceState): Map<Pair<String, String>, String> =
            list(state).associate { (scope, id, item) -> (scope to id) to json.encodeToString(serializer, item) }

        fun putJson(state: FinanceState, scope: String, raw: String) = put(state, scope, json.decodeFromString(serializer, raw))
    }

    private fun <T> personal(
        type: String, serializer: KSerializer<T>, items: (FinanceState) -> List<T>, id: (T) -> String,
        replace: (FinanceState, List<T>) -> FinanceState
    ) = Kind(
        type, false, serializer,
        list = { state -> items(state).map { Triple("SELF", id(it), it) } },
        put = { state, _, item -> replace(state, listOf(item) + items(state).filterNot { id(it) == id(item) }) },
        remove = { state, _, key -> replace(state, items(state).filterNot { id(it) == key }) }
    )

    private fun FinanceState.updateGroup(groupId: String, change: (FriendGroup) -> FriendGroup) =
        copy(groups = groups.map { if (it.id == groupId) change(it) else it })

    private val kinds: List<Kind<*>> = listOf(
        personal("TRANSACTION", Transaction.serializer(), { it.transactions }, { it.id }) { s, l -> s.copy(transactions = l) },
        personal("TRANSFER", AccountTransfer.serializer(), { it.transfers }, { it.id }) { s, l -> s.copy(transfers = l) },
        personal("LOAN", Loan.serializer(), { it.loans }, { it.id }) { s, l -> s.copy(loans = l) },
        personal("LOAN_PAYMENT", LoanPayment.serializer(), { it.loanPayments }, { it.id }) { s, l -> s.copy(loanPayments = l) },
        personal("SCHEDULED_PAYMENT", ScheduledPayment.serializer(), { it.scheduledPayments }, { it.id }) { s, l -> s.copy(scheduledPayments = l) },
        // A budget's sync id comes from its category name.
        personal("BUDGET", Budget.serializer(), { it.budgets }, { FinanceRepository.stableId("budget:${it.category}") }) { s, l -> s.copy(budgets = l) },
        personal("EXPENSE_SET", ExpenseSet.serializer(), { it.expenseSets }, { it.id }) { s, l -> s.copy(expenseSets = l) },
        personal("FINANCIAL_ACCOUNT", FinancialAccount.serializer(), { it.financialAccounts }, { it.id }) { s, l -> s.copy(financialAccounts = l) },
        personal("INVESTMENT", Investment.serializer(), { it.investments }, { it.id }) { s, l -> s.copy(investments = l) },
        personal("INVESTMENT_ACCOUNT", InvestmentAccount.serializer(), { it.investmentAccounts }, { it.id }) { s, l -> s.copy(investmentAccounts = l) },
        personal("INVESTMENT_ENTRY", InvestmentEntry.serializer(), { it.investmentEntries }, { it.id }) { s, l -> s.copy(investmentEntries = l) },
        personal("INVESTMENT_VALUATION", InvestmentValuation.serializer(), { it.investmentValuations }, { it.id }) { s, l -> s.copy(investmentValuations = l) },
        // A group record is its name and members; its entries and settlements are records of their own.
        Kind(
            "GROUP", true, FriendGroup.serializer(),
            list = { state -> state.groups.map { Triple(it.id, it.id, it.copy(expenses = emptyList(), settlements = emptyList())) } },
            put = { state, _, item ->
                val old = state.groups.firstOrNull { it.id == item.id }
                val merged = item.copy(expenses = old?.expenses.orEmpty(), settlements = old?.settlements.orEmpty())
                state.copy(groups = if (old == null) state.groups + merged else state.groups.map { if (it.id == item.id) merged else it })
            },
            remove = { state, _, key -> state.copy(groups = state.groups.filterNot { it.id == key }) }
        ),
        Kind(
            "GROUP_EXPENSE", true, SharedExpense.serializer(),
            list = { state -> state.groups.flatMap { g -> g.expenses.map { Triple(g.id, it.id, it) } } },
            put = { state, groupId, item -> state.updateGroup(groupId) { g -> g.copy(expenses = listOf(item) + g.expenses.filterNot { it.id == item.id }) } },
            remove = { state, groupId, key -> state.updateGroup(groupId) { g -> g.copy(expenses = g.expenses.filterNot { it.id == key }) } }
        ),
        Kind(
            "SETTLEMENT", true, Settlement.serializer(),
            list = { state -> state.groups.flatMap { g -> g.settlements.map { Triple(g.id, it.id, it) } } },
            put = { state, groupId, item -> state.updateGroup(groupId) { g -> g.copy(settlements = listOf(item) + g.settlements.filterNot { it.id == item.id }) } },
            remove = { state, groupId, key -> state.updateGroup(groupId) { g -> g.copy(settlements = g.settlements.filterNot { it.id == key }) } }
        )
    )
    private val byType = kinds.associateBy { it.type }

    /** Every record that differs between two ledgers. */
    fun diff(before: FinanceState, after: FinanceState): List<RecordChange> = kinds.flatMap { kind ->
        val old = kind.snapshot(before)
        val new = kind.snapshot(after)
        (old.keys + new.keys).filter { old[it] != new[it] }.map { (scope, id) -> RecordChange(kind.type, scope, id, old[scope to id], new[scope to id]) }
    }

    /**
     * Puts back what [changes] replaced. Returns null when any of those records changed again since,
     * so a later edit is never silently overwritten.
     */
    fun restore(changes: List<RecordChange>, current: FinanceState): RecordRestore? {
        val now = kinds.associate { it.type to it.snapshot(current) }
        if (changes.any { now[it.type]?.get(it.scopeId to it.id) != it.after }) return null
        // Groups come back before their entries and leave after them.
        val ordered = changes.sortedBy {
            when {
                it.type == "GROUP" && it.before != null -> 0
                it.type == "GROUP" -> 2
                else -> 1
            }
        }
        val operations = ordered.map { change ->
            val kind = byType.getValue(change.type)
            val scopeType = if (kind.group) "GROUP" else "PERSONAL"
            if (change.before == null) FinanceRepository.delete(change.type, change.id, scopeType, change.scopeId)
            else FinanceRepository.upsert(change.type, change.id, scopeType, change.scopeId, change.before)
        }
        return RecordRestore(operations) { state ->
            ordered.fold(state) { acc, change ->
                val kind = byType.getValue(change.type)
                if (change.before == null) kind.remove(acc, change.scopeId, change.id)
                else kind.putJson(acc, change.scopeId, change.before)
            }
        }
    }

    fun encode(changes: List<RecordChange>): String = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(RecordChange.serializer()), changes)
    fun decode(raw: String): List<RecordChange> = json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(RecordChange.serializer()), raw)
}
