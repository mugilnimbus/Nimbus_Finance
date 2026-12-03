package com.nimbus.finance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nimbus.finance.data.*
import com.nimbus.finance.FinanceActivity
import com.nimbus.finance.FinanceActivityKind
import com.nimbus.finance.financeActivity
import java.time.LocalDate

private enum class TransactionFilter { ALL, EXPENSES, INCOME, GROUPS, TRANSFERS, LOANS, INVESTMENTS }

@Composable
fun TransactionsScreen(
    state: FinanceState,
    modifier: Modifier = Modifier,
    onAdd: () -> Unit,
    onDelete: (String) -> Unit,
    onEdit: (Transaction) -> Unit,
    onDeleteTransfer: (String) -> Unit,
    onEditTransfer: (AccountTransfer) -> Unit,
    onDeleteSharedEntry: (String, String) -> Unit,
    onEditSharedEntry: (FriendGroup, SharedExpense) -> Unit,
    onDeleteSettlement: (String, String) -> Unit,
    onEditSettlement: (FriendGroup, Settlement) -> Unit,
    onDeleteLoan: (String) -> Unit,
    onEditLoan: (Loan) -> Unit,
    onDeleteLoanPayment: (String) -> Unit,
    onEditLoanPayment: (Loan, LoanPayment) -> Unit,
    onDeleteInvestmentEntry: (String) -> Unit,
    onEditInvestmentEntry: (InvestmentEntry) -> Unit
) {
    var filter by rememberSaveable { mutableStateOf(TransactionFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<FinanceActivity?>(null) }
    var selectedActivity by remember { mutableStateOf<FinanceActivity?>(null) }
    val allItems = remember(state) { financeActivity(state) }
    val items = allItems
        .filter { item ->
            when (filter) {
                TransactionFilter.ALL -> true
                TransactionFilter.EXPENSES -> item.kind in setOf(FinanceActivityKind.PERSONAL_EXPENSE, FinanceActivityKind.GROUP_EXPENSE)
                TransactionFilter.INCOME -> item.kind in setOf(FinanceActivityKind.PERSONAL_INCOME, FinanceActivityKind.GROUP_INCOME)
                TransactionFilter.GROUPS -> item.kind in setOf(FinanceActivityKind.GROUP_EXPENSE, FinanceActivityKind.GROUP_INCOME, FinanceActivityKind.GROUP_SETTLEMENT)
                TransactionFilter.TRANSFERS -> item.kind == FinanceActivityKind.TRANSFER
                TransactionFilter.LOANS -> item.kind in setOf(FinanceActivityKind.LOAN_STARTED, FinanceActivityKind.LOAN_PAYMENT)
                TransactionFilter.INVESTMENTS -> item.kind == FinanceActivityKind.INVESTMENT
            }
        }
        .filter { query.isBlank() || it.searchableText.contains(query, true) || it.title.contains(query, true) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = FloatingNavigationContentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            PageHeader("Activity", "${items.size} matching entries • tap any entry to see its calculation", Icons.AutoMirrored.Filled.ReceiptLong)
        }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    query, { query = it }, leadingIcon = { Icon(Icons.Default.Search, null) },
                    label = { Text("Search activity") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                SectionTitle("Filter", icon = Icons.Default.FilterList)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(end = 8.dp)) {
                    items(TransactionFilter.entries) { option ->
                        Pill(option.name.lowercase().replaceFirstChar(Char::uppercase), filter == option, { filter = option })
                    }
                }
            }
        }
        if (items.isEmpty()) {
            item { AppCard(Modifier.fillMaxWidth()) { EmptyState("Nothing here", if (allItems.isEmpty()) "Add your first finance entry." else "Try another filter or search.", if (allItems.isEmpty()) "Add entry" else null, if (allItems.isEmpty()) onAdd else null) } }
        } else {
            items.groupBy { LocalDate.ofEpochDay(it.epochDay) }.forEach { (date, dayItems) ->
                item(key = "heading-$date") {
                    Text(
                        when (date) { LocalDate.now() -> "Today"; LocalDate.now().minusDays(1) -> "Yesterday"; else -> date.toString() },
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item(key = "card-$date") {
                    AppCard(Modifier.fillMaxWidth()) {
                        dayItems.forEach { activity ->
                            ActivityRow(activity, state.currencyCode, onClick = { selectedActivity = activity })
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }

    selectedActivity?.let { activity ->
        val edit: (() -> Unit)? = when {
            activity.personalTransactionId != null -> ({ selectedActivity = null; state.transactions.firstOrNull { it.id == activity.personalTransactionId }?.let(onEdit) })
            activity.transferId != null -> ({ selectedActivity = null; state.transfers.firstOrNull { it.id == activity.transferId }?.let(onEditTransfer) })
            activity.sharedEntryId != null && activity.sharedGroupId != null -> ({
                selectedActivity = null
                state.groups.firstOrNull { it.id == activity.sharedGroupId }?.let { group ->
                    group.expenses.firstOrNull { it.id == activity.sharedEntryId }?.let { onEditSharedEntry(group, it) }
                }
            })
            activity.settlementId != null && activity.sharedGroupId != null -> ({
                selectedActivity = null
                state.groups.firstOrNull { it.id == activity.sharedGroupId }?.let { group ->
                    group.settlements.firstOrNull { it.id == activity.settlementId }?.let { onEditSettlement(group, it) }
                }
            })
            activity.loanPaymentId != null && activity.loanId != null -> ({
                selectedActivity = null
                state.loans.firstOrNull { it.id == activity.loanId }?.let { loan ->
                    state.loanPayments.firstOrNull { it.id == activity.loanPaymentId }?.let { onEditLoanPayment(loan, it) }
                }
            })
            activity.loanId != null -> ({ selectedActivity = null; state.loans.firstOrNull { it.id == activity.loanId }?.let(onEditLoan) })
            activity.investmentEntryId != null -> ({ selectedActivity = null; state.investmentEntries.firstOrNull { it.id == activity.investmentEntryId }?.let(onEditInvestmentEntry) })
            else -> null
        }
        ActivityDetailSheet(
            activity = activity, state = state, onDismiss = { selectedActivity = null }, onEdit = edit,
            onDelete = { selectedActivity = null; pendingDelete = activity }
        )
    }

    pendingDelete?.let { item ->
        val linkedSchedule = item.personalTransactionId?.let { transactionId ->
            state.transactions.firstOrNull { it.id == transactionId }?.scheduledPaymentId
        }
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete this activity?") },
            text = { Text(if (linkedSchedule != null) "${item.title} will be removed, and that scheduled due payment will return to Upcoming payments." else "${item.title} will be permanently removed.") },
            confirmButton = { TextButton(onClick = {
                item.personalTransactionId?.let(onDelete)
                item.transferId?.let(onDeleteTransfer)
                if (item.sharedGroupId != null && item.sharedEntryId != null) onDeleteSharedEntry(item.sharedGroupId, item.sharedEntryId)
                if (item.sharedGroupId != null && item.settlementId != null) onDeleteSettlement(item.sharedGroupId, item.settlementId)
                item.loanPaymentId?.let(onDeleteLoanPayment)
                if (item.loanId != null && item.loanPaymentId == null) onDeleteLoan(item.loanId)
                item.investmentEntryId?.let(onDeleteInvestmentEntry)
                pendingDelete = null
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}
