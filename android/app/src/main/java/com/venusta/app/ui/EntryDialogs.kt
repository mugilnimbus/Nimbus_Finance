package com.venusta.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Event
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Label
import com.venusta.app.ui.theme.VenustaVisuals
import androidx.compose.ui.text.style.TextAlign
import com.venusta.app.data.LoanDirection
import androidx.compose.material.icons.filled.Percent
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material.icons.filled.SwapVert
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.venusta.app.historicalLoanPayments
import com.venusta.app.loanOutstandingPrincipal
import com.venusta.app.loanScheduleDates
import com.venusta.app.data.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.roundToInt

data class TransactionDraft(
    val amountMinor: Long, val type: TransactionType, val category: String, val account: String,
    val date: LocalDate, val note: String, val expenseSetId: String?, val attachments: List<EntryAttachment>,
    val lineItems: List<TransactionLineItem>, val minuteOfDay: Int?, val paymentMethod: String
)

data class SharedEntryDraft(
    val title: String, val amountMinor: Long, val type: TransactionType, val category: String,
    val account: String, val paidBy: String, val participants: List<String>, val date: LocalDate, val note: String,
    val attachments: List<EntryAttachment>
)

enum class AddTarget { PERSONAL, SCAN_INVOICE, SHARED_GROUP, EXPENSE_SET, TRANSFER, LOAN, SCHEDULED_PAYMENT, INVESTMENT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMenuSheet(hasGroups: Boolean, hasExpenseSets: Boolean, onDismiss: () -> Unit, onSelect: (AddTarget) -> Unit) {
    val addScrollState = rememberScrollState()
    val accents = VenustaVisuals.accents
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = accents.background
    ) {
        Box {
            AuroraBackground(Modifier.matchParentSize())
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(addScrollState)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Add", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                // The three things people add most, one tap each.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    AddQuickTile("Expense or income", Icons.AutoMirrored.Filled.ReceiptLong, Modifier.weight(1f)) { onSelect(AddTarget.PERSONAL) }
                    AddQuickTile("Scan a receipt", Icons.Default.DocumentScanner, Modifier.weight(1f)) { onSelect(AddTarget.SCAN_INVOICE) }
                    AddQuickTile("Move money", Icons.Default.SwapHoriz, Modifier.weight(1f)) { onSelect(AddTarget.TRANSFER) }
                }
                EditorLabel("Share")
                DetailsGroup {
                    AddRow("Shared group", if (hasGroups) "Split with friends" else "Make a group first", Icons.Default.Groups, hasGroups, divider = false) { onSelect(AddTarget.SHARED_GROUP) }
                    AddRow("Expense set", if (hasExpenseSets) "A trip, project or event" else "Make a set first", Icons.Default.FolderSpecial, hasExpenseSets) { onSelect(AddTarget.EXPENSE_SET) }
                }
                EditorLabel("Plan ahead")
                DetailsGroup {
                    AddRow("Loan", "Borrowed, lent, EMI or financed", Icons.Default.AccountBalance, divider = false) { onSelect(AddTarget.LOAN) }
                    AddRow("Scheduled payment", "Bills and subscriptions", Icons.Default.EventRepeat) { onSelect(AddTarget.SCHEDULED_PAYMENT) }
                }
                EditorLabel("Build wealth")
                DetailsGroup {
                    AddRow("Investment or startup", "Funds, shares, a business", Icons.AutoMirrored.Filled.TrendingUp, divider = false) { onSelect(AddTarget.INVESTMENT) }
                }
            }
        }
    }
}

/** A large glass tile with a glowing icon, for the most common things to add. */
@Composable
private fun AddQuickTile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.clip(shape).glass(shape).clickable(onClick = onClick).padding(vertical = 16.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.size(46.dp).background(auroraGradient(), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
        }
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2, minLines = 2)
    }
}

/** One row in an Add group; muted and not tappable when it needs something made first. */
@Composable
private fun AddRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean = true, divider: Boolean = true, onClick: () -> Unit) {
    val accents = VenustaVisuals.accents
    val alpha = if (enabled) 1f else .45f
    if (divider) HorizontalDivider(Modifier.padding(start = 60.dp), color = accents.glassEdge)
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = alpha))
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = accents.muted.copy(alpha = alpha))
        }
        if (enabled) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = accents.muted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateSelector(label: String, date: LocalDate, onDateChange: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = modifier.fillMaxWidth()) {
        Icon(Icons.Default.EventRepeat, null)
        Spacer(Modifier.width(8.dp))
        Text("$label: ${date.format(DateTimeFormatter.ofPattern("d MMMM yyyy"))}")
    }
    if (open) DatePickerPopup(date, onDateChange) { open = false }
}

