package com.venusta.app.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.venusta.app.*
import com.venusta.app.data.*
import com.venusta.app.ui.theme.ExpenseRed
import com.venusta.app.ui.theme.IncomeGreen
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class GroupArea { SHARED, EXPENSE_SETS }

@Composable
fun GroupsScreen(
    state: FinanceState,
    modifier: Modifier = Modifier,
    selectedGroupId: String?,
    onSelectGroup: (String) -> Unit,
    onBack: () -> Unit,
    onCreate: (String, List<String>) -> Unit,
    onDelete: (String) -> Unit,
    onSaveSharedEntry: (String, String?, String, Long, TransactionType, String, String, String, List<String>, LocalDate, String, List<EntryAttachment>) -> Unit,
    onDeleteSharedEntry: (String, String) -> Unit,
    onSettle: (String, String, String, Long, String?) -> Unit,
    onSaveExpenseSet: (String?, String, String) -> Unit,
    onDeleteExpenseSet: (String, Boolean) -> Unit,
    onAddToExpenseSet: (String) -> Unit,
    onEditTransaction: (Transaction) -> Unit,
    onOpenReport: (ReportScopeType, String) -> Unit,
    serverUrl: String,
    onInvite: (String, (Result<String>) -> Unit) -> Unit,
    onScanQr: () -> Unit
) {
    val selectedGroup = state.groups.find { it.id == selectedGroupId }
    var selectedSetId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedSet = state.expenseSets.find { it.id == selectedSetId }
    when {
        selectedGroup != null -> SharedGroupDetail(
            selectedGroup, state, modifier, onBack,
            { existing, draft -> onSaveSharedEntry(selectedGroup.id, existing?.id, draft.title, draft.amountMinor, draft.type, draft.category, draft.account, draft.paidBy, draft.participants, draft.date, draft.note, draft.attachments) },
            { onDeleteSharedEntry(selectedGroup.id, it) },
            { from, to, amount, account -> onSettle(selectedGroup.id, from, to, amount, account) },
            { onOpenReport(ReportScopeType.SHARED_GROUP, selectedGroup.id) }, serverUrl, { done -> onInvite(selectedGroup.id, done) }, onScanQr
        )
        selectedSet != null -> ExpenseSetDetail(
            selectedSet, state, modifier, { selectedSetId = null },
            { id, name, description -> onSaveExpenseSet(id, name, description) },
            onAddToExpenseSet, onEditTransaction, { onOpenReport(ReportScopeType.EXPENSE_SET, selectedSet.id) }
        )
        else -> GroupsLanding(state, modifier, onSelectGroup, { selectedSetId = it }, onCreate, onDelete, onSaveExpenseSet, onDeleteExpenseSet, onScanQr)
    }
}

