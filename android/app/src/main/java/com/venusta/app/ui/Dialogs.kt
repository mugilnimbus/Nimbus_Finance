package com.venusta.app.ui

import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.venusta.app.data.*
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
    val draft = rememberEntryDraft("settle", null, "${debt.from}>${debt.to}")
    var amount by draft.remember("amount") { mutableStateOf(minorInput(debt.amountMinor)) }
    var account by draft.remember("account") { mutableStateOf(accounts.firstOrNull { it.active }?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    val ownerInvolved = ownerName == debt.from || ownerName == debt.to
    val amountMinor = parseMinor(amount)
    val valid = amountMinor?.let { it > 0 && it <= debt.amountMinor } == true
    ProtectedEntrySheet(onDismiss) {
        EditorSheetContent(
            draft = draft, editing = false, onDismiss = onDismiss, title = "Settle up",
            actionLabel = if (valid) "Record ${money(amountMinor!!, currency)}" else "Record",
            actionEnabled = valid,
            onAction = { onSave(amountMinor!!, account.takeIf { ownerInvolved }); onDismiss() }
        ) {
            AmountHero(amount, { amount = it }, currency, isError = amount.isNotBlank() && !valid)
            EditorHint(
                (if (debt.from == ownerName) "You pay ${debt.to}" else "${debt.from} pays ${if (debt.to == ownerName) "you" else debt.to}") +
                    " · ${money(debt.amountMinor, currency)} owed",
                error = amountMinor != null && amountMinor > debt.amountMinor
            )
            if (ownerInvolved) DetailsGroup {
                AccountLine(if (ownerName == debt.from) "Paid from" else "Received into", accounts, account, divider = false) { account = it }
            }
        }
    }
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
    val members = remember(group.members) { group.members.map { PickerChoice(it, it, Icons.Default.Person) } }
    ProtectedEntrySheet(onDismiss) {
        EditorSheetContent(
            draft = draft, editing = true, onDismiss = onDismiss, title = "Edit settlement",
            actionLabel = "Save changes", actionEnabled = valid,
            onAction = { onSave(from, to, parseMinor(amount)!!, date, account.takeIf { ownerInvolved }); onDismiss() }
        ) {
            AmountHero(amount, { amount = it }, currency, isError = amount.isNotBlank() && parseMinor(amount)?.let { it > 0 } != true)
            if (from == to) EditorHint("Pick two different people.", error = true)
            DetailsGroup {
                ChoiceLine("Paid by", members, from, divider = false) { from = it }
                ChoiceLine("Paid to", members, to) { to = it }
                if (ownerInvolved) AccountLine(if (ownerName == from) "Paid from" else "Received into", accounts, account) { account = it }
                DateLine(date) { date = it }
            }
        }
    }
}
