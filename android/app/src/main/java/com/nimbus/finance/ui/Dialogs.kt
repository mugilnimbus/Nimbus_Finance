package com.nimbus.finance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nimbus.finance.data.*
import java.time.LocalDate

@Composable
fun BudgetDialog(category: String?, currentMinor: Long?, onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    var categoryName by remember(category) { mutableStateOf(category.orEmpty()) }
    var amount by remember { mutableStateOf(currentMinor?.let { minorInput(it) } ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (category == null) "Add monthly budget" else "Edit monthly budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(categoryName, { categoryName = it.take(80) }, label = { Text("Category") }, placeholder = { Text("Education") }, singleLine = true)
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it }, label = { Text("Monthly limit") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true
                )
            }
        },
        confirmButton = { TextButton(enabled = categoryName.isNotBlank() && parseMinor(amount)?.let { it > 0 } == true, onClick = { onSave(categoryName.trim(), parseMinor(amount)!!); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun CreateGroupDialog(owner: String, onDismiss: () -> Unit, onSave: (String, List<String>) -> Unit) {
    val draft = rememberEntryDraft("group", parentId = owner)
    var name by draft.remember("name") { mutableStateOf("") }
    var members by draft.remember("members") { mutableStateOf("") }
    val parsed = members.split(',', '\n').map(String::trim).filter(String::isNotBlank).distinct()
    AlertDialog(
        onDismissRequest = {},
        title = { EntryEditorHeader("Create a group", draft, false, onDismiss) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("$owner is added automatically.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(name, { name = it }, label = { Text("Group name") }, placeholder = { Text("Weekend trip") }, singleLine = true)
                OutlinedTextField(members, { members = it }, label = { Text("Friends (optional)") }, placeholder = { Text("Maya, Alex, Sam") }, supportingText = { Text("Separate names with commas, or invite signed-in friends later") })
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { draft.save { onSave(name, parsed) }; onDismiss() }) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun SettlementDialog(debt: Debt, currency: String, ownerName: String, accounts: List<FinancialAccount>, onDismiss: () -> Unit, onSave: (Long, String?) -> Unit) {
    var amount by remember { mutableStateOf(minorInput(debt.amountMinor)) }
    var account by remember { mutableStateOf(accounts.firstOrNull { it.active }?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    val ownerInvolved = ownerName == debt.from || ownerName == debt.to
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record settlement") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (debt.from == ownerName) "You pay ${debt.to}" else "${debt.from} pays ${if (debt.to == ownerName) "you" else debt.to}")
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount ($currency)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                if (ownerInvolved) {
                    Text(if (ownerName == debt.from) "Paid from" else "Received in", style = MaterialTheme.typography.labelLarge)
                    AccountPills(accounts, account, { account = it })
                }
            }
        },
        confirmButton = { TextButton(enabled = parseMinor(amount)?.let { it > 0 && it <= debt.amountMinor } == true, onClick = { onSave(parseMinor(amount)!!, account.takeIf { ownerInvolved }); onDismiss() }) { Text("Record") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun SettlementEditorDialog(group: FriendGroup, existing: Settlement, currency: String, ownerName: String, accounts: List<FinancialAccount>, onDismiss: () -> Unit, onSave: (String, String, Long, LocalDate, String?) -> Unit) {
    val draft = rememberEntryDraft("settlement", existing.id, group.id)
    var from by draft.remember("from") { mutableStateOf(existing.from) }
    var to by draft.remember("to") { mutableStateOf(existing.to) }
    var amount by draft.remember("amount") { mutableStateOf(minorInput(existing.amountMinor)) }
    var date by draft.remember("date") { mutableStateOf(LocalDate.ofEpochDay(existing.epochDay)) }
    var account by draft.remember("account") { mutableStateOf(existing.account?.takeIf { id -> accounts.any { it.id == id } } ?: DEFAULT_BANK_ACCOUNT_ID) }
    val ownerInvolved = ownerName == from || ownerName == to
    val valid = from != to && parseMinor(amount)?.let { it > 0 } == true
    AlertDialog(
        onDismissRequest = {},
        title = { EntryEditorHeader("Edit settlement", draft, true, onDismiss) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Paid by", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(group.members) { Pill(it, from == it, { from = it }) } }
                Text("Paid to", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(group.members) { Pill(it, to == it, { to = it }) } }
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount ($currency)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                DateSelector("Settlement date", date, { date = it })
                if (ownerInvolved) {
                    Text(if (ownerName == from) "Paid from" else "Received in", style = MaterialTheme.typography.labelLarge)
                    AccountPills(accounts, account, { account = it })
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { draft.save { onSave(from, to, parseMinor(amount)!!, date, account.takeIf { ownerInvolved }) }; onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