@Composable
private fun GroupsLanding(
    state: FinanceState, modifier: Modifier, onSelectGroup: (String) -> Unit, onSelectSet: (String) -> Unit,
    onCreateGroup: (String, List<String>) -> Unit, onDeleteGroup: (String) -> Unit,
    onSaveSet: (String?, String, String) -> Unit, onDeleteSet: (String, Boolean) -> Unit, onScanQr: () -> Unit
) {
    var area by rememberSaveable { mutableStateOf(GroupArea.SHARED) }
    var createGroup by remember { mutableStateOf(false) }
    var createSet by remember { mutableStateOf(false) }
    var deleteGroup by remember { mutableStateOf<FriendGroup?>(null) }
    var deleteSet by remember { mutableStateOf<ExpenseSet?>(null) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = FloatingNavigationContentPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PageHeader("Groups", "Shared spaces and private expense collections", Icons.Default.Groups)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onScanQr, modifier = Modifier.weight(1f).heightIn(min = 50.dp)) { Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(6.dp)); Text("Scan invite", maxLines = 1) }
                    Button(onClick = { if (area == GroupArea.SHARED) createGroup = true else createSet = true }, modifier = Modifier.weight(1f).heightIn(min = 50.dp)) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text(if (area == GroupArea.SHARED) "New group" else "New set", maxLines = 1) }
                }
            }
        }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                GroupArea.entries.forEachIndexed { index, option -> SegmentedButton(selected = area == option, onClick = { area = option }, shape = SegmentedButtonDefaults.itemShape(index, GroupArea.entries.size)) { Text(if (option == GroupArea.SHARED) "Shared groups" else "Expense sets") } }
            }
        }
        if (area == GroupArea.SHARED) {
            if (state.groups.isEmpty()) item { AppCard(Modifier.fillMaxWidth()) { EmptyState("No shared groups", "Create one to split expenses and income with friends.", "Create group") { createGroup = true } } }
            else items(state.groups, key = { it.id }) { group ->
                val yours = groupBalances(group)[state.ownerName] ?: 0L
                AppCard(Modifier.fillMaxWidth().clickable { onSelectGroup(group.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GroupAvatar(group.name); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) {
                            Text(group.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${group.members.size} ${if (group.members.size == 1) "member" else "members"} • ${group.expenses.size} ${if (group.expenses.size == 1) "entry" else "entries"}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            Text(when { yours > 0 -> "You are owed ${money(yours, state.currencyCode)}"; yours < 0 -> "You owe ${money(yours, state.currencyCode, signed = true)}"; else -> "All settled up" }, color = if (yours >= 0) IncomeGreen else ExpenseRed, fontWeight = FontWeight.SemiBold)
                        }; IconButton(onClick = { deleteGroup = group }) { Icon(Icons.Default.DeleteOutline, "Delete group") }
                    }
                }
            }
        } else {
            if (state.expenseSets.isEmpty()) item { AppCard(Modifier.fillMaxWidth()) { EmptyState("No expense sets", "Group private entries for a solo trip, project, event, or goal.", "Create expense set") { createSet = true } } }
            else items(state.expenseSets, key = { it.id }) { set ->
                val entries = state.transactions.filter { it.expenseSetId == set.id }; val spent = entries.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor }
                AppCard(Modifier.fillMaxWidth().clickable { onSelectSet(set.id) }) { Row(verticalAlignment = Alignment.CenterVertically) {
                    GroupAvatar(set.name); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Text(set.name, fontWeight = FontWeight.Bold); Text("${entries.size} entries • ${money(spent, state.currencyCode)} spent", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); if (set.description.isNotBlank()) Text(set.description, maxLines = 1, overflow = TextOverflow.Ellipsis) }; IconButton(onClick = { deleteSet = set }) { Icon(Icons.Default.DeleteOutline, "Delete expense set") }
                } }
            }
        }
    }
    if (createGroup) CreateGroupDialog(state.ownerName, { createGroup = false }, onCreateGroup)
    if (createSet) CreateExpenseSetDialog(onDismiss = { createSet = false }) { name, description -> onSaveSet(null, name, description) }
    deleteGroup?.let { group -> AlertDialog(onDismissRequest = { deleteGroup = null }, title = { Text("Delete ${group.name}?") }, text = { Text("All shared entries and settlements in this group will be removed.") }, confirmButton = { TextButton(onClick = { onDeleteGroup(group.id); deleteGroup = null }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deleteGroup = null }) { Text("Cancel") } }) }
    deleteSet?.let { set ->
        val entryCount = state.transactions.count { it.expenseSetId == set.id }
        AlertDialog(
            onDismissRequest = { deleteSet = null },
            title = { Text("Delete ${set.name}?") },
            text = { Text("Delete the set and all $entryCount transaction(s) inside it. This removes them from Activity, reports, and balances. If you only want to remove the folder, choose Keep entries instead.") },
            confirmButton = {
                TextButton(
                    onClick = { onDeleteSet(set.id, true); deleteSet = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete set & entries") }
            },
            dismissButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { onDeleteSet(set.id, false); deleteSet = null }) { Text("Keep entries") }
                    TextButton(onClick = { deleteSet = null }) { Text("Cancel") }
                }
            }
        )
    }
}

@Composable private fun GroupAvatar(name: String) { Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(52.dp)) { Box(contentAlignment = Alignment.Center) { Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) } } }

