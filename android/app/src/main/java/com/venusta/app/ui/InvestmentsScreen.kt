package com.venusta.app.ui

import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.venusta.app.*
import com.venusta.app.data.*
import com.venusta.app.ui.theme.ExpenseRed
import com.venusta.app.ui.theme.IncomeGreen
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val personalCrossingTypes = setOf(
    InvestmentEntryType.CONTRIBUTION, InvestmentEntryType.DIVIDEND, InvestmentEntryType.OWNER_SALARY,
    InvestmentEntryType.CAPITAL_RETURN, InvestmentEntryType.INVESTMENT_SALE, InvestmentEntryType.INVESTMENT_FEE
)

private val investmentEntryGroups = listOf(
    "Owner and investor money" to listOf(
        InvestmentEntryType.CONTRIBUTION, InvestmentEntryType.DIVIDEND, InvestmentEntryType.OWNER_SALARY,
        InvestmentEntryType.CAPITAL_RETURN, InvestmentEntryType.INVESTMENT_SALE, InvestmentEntryType.INVESTMENT_FEE
    ),
    "Business trading" to listOf(InvestmentEntryType.OPERATING_INCOME, InvestmentEntryType.OPERATING_EXPENSE),
    "Assets" to listOf(InvestmentEntryType.ASSET_PURCHASE, InvestmentEntryType.ASSET_SALE),
    "Borrowing" to listOf(InvestmentEntryType.BUSINESS_LOAN_RECEIVED, InvestmentEntryType.BUSINESS_LOAN_PAYMENT),
    "Internal movement" to listOf(InvestmentEntryType.BUSINESS_TRANSFER)
)

