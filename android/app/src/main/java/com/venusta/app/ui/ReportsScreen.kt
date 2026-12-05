package com.venusta.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.venusta.app.*
import com.venusta.app.data.*
import com.venusta.app.ui.theme.ExpenseRed
import com.venusta.app.ui.theme.IncomeGreen
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal enum class ReportRangeMode { MONTH, YEAR, CUSTOM }
internal data class ReportBucket(val label: String, val income: Long, val expense: Long)
internal data class CategorySpend(val category: String, val amount: Long)

@Composable
fun ReportsScreen(state: FinanceState, modifier: Modifier = Modifier, requestedScope: Pair<ReportScopeType, String?>? = null, onRequestConsumed: () -> Unit = {}) {
    var mode by rememberSaveable { mutableStateOf(ReportRangeMode.MONTH) }
    var selectedMonth by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var selectedYear by rememberSaveable { mutableIntStateOf(LocalDate.now().year) }
    var customStart by rememberSaveable { mutableStateOf(LocalDate.now().minusDays(29).toString()) }
    var customEnd by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var scopeType by rememberSaveable { mutableStateOf(ReportScopeType.ALL) }
    var scopeId by rememberSaveable { mutableStateOf<String?>(null) }
    var measureName by rememberSaveable { mutableStateOf(ReportMeasure.CASH_FLOW.name) }
    val measure = ReportMeasure.valueOf(measureName)
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var chooseScope by remember { mutableStateOf(false) }
    var chooseCategory by remember { mutableStateOf(false) }
    var editCustom by remember { mutableStateOf(false) }
    var showCategoryDetails by remember { mutableStateOf(false) }
    var metricDetail by remember { mutableStateOf<FinancialMetricDetail?>(null) }
    LaunchedEffect(requestedScope) {
        requestedScope?.let { (type, id) -> scopeType = type; scopeId = id; onRequestConsumed() }
    }
    val month = runCatching { YearMonth.parse(selectedMonth) }.getOrDefault(YearMonth.now())
    val parsedStart = runCatching { LocalDate.parse(customStart) }.getOrDefault(LocalDate.now().minusDays(29))
    val parsedEnd = runCatching { LocalDate.parse(customEnd) }.getOrDefault(LocalDate.now())
    val (start, end) = when (mode) {
        ReportRangeMode.MONTH -> month.atDay(1) to month.atEndOfMonth()
        ReportRangeMode.YEAR -> LocalDate.of(selectedYear, 1, 1) to LocalDate.of(selectedYear, 12, 31)
        ReportRangeMode.CUSTOM -> minOf(parsedStart, parsedEnd) to maxOf(parsedStart, parsedEnd)
    }
    val unfilteredQuery = ReportQuery(start, end, scopeType, scopeId, measure = measure)
    val availableLines = remember(state, unfilteredQuery) { reportLines(state, unfilteredQuery) }
    val availableCategories = remember(availableLines, measure) {
        availableLines.filter { it.outflowFor(measure) > 0L }.map { it.categoryFor(measure) }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
    }
    LaunchedEffect(availableCategories) {
        if (selectedCategory != null && availableCategories.none { it.equals(selectedCategory, ignoreCase = true) }) selectedCategory = null
    }
    val query = ReportQuery(start, end, scopeType, scopeId, selectedCategory, measure)
    val lines = remember(state, query) { reportLines(state, query) }
    val buckets = remember(lines, query, mode) { makeRangeBuckets(lines, query, mode) }
    val income = lines.sumOf { it.inflowFor(measure) }
    val expense = lines.sumOf { it.outflowFor(measure) }
    val net = income - expense
    val categories = lines.filter { it.outflowFor(measure) > 0 }.groupBy { it.categoryFor(measure) }
        .map { (category, values) -> CategorySpend(category, values.sumOf { it.outflowFor(measure) }) }.sortedByDescending { it.amount }
    val context = LocalContext.current
    val scopeLabel = when (scopeType) {
        ReportScopeType.ALL -> "All finances"
        ReportScopeType.PERSONAL -> "Personal only"
        ReportScopeType.SHARED_GROUP -> state.groups.firstOrNull { it.id == scopeId }?.name ?: "Shared group"
        ReportScopeType.EXPENSE_SET -> state.expenseSets.firstOrNull { it.id == scopeId }?.name ?: "Expense set"
    }
    val categoryLabel = selectedCategory ?: "All categories"

    LazyColumn(modifier.fillMaxSize(), contentPadding = FloatingNavigationContentPadding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            PageHeader("Reports", "Compare any period, group, or expense set", Icons.Default.Insights)
        }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ReportRangeMode.entries.forEachIndexed { index, option ->
                    SegmentedButton(selected = mode == option, onClick = { mode = option; if (option == ReportRangeMode.CUSTOM) editCustom = true }, shape = SegmentedButtonDefaults.itemShape(index, ReportRangeMode.entries.size)) { Text(option.name.lowercase().replaceFirstChar(Char::uppercase)) }
                }
            }
        }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ReportMeasure.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = measure == option,
                        onClick = { measureName = option.name; selectedCategory = null },
                        shape = SegmentedButtonDefaults.itemShape(index, ReportMeasure.entries.size)
                    ) { Text(if (option == ReportMeasure.CASH_FLOW) "Cash flow" else "Economic") }
                }
            }
        }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    if (mode != ReportRangeMode.CUSTOM) IconButton(onClick = {
                        if (mode == ReportRangeMode.MONTH) selectedMonth = month.minusMonths(1).toString() else selectedYear--
                    }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous interval") }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            when (mode) {
                                ReportRangeMode.MONTH -> month.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                                ReportRangeMode.YEAR -> selectedYear.toString()
                                ReportRangeMode.CUSTOM -> "${start.format(DateTimeFormatter.ofPattern("d MMM yyyy"))} – ${end.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}"
                            }, fontWeight = FontWeight.Bold
                        )
                        if (mode == ReportRangeMode.CUSTOM) TextButton(onClick = { editCustom = true }) { Text("Change dates") }
                    }
                    if (mode != ReportRangeMode.CUSTOM) IconButton(onClick = {
                        if (mode == ReportRangeMode.MONTH) selectedMonth = month.plusMonths(1).toString() else selectedYear++
                    }) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next interval") }
                }
                OutlinedButton(onClick = { chooseScope = true }, modifier = Modifier.fillMaxWidth()) { Text("Scope: $scopeLabel") }
                OutlinedButton(onClick = { chooseCategory = true }, modifier = Modifier.fillMaxWidth()) { Text("Category: $categoryLabel") }
                Button(onClick = {
                    val file = "venusta-${scopeLabel}-${categoryLabel}-${start}-${end}.csv"
                    shareCsv(context, file, reportCsv(lines, state.currencyCode))
                }, modifier = Modifier.fillMaxWidth(), enabled = lines.isNotEmpty()) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text("Export this report as CSV") }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReportStat(if (measure == ReportMeasure.CASH_FLOW) "Cash in" else "Income", income, state.currencyCode, IncomeGreen, Modifier.weight(1f)) {
                    metricDetail = if (measure == ReportMeasure.CASH_FLOW) {
                        FinancialMetricDetail("Cash in", income, "Money that entered your liquid accounts in this report.", "Income receipts, loan proceeds, repayments received and other external inflows are added. Transfers between your own liquid accounts are excluded.", listOf(FinancialDetailLine("Matching cash-in lines", lines.count { it.cashInImpactMinor > 0L }.toString())))
                    } else {
                        FinancialMetricDetail("Report income", income, "Earned income included by the selected dates, scope and category filter.", "The income impact of every matching report line is added. Borrowed principal, transfers and settlements have no income impact.", listOf(FinancialDetailLine("Matching income lines", lines.count { it.incomeImpactMinor > 0L }.toString())))
                    }
                }
                ReportStat(if (measure == ReportMeasure.CASH_FLOW) "Cash out" else "Expenses", -expense, state.currencyCode, ExpenseRed, Modifier.weight(1f)) {
                    metricDetail = if (measure == ReportMeasure.CASH_FLOW) {
                        FinancialMetricDetail("Cash out", expense, "Money that actually left your liquid accounts in this report.", "The full cash movement is counted, including loan principal plus interest, payments, lending and external transfers. Internal transfers between your own liquid accounts are excluded.", listOf(FinancialDetailLine("Matching cash-out lines", lines.count { it.cashOutImpactMinor > 0L }.toString())), outgoing = true)
                    } else {
                        FinancialMetricDetail("Report expenses", expense, "Economic expenses included by the selected report filters.", "The expense impact of every matching line is added. Loan principal and transfers are excluded; loan interest is included.", listOf(FinancialDetailLine("Matching expense lines", lines.count { it.expenseImpactMinor > 0L }.toString())), outgoing = true)
                    }
                }
            }
        }
        item {
            AppCard(Modifier.fillMaxWidth().clickable {
                metricDetail = FinancialMetricDetail(
                    if (measure == ReportMeasure.CASH_FLOW) "Net cash flow" else "Net for this report",
                    net,
                    if (measure == ReportMeasure.CASH_FLOW) "The change produced by external cash entering and leaving liquid accounts during the selected report." else "The economic result for the selected dates, scope and category.",
                    if (measure == ReportMeasure.CASH_FLOW) "Cash in minus cash out. Loan principal is included because it changes available money; internal transfers between your own liquid accounts are excluded." else "Counted income minus counted expenses. In All finances, shared entries use your share; a specific shared-group scope uses the group's full entries.",
                    listOf(
                        FinancialDetailLine(if (measure == ReportMeasure.CASH_FLOW) "Cash in" else "Income", money(income, state.currencyCode)),
                        FinancialDetailLine(if (measure == ReportMeasure.CASH_FLOW) "Cash out" else "Expenses", money(-expense, state.currencyCode, signed = true))
                    )
                )
            }) {
                Text(if (measure == ReportMeasure.CASH_FLOW) "Net cash flow" else "Net for this report", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(money(net, state.currencyCode, signed = true), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = if (net >= 0) IncomeGreen else ExpenseRed)
            }
        }
        item { SectionTitle(if (measure == ReportMeasure.CASH_FLOW) "Cash in vs cash out" else "Income vs spending", icon = Icons.AutoMirrored.Filled.ShowChart, description = "Movement across the selected interval") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                if (buckets.all { it.income == 0L && it.expense == 0L }) EmptyState("No chart data", "No matching entries in this report.")
                else { BarChart(buckets, Modifier.fillMaxWidth().height(210.dp)); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { LegendDot(IncomeGreen, if (measure == ReportMeasure.CASH_FLOW) "Cash in" else "Income"); Spacer(Modifier.width(20.dp)); LegendDot(ExpenseRed, if (measure == ReportMeasure.CASH_FLOW) "Cash out" else "Expenses") } }
            }
        }
        item { SectionTitle(if (measure == ReportMeasure.CASH_FLOW) "Cash out by category" else "Spending by category", icon = Icons.Default.PieChart, description = if (measure == ReportMeasure.CASH_FLOW) "Where available money went" else "Where the selected expenses went") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                if (categories.isEmpty()) Text("No expenses in this report", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        DonutChart(categories, state.currencyCode, reportChartColors(), Modifier.size(154.dp).clickable { showCategoryDetails = true }, if (measure == ReportMeasure.CASH_FLOW) "cash out" else "spent")
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            categories.take(7).forEach { category -> Text("${category.category} • ${category.amount * 100 / expense.coerceAtLeast(1)}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                    TextButton(onClick = { showCategoryDetails = true }, modifier = Modifier.align(Alignment.End)) { Text("View categories and transactions") }
                }
            }
        }
        item { SectionTitle("Included entries", icon = Icons.AutoMirrored.Filled.ListAlt, description = "Every line used in this report calculation") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                if (lines.isEmpty()) Text("No entries match the selected filters.")
                else lines.sortedByDescending { it.date }.take(100).forEach { line ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) { Text(line.note.ifBlank { line.categoryFor(measure) }, fontWeight = FontWeight.SemiBold); Text("${line.date} • ${line.categoryFor(measure)} • ${line.scope}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(
                            money(
                                when {
                                    line.outflowFor(measure) > 0L -> -line.outflowFor(measure)
                                    line.inflowFor(measure) > 0L -> line.inflowFor(measure)
                                    else -> line.amountMinor
                                },
                                state.currencyCode,
                                signed = line.outflowFor(measure) > 0L || line.inflowFor(measure) > 0L
                            ),
                            fontWeight = FontWeight.Bold,
                            color = when {
                                line.inflowFor(measure) > 0 -> IncomeGreen
                                line.outflowFor(measure) > 0 -> ExpenseRed
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }

    if (chooseScope) ReportScopeDialog(state, { chooseScope = false }) { type, id -> scopeType = type; scopeId = id; chooseScope = false }
    if (chooseCategory) CategoryFilterDialog(availableCategories, selectedCategory, { chooseCategory = false }) { category -> selectedCategory = category; chooseCategory = false }
    if (editCustom) CustomRangeDialog(customStart, customEnd, { editCustom = false }) { from, to -> customStart = from.toString(); customEnd = to.toString(); mode = ReportRangeMode.CUSTOM; editCustom = false }
    metricDetail?.let { FinancialMetricDialog(it, state.currencyCode) { metricDetail = null } }
    if (showCategoryDetails) {
        SpendingCategorySheet(
            title = if (measure == ReportMeasure.CASH_FLOW) "Report cash out by category" else "Report spending by category",
            lines = lines,
            currency = state.currencyCode,
            amountOf = { it.outflowFor(measure) },
            categoryOf = { it.categoryFor(measure) },
            onDismiss = { showCategoryDetails = false }
        )
    }
}

@Composable
private fun CategoryFilterDialog(
    categories: List<String>,
    selected: String?,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose spending category") },
        text = {
            LazyColumn(Modifier.heightIn(max = 430.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    OutlinedButton(onClick = { onSelect(null) }, Modifier.fillMaxWidth(), enabled = selected != null) { Text("All categories") }
                }
                items(categories, key = { it }) { category ->
                    OutlinedButton(onClick = { onSelect(category) }, Modifier.fillMaxWidth(), enabled = !category.equals(selected, true)) { Text(category) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ReportScopeDialog(state: FinanceState, onDismiss: () -> Unit, onSelect: (ReportScopeType, String?) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Choose report scope") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { onSelect(ReportScopeType.ALL, null) }, Modifier.fillMaxWidth()) { Text("All finances") }
            OutlinedButton(onClick = { onSelect(ReportScopeType.PERSONAL, null) }, Modifier.fillMaxWidth()) { Text("Personal only") }
            state.groups.forEach { group -> OutlinedButton(onClick = { onSelect(ReportScopeType.SHARED_GROUP, group.id) }, Modifier.fillMaxWidth()) { Text("Shared: ${group.name}") } }
            state.expenseSets.forEach { set -> OutlinedButton(onClick = { onSelect(ReportScopeType.EXPENSE_SET, set.id) }, Modifier.fillMaxWidth()) { Text("Expense set: ${set.name}") } }
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun CustomRangeDialog(initialStart: String, initialEnd: String, onDismiss: () -> Unit, onSave: (LocalDate, LocalDate) -> Unit) {
    var start by remember { mutableStateOf(initialStart) }; var end by remember { mutableStateOf(initialEnd) }
    val from = runCatching { LocalDate.parse(start) }.getOrNull(); val to = runCatching { LocalDate.parse(end) }.getOrNull()
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Custom report interval") }, text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(start, { start = it }, label = { Text("From (YYYY-MM-DD)") }, singleLine = true)
        OutlinedTextField(end, { end = it }, label = { Text("To (YYYY-MM-DD)") }, singleLine = true)
    } }, confirmButton = { TextButton(enabled = from != null && to != null, onClick = { onSave(from!!, to!!) }) { Text("Apply") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
internal fun reportChartColors(): List<Color> = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, Color(0xFF4FC3F7), Color(0xFFFFB74D), Color(0xFFFF6F91), Color(0xFF66D19E), Color(0xFFFFD166))

@Composable private fun ReportStat(label: String, amount: Long, currency: String, color: Color, modifier: Modifier, onClick: () -> Unit) { AppCard(modifier.clickable(onClick = onClick)) { Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(money(amount, currency, signed = true), fontWeight = FontWeight.Bold, color = color, style = MaterialTheme.typography.titleLarge) } }
@Composable private fun LegendDot(color: Color, text: String) { Row { Canvas(Modifier.size(10.dp)) { drawCircle(color) }; Spacer(Modifier.width(6.dp)); Text(text, style = MaterialTheme.typography.bodySmall) } }

@Composable
internal fun DonutChart(items: List<CategorySpend>, currency: String, colors: List<Color>, modifier: Modifier = Modifier, centreLabel: String = "spent") {
    val total = items.sumOf { it.amount }.coerceAtLeast(1L); val secondary = MaterialTheme.colorScheme.onSurfaceVariant; val primaryText = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        var startAngle = -90f
        items.forEachIndexed { index, item -> val sweep = item.amount.toFloat() / total * 360f; drawArc(colors[index % colors.size], startAngle, sweep, false, style = Stroke(25.dp.toPx())); startAngle += sweep }
        drawIntoCanvas { canvas ->
            val amountPaint = android.graphics.Paint().apply { color = primaryText.toArgb(); textSize = 15.dp.toPx(); isFakeBoldText = true; textAlign = android.graphics.Paint.Align.CENTER }
            val labelPaint = android.graphics.Paint().apply { color = secondary.toArgb(); textSize = 10.dp.toPx(); textAlign = android.graphics.Paint.Align.CENTER }
            canvas.nativeCanvas.drawText(money(-total, currency, signed = true), size.width / 2, size.height / 2, amountPaint); canvas.nativeCanvas.drawText(centreLabel, size.width / 2, size.height / 2 + 16.dp.toPx(), labelPaint)
        }
    }
}

@Composable
private fun BarChart(buckets: List<ReportBucket>, modifier: Modifier = Modifier) {
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val incomeColor = IncomeGreen
    val expenseColor = ExpenseRed
    Canvas(modifier) {
        val max = buckets.maxOfOrNull { maxOf(it.income, it.expense) }?.coerceAtLeast(1)?.toFloat() ?: 1f
        val baseline = size.height - 30.dp.toPx(); val chartHeight = baseline - 10.dp.toPx(); val slot = size.width / buckets.size.coerceAtLeast(1); val barWidth = minOf(14.dp.toPx(), slot / 4)
        buckets.forEachIndexed { index, bucket ->
            val center = slot * index + slot / 2; val incomeHeight = chartHeight * bucket.income / max; val expenseHeight = chartHeight * bucket.expense / max
            drawRoundRect(incomeColor, Offset(center - barWidth - 2.dp.toPx(), baseline - incomeHeight), Size(barWidth, incomeHeight)); drawRoundRect(expenseColor, Offset(center + 2.dp.toPx(), baseline - expenseHeight), Size(barWidth, expenseHeight))
            drawIntoCanvas { canvas -> val paint = android.graphics.Paint().apply { color = textColor.toArgb(); textSize = 9.dp.toPx(); textAlign = android.graphics.Paint.Align.CENTER }; canvas.nativeCanvas.drawText(bucket.label, center, size.height - 6.dp.toPx(), paint) }
        }
    }
}

internal fun makeRangeBuckets(lines: List<ReportLine>, query: ReportQuery, mode: ReportRangeMode): List<ReportBucket> {
    val keys: List<Pair<String, (LocalDate) -> Boolean>> = when (mode) {
        ReportRangeMode.MONTH -> {
            val month = YearMonth.from(query.start); (1..month.lengthOfMonth()).chunked(7).map { days -> "${days.first()}-${days.last()}" to { date: LocalDate -> YearMonth.from(date) == month && date.dayOfMonth in days } }
        }
        ReportRangeMode.YEAR -> (1..12).map { m -> YearMonth.of(query.start.year, m).format(DateTimeFormatter.ofPattern("MMM")) to { date: LocalDate -> date.year == query.start.year && date.monthValue == m } }
        ReportRangeMode.CUSTOM -> {
            val days = ChronoUnit.DAYS.between(query.start, query.endInclusive).toInt() + 1
            val step = ((days + 11) / 12).coerceAtLeast(1)
            (0 until days step step).map { offset ->
                val from = query.start.plusDays(offset.toLong()); val to = minOf(query.endInclusive, from.plusDays((step - 1).toLong()))
                from.format(DateTimeFormatter.ofPattern("d MMM")) to { date: LocalDate -> !date.isBefore(from) && !date.isAfter(to) }
            }
        }
    }
    return keys.map { (label, matches) ->
        val values = lines.filter { matches(it.date) }
        ReportBucket(label, values.sumOf { it.inflowFor(query.measure) }, values.sumOf { it.outflowFor(query.measure) })
    }
}

// Kept for backup-compatible tests and older callers.
internal enum class ReportPeriod { DAILY, MONTHLY, YEARLY }
internal fun makeBuckets(transactions: List<Transaction>, period: ReportPeriod, today: LocalDate = LocalDate.now()): List<ReportBucket> {
    return when (period) {
        ReportPeriod.DAILY -> (6 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong()); val values = transactions.filter { LocalDate.ofEpochDay(it.epochDay) == date }
            ReportBucket(date.format(DateTimeFormatter.ofPattern("EEE")), values.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor }, values.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor })
        }
        ReportPeriod.MONTHLY -> (5 downTo 0).map { offset ->
            val month = YearMonth.from(today).minusMonths(offset.toLong()); val values = transactions.filter { YearMonth.from(LocalDate.ofEpochDay(it.epochDay)) == month }
            ReportBucket(month.format(DateTimeFormatter.ofPattern("MMM")), values.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor }, values.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor })
        }
        ReportPeriod.YEARLY -> (4 downTo 0).map { offset ->
            val year = today.year - offset; val values = transactions.filter { LocalDate.ofEpochDay(it.epochDay).year == year }
            ReportBucket(year.toString().takeLast(2), values.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor }, values.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor })
        }
    }
}

internal fun expenseCategories(transactions: List<Transaction>, period: ReportPeriod, today: LocalDate = LocalDate.now()): List<CategorySpend> {
    val query = when (period) {
        ReportPeriod.DAILY -> ReportQuery(today.minusDays(6), today)
        ReportPeriod.MONTHLY -> ReportQuery(YearMonth.from(today).atDay(1), YearMonth.from(today).atEndOfMonth())
        ReportPeriod.YEARLY -> ReportQuery(LocalDate.of(today.year, 1, 1), LocalDate.of(today.year, 12, 31))
    }
    return reportLines(FinanceState(transactions = transactions), query).filter { it.expenseImpactMinor > 0 }.groupBy { it.category }.map { (key, value) -> CategorySpend(key, value.sumOf { it.expenseImpactMinor }) }.sortedByDescending { it.amount }
}

internal fun inCurrentPeriod(item: Transaction, period: ReportPeriod, now: LocalDate = LocalDate.now()): Boolean {
    val date = LocalDate.ofEpochDay(item.epochDay)
    return when (period) { ReportPeriod.DAILY -> !date.isBefore(now.minusDays(6)) && !date.isAfter(now); ReportPeriod.MONTHLY -> YearMonth.from(date) == YearMonth.from(now); ReportPeriod.YEARLY -> date.year == now.year }
}