@Composable
private fun ExpenseSetDetail(set: ExpenseSet, state: FinanceState, modifier: Modifier, onBack: () -> Unit, onSave: (String?, String, String) -> Unit, onAdd: (String) -> Unit, onEditTransaction: (Transaction) -> Unit, onReport: () -> Unit) {
    var edit by remember { mutableStateOf(false) }
    val entries = state.transactions.filter { it.expenseSetId == set.id }.sortedByDescending { it.epochDay }
    LazyColumn(modifier.fillMaxSize(), contentPadding = FloatingNavigationContentPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { DetailHeader(set.name, set.description.ifBlank { "Private grouped expenses" }, onBack) { IconButton(onClick = { edit = true }) { Icon(Icons.Default.Edit, "Edit expense set") } } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Button(onClick = { onAdd(set.id) }, Modifier.weight(1f)) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Add entry") }; FilledTonalButton(onClick = onReport, Modifier.weight(1f)) { Icon(Icons.Default.BarChart, null); Spacer(Modifier.width(6.dp)); Text("Report") } } }
        item { AppCard(Modifier.fillMaxWidth()) { Text("Spent", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(money(entries.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor }, state.currencyCode), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Text("Income ${money(entries.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor }, state.currencyCode)}") } }
        item { SectionTitle("Entries", icon = Icons.AutoMirrored.Filled.ReceiptLong, description = "Tap an entry to edit its details") }
        if (entries.isEmpty()) item { AppCard(Modifier.fillMaxWidth()) { EmptyState("No entries", "Add the first expense or income to this set.", "Add entry") { onAdd(set.id) } } }
        else item { AppCard(Modifier.fillMaxWidth()) { entries.forEach { entry -> TransactionRow(entry, state.currencyCode, state.accountName(entry.account), onClick = { onEditTransaction(entry) }) } } }
        item { Spacer(Modifier.height(72.dp)) }
    }
    if (edit) CreateExpenseSetDialog(set, { edit = false }) { name, description -> onSave(set.id, name, description) }
}

@Composable
private fun SharedGroupDetail(
    group: FriendGroup, state: FinanceState, modifier: Modifier, onBack: () -> Unit,
    onSaveEntry: (SharedExpense?, SharedEntryDraft) -> Unit, onDeleteEntry: (String) -> Unit,
    onSettle: (String, String, Long, String?) -> Unit, onReport: () -> Unit, serverUrl: String,
    onInvite: ((Result<String>) -> Unit) -> Unit, onScanQr: () -> Unit
) {
    var addEntry by remember { mutableStateOf(false) }; var editing by remember { mutableStateOf<SharedExpense?>(null) }; var pendingDelete by remember { mutableStateOf<SharedExpense?>(null) }
    var settleDebt by remember { mutableStateOf<Debt?>(null) }; var inviteCode by remember { mutableStateOf<String?>(null) }; var inviteBusy by remember { mutableStateOf(false) }; var inviteError by remember { mutableStateOf<String?>(null) }
    val debts = simplifyDebts(group); val context = LocalContext.current
    LazyColumn(modifier.fillMaxSize(), contentPadding = FloatingNavigationContentPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { DetailHeader(group.name, group.members.joinToString(), onBack) { IconButton(onClick = onReport) { Icon(Icons.Default.BarChart, "Group report") }; IconButton(onClick = onScanQr) { Icon(Icons.Default.QrCodeScanner, "Scan invitation") } } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Button(onClick = { addEntry = true }, Modifier.weight(1f).height(52.dp)) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Add entry") }; FilledTonalButton(enabled = !inviteBusy, onClick = { inviteBusy = true; onInvite { result -> inviteBusy = false; result.onSuccess { inviteCode = it }.onFailure { inviteError = it.message } } }, modifier = Modifier.height(52.dp)) { Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(6.dp)); Text("Invite") } } }
        if (group.memberAccounts.isNotEmpty()) { item { SectionTitle("Signed-in members") }; item { AppCard(Modifier.fillMaxWidth()) { group.memberAccounts.distinctBy { it.userId }.forEach { Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(it.displayName, fontWeight = FontWeight.SemiBold); Text("@${it.username}", color = MaterialTheme.colorScheme.onSurfaceVariant) } } } } }
        item { SectionTitle("Who owes whom", icon = Icons.Default.Payments, description = "Balances created by shared entries") }; item { AppCard(Modifier.fillMaxWidth()) { if (debts.isEmpty()) Text("Everyone is settled up", color = IncomeGreen, fontWeight = FontWeight.SemiBold) else debts.forEach { debt -> Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) {
                    Text(when (state.ownerName) { debt.from -> "You owe ${debt.to}"; debt.to -> "${debt.from} owes you"; else -> "${debt.from} owes ${debt.to}" }, fontWeight = FontWeight.SemiBold)
                    // From your side: money coming to you is +, money you pay is -, others' debts are neutral.
                    when (state.ownerName) {
                        debt.to -> Text(money(debt.amountMinor, state.currencyCode, signed = true), color = IncomeGreen)
                        debt.from -> Text(money(-debt.amountMinor, state.currencyCode, signed = true), color = ExpenseRed)
                        else -> Text(money(debt.amountMinor, state.currencyCode), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }; OutlinedButton(onClick = { settleDebt = debt }) { Text("Settle") } } } } }
        item { SectionTitle("Shared expenses and income", icon = Icons.AutoMirrored.Filled.ReceiptLong, description = "Tap an entry to review or edit it") }
        if (group.expenses.isEmpty()) item { AppCard(Modifier.fillMaxWidth()) { EmptyState("No shared entries", "Add the first expense or income.") } }
        else item { AppCard(Modifier.fillMaxWidth()) { group.expenses.sortedByDescending { it.epochDay }.forEach { entry -> Row(Modifier.fillMaxWidth().clickable { editing = entry }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (entry.type == TransactionType.EXPENSE) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward, null, tint = if (entry.type == TransactionType.EXPENSE) ExpenseRed else IncomeGreen); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text(entry.title, fontWeight = FontWeight.SemiBold); Text("${entry.category} • ${entry.paidBy} ${if (entry.type == TransactionType.EXPENSE) "paid" else "received"} • ${LocalDate.ofEpochDay(entry.epochDay).format(DateTimeFormatter.ofPattern("d MMM"))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); if (entry.attachments.isNotEmpty()) Text("${entry.attachments.size} attachment(s)", style = MaterialTheme.typography.bodySmall) }; Text(money(if (entry.type == TransactionType.EXPENSE) -entry.amountMinor else entry.amountMinor, state.currencyCode, signed = true), fontWeight = FontWeight.Bold, color = if (entry.type == TransactionType.EXPENSE) ExpenseRed else IncomeGreen); IconButton(onClick = { pendingDelete = entry }) { Icon(Icons.Default.DeleteOutline, "Delete shared entry") } } } } }
        item { Spacer(Modifier.height(72.dp)) }
    }
    if (addEntry || editing != null) SharedEntryEditorSheet(
        group = group,
        accounts = state.financialAccounts,
        customExpenseCategories = state.categories.filter { it.type == TransactionType.EXPENSE && it.active }.map { it.name },
        customIncomeCategories = state.categories.filter { it.type == TransactionType.INCOME && it.active }.map { it.name },
        existing = editing,
        currencyCode = state.currencyCode,
        selfName = state.ownerName,
        onDismiss = { addEntry = false; editing = null }
    ) { draft -> onSaveEntry(editing, draft); addEntry = false; editing = null }
    settleDebt?.let { debt -> SettlementDialog(debt, state.currencyCode, state.ownerName, state.financialAccounts, { settleDebt = null }) { amount, account -> onSettle(debt.from, debt.to, amount, account) } }
    pendingDelete?.let { entry -> AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("Delete ${entry.title}?") }, text = { Text("This removes the shared entry for every group member after sync.") }, confirmButton = { TextButton(onClick = { onDeleteEntry(entry.id); pendingDelete = null }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }) }
    inviteCode?.let { GroupInviteQrDialog(group.name, serverUrl, it) { inviteCode = null } }
    inviteError?.let { error -> AlertDialog(onDismissRequest = { inviteError = null }, title = { Text("Invitation unavailable") }, text = { Text(error) }, confirmButton = { TextButton(onClick = { inviteError = null }) { Text("OK") } }) }
}

@Composable
private fun GroupInviteQrDialog(groupName: String, serverUrl: String, code: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current; val link = remember(serverUrl, code) { groupInviteDeepLink(serverUrl, code) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Invite to $groupName") }, text = { Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { VenustaQrCode(link, "One-use invitation QR for $groupName", Modifier.fillMaxWidth().aspectRatio(1f)); Text("Scan with Venusta. This grants access only to $groupName."); Text(code, fontWeight = FontWeight.Bold) } }, confirmButton = { TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }) { Text("Copy code") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}
