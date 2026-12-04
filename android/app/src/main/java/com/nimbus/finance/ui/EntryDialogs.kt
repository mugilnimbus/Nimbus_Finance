package com.nimbus.finance.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Add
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
import com.nimbus.finance.historicalLoanPayments
import com.nimbus.finance.loanOutstandingPrincipal
import com.nimbus.finance.loanScheduleDates
import com.nimbus.finance.data.*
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

@Composable
internal fun AccountPills(accounts: List<FinancialAccount>, selected: String, onSelect: (String) -> Unit) {
    val visible = accounts.filter { it.active || it.id == selected }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(visible, key = { it.id }) { item -> Pill(item.name, selected == item.id, { onSelect(item.id) }) }
    }
}

enum class AddTarget { PERSONAL, SCAN_INVOICE, SHARED_GROUP, EXPENSE_SET, TRANSFER, LOAN, SCHEDULED_PAYMENT, INVESTMENT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMenuSheet(hasGroups: Boolean, hasExpenseSets: Boolean, onDismiss: () -> Unit, onSelect: (AddTarget) -> Unit) {
    val addScrollState = rememberScrollState()
    val preventAccidentalDismiss = remember(addScrollState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && addScrollState.value == 0 && available.y > 0f) {
                    Offset(0f, available.y)
                } else Offset.Zero
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.95f)
                .nestedScroll(preventAccidentalDismiss)
                .verticalScroll(addScrollState)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PageHeader("Add", "Choose what you want to record")
            SectionTitle("Everyday money", icon = Icons.Default.Person)
            ActionTile("Expense or income", "Add a normal entry to your personal ledger", Icons.AutoMirrored.Filled.ReceiptLong, { onSelect(AddTarget.PERSONAL) })
            ActionTile("Scan an invoice", "Read an image/PDF into one reviewed itemized payment", Icons.Default.DocumentScanner, { onSelect(AddTarget.SCAN_INVOICE) })
            ActionTile("Move between accounts", "Withdrawal, deposit, or another transfer", Icons.Default.SwapHoriz, { onSelect(AddTarget.TRANSFER) })
            SectionTitle("Organise and share", icon = Icons.Default.FolderSpecial)
            ActionTile("Shared group", if (hasGroups) "Split an expense or income with members" else "Create a shared group first", Icons.Default.Groups, { onSelect(AddTarget.SHARED_GROUP) }, enabled = hasGroups)
            ActionTile("Expense set", if (hasExpenseSets) "Add to a private trip, project, or event" else "Create an expense set first", Icons.Default.FolderSpecial, { onSelect(AddTarget.EXPENSE_SET) }, enabled = hasExpenseSets)
            SectionTitle("Plan ahead", icon = Icons.Default.EventRepeat)
            ActionTile("Loan or financed purchase", "Cash loans, lending, vehicle finance, product EMI, and repayments", Icons.Default.AccountBalance, { onSelect(AddTarget.LOAN) })
            ActionTile("Subscription or scheduled payment", "Monthly, quarterly, yearly, or custom interval", Icons.Default.EventRepeat, { onSelect(AddTarget.SCHEDULED_PAYMENT) })
            SectionTitle("Build wealth", icon = Icons.Default.AccountBalance)
            ActionTile("Investment or startup", "Capital, dividends, business income, costs, assets, loans and valuations", Icons.Default.AccountBalance, { onSelect(AddTarget.INVESTMENT) })
        }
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
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onDateChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text("Use date") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }
        ) { DatePicker(state = state) }
    }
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
    val categories = if (type == TransactionType.EXPENSE) (expenseCategories + customExpenseCategories).distinct() else (incomeCategories + customIncomeCategories).distinct()
    val lineItemsValid = !itemized || (lineItems.isNotEmpty() && lineItems.all { it.description.isNotBlank() && it.category.isNotBlank() && it.amountMinor > 0 } && lineItems.sumOf { it.amountMinor } == parseMinor(amount))

    ProtectedEntrySheet() {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "New transaction" else "Edit transaction",
            actionLabel = if (existing == null) "Save transaction" else "Save changes",
            actionEnabled = validAmount && lineItemsValid && (timeText.isBlank() || parseMinuteOfDay(timeText) != null),
            onAction = { onSave(TransactionDraft(parseMinor(amount)!!, type, category, account, date, note, setId, attachments, if (itemized) lineItems else emptyList(), parseMinuteOfDay(timeText), paymentMethod)) }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Expense", type == TransactionType.EXPENSE, { type = TransactionType.EXPENSE; category = expenseCategories.first(); lineItems = lineItems.map { it.copy(category = expenseCategories.first()) } }, Modifier.weight(1f))
                Pill("Income", type == TransactionType.INCOME, { type = TransactionType.INCOME; category = incomeCategories.first(); lineItems = lineItems.map { it.copy(category = incomeCategories.first()) } }, Modifier.weight(1f))
            }
            OutlinedTextField(amount, { amount = it }, label = { Text("Amount") }, prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = amount.isNotBlank() && !validAmount, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Category", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(categories) { Pill(it, category == it, { category = it }) } }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Itemize this transaction", fontWeight = FontWeight.SemiBold)
                    Text("One payment with a category and amount for each item", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = itemized, onCheckedChange = { checked ->
                    itemized = checked
                    if (checked && lineItems.isEmpty()) {
                        lineItems = listOf(TransactionLineItem(UUID.randomUUID().toString(), "Item", parseMinor(amount) ?: 0L, category))
                    }
                })
            }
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
            Text("Account", style = MaterialTheme.typography.labelLarge)
            AccountPills(accounts, account, { account = it })
            if (expenseSets.isNotEmpty()) {
                Text("Expense set", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Pill("None", setId == null, { setId = null }) }
                    items(expenseSets) { set -> Pill(set.name, setId == set.id, { setId = set.id }) }
                }
            }
            OutlinedTextField(note, { note = it.take(2000) }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
            AttachmentEditor(attachments, { attachments = it })
            DateSelector("Transaction date", date, { date = it })
            OutlinedTextField(
                timeText,
                { timeText = it.take(5) },
                label = { Text("Time (optional)") },
                placeholder = { Text("14:30") },
                supportingText = { Text("24-hour HH:mm") },
                isError = timeText.isNotBlank() && parseMinuteOfDay(timeText) == null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(paymentMethod, { paymentMethod = it.take(80) }, label = { Text("Payment method (optional)") }, placeholder = { Text("Visa, cash, bank transfer") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun parseMinuteOfDay(value: String): Int? {
    if (value.isBlank()) return null
    val parts = value.trim().split(':')
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    return if (hour in 0..23 && minute in 0..59) hour * 60 + minute else null
}

@Composable
private fun ManualLineItemEditor(
    draft: com.nimbus.finance.EntryDraft,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedEntryEditorSheet(group: FriendGroup, accounts: List<FinancialAccount>, customExpenseCategories: List<String> = emptyList(), customIncomeCategories: List<String> = emptyList(), existing: SharedExpense? = null, initialType: TransactionType = TransactionType.EXPENSE, onDismiss: () -> Unit, onSave: (SharedEntryDraft) -> Unit) {
    val draft = rememberEntryDraft("shared-entry", existing?.id, group.id)
    var type by draft.remember("type") { mutableStateOf(existing?.type ?: initialType) }
    var title by draft.remember("title") { mutableStateOf(existing?.title.orEmpty()) }
    var amount by draft.remember("amount") { mutableStateOf(existing?.let { minorInput(it.amountMinor) }.orEmpty()) }
    var category by draft.remember("category") { mutableStateOf(existing?.category ?: if (type == TransactionType.EXPENSE) expenseCategories.first() else incomeCategories.first()) }
    var account by draft.remember("account") { mutableStateOf(existing?.account ?: accounts.firstOrNull { it.active }?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    var payer by draft.remember("payer") { mutableStateOf(existing?.paidBy ?: group.members.first()) }
    var selected by draft.remember("selected") { mutableStateOf(existing?.participants?.toSet() ?: group.members.toSet()) }
    var note by draft.remember("note") { mutableStateOf(existing?.note.orEmpty()) }
    var date by draft.remember("date") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now()) }
    var attachments by draft.remember("attachments") { mutableStateOf(existing?.attachments.orEmpty()) }
    val categories = if (type == TransactionType.EXPENSE) (expenseCategories + customExpenseCategories).distinct() else (incomeCategories + customIncomeCategories).distinct()
    val valid = title.isNotBlank() && parseMinor(amount)?.let { it > 0 } == true && selected.isNotEmpty()
    ProtectedEntrySheet() {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "New shared entry" else "Edit shared entry",
            actionLabel = if (existing == null) "Add to group" else "Save changes",
            actionEnabled = valid,
            onAction = { onSave(SharedEntryDraft(title, parseMinor(amount)!!, type, category, account, payer, selected.toList(), date, note, attachments)) }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Expense", type == TransactionType.EXPENSE, { type = TransactionType.EXPENSE; category = expenseCategories.first() }, Modifier.weight(1f))
                Pill("Income", type == TransactionType.INCOME, { type = TransactionType.INCOME; category = incomeCategories.first() }, Modifier.weight(1f))
            }
            OutlinedTextField(title, { title = it.take(160) }, label = { Text(if (type == TransactionType.EXPENSE) "What was it?" else "Income source") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(amount, { amount = it }, label = { Text("Amount") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Category", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(categories) { Pill(it, category == it, { category = it }) } }
            Text(if (type == TransactionType.EXPENSE) "Paid by" else "Received by", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(group.members) { Pill(it, payer == it, { payer = it }) } }
            Text("Account", style = MaterialTheme.typography.labelLarge)
            AccountPills(accounts, account, { account = it })
            Text(if (type == TransactionType.EXPENSE) "Split equally between" else "Share equally between", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(group.members) { member -> Pill(member, member in selected, { selected = if (member in selected) selected - member else selected + member }) } }
            OutlinedTextField(note, { note = it.take(2000) }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
            AttachmentEditor(attachments, { attachments = it })
            DateSelector("Entry date", date, { date = it })
        }
    }
}

@Composable
fun AttachmentEditor(attachments: List<EntryAttachment>, onChange: (List<EntryAttachment>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val selectedUris = uris.take((MAX_ATTACHMENTS_PER_ENTRY - attachments.size).coerceAtLeast(0))
        scope.launch {
            val added = mutableListOf<EntryAttachment>()
            selectedUris.forEach { uri ->
                readAttachment(context, uri).onSuccess { added += it }.onFailure { error = it.message ?: "Could not attach file" }
            }
            if (added.isNotEmpty()) onChange((attachments + added).distinctBy { it.id }.take(MAX_ATTACHMENTS_PER_ENTRY))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { launcher.launch(arrayOf("image/*", "application/pdf", "text/*", "application/octet-stream")) }, enabled = attachments.size < MAX_ATTACHMENTS_PER_ENTRY) {
            Icon(Icons.Default.AttachFile, null); Spacer(Modifier.width(6.dp)); Text("Attach image or file (${attachments.size}/$MAX_ATTACHMENTS_PER_ENTRY)")
        }
        attachments.forEach { attachment ->
            InputChip(selected = false, onClick = { openAttachment(context, attachment) }, label = { Text("${attachment.fileName} • ${attachment.sizeBytes / 1024} KB") }, trailingIcon = {
                IconButton(onClick = { onChange(attachments.filterNot { it.id == attachment.id }) }, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Close, "Remove attachment") }
            })
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text("Up to three files, 5 MB each. Attachments are included in offline backup and private sync.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    // A simple loan needs only who, how much, account and dates; the rest sits under More options.
    var showMore by draft.remember("showMore") { mutableStateOf(existing != null) }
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

    ProtectedEntrySheet() {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "Loan or financed purchase" else "Edit loan or finance",
            actionLabel = if (existing == null) "Add loan" else "Save changes",
            actionEnabled = valid,
            onAction = {
                onSave(LoanDraft(counterparty, direction, principalMinor!!, account, date, plan, annualBps!!, term!!, due, fixedPayment, note, firstDueDate, reminderDays, customRepayments, paidInstallments.toInt(), cashTreatment, availableCashMinor, reconciledBalanceMinor, purpose, downPaymentMinor, interestMode))
            }
        ) {
            Text(
                if (purpose == LoanPurpose.CASH) "Principal is tracked as money owed, not income or spending. Only interest affects reports."
                else "The financed amount becomes debt, not cash. A down payment is recorded as spending only when you choose New purchase below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LoanDirection.entries.forEach { option -> Pill(option.label, direction == option, { direction = option }, Modifier.weight(1f)) }
            }
            if (direction == LoanDirection.BORROWED) {
                Text("Loan type", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LoanPurpose.entries) { option -> Pill(option.label, purpose == option, { purpose = option }) }
                }
                Text(
                    if (purpose == LoanPurpose.CASH) "Cash loans add only the cash you choose below."
                    else "The financed amount becomes debt but is not added to your cash balance.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedTextField(counterparty, { counterparty = it.take(120) }, label = { Text(if (direction == LoanDirection.BORROWED) "Friend, lender, or bank" else "Person or organisation") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(principal, { principal = it }, label = { Text(if (purpose == LoanPurpose.CASH) "Principal amount" else "Financed amount") }, prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
            if (purpose != LoanPurpose.CASH) {
                OutlinedTextField(
                    downPayment, { downPayment = it }, label = { Text("Initial / down payment") },
                    supportingText = { Text("For a new purchase this is removed from the selected account. For an older purchase choose debt only below so historical cash is not removed again.") },
                    prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                if (principalMinor != null) Text("Purchase amount tracked: ${money(principalMinor + downPaymentMinor, currencyCode)}", color = MaterialTheme.colorScheme.primary)
            }
            DateSelector("Loan start date", date, { selected ->
                date = selected
                if (existing == null || firstDueDate.isBefore(selected)) firstDueDate = selected.plusMonths(1)
            })
            TextButton(onClick = { showMore = !showMore }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showMore) "Fewer options" else "More options: ${cashTreatment.label.lowercase()}, ${if (annualBps == null || annualBps == 0) "no interest" else "interest"}")
            }
            if (showMore) run {
                Text("How this loan affects today's money", style = MaterialTheme.typography.titleSmall)
                Text(
                    "The remaining debt and the cash you still have are separate. Choose what should change your current account balance.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LoanCashTreatment.entries.filter { purpose == LoanPurpose.CASH || it != LoanCashTreatment.CURRENT_REMAINDER }.forEach { option ->
                    Surface(
                        onClick = { cashTreatment = option; cashTreatmentEdited = true },
                        shape = MaterialTheme.shapes.large,
                        color = if (cashTreatment == option) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            RadioButton(selected = cashTreatment == option, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(option.label, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                Text(
                                    when (option) {
                                        LoanCashTreatment.LIABILITY_ONLY -> if (purpose == LoanPurpose.CASH) "Recommended for an older loan. Current cash is unchanged." else "Older financed purchase: track remaining debt without replaying the old down payment."
                                        LoanCashTreatment.CURRENT_REMAINDER -> "Add only the borrowed cash that is genuinely still available today."
                                        LoanCashTreatment.FULL_HISTORY -> if (purpose == LoanPurpose.CASH) "Rebuild the original cash and past repayments. Also import related past spending." else "New purchase: record the down payment now; financed principal is debt, never cash."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                if (cashTreatment == LoanCashTreatment.CURRENT_REMAINDER) {
                    OutlinedTextField(
                        availableCash, { availableCash = it }, label = { Text("Borrowed cash still available today") },
                        supportingText = { Text("Only this amount is added to ${accounts.firstOrNull { it.id == account }?.name ?: "the selected account"}; the full remaining debt is still tracked.") },
                        prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Text(if (purpose == LoanPurpose.CASH) "Account receiving or sending the principal" else "Repayment / down-payment account", style = MaterialTheme.typography.labelLarge)
            AccountPills(accounts, account, { account = it })
            Text("Repayment plan", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(LoanPlanType.entries) { option -> Pill(option.label, plan == option, { plan = option }) } }
            if (plan == LoanPlanType.EMI || plan == LoanPlanType.MONTHLY) {
                OutlinedTextField(months, { months = it.filter(Char::isDigit).take(4) }, label = { Text("Term (months)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            if (plan == LoanPlanType.MONTHLY || plan == LoanPlanType.EMI) {
                OutlinedTextField(
                    monthlyPayment, { monthlyPayment = it; monthlyPaymentEdited = true },
                    label = { Text(if (plan == LoanPlanType.EMI) "Actual contractual EMI" else "Stable monthly payment") },
                    supportingText = { if (plan == LoanPlanType.EMI && emi > 0) Text("Calculated estimate ${money(emi, currencyCode)}; use the lender's exact amount when it differs.") },
                    prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            }
            if (showMore || plan == LoanPlanType.EMI || plan == LoanPlanType.MONTHLY) {
                Text("Interest details", style = MaterialTheme.typography.labelLarge)
                LoanInterestMode.entries.filter { it != LoanInterestMode.DERIVED_FROM_PAYMENT || plan in setOf(LoanPlanType.MONTHLY, LoanPlanType.EMI) }.forEach { option ->
                    Surface(
                        onClick = { interestMode = option },
                        shape = MaterialTheme.shapes.large,
                        color = if (interestMode == option) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = interestMode == option, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(option.label, fontWeight = FontWeight.SemiBold)
                                Text(when (option) {
                                    LoanInterestMode.KNOWN_RATE -> "Enter the rate shown by the lender."
                                    LoanInterestMode.DERIVED_FROM_PAYMENT -> "Nimbus estimates the rate from principal, payment, and term."
                                    LoanInterestMode.VARIABLE_RATE -> "Use the lender's current rate; future balances remain estimates."
                                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (interestMode != LoanInterestMode.DERIVED_FROM_PAYMENT) {
                    OutlinedTextField(
                        apr, { apr = it },
                        label = { Text(if (interestMode == LoanInterestMode.VARIABLE_RATE) "Current annual rate (%)" else "Annual interest (APR %)") },
                        supportingText = { if (interestMode == LoanInterestMode.VARIABLE_RATE) Text("Update this when the lender changes the rate. Past recorded payments are not rewritten.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    val totalRepayment = fixedPayment * (term ?: 0)
                    AppCard(Modifier.fillMaxWidth()) {
                        Text("Calculated rate", fontWeight = FontWeight.Bold)
                        if (derivedAnnualBps == null) {
                            Text("Enter a payment and term whose total is at least the principal amount.", color = MaterialTheme.colorScheme.error)
                        } else {
                            Text("Estimated nominal annual rate: ${"%.2f".format(derivedAnnualBps / 100.0)}%", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            Text("${term ?: 0} × ${money(fixedPayment, currencyCode)} = ${money(totalRepayment, currencyCode)} total; estimated finance cost ${money((totalRepayment - (principalMinor ?: 0)).coerceAtLeast(0), currencyCode)}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (plan != LoanPlanType.CUSTOM) DateSelector(if (plan == LoanPlanType.ONE_TIME) "Repayment due date" else "First repayment date", firstDueDate, { firstDueDate = it })
            if (plan == LoanPlanType.CUSTOM) {
                Text("Custom repayment dates", style = MaterialTheme.typography.labelLarge)
                customRepayments.sortedBy { it.dueEpochDay }.forEach { payment ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("${LocalDate.ofEpochDay(payment.dueEpochDay).format(DateTimeFormatter.ofPattern("d MMM yyyy"))} • ${money(payment.amountMinor, currencyCode)}", modifier = Modifier.weight(1f))
                        IconButton(onClick = { customRepayments = customRepayments.filterNot { it.id == payment.id } }) { Icon(Icons.Default.DeleteOutline, "Remove repayment") }
                    }
                }
                OutlinedButton(onClick = { addingCustom = true }, modifier = Modifier.fillMaxWidth()) { Text("Add repayment date and amount") }
            }
            Text("Reminder", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("1 day before", reminderDays == 1, { reminderDays = 1 })
                Pill("3 days before", reminderDays == 3, { reminderDays = 3 })
            }
            if (existing == null && (plan == LoanPlanType.MONTHLY || plan == LoanPlanType.EMI)) {
                OutlinedTextField(
                    paidInstallments, { paidInstallments = it.filter(Char::isDigit).take(4); paidInstallmentsEdited = true },
                    label = { Text("Past instalments confirmed paid") },
                    supportingText = { Text("$dueByToday instalment(s) were due by today. Due does not prove paid, so check this number before saving.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                estimatedRemaining?.let {
                    Text("Estimated remaining principal: ${money(it, currencyCode)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (date.isBefore(LocalDate.now()) || existing?.reconciledBalanceMinor != null) {
                OutlinedTextField(
                    reconciledBalance, { reconciledBalance = it },
                    label = { Text("Current lender balance (optional)") },
                    supportingText = { Text("Enter the lender's current outstanding figure to override the estimate from this date onward.") },
                    prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            }
            OutlinedTextField(note, { note = it.take(2_000) }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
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

    ProtectedEntrySheet() {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "Record loan payment" else "Edit loan payment",
            actionLabel = if (existing == null) "Save payment" else "Save changes",
            actionEnabled = valid,
            onAction = { onSave(LoanPaymentDraft(totalMinor!!, principalMinor!!, interestMinor!!, account, date, note, existing?.scheduledDueEpochDay ?: scheduledDueDate?.toEpochDay())) }
        ) {
            Text("${loan.counterparty} • ${loan.planType.label}", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Text("Outstanding principal: ${money(available, currencyCode)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            scheduledDueDate?.let { Text("Scheduled due: ${it.format(DateTimeFormatter.ofPattern("d MMMM yyyy"))}", color = MaterialTheme.colorScheme.primary) }
            OutlinedTextField(total, { total = it }, label = { Text("Total payment") }, prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(principal, { principal = it }, label = { Text("Principal part") }, prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(interest, { interest = it }, label = { Text("Interest part") }, prefix = { Text("$currencyCode ") }, supportingText = { Text("Principal + interest must equal total. Interest is the report expense/income.") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Payment account", style = MaterialTheme.typography.labelLarge)
            AccountPills(accounts, account, { account = it })
            OutlinedTextField(note, { note = it.take(2_000) }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
            DateSelector("Payment date", date, { date = it })
        }
    }
}

@Composable
fun TransferDialog(accounts: List<FinancialAccount>, existing: AccountTransfer? = null, onDismiss: () -> Unit, onSave: (Long, String, String, LocalDate, String) -> Unit) {
    val draft = rememberEntryDraft("transfer", existing?.id)
    var amount by draft.remember("amount") { mutableStateOf(existing?.let { minorInput(it.amountMinor) }.orEmpty()) }
    val active = accounts.filter { it.active }
    var from by draft.remember("from") { mutableStateOf(existing?.fromAccount ?: active.firstOrNull()?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    var to by draft.remember("to") { mutableStateOf(existing?.toAccount ?: active.drop(1).firstOrNull()?.id ?: DEFAULT_CASH_ACCOUNT_ID) }
    var note by draft.remember("note") { mutableStateOf(existing?.note.orEmpty()) }
    var date by draft.remember("date") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now()) }
    AlertDialog(onDismissRequest = {}, title = { EntryEditorHeader(if (existing == null) "Move money" else "Edit transfer", draft, existing != null, onDismiss) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("A transfer changes account balances but does not count as income or spending.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(amount, { amount = it }, label = { Text("Amount") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            Text("From", style = MaterialTheme.typography.labelLarge)
            AccountPills(accounts, from, { from = it })
            Text("To", style = MaterialTheme.typography.labelLarge)
            AccountPills(accounts, to, { to = it })
            OutlinedTextField(note, { note = it.take(2000) }, label = { Text("Note (optional)") })
            DateSelector("Transfer date", date, { date = it })
        }
    }, confirmButton = { TextButton(enabled = parseMinor(amount)?.let { it > 0 } == true && from != to, onClick = { draft.save { onSave(parseMinor(amount)!!, from, to, date, note) }; onDismiss() }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } })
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

    ProtectedEntrySheet() {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) "New scheduled payment" else "Edit scheduled payment",
            actionLabel = if (existing == null) "Save schedule" else "Save changes",
            actionEnabled = valid,
            onAction = { onSave(ScheduledPaymentDraft(title, parsedAmount!!, category, account, startDate, resolvedInterval.first, resolvedInterval.second, reminderDays, note, active)) }
        ) {
            Text("A schedule is a reminder only. It reduces your balance and counts as spending after you mark the payment as paid.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(title, { title = it.take(160) }, label = { Text("Subscription or payment name") }, placeholder = { Text("Internet bill") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(amount, { amount = it }, label = { Text("Expected amount") }, prefix = { Text("$currencyCode ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Category", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(categories) { Pill(it, category == it, { category = it }) } }
            Text("Payment account", style = MaterialTheme.typography.labelLarge)
            AccountPills(accounts, account, { account = it })
            Text("Repeats", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(SchedulePreset.entries) { Pill(it.label, preset == it, { preset = it }) } }
            if (preset == SchedulePreset.CUSTOM) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(intervalCount, { intervalCount = it.filter(Char::isDigit).take(5) }, label = { Text("Every") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(.8f))
                    Column(Modifier.weight(1.2f)) {
                        Text("Interval", style = MaterialTheme.typography.labelSmall)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(ScheduleIntervalUnit.entries) { Pill(it.label, intervalUnit == it, { intervalUnit = it }) } }
                    }
                }
            }
            DateSelector("First due date", startDate, { startDate = it })
            Text("Reminder", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("1 day before", reminderDays == 1, { reminderDays = 1 })
                Pill("3 days before", reminderDays == 3, { reminderDays = 3 })
            }
            OutlinedTextField(note, { note = it.take(2_000) }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
            if (existing != null) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Switch(active, { active = it })
                Spacer(Modifier.width(10.dp))
                Text(if (active) "Reminders active" else "Schedule paused")
            }
        }
    }
}