@Composable
fun InvestmentsScreen(state: FinanceState, viewModel: FinanceViewModel, modifier: Modifier = Modifier) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingInvestment by remember { mutableStateOf<Investment?>(null) }
    var createInvestment by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<InvestmentEntry?>(null) }
    var createEntry by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<InvestmentAccount?>(null) }
    var createAccount by remember { mutableStateOf(false) }
    var createValuation by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Investment?>(null) }
    val selected = state.investments.firstOrNull { it.id == selectedId }

    if (selected == null) {
        InvestmentList(state, modifier, onCreate = { createInvestment = true }, onOpen = { selectedId = it.id })
    } else {
        InvestmentDetail(
            state, selected, modifier, onBack = { selectedId = null }, onEdit = { editingInvestment = selected },
            onDelete = { deleting = selected }, onAddEntry = { createEntry = true }, onEditEntry = { editingEntry = it },
            onDeleteEntry = viewModel::deleteInvestmentEntry, onAddAccount = { createAccount = true },
            onEditAccount = { editingAccount = it }, onToggleAccount = viewModel::setInvestmentAccountActive,
            onAddValuation = { createValuation = true }, onDeleteValuation = viewModel::deleteInvestmentValuation,
            onArchive = { viewModel.setInvestmentArchived(selected.id, !selected.archived) }
        )
    }

    if (createInvestment || editingInvestment != null) InvestmentEditorDialog(editingInvestment, onDismiss = {
        createInvestment = false; editingInvestment = null
    }) { name, kind, ownership, date, description, ledgerScope ->
        viewModel.saveInvestment(editingInvestment?.id, name, kind, ownership, date, description, ledgerScope)
        createInvestment = false; editingInvestment = null
    }
    selected?.let { investment ->
        if (createEntry || editingEntry != null) InvestmentEntryEditorSheet(state, investment, editingEntry, onDismiss = {
            createEntry = false; editingEntry = null
        }) { draft ->
            viewModel.saveInvestmentEntry(
                editingEntry?.id, investment.id, draft.type, draft.amountMinor, draft.category, draft.personalAccountId,
                draft.investmentAccountId, draft.toInvestmentAccountId, draft.basisMinor, draft.principalMinor,
                draft.counterparty, draft.date, draft.note, draft.attachments
            )
            createEntry = false; editingEntry = null
        }
        if (createAccount || editingAccount != null) InvestmentAccountDialog(investment.id, editingAccount, onDismiss = {
            createAccount = false; editingAccount = null
        }) { name, type ->
            viewModel.saveInvestmentAccount(editingAccount?.id, investment.id, name, type)
            createAccount = false; editingAccount = null
        }
        if (createValuation) InvestmentValuationDialog(investment.id, state.currencyCode, onDismiss = { createValuation = false }) { value, date, note ->
            viewModel.saveInvestmentValuation(investmentId = investment.id, valueMinor = value, date = date, note = note)
            createValuation = false
        }
    }
    deleting?.let { investment ->
        AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text("Delete ${investment.name}?") },
            text = { Text("This permanently removes the investment, all business accounts, entries, valuations, attachments, reports, and their effects on your balances. This deletion also syncs to your private server.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteInvestment(investment.id); deleting = null; selectedId = null }) { Text("Delete everything", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun InvestmentList(state: FinanceState, modifier: Modifier, onCreate: () -> Unit, onOpen: (Investment) -> Unit) {
    val summaries = remember(state) { investmentSummaries(state) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = FloatingNavigationContentPadding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageHeader("Investments", "Passive holdings, startups, business cash and performance", Icons.Default.Assessment) }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                val cost = summaries.sumOf { it.paidInCapitalMinor }
                val value = summaries.sumOf { it.currentValueMinor }
                Text("Investment portfolio", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(money(value, state.currencyCode), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Paid in ${money(cost, state.currencyCode)}")
                    Text("Return ${money(summaries.sumOf { it.totalReturnMinor }, state.currencyCode, true)}", color = if (summaries.sumOf { it.totalReturnMinor } >= 0) IncomeGreen else ExpenseRed)
                }
            }
        }
        item { Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().height(52.dp)) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Add investment or startup") } }
        if (summaries.isEmpty()) item { AppCard(Modifier.fillMaxWidth()) { EmptyState("No investments yet", "Add a passive investment or a startup workspace. Capital remains an asset and is not counted as ordinary spending.") } }
        items(summaries, key = { it.investment.id }) { summary ->
            ActionTile(
                summary.investment.name,
                "${summary.investment.kind.label} • ${money(summary.currentValueMinor, state.currencyCode)} • ${String.format(Locale.getDefault(), "%.1f", summary.roiPercent)}% ROI${if (summary.investment.archived) " • Archived" else ""}",
                if (summary.investment.kind == InvestmentKind.STARTUP) Icons.Default.Business else Icons.Default.Assessment,
                { onOpen(summary.investment) }
            )
        }
        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
private fun InvestmentDetail(
    state: FinanceState, investment: Investment, modifier: Modifier, onBack: () -> Unit, onEdit: () -> Unit,
    onDelete: () -> Unit, onAddEntry: () -> Unit, onEditEntry: (InvestmentEntry) -> Unit, onDeleteEntry: (String) -> Unit,
    onAddAccount: () -> Unit, onEditAccount: (InvestmentAccount) -> Unit, onToggleAccount: (String, Boolean) -> Unit,
    onAddValuation: () -> Unit, onDeleteValuation: (String) -> Unit, onArchive: () -> Unit
) {
    val context = LocalContext.current
    var deletingEntry by remember { mutableStateOf<InvestmentEntry?>(null) }
    var deletingValuation by remember { mutableStateOf<InvestmentValuation?>(null) }
    var startSaved by rememberSaveable(investment.id) { mutableStateOf(LocalDate.now().withDayOfYear(1).toString()) }
    var endSaved by rememberSaveable(investment.id) { mutableStateOf(LocalDate.now().toString()) }
    val start = runCatching { LocalDate.parse(startSaved) }.getOrDefault(LocalDate.now().withDayOfYear(1))
    val end = runCatching { LocalDate.parse(endSaved) }.getOrDefault(LocalDate.now())
    val summary = remember(state, investment, end) { investmentSummary(state, investment, end) }
    val entries = state.investmentEntries.filter { it.investmentId == investment.id && it.epochDay in start.toEpochDay()..end.toEpochDay() }.sortedByDescending { it.epochDay }
    val allEntries = state.investmentEntries.filter { it.investmentId == investment.id }
    val accounts = state.investmentAccounts.filter { it.investmentId == investment.id }
    val balances = investmentAccountBalances(state, investment.id)
    val valuations = state.investmentValuations.filter { it.investmentId == investment.id }.sortedByDescending { it.epochDay }
    val revenue = entries.filter { it.type == InvestmentEntryType.OPERATING_INCOME }.sumOf { it.amountMinor }
    val expense = entries.filter { it.type == InvestmentEntryType.OPERATING_EXPENSE }.sumOf { it.amountMinor } +
        entries.filter { it.type == InvestmentEntryType.OWNER_SALARY }.sumOf { it.amountMinor } +
        entries.filter { it.type == InvestmentEntryType.BUSINESS_LOAN_PAYMENT }.sumOf { (it.amountMinor - it.principalMinor).coerceAtLeast(0) }
    val assetGain = entries.filter { it.type == InvestmentEntryType.ASSET_SALE }.sumOf { it.amountMinor - it.basisMinor }
    val cashIn = entries.filter { investmentBusinessCashChange(it) > 0 }.sumOf { investmentBusinessCashChange(it) }
    val cashOut = -entries.filter { investmentBusinessCashChange(it) < 0 }.sumOf { investmentBusinessCashChange(it) }
    val operatingCash = entries.sumOf { entry -> when (entry.type) {
        InvestmentEntryType.OPERATING_INCOME -> entry.amountMinor
        InvestmentEntryType.OPERATING_EXPENSE, InvestmentEntryType.OWNER_SALARY -> -entry.amountMinor
        InvestmentEntryType.BUSINESS_LOAN_PAYMENT -> -(entry.amountMinor - entry.principalMinor).coerceAtLeast(0)
        else -> 0L
    } }
    val investingCash = entries.sumOf { entry -> when (entry.type) { InvestmentEntryType.ASSET_SALE -> entry.amountMinor; InvestmentEntryType.ASSET_PURCHASE -> -entry.amountMinor; else -> 0L } }
    val financingCash = entries.sumOf { entry -> when (entry.type) {
        InvestmentEntryType.CONTRIBUTION, InvestmentEntryType.BUSINESS_LOAN_RECEIVED -> entry.amountMinor
        InvestmentEntryType.DIVIDEND, InvestmentEntryType.CAPITAL_RETURN -> -entry.amountMinor
        InvestmentEntryType.BUSINESS_LOAN_PAYMENT -> -entry.principalMinor
        else -> 0L
    } }
    val categories = investmentCategoryTotals(state, investment.id, start, end).entries.sortedByDescending { it.value }

    LazyColumn(modifier.fillMaxSize(), contentPadding = FloatingNavigationContentPadding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { DetailHeader(investment.name, "${investment.kind.label} • ${(investment.ownershipBps / 100.0)}% ownership", onBack) { IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Edit") }; IconButton(onClick = onDelete) { Icon(Icons.Default.DeleteOutline, "Delete") } } }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Text("Current stake value", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(money(summary.currentValueMinor, state.currencyCode), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Paid-in capital"); Text(money(summary.paidInCapitalMinor, state.currencyCode)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Remaining cost basis"); Text(money(summary.costBasisMinor, state.currencyCode)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Distributions received"); Text(money(summary.distributionsMinor, state.currencyCode)) }
                if (summary.ownerSalaryMinor > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Owner pay (excluded from return)"); Text(money(summary.ownerSalaryMinor, state.currencyCode)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Total investment return"); Text(money(summary.totalReturnMinor, state.currencyCode, true), color = if (summary.totalReturnMinor >= 0) IncomeGreen else ExpenseRed) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("ROI / MOIC"); Text("${String.format(Locale.getDefault(), "%.1f", summary.roiPercent)}% / ${String.format(Locale.getDefault(), "%.2f", summary.moic)}×") }
                Text("Return = current value + distributions − all capital and investment fees paid in. Salary is compensation, not investment return.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAddEntry, Modifier.weight(1f)) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(5.dp)); Text("Entry") }
                OutlinedButton(onClick = onAddValuation, Modifier.weight(1f)) { Icon(Icons.Default.Insights, null); Spacer(Modifier.width(5.dp)); Text("Valuation") }
            }
        }
        item { SectionTitle("Report period", icon = Icons.Default.DateRange, description = "Company P&L and cash flow for exactly these dates") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                DateSelector("From", start, { startSaved = minOf(it, end).toString() })
                DateSelector("To", end, { endSaved = maxOf(it, start).toString() })
                Button(onClick = { shareCsv(context, "venusta-${investment.name}-${start}-${end}.csv", investmentCsv(state, investment.id, start, end)) }, modifier = Modifier.fillMaxWidth(), enabled = entries.isNotEmpty()) {
                    Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text("Export this period as CSV")
                }
            }
        }
        item { SectionTitle("Profit and loss", icon = Icons.Default.Assessment, description = "Business trading only; capital and loans are excluded") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                MetricRow("Operating revenue", revenue, state.currencyCode, IncomeGreen)
                MetricRow("Operating costs, salary and interest", expense, state.currencyCode, ExpenseRed)
                MetricRow("Asset sale gain / loss", assetGain, state.currencyCode, if (assetGain >= 0) IncomeGreen else ExpenseRed, signed = true)
                MetricRow("Net profit / loss", revenue + assetGain - expense, state.currencyCode, if (revenue + assetGain >= expense) IncomeGreen else ExpenseRed, signed = true)
            }
        }
        item { SectionTitle("Cash flow", icon = Icons.Default.SwapVert, description = "Money entering and leaving the business accounts") }
        item { AppCard(Modifier.fillMaxWidth()) {
            MetricRow("Operating cash flow", operatingCash, state.currencyCode, if (operatingCash >= 0) IncomeGreen else ExpenseRed, true)
            MetricRow("Investing cash flow", investingCash, state.currencyCode, if (investingCash >= 0) IncomeGreen else ExpenseRed, true)
            MetricRow("Financing cash flow", financingCash, state.currencyCode, if (financingCash >= 0) IncomeGreen else ExpenseRed, true)
            HorizontalDivider(Modifier.padding(vertical = 5.dp))
            MetricRow("Cash in", cashIn, state.currencyCode, IncomeGreen); MetricRow("Cash out", cashOut, state.currencyCode, ExpenseRed); MetricRow("Net cash flow", cashIn - cashOut, state.currencyCode, if (cashIn >= cashOut) IncomeGreen else ExpenseRed, true)
        } }
        if (investment.kind == InvestmentKind.STARTUP) {
            item { SectionTitle("Business position", action = "Add account", onAction = onAddAccount, icon = Icons.Default.AccountBalance, description = "Company cash stays separate from personal Overall") }
            item {
                AppCard(Modifier.fillMaxWidth()) {
                    if (accounts.isEmpty()) Text("No business accounts")
                    accounts.forEach { account ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text(account.name, fontWeight = FontWeight.SemiBold); Text("${account.type.label} • ${money(balances[account.id] ?: 0, state.currencyCode)}", style = MaterialTheme.typography.bodySmall) }
                            IconButton(onClick = { onEditAccount(account) }) { Icon(Icons.Default.Edit, "Edit") }
                            Switch(account.active, { onToggleAccount(account.id, it) })
                        }
                    }
                    HorizontalDivider()
                    MetricRow("Assets", summary.businessAssetsMinor, state.currencyCode)
                    MetricRow("Business liabilities", summary.businessLiabilitiesMinor, state.currencyCode, ExpenseRed)
                }
            }
        }
        item { SectionTitle("Expense categories", icon = Icons.Default.PieChart, description = "Operating expenses in the selected period") }
        item { AppCard(Modifier.fillMaxWidth()) {
            if (categories.isEmpty()) Text("No operating expenses in this period") else {
                val chartItems = categories.map { CategorySpend(it.key, it.value) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    DonutChart(chartItems, state.currencyCode, reportChartColors(), Modifier.size(138.dp))
                    Column(Modifier.weight(1f)) { categories.take(6).forEach { MetricRow(it.key, it.value, state.currencyCode, ExpenseRed) } }
                }
            }
        } }
        item { SectionTitle("Valuation history", icon = Icons.Default.Insights, description = if (investment.ledgerScope == BusinessLedgerScope.WHOLE_COMPANY) "Enter the current value of your stake, not the whole company" else "Enter the current value of your share") }
        item { AppCard(Modifier.fillMaxWidth()) { if (valuations.isEmpty()) Text("No manual valuations; the app uses cost or business net assets.") else { ValuationLineChart(valuations, Modifier.fillMaxWidth().height(150.dp)); valuations.forEach { valuation -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(money(valuation.valueMinor, state.currencyCode), fontWeight = FontWeight.Bold); Text("${LocalDate.ofEpochDay(valuation.epochDay)} • ${valuation.note}", style = MaterialTheme.typography.bodySmall) }; IconButton(onClick = { deletingValuation = valuation }) { Icon(Icons.Default.DeleteOutline, "Delete") } } } } } }
        item { SectionTitle("Ledger", icon = Icons.AutoMirrored.Filled.ListAlt, description = "All capital, operating, asset, loan and owner movements") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                if (allEntries.isEmpty()) Text("No entries yet") else allEntries.sortedByDescending { it.epochDay }.forEach { entry ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(entry.type.label, fontWeight = FontWeight.SemiBold); Text("${entry.category} • ${LocalDate.ofEpochDay(entry.epochDay)}", style = MaterialTheme.typography.bodySmall) }
                        Text(money(entry.amountMinor, state.currencyCode), fontWeight = FontWeight.Bold)
                        IconButton(onClick = { onEditEntry(entry) }) { Icon(Icons.Default.Edit, "Edit") }
                        IconButton(onClick = { deletingEntry = entry }) { Icon(Icons.Default.DeleteOutline, "Delete") }
                    }
                }
            }
        }
        item { OutlinedButton(onClick = onArchive, Modifier.fillMaxWidth()) { Text(if (investment.archived) "Restore investment" else "Archive investment") } }
        item { Spacer(Modifier.height(80.dp)) }
    }
    deletingEntry?.let { entry -> ConfirmDeleteDialog("Delete ${entry.type.label}?", "This removes the ledger entry and its effect on cash, performance and reports.", { deletingEntry = null }) { onDeleteEntry(entry.id); deletingEntry = null } }
    deletingValuation?.let { valuation -> ConfirmDeleteDialog("Delete this valuation?", "The investment value and return will be recalculated using the next available valuation or ledger value.", { deletingValuation = null }) { onDeleteValuation(valuation.id); deletingValuation = null } }
}