@Composable
fun <T> SelectItemDialog(title: String, items: List<T>, label: (T) -> String, onDismiss: () -> Unit, onSelect: (T) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items.forEach { item -> OutlinedButton(onClick = { onSelect(item) }, modifier = Modifier.fillMaxWidth()) { Text(label(item)) } }
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditorSheet(
    currencyCode: String,
    customExpenseCategories: List<String>,
    customIncomeCategories: List<String> = emptyList(),
    expenseSets: List<ExpenseSet>,
    accounts: List<FinancialAccount>,
    existing: Transaction? = null,
    initialExpenseSetId: String? = null,
    onDismiss: () -> Unit,
    /** Categories and account ids used lately, newest first; they lead the pickers. */
    recentCategories: List<String> = emptyList(),
    recentAccounts: List<String> = emptyList(),
    onSave: (TransactionDraft) -> Unit
) {
    val draft = rememberEntryDraft("transaction", existing?.id, if (existing == null) initialExpenseSetId?.ifBlank { null } else null)
    var type by draft.remember("type") { mutableStateOf(existing?.type ?: TransactionType.EXPENSE) }
    var amount by draft.remember("amount") { mutableStateOf(existing?.let { minorInput(it.amountMinor) }.orEmpty()) }
    var category by draft.remember("category") { mutableStateOf(existing?.category ?: expenseCategories.first()) }
    var account by draft.remember("account") { mutableStateOf(existing?.account ?: accounts.firstOrNull { it.active }?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    var note by draft.remember("note") { mutableStateOf(existing?.note.orEmpty()) }
    var date by draft.remember("date") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now()) }
    var setId by draft.remember("setId") { mutableStateOf(existing?.expenseSetId ?: initialExpenseSetId) }
    var attachments by draft.remember("attachments") { mutableStateOf(existing?.attachments.orEmpty()) }
    var lineItems by draft.remember("lineItems") { mutableStateOf(existing?.lineItems.orEmpty()) }
    var itemized by draft.remember("itemized") { mutableStateOf(existing?.lineItems?.isNotEmpty() == true) }
    var timeText by draft.remember("timeText") { mutableStateOf(existing?.minuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty()) }
    var paymentMethod by draft.remember("paymentMethod") { mutableStateOf(existing?.paymentMethod.orEmpty()) }
    val validAmount = parseMinor(amount)?.let { it > 0 } == true
    val categories = (if (type == TransactionType.EXPENSE) (expenseCategories + customExpenseCategories).distinct() else (incomeCategories + customIncomeCategories).distinct())
        .sortedBy { name -> recentCategories.indexOf(name).let { if (it < 0) Int.MAX_VALUE else it } }
    val lineItemsValid = !itemized || (lineItems.isNotEmpty() && lineItems.all { it.description.isNotBlank() && it.category.isNotBlank() && it.amountMinor > 0 } && lineItems.sumOf { it.amountMinor } == parseMinor(amount))

    ProtectedEntrySheet(onDismiss) {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "New transaction" else "Edit transaction",
            actionLabel = when {
                existing != null -> "Save changes"
                validAmount -> "Save ${money(parseMinor(amount)!!, currencyCode)}"
                else -> "Save"
            },
            actionEnabled = validAmount && lineItemsValid && (timeText.isBlank() || parseMinuteOfDay(timeText) != null),
            onAction = { onSave(TransactionDraft(parseMinor(amount)!!, type, category, account, date, note, setId, attachments, if (itemized) lineItems else emptyList(), parseMinuteOfDay(timeText), paymentMethod)) }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Expense", type == TransactionType.EXPENSE, { type = TransactionType.EXPENSE; category = expenseCategories.first(); lineItems = lineItems.map { it.copy(category = expenseCategories.first()) } }, Modifier.weight(1f))
                Pill("Income", type == TransactionType.INCOME, { type = TransactionType.INCOME; category = incomeCategories.first(); lineItems = lineItems.map { it.copy(category = incomeCategories.first()) } }, Modifier.weight(1f))
            }
            AmountHero(amount, { amount = it }, currencyCode, isError = amount.isNotBlank() && !validAmount, focusOnOpen = existing == null && amount.isBlank())
            var pickingDate by remember { mutableStateOf(false) }
            var pickingSet by remember { mutableStateOf(false) }
            var pickingCategory by remember { mutableStateOf(false) }
            var pickingAccount by remember { mutableStateOf(false) }
            val categoryOptions = remember(categories, category) { categoryChoices((categories + category).distinct()) }
            val accountOptions = remember(accounts, account) { accountChoices(accounts, account) }
            DetailsGroup {
                PickerLine("Category", categoryOptions.firstOrNull { it.id == category }, divider = false) { pickingCategory = true }
                PickerLine(if (type == TransactionType.EXPENSE) "Paid from" else "Received into", accountOptions.firstOrNull { it.id == account }) { pickingAccount = true }
                DetailLine(Icons.Default.CalendarToday, "Date", onClick = { pickingDate = true }) { LineValue(friendlyDate(date)) }
            }
            DetailsGroup {
                DetailLine(Icons.Default.EditNote, "Note", divider = false) { LineField(note, { note = it.take(2000) }, "Add", singleLine = false) }
                DetailLine(Icons.Default.Schedule, "Time") {
                    LineField(timeText, { timeText = it.take(5) }, "Add", isError = timeText.isNotBlank() && parseMinuteOfDay(timeText) == null, keyboardType = KeyboardType.Number)
                }
                DetailLine(Icons.Default.CreditCard, "Paid with") { LineField(paymentMethod, { paymentMethod = it.take(80) }, "Add") }
                FilesLine(attachments, { attachments = it })
                if (expenseSets.isNotEmpty()) DetailLine(Icons.Default.FolderSpecial, "Expense set", onClick = { pickingSet = true }) {
                    Box {
                        LineValue(expenseSets.firstOrNull { it.id == setId }?.name ?: "None", prompt = setId == null)
                        DropdownMenu(expanded = pickingSet, onDismissRequest = { pickingSet = false }) {
                            DropdownMenuItem(text = { Text("None") }, onClick = { setId = null; pickingSet = false })
                            expenseSets.forEach { set -> DropdownMenuItem(text = { Text(set.name) }, onClick = { setId = set.id; pickingSet = false }) }
                        }
                    }
                }
                DetailLine(Icons.AutoMirrored.Filled.CallSplit, "Split into items", onClick = null) {
                    Switch(checked = itemized, onCheckedChange = { checked ->
                        itemized = checked
                        if (checked && lineItems.isEmpty()) {
                            lineItems = listOf(TransactionLineItem(UUID.randomUUID().toString(), "Item", parseMinor(amount) ?: 0L, category))
                        }
                    })
                }
            }
            if (pickingDate) DatePickerPopup(date, { date = it }) { pickingDate = false }
            if (pickingCategory) ChoicePickerSheet(
                "Category", categoryOptions, category, recentCategories, onDismiss = { pickingCategory = false },
                allowNew = { PickerChoice(it, it, categoryIcon(it)) }
            ) { category = it.id }
            if (pickingAccount) ChoicePickerSheet(
                if (type == TransactionType.EXPENSE) "Paid from" else "Received into", accountOptions, account, recentAccounts,
                onDismiss = { pickingAccount = false }
            ) { account = it.id }
            if (itemized) {
                lineItems.forEach { line ->
                    ManualLineItemEditor(
                        draft = draft,
                        line = line,
                        currencyCode = currencyCode,
                        categories = categories,
                        onChange = { changed -> lineItems = lineItems.map { if (it.id == line.id) changed else it } },
                        onDelete = { lineItems = lineItems.filterNot { it.id == line.id } }
                    )
                }
                OutlinedButton(onClick = {
                    val remainder = ((parseMinor(amount) ?: 0L) - lineItems.sumOf { it.amountMinor }).coerceAtLeast(0L)
                    lineItems = lineItems + TransactionLineItem(UUID.randomUUID().toString(), "New item", remainder, category)
                }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Add item") }
                val difference = (parseMinor(amount) ?: 0L) - lineItems.sumOf { it.amountMinor }
                Text(
                    if (difference == 0L && lineItems.isNotEmpty()) "Items equal the transaction total." else "Items must equal the transaction total. Difference: ${money(kotlin.math.abs(difference), currencyCode)}",
                    color = if (difference == 0L && lineItems.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

/** "14:30", or "1430" and "930" from a number keypad without a colon. */
internal fun parseMinuteOfDay(value: String): Int? {
    if (value.isBlank()) return null
    val trimmed = value.trim().replace('.', ':')
    val parts = if (':' !in trimmed && trimmed.length in 3..4 && trimmed.all(Char::isDigit)) listOf(trimmed.dropLast(2), trimmed.takeLast(2)) else trimmed.split(':')
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    return if (hour in 0..23 && minute in 0..59) hour * 60 + minute else null
}

@Composable
private fun ManualLineItemEditor(
    draft: com.venusta.app.EntryDraft,
    line: TransactionLineItem,
    currencyCode: String,
    categories: List<String>,
    onChange: (TransactionLineItem) -> Unit,
    onDelete: () -> Unit
) {
    var amountText by draft.remember("line-amount:${line.id}") { mutableStateOf("%.2f".format(line.amountMinor / 100.0)) }
    AppCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            OutlinedTextField(line.description, { onChange(line.copy(description = it.take(160))) }, label = { Text("Item") }, modifier = Modifier.weight(1f))
            IconButton(onClick = onDelete) { Icon(Icons.Default.DeleteOutline, "Remove item") }
        }
        OutlinedTextField(
            amountText,
            { value -> amountText = value; onChange(line.copy(amountMinor = parseMinor(value) ?: 0L)) },
            label = { Text("Item amount") },
            prefix = { Text("$currencyCode ") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text("Item category", style = MaterialTheme.typography.labelLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categories) { option -> Pill(option, line.category == option, { onChange(line.copy(category = option)) }) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SharedEntryEditorSheet(group: FriendGroup, accounts: List<FinancialAccount>, customExpenseCategories: List<String> = emptyList(), customIncomeCategories: List<String> = emptyList(), existing: SharedExpense? = null, initialType: TransactionType = TransactionType.EXPENSE, currencyCode: String = "EUR", selfName: String? = null, onDismiss: () -> Unit, onSave: (SharedEntryDraft) -> Unit) {
    val draft = rememberEntryDraft("shared-entry", existing?.id, group.id)
    var type by draft.remember("type") { mutableStateOf(existing?.type ?: initialType) }
    var title by draft.remember("title") { mutableStateOf(existing?.title.orEmpty()) }
    var amount by draft.remember("amount") { mutableStateOf(existing?.let { minorInput(it.amountMinor) }.orEmpty()) }
    var category by draft.remember("category") { mutableStateOf(existing?.category ?: if (type == TransactionType.EXPENSE) expenseCategories.first() else incomeCategories.first()) }
    var account by draft.remember("account") { mutableStateOf(existing?.account ?: accounts.firstOrNull { it.active }?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    var payer by draft.remember("payer") { mutableStateOf(existing?.paidBy ?: defaultSharedPayer(group.members, selfName)) }
    var selected by draft.remember("selected") { mutableStateOf(existing?.participants?.toSet() ?: group.members.toSet()) }
    var note by draft.remember("note") { mutableStateOf(existing?.note.orEmpty()) }
    var date by draft.remember("date") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now()) }
    var attachments by draft.remember("attachments") { mutableStateOf(existing?.attachments.orEmpty()) }
    val categories = if (type == TransactionType.EXPENSE) (expenseCategories + customExpenseCategories).distinct() else (incomeCategories + customIncomeCategories).distinct()
    val valid = title.isNotBlank() && parseMinor(amount)?.let { it > 0 } == true && selected.isNotEmpty()
    ProtectedEntrySheet(onDismiss) {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "New shared entry" else "Edit shared entry",
            actionLabel = when {
                existing != null -> "Save changes"
                parseMinor(amount)?.let { it > 0 } == true -> "Add ${money(parseMinor(amount)!!, currencyCode)} to ${group.name}"
                else -> "Add to group"
            },
            actionEnabled = valid,
            onAction = { onSave(SharedEntryDraft(title, parseMinor(amount)!!, type, category, account, payer, selected.toList(), date, note, attachments)) }
        ) {
            val expense = type == TransactionType.EXPENSE
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Expense", expense, { type = TransactionType.EXPENSE; category = expenseCategories.first() }, Modifier.weight(1f))
                Pill("Income", !expense, { type = TransactionType.INCOME; category = incomeCategories.first() }, Modifier.weight(1f))
            }
            val amountMinor = parseMinor(amount)
            AmountHero(amount, { amount = it }, currencyCode, isError = amount.isNotBlank() && amountMinor?.let { it > 0 } != true, focusOnOpen = existing == null && amount.isBlank())
            if (amountMinor != null && amountMinor > 0 && selected.isNotEmpty()) {
                EditorHint("${money(amountMinor / selected.size, currencyCode)} each for ${selected.size} ${if (selected.size == 1) "person" else "people"}")
            }
            val memberChoices = remember(group.members) { group.members.map { PickerChoice(it, it, Icons.Default.Person) } }
            DetailsGroup {
                TextLine(Icons.Default.Label, if (expense) "What" else "Source", title, { title = it.take(160) }, placeholder = if (expense) "Dinner" else "Refund", divider = false, isError = false)
                CategoryLine(categories, category) { category = it }
                ChoiceLine(if (expense) "Paid by" else "Received by", memberChoices, payer) { payer = it }
                AccountLine("Account", accounts, account) { account = it }
                DateLine(date) { date = it }
            }
            DetailsGroup {
                DetailLine(Icons.Default.Groups, if (expense) "Split between" else "Share between", divider = false) {
                    LineValue(if (selected.size == group.members.size) "Everyone" else "${selected.size} of ${group.members.size}")
                }
                FlowRow(Modifier.fillMaxWidth().padding(start = 48.dp, end = 14.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.members.forEach { member ->
                        FilterChip(
                            selected = member in selected,
                            onClick = { selected = if (member in selected) selected - member else selected + member },
                            label = { Text(member) }
                        )
                    }
                }
                if (selected.isEmpty()) EditorHint("Pick at least one person.", error = true)
                NoteLine(note, { note = it })
                FilesLine(attachments) { attachments = it }
            }
        }
    }
}

/** Attachments as one row: tap to add; each file shows as a small chip under the row. */
@Composable
internal fun FilesLine(attachments: List<EntryAttachment>, onChange: (List<EntryAttachment>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val selected = uris.take((MAX_ATTACHMENTS_PER_ENTRY - attachments.size).coerceAtLeast(0))
        scope.launch {
            val added = mutableListOf<EntryAttachment>()
            selected.forEach { uri -> readAttachment(context, uri).onSuccess { added += it }.onFailure { error = it.message ?: "Could not attach file" } }
            if (added.isNotEmpty()) onChange((attachments + added).distinctBy { it.id }.take(MAX_ATTACHMENTS_PER_ENTRY))
        }
    }
    val full = attachments.size >= MAX_ATTACHMENTS_PER_ENTRY
    DetailLine(
        Icons.Default.AttachFile, "Files",
        onClick = if (full) null else ({ error = null; launcher.launch(arrayOf("image/*", "application/pdf", "text/*", "application/octet-stream")) })
    ) {
        LineValue(
            when {
                attachments.isEmpty() -> "Add"
                full -> "${attachments.size} of $MAX_ATTACHMENTS_PER_ENTRY"
                else -> "${attachments.size} · Add"
            },
            prompt = attachments.isEmpty()
        )
    }
    if (attachments.isNotEmpty() || error != null) Column(Modifier.padding(start = 48.dp, end = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        attachments.forEach { attachment ->
            InputChip(
                selected = false, onClick = { openAttachment(context, attachment) },
                label = { Text(attachment.fileName, maxLines = 1) },
                trailingIcon = {
                    IconButton(onClick = { onChange(attachments.filterNot { it.id == attachment.id }) }, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Close, "Remove ${attachment.fileName}") }
                }
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
fun CreateExpenseSetDialog(existing: ExpenseSet? = null, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    val draft = rememberEntryDraft("expense-set", existing?.id)
    var name by draft.remember("name") { mutableStateOf(existing?.name.orEmpty()) }
    var description by draft.remember("description") { mutableStateOf(existing?.description.orEmpty()) }
    AlertDialog(onDismissRequest = {}, title = { EntryEditorHeader(if (existing == null) "Create expense set" else "Edit expense set", draft, existing != null, onDismiss) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, { name = it.take(120) }, label = { Text("Name") }, placeholder = { Text("Japan trip") }, singleLine = true)
            OutlinedTextField(description, { description = it.take(500) }, label = { Text("Description (optional)") })
        }
    }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { draft.save { onSave(name, description) }; onDismiss() }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

data class LoanDraft(
    val counterparty: String,
    val direction: LoanDirection,
    val principalMinor: Long,
    val account: String,
    val startDate: LocalDate,
    val planType: LoanPlanType,
    val annualInterestBps: Int,
    val termMonths: Int,
    val dueDay: Int,
    val monthlyPaymentMinor: Long,
    val note: String,
    val firstDueDate: LocalDate,
    val reminderDaysBefore: Int,
    val customRepayments: List<PlannedLoanPayment>,
    val paidInstallments: Int,
    val cashTreatment: LoanCashTreatment,
    val currentlyAvailableCashMinor: Long,
    val reconciledBalanceMinor: Long?,
    val purpose: LoanPurpose,
    val downPaymentMinor: Long,
    val interestMode: LoanInterestMode
)

data class LoanPaymentDraft(
    val amountMinor: Long,
    val principalMinor: Long,
    val interestMinor: Long,
    val account: String,
    val date: LocalDate,
    val note: String,
    val scheduledDueEpochDay: Long?
)

internal fun calculateEmiPaymentMinor(principalMinor: Long, annualInterestBps: Int, months: Int): Long {
    if (principalMinor <= 0 || months <= 0) return 0
    val monthlyRate = annualInterestBps / 10_000.0 / 12.0
    if (monthlyRate == 0.0) return kotlin.math.ceil(principalMinor.toDouble() / months).toLong()
    val factor = Math.pow(1.0 + monthlyRate, months.toDouble())
    return kotlin.math.round(principalMinor * monthlyRate * factor / (factor - 1.0)).toLong()
}

/** Returns the nominal annual rate in basis points implied by a fixed amortising payment. */
internal fun deriveAnnualInterestBps(principalMinor: Long, monthlyPaymentMinor: Long, months: Int): Int? {
    if (principalMinor <= 0 || monthlyPaymentMinor <= 0 || months <= 0) return null
    val total = monthlyPaymentMinor.toDouble() * months
    if (total + 0.5 < principalMinor) return null
    if (kotlin.math.abs(total - principalMinor) < 1.0) return 0
    fun payment(rate: Double): Double {
        if (rate == 0.0) return principalMinor.toDouble() / months
        val factor = Math.pow(1.0 + rate, months.toDouble())
        return principalMinor * rate * factor / (factor - 1.0)
    }
    var low = 0.0
    var high = 1.0
    if (payment(high) < monthlyPaymentMinor) return null
    repeat(100) {
        val mid = (low + high) / 2.0
        if (payment(mid) < monthlyPaymentMinor) low = mid else high = mid
    }
    return (((low + high) / 2.0) * 12.0 * 10_000.0).roundToInt().coerceIn(0, 1_000_000)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanEditorSheet(currencyCode: String, accounts: List<FinancialAccount>, existing: Loan? = null, onDismiss: () -> Unit, onSave: (LoanDraft) -> Unit) {
    val draft = rememberEntryDraft("loan", existing?.id)
    var counterparty by draft.remember("counterparty") { mutableStateOf(existing?.counterparty.orEmpty()) }
    var direction by draft.remember("direction") { mutableStateOf(existing?.direction ?: LoanDirection.BORROWED) }
    var principal by draft.remember("principal") { mutableStateOf(existing?.let { minorInput(it.principalMinor) }.orEmpty()) }
    var account by draft.remember("account") { mutableStateOf(existing?.account ?: accounts.firstOrNull { it.active }?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    var purpose by draft.remember("purpose") { mutableStateOf(existing?.purpose ?: LoanPurpose.CASH) }
    var downPayment by draft.remember("downPayment") { mutableStateOf(existing?.downPaymentMinor?.takeIf { it > 0 }?.let { minorInput(it) }.orEmpty()) }
    var plan by draft.remember("plan") { mutableStateOf(existing?.planType ?: LoanPlanType.ONE_TIME) }
    var interestMode by draft.remember("interestMode") { mutableStateOf(existing?.interestMode ?: LoanInterestMode.KNOWN_RATE) }
    var apr by draft.remember("apr") { mutableStateOf(existing?.let { minorInput(it.annualInterestBps) } ?: "0") }
    var months by draft.remember("months") { mutableStateOf(existing?.termMonths?.toString() ?: "1") }
    var monthlyPayment by draft.remember("monthlyPayment") { mutableStateOf(existing?.monthlyPaymentMinor?.takeIf { it > 0 }?.let { minorInput(it) }.orEmpty()) }
    var date by draft.remember("date") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.startEpochDay) } ?: LocalDate.now()) }
    var firstDueDate by draft.remember("firstDueDate") {
        mutableStateOf(existing?.firstDueEpochDay?.let(LocalDate::ofEpochDay) ?: (existing?.let { LocalDate.ofEpochDay(it.startEpochDay).plusMonths(1) } ?: LocalDate.now().plusMonths(1)))
    }
    var reminderDays by draft.remember("reminderDays") { mutableIntStateOf(existing?.reminderDaysBefore ?: 1) }
    var paidInstallments by draft.remember("paidInstallments") { mutableStateOf("0") }
    var paidInstallmentsEdited by draft.remember("paidInstallmentsEdited") { mutableStateOf(existing != null) }
    var customRepayments by draft.remember("customRepayments") { mutableStateOf(existing?.customRepayments.orEmpty()) }
    var addingCustom by draft.remember("addingCustom") { mutableStateOf(false) }
    var note by draft.remember("note") { mutableStateOf(existing?.note.orEmpty()) }
    var cashTreatment by draft.remember("cashTreatment") { mutableStateOf(existing?.cashTreatment ?: LoanCashTreatment.FULL_HISTORY) }
    var cashTreatmentEdited by draft.remember("cashTreatmentEdited") { mutableStateOf(existing != null) }
    var availableCash by draft.remember("availableCash") {
        mutableStateOf(existing?.initialCashImpactMinor?.takeIf { it > 0 }?.let { minorInput(it) }.orEmpty())
    }
    var reconciledBalance by draft.remember("reconciledBalance") {
        mutableStateOf(existing?.reconciledBalanceMinor?.let { minorInput(it) }.orEmpty())
    }
    var monthlyPaymentEdited by draft.remember("monthlyPaymentEdited") { mutableStateOf(existing != null && existing.monthlyPaymentMinor > 0) }
    val principalMinor = parseMinor(principal)
    val enteredAnnualBps = apr.toBigDecimalOrNull()?.movePointRight(2)?.toInt()
    val term = months.toIntOrNull()
    val due = firstDueDate.dayOfMonth
    val fixedPayment = parseMinor(monthlyPayment) ?: 0L
    val derivedAnnualBps = if (principalMinor != null && term != null) deriveAnnualInterestBps(principalMinor, fixedPayment, term) else null
    val annualBps = when (interestMode) {
        LoanInterestMode.DERIVED_FROM_PAYMENT -> derivedAnnualBps
        LoanInterestMode.KNOWN_RATE, LoanInterestMode.VARIABLE_RATE -> enteredAnnualBps
    }
    val availableCashMinor = parseMinor(availableCash) ?: 0L
    val reconciledBalanceMinor = if (reconciledBalance.isBlank()) null else parseMinor(reconciledBalance)
    val downPaymentMinor = parseMinor(downPayment) ?: 0L
    val valid = counterparty.isNotBlank() && principalMinor?.let { it > 0 } == true &&
        annualBps != null && annualBps in 0..1_000_000 && term != null && term in 1..1_200 &&
        due in 1..31 && (plan !in setOf(LoanPlanType.MONTHLY, LoanPlanType.EMI) || fixedPayment > 0) &&
        !firstDueDate.isBefore(date) && (plan != LoanPlanType.CUSTOM || customRepayments.isNotEmpty()) &&
        paidInstallments.toIntOrNull()?.let { it in 0..1_200 } == true &&
        (cashTreatment != LoanCashTreatment.CURRENT_REMAINDER || (availableCashMinor in 0..principalMinor)) &&
        (reconciledBalance.isBlank() || reconciledBalanceMinor?.let { it >= 0 } == true) && downPaymentMinor >= 0 &&
        (purpose == LoanPurpose.CASH || (direction == LoanDirection.BORROWED && cashTreatment != LoanCashTreatment.CURRENT_REMAINDER))
    val emi = if (principalMinor != null && annualBps != null && term != null) calculateEmiPaymentMinor(principalMinor, annualBps, term) else 0L
    val previewLoan = if (principalMinor != null && annualBps != null && term != null) Loan(
        id = existing?.id ?: "preview", counterparty = counterparty.ifBlank { "Lender" }, direction = direction,
        principalMinor = principalMinor, account = account, startEpochDay = date.toEpochDay(), planType = plan,
        annualInterestBps = annualBps, termMonths = term, dueDay = due, monthlyPaymentMinor = fixedPayment,
        firstDueEpochDay = firstDueDate.toEpochDay(), customRepayments = customRepayments,
        cashTreatment = cashTreatment, initialCashImpactMinor = if (purpose == LoanPurpose.CASH) when (cashTreatment) {
            LoanCashTreatment.FULL_HISTORY -> principalMinor
            LoanCashTreatment.LIABILITY_ONLY -> 0L
            LoanCashTreatment.CURRENT_REMAINDER -> availableCashMinor
        } else 0L,
        purpose = purpose, downPaymentMinor = downPaymentMinor,
        initialAccountChangeMinor = if (purpose != LoanPurpose.CASH) {
            if (cashTreatment == LoanCashTreatment.FULL_HISTORY) -downPaymentMinor else 0L
        } else if (direction == LoanDirection.BORROWED) when (cashTreatment) {
            LoanCashTreatment.FULL_HISTORY -> principalMinor
            LoanCashTreatment.LIABILITY_ONLY -> 0L
            LoanCashTreatment.CURRENT_REMAINDER -> availableCashMinor
        } else -when (cashTreatment) {
            LoanCashTreatment.FULL_HISTORY -> principalMinor
            LoanCashTreatment.LIABILITY_ONLY -> 0L
            LoanCashTreatment.CURRENT_REMAINDER -> availableCashMinor
        }
    ) else null
    val dueByToday = previewLoan?.let { loanScheduleDates(it).count { dueDate -> !dueDate.isAfter(LocalDate.now()) } } ?: 0
    val confirmedPaid = paidInstallments.toIntOrNull() ?: 0
    val estimatedRemaining = previewLoan?.let { loan ->
        val payments = historicalLoanPayments(loan, confirmedPaid)
        loanOutstandingPrincipal(loan, FinanceState(loans = listOf(loan), loanPayments = payments))
    }

    LaunchedEffect(date, firstDueDate, plan, term, existing) {
        if (existing == null && !paidInstallmentsEdited && plan in setOf(LoanPlanType.MONTHLY, LoanPlanType.EMI)) {
            paidInstallments = dueByToday.toString()
        }
        if (existing == null && !cashTreatmentEdited) {
            cashTreatment = if (date.isBefore(LocalDate.now())) LoanCashTreatment.LIABILITY_ONLY else LoanCashTreatment.FULL_HISTORY
        }
    }
    LaunchedEffect(direction) {
        if (direction == LoanDirection.LENT) purpose = LoanPurpose.CASH
    }
    LaunchedEffect(purpose) {
        if (purpose != LoanPurpose.CASH && cashTreatment == LoanCashTreatment.CURRENT_REMAINDER) {
            cashTreatment = if (date.isBefore(LocalDate.now())) LoanCashTreatment.LIABILITY_ONLY else LoanCashTreatment.FULL_HISTORY
        }
    }
    LaunchedEffect(plan) {
        if (plan !in setOf(LoanPlanType.MONTHLY, LoanPlanType.EMI) && interestMode == LoanInterestMode.DERIVED_FROM_PAYMENT) {
            interestMode = LoanInterestMode.KNOWN_RATE
        }
    }
    LaunchedEffect(emi, plan, existing) {
        if (plan == LoanPlanType.EMI && !monthlyPaymentEdited && emi > 0) {
            monthlyPayment = minorInput(emi)
        }
    }

    ProtectedEntrySheet(onDismiss) {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "New loan" else "Edit loan",
            actionLabel = if (existing == null) principalMinor?.takeIf { it > 0 }?.let { "Add ${money(it, currencyCode)} loan" } ?: "Add loan" else "Save changes",
            actionEnabled = valid,
            onAction = {
                onSave(LoanDraft(counterparty, direction, principalMinor!!, account, date, plan, annualBps!!, term!!, due, fixedPayment, note, firstDueDate, reminderDays, customRepayments, paidInstallments.toInt(), cashTreatment, availableCashMinor, reconciledBalanceMinor, purpose, downPaymentMinor, interestMode))
            }
        ) {
            val borrowed = direction == LoanDirection.BORROWED
            val monthlyPlan = plan == LoanPlanType.EMI || plan == LoanPlanType.MONTHLY
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LoanDirection.entries.forEach { option -> Pill(option.label, direction == option, { direction = option }, Modifier.weight(1f)) }
            }
            AmountHero(principal, { principal = it }, currencyCode, isError = principal.isNotBlank() && principalMinor?.let { it > 0 } != true, focusOnOpen = existing == null && principal.isBlank())
            EditorHint(
                if (purpose == LoanPurpose.CASH) "Money owed, not income or spending. Only interest shows in reports."
                else "The financed amount is debt, not cash." + (principalMinor?.let { " Purchase total ${money(it + downPaymentMinor, currencyCode)}." } ?: "")
            )
            DetailsGroup {
                TextLine(Icons.Default.Person, if (borrowed) "From" else "To", counterparty, { counterparty = it.take(120) }, placeholder = if (borrowed) "Friend, lender or bank" else "Person or organisation", divider = false)
                if (borrowed) OptionLine(Icons.Default.Category, "Loan type", LoanPurpose.entries, purpose, { it.label }) { purpose = it }
                if (purpose != LoanPurpose.CASH) MoneyLine(Icons.Default.Payments, "Down payment", downPayment, { downPayment = it }, currencyCode)
                AccountLine(if (purpose != LoanPurpose.CASH) "Paid from" else if (borrowed) "Received into" else "Paid from", accounts, account) { account = it }
                DateLine(date, "Start date") { selected ->
                    date = selected
                    if (existing == null || firstDueDate.isBefore(selected)) firstDueDate = selected.plusMonths(1)
                }
            }

            EditorLabel("Repayment")
            DetailsGroup {
                OptionLine(Icons.Default.Repeat, "Plan", LoanPlanType.entries, plan, { it.label }, divider = false) { plan = it }
                if (monthlyPlan) {
                    TextLine(Icons.Default.DateRange, "Months", months, { months = it.filter(Char::isDigit).take(4) }, placeholder = "12", keyboardType = KeyboardType.Number, isError = term == null || term !in 1..1_200)
                    MoneyLine(
                        Icons.Default.Payments, if (plan == LoanPlanType.EMI) "Monthly EMI" else "Monthly payment", monthlyPayment,
                        { monthlyPayment = it; monthlyPaymentEdited = true }, currencyCode, isError = fixedPayment <= 0,
                        placeholder = if (emi > 0) minorInput(emi) else "0.00"
                    )
                }
                OptionLine(
                    Icons.Default.Percent, "Interest",
                    LoanInterestMode.entries.filter { it != LoanInterestMode.DERIVED_FROM_PAYMENT || monthlyPlan },
                    interestMode, { it.label }
                ) { interestMode = it }
                if (interestMode != LoanInterestMode.DERIVED_FROM_PAYMENT) {
                    DetailLine(Icons.Default.Percent, if (interestMode == LoanInterestMode.VARIABLE_RATE) "Current rate" else "Annual rate") {
                        Box(Modifier.width(72.dp)) { LineField(apr, { apr = it }, "0", isError = enteredAnnualBps == null, keyboardType = KeyboardType.Decimal) }
                        Text(" %", style = MaterialTheme.typography.bodyLarge, color = VenustaVisuals.accents.muted)
                    }
                } else {
                    DetailLine(Icons.Default.Calculate, "Rate from payment") {
                        LineValue(derivedAnnualBps?.let { "${"%.2f".format(it / 100.0)} %" } ?: "Payment too low", prompt = derivedAnnualBps == null)
                    }
                }
                if (plan != LoanPlanType.CUSTOM) DateLine(firstDueDate, if (plan == LoanPlanType.ONE_TIME) "Due" else "First due") { firstDueDate = it }
                if (plan == LoanPlanType.CUSTOM) {
                    customRepayments.sortedBy { it.dueEpochDay }.forEach { payment ->
                        DetailLine(Icons.Default.Event, friendlyDate(LocalDate.ofEpochDay(payment.dueEpochDay))) {
                            LineValue(money(payment.amountMinor, currencyCode))
                            IconButton(onClick = { customRepayments = customRepayments.filterNot { it.id == payment.id } }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, "Remove repayment", Modifier.size(18.dp))
                            }
                        }
                    }
                    DetailLine(Icons.Default.Add, "Add a repayment", onClick = { addingCustom = true }) {
                        LineValue(if (customRepayments.isEmpty()) "Needed" else "${customRepayments.size} set", prompt = customRepayments.isEmpty())
                    }
                }
                OptionLine(Icons.Default.NotificationsActive, "Remind me", listOf(1, 3), reminderDays, { if (it == 1) "1 day before" else "$it days before" }) { reminderDays = it }
            }
            if (interestMode == LoanInterestMode.DERIVED_FROM_PAYMENT && derivedAnnualBps != null) {
                val totalRepayment = fixedPayment * (term ?: 0)
                EditorHint("${term ?: 0} × ${money(fixedPayment, currencyCode)} = ${money(totalRepayment, currencyCode)}; about ${money((totalRepayment - (principalMinor ?: 0)).coerceAtLeast(0), currencyCode)} in interest.")
            } else if (plan == LoanPlanType.EMI && emi > 0 && fixedPayment != emi) {
                EditorHint("Calculated EMI is ${money(emi, currencyCode)}. Keep the lender's exact amount if it differs.")
            }

            EditorLabel("Today's money")
            DetailsGroup {
                OptionLine(
                    Icons.Default.AccountBalanceWallet, "Cash effect",
                    LoanCashTreatment.entries.filter { purpose == LoanPurpose.CASH || it != LoanCashTreatment.CURRENT_REMAINDER },
                    cashTreatment, { it.label }, divider = false
                ) { cashTreatment = it; cashTreatmentEdited = true }
                if (cashTreatment == LoanCashTreatment.CURRENT_REMAINDER) {
                    MoneyLine(Icons.Default.Savings, "Still have", availableCash, { availableCash = it }, currencyCode, isError = principalMinor != null && availableCashMinor !in 0..principalMinor)
                }
                if (existing == null && monthlyPlan) {
                    TextLine(Icons.Default.TaskAlt, "Already paid", paidInstallments, { paidInstallments = it.filter(Char::isDigit).take(4); paidInstallmentsEdited = true }, placeholder = "0", keyboardType = KeyboardType.Number)
                }
                if (date.isBefore(LocalDate.now()) || existing?.reconciledBalanceMinor != null) {
                    MoneyLine(Icons.Default.Balance, "Lender says", reconciledBalance, { reconciledBalance = it }, currencyCode, placeholder = "Optional")
                }
                NoteLine(note, { note = it })
            }
            EditorHint(
                when (cashTreatment) {
                    LoanCashTreatment.LIABILITY_ONLY -> if (purpose == LoanPurpose.CASH) "Tracks the debt only; your cash today stays the same. Best for an older loan." else "Tracks the debt only; the old down payment is not taken again."
                    LoanCashTreatment.CURRENT_REMAINDER -> "Adds only the borrowed cash you still have to ${accounts.firstOrNull { it.id == account }?.name ?: "the account"}."
                    LoanCashTreatment.FULL_HISTORY -> if (purpose == LoanPurpose.CASH) "Adds the full amount to the account and replays past repayments." else "Takes the down payment from the account now."
                } + if (existing == null && monthlyPlan) " $dueByToday instalment(s) were due by today" + (estimatedRemaining?.let { "; about ${money(it, currencyCode)} left." } ?: ".") else ""
            )
        }
    }

    if (addingCustom) {
        var customDate by draft.remember("customDate") { mutableStateOf(firstDueDate) }
        var customAmount by draft.remember("customAmount") { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {}, title = { Text("Add custom repayment") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(customAmount, { customAmount = it }, label = { Text("Expected payment") }, prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                DateSelector("Due date", customDate, { customDate = it })
            } },
            confirmButton = { TextButton(enabled = parseMinor(customAmount)?.let { it > 0 } == true && !customDate.isBefore(date), onClick = {
                customRepayments = customRepayments + PlannedLoanPayment(UUID.randomUUID().toString(), customDate.toEpochDay(), parseMinor(customAmount)!!)
                addingCustom = false
                customAmount = ""
            }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { addingCustom = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanPaymentEditorSheet(
    loan: Loan,
    outstandingMinor: Long,
    currencyCode: String,
    accounts: List<FinancialAccount>,
    existing: LoanPayment? = null,
    scheduledDueDate: LocalDate? = null,
    suggestedAmountMinor: Long? = null,
    suggestedInterestMinor: Long? = null,
    onDismiss: () -> Unit,
    onSave: (LoanPaymentDraft) -> Unit
) {
    val draft = rememberEntryDraft("loan-payment", existing?.id, if (existing == null) "${loan.id}/${scheduledDueDate?.toEpochDay()}" else loan.id)
    val monthlyInterest = (suggestedInterestMinor
        ?: kotlin.math.round(outstandingMinor * (loan.annualInterestBps / 10_000.0 / 12.0)).toLong()).coerceAtLeast(0)
    val suggestedTotal = when (loan.planType) {
        LoanPlanType.EMI -> (loan.monthlyPaymentMinor.takeIf { it > 0 }
            ?: calculateEmiPaymentMinor(loan.principalMinor, loan.annualInterestBps, loan.termMonths)).coerceAtMost(outstandingMinor + monthlyInterest)
        LoanPlanType.MONTHLY -> loan.monthlyPaymentMinor.coerceAtMost(outstandingMinor + monthlyInterest)
        LoanPlanType.ONE_TIME -> outstandingMinor + monthlyInterest
        LoanPlanType.CUSTOM -> suggestedAmountMinor ?: 0L
    }
    val suggestedPrincipal = (suggestedTotal - monthlyInterest).coerceIn(0, outstandingMinor)
    var total by draft.remember("total") { mutableStateOf(existing?.let { minorInput(it.amountMinor) } ?: suggestedTotal.takeIf { it > 0 }?.let { minorInput(it) }.orEmpty()) }
    var principal by draft.remember("principal") { mutableStateOf(existing?.let { minorInput(it.principalMinor) } ?: suggestedPrincipal.takeIf { it > 0 }?.let { minorInput(it) }.orEmpty()) }
    var interest by draft.remember("interest") { mutableStateOf(existing?.let { minorInput(it.interestMinor) } ?: monthlyInterest.takeIf { it > 0 }?.let { minorInput(it) } ?: "0") }
    var account by draft.remember("account") { mutableStateOf(existing?.account ?: loan.account) }
    var date by draft.remember("date") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now()) }
    var note by draft.remember("note") { mutableStateOf(existing?.note.orEmpty()) }
    val totalMinor = parseMinor(total); val principalMinor = parseMinor(principal); val interestMinor = parseMinor(interest)
    val available = outstandingMinor + (existing?.principalMinor ?: 0L)
    val valid = totalMinor?.let { it > 0 } == true && principalMinor != null && interestMinor != null && principalMinor >= 0 && interestMinor >= 0 && principalMinor + interestMinor == totalMinor && principalMinor <= available

    ProtectedEntrySheet(onDismiss) {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "Record loan payment" else "Edit loan payment",
            actionLabel = if (existing == null) totalMinor?.takeIf { it > 0 }?.let { "Save ${money(it, currencyCode)}" } ?: "Save payment" else "Save changes",
            actionEnabled = valid,
            onAction = { onSave(LoanPaymentDraft(totalMinor!!, principalMinor!!, interestMinor!!, account, date, note, existing?.scheduledDueEpochDay ?: scheduledDueDate?.toEpochDay())) }
        ) {
            val accents = VenustaVisuals.accents
            Text(
                "${loan.counterparty} · ${loan.planType.label} · ${money(available, currencyCode)} left" +
                    (scheduledDueDate?.let { " · due ${friendlyDate(it)}" } ?: ""),
                style = MaterialTheme.typography.bodyMedium, color = accents.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
            // The parts follow the total, and each part follows the other, so they always add up.
            AmountHero(total, { value ->
                total = value
                val t = parseMinor(value) ?: return@AmountHero
                val i = (parseMinor(interest) ?: 0L).coerceAtMost(t)
                val p = (t - i).coerceAtMost(available)
                principal = minorInput(p); interest = minorInput(t - p)
            }, currencyCode, isError = total.isNotBlank() && (totalMinor ?: 0L) <= 0, focusOnOpen = existing == null && total.isBlank())
            DetailsGroup {
                MoneyLine(Icons.Default.AccountBalance, "Principal", principal, { value ->
                    principal = value
                    val t = totalMinor; val p = parseMinor(value)
                    if (t != null && p != null && p <= t) interest = minorInput(t - p)
                }, currencyCode, isError = principalMinor == null || principalMinor > available, divider = false)
                MoneyLine(Icons.Default.Percent, "Interest", interest, { value ->
                    interest = value
                    val t = totalMinor; val i = parseMinor(value)
                    if (t != null && i != null && i <= t) principal = minorInput(t - i)
                }, currencyCode, isError = interestMinor == null)
                AccountLine(if (loan.direction == LoanDirection.BORROWED) "Paid from" else "Received into", accounts, account) { account = it }
                DateLine(date) { date = it }
                NoteLine(note, { note = it })
            }
            when {
                principalMinor != null && principalMinor > available -> EditorHint("Principal is more than the ${money(available, currencyCode)} left.", error = true)
                totalMinor != null && principalMinor != null && interestMinor != null && principalMinor + interestMinor != totalMinor ->
                    EditorHint("Principal and interest must add up to the total.", error = true)
                else -> EditorHint("Interest counts as ${if (loan.direction == LoanDirection.BORROWED) "spending" else "income"}; principal only pays down the loan.")
            }
        }
    }
}

@Composable
fun TransferDialog(accounts: List<FinancialAccount>, existing: AccountTransfer? = null, currencyCode: String = "EUR", onDismiss: () -> Unit, onSave: (Long, String, String, LocalDate, String) -> Unit) {
    val draft = rememberEntryDraft("transfer", existing?.id)
    var amount by draft.remember("amount") { mutableStateOf(existing?.let { minorInput(it.amountMinor) }.orEmpty()) }
    val active = accounts.filter { it.active }
    var from by draft.remember("from") { mutableStateOf(existing?.fromAccount ?: active.firstOrNull()?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    var to by draft.remember("to") { mutableStateOf(existing?.toAccount ?: active.drop(1).firstOrNull()?.id ?: DEFAULT_CASH_ACCOUNT_ID) }
    var note by draft.remember("note") { mutableStateOf(existing?.note.orEmpty()) }
    var date by draft.remember("date") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now()) }
    val validAmount = parseMinor(amount)?.let { it > 0 } == true
    ProtectedEntrySheet(onDismiss) {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "Move money" else "Edit transfer",
            actionLabel = when {
                existing != null -> "Save changes"
                validAmount -> "Move ${money(parseMinor(amount)!!, currencyCode)}"
                else -> "Move"
            },
            actionEnabled = validAmount && from != to,
            onAction = { onSave(parseMinor(amount)!!, from, to, date, note); onDismiss() }
        ) {
            AmountHero(amount, { amount = it }, currencyCode, isError = amount.isNotBlank() && !validAmount, focusOnOpen = existing == null && amount.isBlank())
            EditorHint(
                if (from == to) "Pick two different accounts." else "Moves money between your accounts. It is not income or spending.",
                error = from == to
            )
            DetailsGroup {
                AccountLine("From", accounts, from, divider = false) { from = it }
                Box {
                    AccountLine("To", accounts, to) { to = it }
                    // Swap sits on the divider between the two accounts.
                    FilledTonalIconButton(
                        onClick = { val old = from; from = to; to = old },
                        modifier = Modifier.align(Alignment.TopCenter).offset(y = (-18).dp).size(36.dp)
                    ) { Icon(Icons.Default.SwapVert, "Swap accounts", Modifier.size(18.dp)) }
                }
                DateLine(date) { date = it }
                NoteLine(note, { note = it })
            }
        }
    }
}

data class ScheduledPaymentDraft(
    val title: String,
    val amountMinor: Long,
    val category: String,
    val account: String,
    val startDate: LocalDate,
    val intervalCount: Int,
    val intervalUnit: ScheduleIntervalUnit,
    val reminderDaysBefore: Int,
    val note: String,
    val active: Boolean
)

private enum class SchedulePreset(val label: String) { MONTHLY("Monthly"), QUARTERLY("Quarterly"), YEARLY("Yearly"), CUSTOM("Custom") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduledPaymentEditorSheet(
    currencyCode: String,
    customExpenseCategories: List<String>,
    accounts: List<FinancialAccount>,
    existing: ScheduledPayment? = null,
    onDismiss: () -> Unit,
    onSave: (ScheduledPaymentDraft) -> Unit
) {
    val draft = rememberEntryDraft("schedule", existing?.id)
    var title by draft.remember("title") { mutableStateOf(existing?.title.orEmpty()) }
    var amount by draft.remember("amount") { mutableStateOf(existing?.let { minorInput(it.amountMinor) }.orEmpty()) }
    var category by draft.remember("category") { mutableStateOf(existing?.category ?: expenseCategories.first()) }
    var account by draft.remember("account") { mutableStateOf(existing?.account ?: accounts.firstOrNull { it.active }?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    var startDate by draft.remember("startDate") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.startEpochDay) } ?: LocalDate.now().plusMonths(1)) }
    val initialPreset = when {
        existing == null || (existing.intervalCount == 1 && existing.intervalUnit == ScheduleIntervalUnit.MONTHS) -> SchedulePreset.MONTHLY
        existing.intervalCount == 3 && existing.intervalUnit == ScheduleIntervalUnit.MONTHS -> SchedulePreset.QUARTERLY
        existing.intervalCount == 1 && existing.intervalUnit == ScheduleIntervalUnit.YEARS -> SchedulePreset.YEARLY
        else -> SchedulePreset.CUSTOM
    }
    var preset by draft.remember("preset") { mutableStateOf(initialPreset) }
    var intervalCount by draft.remember("intervalCount") { mutableStateOf(existing?.intervalCount?.toString() ?: "1") }
    var intervalUnit by draft.remember("intervalUnit") { mutableStateOf(existing?.intervalUnit ?: ScheduleIntervalUnit.MONTHS) }
    var reminderDays by draft.remember("reminderDays") { mutableIntStateOf(existing?.reminderDaysBefore ?: 1) }
    var note by draft.remember("note") { mutableStateOf(existing?.note.orEmpty()) }
    var active by draft.remember("active") { mutableStateOf(existing?.active ?: true) }
    val categories = (expenseCategories + customExpenseCategories).distinct()
    val parsedAmount = parseMinor(amount)
    val customCount = intervalCount.toIntOrNull()
    val resolvedInterval = when (preset) {
        SchedulePreset.MONTHLY -> 1 to ScheduleIntervalUnit.MONTHS
        SchedulePreset.QUARTERLY -> 3 to ScheduleIntervalUnit.MONTHS
        SchedulePreset.YEARLY -> 1 to ScheduleIntervalUnit.YEARS
        SchedulePreset.CUSTOM -> (customCount ?: 0) to intervalUnit
    }
    val valid = title.isNotBlank() && parsedAmount?.let { it > 0 } == true && resolvedInterval.first in 1..10_000

    ProtectedEntrySheet(onDismiss) {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "New scheduled payment" else "Edit scheduled payment",
            actionLabel = if (existing == null) parsedAmount?.takeIf { it > 0 }?.let { "Schedule ${money(it, currencyCode)}" } ?: "Save schedule" else "Save changes",
            actionEnabled = valid,
            onAction = { onSave(ScheduledPaymentDraft(title, parsedAmount!!, category, account, startDate, resolvedInterval.first, resolvedInterval.second, reminderDays, note, active)) }
        ) {
            AmountHero(amount, { amount = it }, currencyCode, isError = amount.isNotBlank() && parsedAmount?.let { it > 0 } != true, focusOnOpen = existing == null && amount.isBlank())
            EditorHint("A reminder only. It counts as spending when you mark it paid.")
            DetailsGroup {
                TextLine(Icons.Default.Label, "Name", title, { title = it.take(160) }, placeholder = "Internet bill", divider = false)
                CategoryLine(categories, category) { category = it }
                AccountLine("Paid from", accounts, account) { account = it }
            }
            DetailsGroup {
                OptionLine(Icons.Default.Repeat, "Repeats", SchedulePreset.entries, preset, { it.label }, divider = false) { preset = it }
                if (preset == SchedulePreset.CUSTOM) {
                    DetailLine(Icons.Default.Tune, "Every") {
                        Box(Modifier.width(56.dp)) {
                            LineField(intervalCount, { intervalCount = it.filter(Char::isDigit).take(5) }, "1", isError = customCount == null || customCount < 1, keyboardType = KeyboardType.Number)
                        }
                        var unitOpen by remember { mutableStateOf(false) }
                        Box {
                            TextButton(onClick = { unitOpen = true }) { Text(intervalUnit.label) }
                            DropdownMenu(unitOpen, { unitOpen = false }) {
                                ScheduleIntervalUnit.entries.forEach { unit -> DropdownMenuItem(text = { Text(unit.label) }, onClick = { intervalUnit = unit; unitOpen = false }) }
                            }
                        }
                    }
                }
                DateLine(startDate, "First due") { startDate = it }
                OptionLine(Icons.Default.NotificationsActive, "Remind me", listOf(1, 3), reminderDays, { if (it == 1) "1 day before" else "$it days before" }) { reminderDays = it }
                NoteLine(note, { note = it })
                if (existing != null) SwitchLine(Icons.Default.PauseCircle, if (active) "Reminders on" else "Paused", active, { active = it })
            }
        }
    }
}

/** A new shared entry starts as paid by the person using the app, when they are in the group. */
internal fun defaultSharedPayer(members: List<String>, selfName: String?): String =
    selfName?.takeIf { it in members } ?: members.first()