private fun investmentBusinessCashChange(entry: InvestmentEntry): Long = when (entry.type) {
    InvestmentEntryType.CONTRIBUTION, InvestmentEntryType.OPERATING_INCOME, InvestmentEntryType.ASSET_SALE, InvestmentEntryType.BUSINESS_LOAN_RECEIVED -> entry.amountMinor
    InvestmentEntryType.OPERATING_EXPENSE, InvestmentEntryType.DIVIDEND, InvestmentEntryType.OWNER_SALARY, InvestmentEntryType.CAPITAL_RETURN,
    InvestmentEntryType.ASSET_PURCHASE, InvestmentEntryType.BUSINESS_LOAN_PAYMENT -> -entry.amountMinor
    else -> 0L
}

@Composable private fun MetricRow(label: String, amount: Long, currency: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, signed: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(label, Modifier.weight(1f)); Text(money(amount, currency, signed), color = color, fontWeight = FontWeight.Bold) }
}

@Composable
private fun ConfirmDeleteDialog(title: String, body: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ValuationLineChart(valuations: List<InvestmentValuation>, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val points = valuations.sortedBy { it.epochDay }
    Canvas(modifier.padding(vertical = 12.dp)) {
        drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
        val min = points.minOf { it.valueMinor }
        val max = points.maxOf { it.valueMinor }
        val range = (max - min).coerceAtLeast(1L)
        val coordinates = points.mapIndexed { index, valuation ->
            val x = if (points.size == 1) size.width / 2 else size.width * index / (points.size - 1)
            val y = size.height - size.height * (valuation.valueMinor - min).toFloat() / range
            Offset(x, y)
        }
        coordinates.zipWithNext().forEach { (from, to) -> drawLine(color, from, to, strokeWidth = 3.dp.toPx()) }
        coordinates.forEach { drawCircle(color, radius = 4.dp.toPx(), center = it) }
    }
}

@Composable
private fun InvestmentEditorDialog(existing: Investment?, onDismiss: () -> Unit, onSave: (String, InvestmentKind, Int, LocalDate, String, BusinessLedgerScope) -> Unit) {
    val draft = rememberEntryDraft("investment", existing?.id)
    var name by draft.remember("name") { mutableStateOf(existing?.name.orEmpty()) }
    var kind by draft.remember("kind") { mutableStateOf(existing?.kind ?: InvestmentKind.PASSIVE) }
    var ownership by draft.remember("ownership") { mutableStateOf(existing?.let { minorInput(it.ownershipBps) } ?: "100") }
    var date by draft.remember("date") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.startEpochDay) } ?: LocalDate.now()) }
    var description by draft.remember("description") { mutableStateOf(existing?.description.orEmpty()) }
    var ledgerScope by draft.remember("ledgerScope") { mutableStateOf(existing?.ledgerScope ?: BusinessLedgerScope.WHOLE_COMPANY) }
    val bps = ownership.toBigDecimalOrNull()?.movePointRight(2)?.toInt()
    AlertDialog(onDismissRequest = {}, title = { EntryEditorHeader(if (existing == null) "Add investment" else "Edit investment", draft, existing != null, onDismiss) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, { name = it.take(120) }, label = { Text("Company or investment name") }, singleLine = true)
            InvestmentKind.entries.forEach { Pill(it.label, kind == it, { kind = it }) }
            OutlinedTextField(ownership, { ownership = it }, label = { Text("Your ownership %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            if (kind == InvestmentKind.STARTUP) {
                Text("Business ledger amounts", fontWeight = FontWeight.Bold)
                BusinessLedgerScope.entries.forEach { scope -> Pill(scope.label, ledgerScope == scope, { ledgerScope = scope }) }
                Text(
                    if (ledgerScope == BusinessLedgerScope.WHOLE_COMPANY) "Revenue, costs, assets and liabilities are the whole company's amounts; your ownership percentage is applied to its value."
                    else "Revenue, costs, assets and liabilities already represent only your share; they are not multiplied by ownership again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DateSelector("Started / purchased", date, { date = it })
            OutlinedTextField(description, { description = it.take(2000) }, label = { Text("Description or thesis") })
            Text("Capital you add will reduce personal cash but remain in Personal as investment cost. Company trading never becomes personal income automatically.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(enabled = name.isNotBlank() && bps in 1..10_000, onClick = { draft.save { onSave(name, kind, bps!!, date, description, ledgerScope) } }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

internal data class InvestmentEntryDraft(
    val type: InvestmentEntryType, val amountMinor: Long, val category: String, val personalAccountId: String?,
    val investmentAccountId: String?, val toInvestmentAccountId: String?, val basisMinor: Long, val principalMinor: Long,
    val counterparty: String, val date: LocalDate, val note: String, val attachments: List<EntryAttachment>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InvestmentEntryEditorSheet(state: FinanceState, investment: Investment, existing: InvestmentEntry?, onDismiss: () -> Unit, onSave: (InvestmentEntryDraft) -> Unit) {
    val draft = rememberEntryDraft("investment-entry", existing?.id, investment.id)
    val businessAccounts = state.investmentAccounts.filter { it.investmentId == investment.id && (it.active || it.id in setOf(existing?.investmentAccountId, existing?.toInvestmentAccountId)) }
    var type by draft.remember("type") { mutableStateOf(existing?.type ?: InvestmentEntryType.CONTRIBUTION) }
    var amount by draft.remember("amount") { mutableStateOf(existing?.let { minorInput(it.amountMinor) }.orEmpty()) }
    var category by draft.remember("category") { mutableStateOf(existing?.category ?: type.label) }
    var personalAccount by draft.remember("personalAccount") { mutableStateOf(existing?.personalAccountId ?: state.financialAccounts.firstOrNull { it.active }?.id) }
    var businessAccount by draft.remember("businessAccount") { mutableStateOf(existing?.investmentAccountId ?: businessAccounts.firstOrNull()?.id) }
    var targetAccount by draft.remember("targetAccount") { mutableStateOf(existing?.toInvestmentAccountId ?: businessAccounts.drop(1).firstOrNull()?.id) }
    var basis by draft.remember("basis") { mutableStateOf(existing?.basisMinor?.takeIf { it > 0 }?.let { minorInput(it) }.orEmpty()) }
    var principal by draft.remember("principal") { mutableStateOf(existing?.principalMinor?.takeIf { it > 0 }?.let { minorInput(it) }.orEmpty()) }
    var counterparty by draft.remember("counterparty") { mutableStateOf(existing?.counterparty.orEmpty()) }
    var date by draft.remember("date") { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now()) }
    var note by draft.remember("note") { mutableStateOf(existing?.note.orEmpty()) }
    var attachments by draft.remember("attachments") { mutableStateOf(existing?.attachments.orEmpty()) }
    val amountMinor = parseMinor(amount)
    val valid = amountMinor?.let { it > 0 } == true && (type !in personalCrossingTypes || personalAccount != null) &&
        (type != InvestmentEntryType.BUSINESS_TRANSFER || (businessAccount != null && targetAccount != null && businessAccount != targetAccount))
    val typeChoices = remember { investmentEntryGroups.flatMap { (group, types) -> types.map { PickerChoice(it.name, it.label, investmentTypeIcon(it), group) } } }
    val businessChoices = remember(businessAccounts) { businessAccounts.map { PickerChoice(it.id, it.name, Icons.Default.AccountBalance, it.type.label) } }
    ProtectedEntrySheet(onDismiss) {
        EditorSheetContent(
            draft = draft, editing = existing != null, onDismiss = onDismiss,
            title = if (existing == null) investment.name else "Edit ${investment.name} entry",
            actionLabel = when {
                existing != null -> "Save changes"
                amountMinor != null && amountMinor > 0 -> "Save ${money(amountMinor, state.currencyCode)}"
                else -> "Save entry"
            },
            actionEnabled = valid,
            onAction = { onSave(InvestmentEntryDraft(type, amountMinor!!, category, personalAccount, businessAccount, targetAccount, parseMinor(basis) ?: 0, parseMinor(principal) ?: 0, counterparty, date, note, attachments)) }
        ) {
            AmountHero(amount, { amount = it }, state.currencyCode, isError = amount.isNotBlank() && amountMinor?.let { it > 0 } != true, focusOnOpen = existing == null && amount.isBlank())
            EditorHint(investmentEntryExplanation(type))
            DetailsGroup {
                ChoiceLine("Type", typeChoices, type.name, divider = false) { id ->
                    val picked = InvestmentEntryType.valueOf(id)
                    if (category.isBlank() || category == type.label) category = picked.label
                    type = picked
                }
                if (type in personalCrossingTypes) {
                    AccountLine(if (type == InvestmentEntryType.CONTRIBUTION || type == InvestmentEntryType.INVESTMENT_FEE) "Paid from" else "Received into", state.financialAccounts, personalAccount.orEmpty()) { personalAccount = it }
                }
                if (investment.kind == InvestmentKind.STARTUP && type !in setOf(InvestmentEntryType.INVESTMENT_SALE, InvestmentEntryType.INVESTMENT_FEE)) {
                    ChoiceLine(if (type == InvestmentEntryType.BUSINESS_TRANSFER) "From business" else "Business account", businessChoices, businessAccount) { businessAccount = it }
                }
                if (type == InvestmentEntryType.BUSINESS_TRANSFER) ChoiceLine("To business", businessChoices, targetAccount) { targetAccount = it }
                DateLine(date) { date = it }
            }
            DetailsGroup {
                TextLine(Icons.Default.Category, "Category", category, { category = it.take(80) }, placeholder = type.label, divider = false)
                if (type in setOf(InvestmentEntryType.INVESTMENT_SALE, InvestmentEntryType.CAPITAL_RETURN, InvestmentEntryType.ASSET_SALE)) {
                    MoneyLine(Icons.Default.Calculate, "Cost basis sold", basis, { basis = it }, state.currencyCode)
                }
                if (type == InvestmentEntryType.BUSINESS_LOAN_PAYMENT) MoneyLine(Icons.Default.AccountBalance, "Principal", principal, { principal = it }, state.currencyCode)
                TextLine(Icons.Default.Person, "With", counterparty, { counterparty = it.take(120) }, placeholder = "Optional")
                NoteLine(note, { note = it })
                FilesLine(attachments) { attachments = it }
            }
        }
    }
}

private fun investmentTypeIcon(type: InvestmentEntryType) = when (type) {
    InvestmentEntryType.CONTRIBUTION -> Icons.AutoMirrored.Filled.TrendingUp
    InvestmentEntryType.DIVIDEND, InvestmentEntryType.OWNER_SALARY, InvestmentEntryType.CAPITAL_RETURN, InvestmentEntryType.INVESTMENT_SALE -> Icons.Default.Payments
    InvestmentEntryType.INVESTMENT_FEE, InvestmentEntryType.OPERATING_EXPENSE -> Icons.Default.ReceiptLong
    InvestmentEntryType.OPERATING_INCOME -> Icons.Default.Storefront
    InvestmentEntryType.ASSET_PURCHASE, InvestmentEntryType.ASSET_SALE -> Icons.Default.Inventory2
    InvestmentEntryType.BUSINESS_LOAN_RECEIVED, InvestmentEntryType.BUSINESS_LOAN_PAYMENT -> Icons.Default.AccountBalance
    InvestmentEntryType.BUSINESS_TRANSFER -> Icons.Default.SwapHoriz
}

private fun investmentEntryExplanation(type: InvestmentEntryType): String = when (type) {
    InvestmentEntryType.CONTRIBUTION -> "Moves money from your personal account into the investment. Overall cash falls; cost basis rises; it is not spending."
    InvestmentEntryType.DIVIDEND, InvestmentEntryType.OWNER_SALARY -> "Moves business money to your personal account and counts as personal earned income."
    InvestmentEntryType.INVESTMENT_SALE -> "Moves sale proceeds to personal cash. Only proceeds minus the disposed cost basis become a realised gain or loss."
    InvestmentEntryType.CAPITAL_RETURN -> "Returns invested capital to personal cash. The disposed basis prevents the same capital being counted as income."
    InvestmentEntryType.INVESTMENT_FEE -> "Reduces personal cash and counts as an investment expense."
    else -> "Stays inside this investment workspace. It affects business cash, P&L, assets or liabilities without changing your personal Overall balance."
}

@Composable
private fun InvestmentAccountDialog(investmentId: String, existing: InvestmentAccount?, onDismiss: () -> Unit, onSave: (String, InvestmentAccountType) -> Unit) {
    val draft = rememberEntryDraft("investment-account", existing?.id, investmentId)
    var name by draft.remember("name") { mutableStateOf(existing?.name.orEmpty()) }
    var type by draft.remember("type") { mutableStateOf(existing?.type ?: InvestmentAccountType.BANK) }
    AlertDialog(onDismissRequest = {}, title = { EntryEditorHeader(if (existing == null) "Add business account" else "Edit business account", draft, existing != null, onDismiss) }, text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedTextField(name, { name = it.take(80) }, label = { Text("Account name") }, singleLine = true); InvestmentAccountType.entries.forEach { Pill(it.label, type == it, { type = it }) } } }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { draft.save { onSave(name, type) } }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

@Composable
private fun InvestmentValuationDialog(investmentId: String, currency: String, onDismiss: () -> Unit, onSave: (Long, LocalDate, String) -> Unit) {
    val draft = rememberEntryDraft("investment-valuation", parentId = investmentId)
    var value by draft.remember("value") { mutableStateOf("") }
    var date by draft.remember("date") { mutableStateOf(LocalDate.now()) }
    var note by draft.remember("note") { mutableStateOf("") }
    val minor = parseMinor(value)
    AlertDialog(onDismissRequest = {}, title = { EntryEditorHeader("Add valuation", draft, false, onDismiss) }, text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedTextField(value, { value = it }, label = { Text("Value of your stake") }, prefix = { Text("$currency ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true); DateSelector("Valuation date", date, { date = it }); OutlinedTextField(note, { note = it.take(500) }, label = { Text("Source or note") }); Text("Enter what your ownership is worth, not the whole company valuation. This changes unrealised value, never income or cash.", style = MaterialTheme.typography.bodySmall) } }, confirmButton = { TextButton(enabled = minor != null && minor >= 0, onClick = { draft.save { onSave(minor!!, date, note) } }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}
