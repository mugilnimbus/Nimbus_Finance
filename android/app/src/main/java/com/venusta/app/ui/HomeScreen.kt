package com.venusta.app.ui

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import com.venusta.app.data.*
import com.venusta.app.ui.theme.ExpenseRed
import com.venusta.app.ui.theme.IncomeGreen
import com.venusta.app.ui.theme.VenustaVisuals
import com.venusta.app.financeActivity
import com.venusta.app.reportLines
import com.venusta.app.ReportQuery
import com.venusta.app.overallBalance
import com.venusta.app.amountOwedToUser
import com.venusta.app.accountBalances
import com.venusta.app.accountOutflowMinor
import com.venusta.app.loanOutstanding
import com.venusta.app.loanBalanceWithAccruedInterest
import com.venusta.app.netPosition
import com.venusta.app.personalNetWorth
import com.venusta.app.totalLoanLiabilities
import com.venusta.app.totalLoanReceivables
import com.venusta.app.monthlyCycle
import com.venusta.app.upcomingPayments
import com.venusta.app.UpcomingPaymentKind
import com.venusta.app.cycleCashRequirement
import com.venusta.app.investmentSummaries
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(
    state: FinanceState,
    modifier: Modifier = Modifier,
    onAdd: () -> Unit,
    onSaveBudget: (String?, String, Long) -> Unit,
    onDeleteBudget: (String) -> Unit,
    onAddLoan: () -> Unit,
    onEditLoan: (Loan) -> Unit,
    onDeleteLoan: (String) -> Unit,
    onRecordLoanPayment: (Loan) -> Unit,
    onAddScheduledPayment: () -> Unit,
    onEditScheduledPayment: (ScheduledPayment) -> Unit,
    onDeleteScheduledPayment: (String) -> Unit,
    onMarkScheduledPaymentPaid: (String, LocalDate) -> Unit,
    onOpenInvestments: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenActivity: () -> Unit = {}
) {
    val now = LocalDate.now()
    val cycle = monthlyCycle(now, state.monthStartDay)
    val monthLines = remember(state, cycle, now) { reportLines(state, ReportQuery(cycle.start, now)) }
    val monthExpense = monthLines.sumOf { it.spendingImpactMinor }
    val monthAccountOut = remember(state, cycle, now) { accountOutflowMinor(state, cycle.start, now) }
    val cashRequirement = remember(state, now) { cycleCashRequirement(state, now) }
    val totalIncome = remember(state, now) {
        reportLines(state, ReportQuery(LocalDate.of(1900, 1, 1), now)).sumOf { it.incomeImpactMinor }
    }
    val personalBalance = personalNetWorth(state, now)
    val owedToYou = amountOwedToUser(state, now)
    val allBalance = overallBalance(state)
    val upcoming = remember(state, now) {
        upcomingPayments(state, now).filter { payment ->
            when (payment.kind) {
                UpcomingPaymentKind.LOAN -> state.homePanels.showLoans
                UpcomingPaymentKind.SCHEDULED -> state.homePanels.showSubscriptions
            }
        }
    }
    val investmentTotals = remember(state, now) { investmentSummaries(state, now) }
    val todaySpent = remember(state, now) { reportLines(state, ReportQuery(now, now)).sumOf { it.spendingImpactMinor } }
    val recent = remember(state) { financeActivity(state).take(3) }
    val tomorrowOutgoing = upcoming.filter { !it.incoming && it.dueDate == now.plusDays(1) }.sumOf { it.amountMinor }
    val balancesByAccount = remember(state) {
        val calculated = accountBalances(state)
        state.financialAccounts.filter { it.nature == AccountNature.ASSET && it.liquidity == AccountLiquidity.LIQUID && (it.active || calculated.getOrDefault(it.id, 0L) != 0L) }
            .associate { it.id to (calculated[it.id] ?: 0L) }
            .toList().sortedBy { state.accountName(it.first).lowercase() }.toMap()
    }
    val liabilityBalances = remember(state) {
        val calculated = accountBalances(state)
        state.financialAccounts.filter { it.nature == AccountNature.LIABILITY && (it.active || calculated.getOrDefault(it.id, 0L) != 0L) }
            .associate { it.id to (calculated[it.id] ?: 0L) }
    }
    val allExpenseLines = remember(state, now) {
        reportLines(state, ReportQuery(LocalDate.of(1900, 1, 1), now))
    }
    val allExpenseCategories = remember(allExpenseLines) {
        allExpenseLines.filter { it.spendingImpactMinor > 0 }
            .groupBy { it.category }
            .map { (category, lines) -> CategorySpend(category, lines.sumOf { it.spendingImpactMinor }) }
            .sortedByDescending { it.amount }
    }
    val accents = VenustaVisuals.accents
    var editingBudget by remember { mutableStateOf<Budget?>(null) }
    var addingBudget by remember { mutableStateOf(false) }
    var deletingBudget by remember { mutableStateOf<Budget?>(null) }
    var deletingLoan by remember { mutableStateOf<Loan?>(null) }
    var payingSchedule by remember { mutableStateOf<ScheduledPayment?>(null) }
    var deletingSchedule by remember { mutableStateOf<ScheduledPayment?>(null) }
    var metricDetail by remember { mutableStateOf<FinancialMetricDetail?>(null) }
    var showSpendingDetails by remember { mutableStateOf(false) }
    var showCycleBreakdown by rememberSaveable { mutableStateOf(false) }

    fun detail(
        title: String,
        amount: Long,
        meaning: String,
        calculation: String,
        lines: List<FinancialDetailLine> = emptyList(),
        outgoing: Boolean = false
    ) {
        metricDetail = FinancialMetricDetail(title, amount, meaning, calculation, lines, outgoing)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = FloatingNavigationContentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                VenustaLogo(28.dp, contentDescription = "Venusta")
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        state.ownerName.takeIf { it.isNotBlank() && it != "You" }?.let { "Hello, $it" } ?: "Hello",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
                    )
                    Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), style = MaterialTheme.typography.bodyMedium, color = accents.muted)
                }
                GlassIconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Open settings", Modifier.size(20.dp)) }
            }
        }
        item {
            // Glance: what you can use right now. Tap any number for how Finance calculated it.
            Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Available to use", style = MaterialTheme.typography.bodyMedium, color = accents.muted)
                    if (allBalance < 0) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Below zero",
                            style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = ExpenseRed,
                            modifier = Modifier.background(ExpenseRed.copy(alpha = .14f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                FitText(
                    money(allBalance, state.currencyCode, signed = true),
                    style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Light, letterSpacing = (-1).sp),
                    modifier = Modifier.clickable(onClickLabel = "How this is calculated") {
                        detail(
                            "Overall balance",
                            allBalance,
                            "Money currently available to use across your liquid asset accounts.",
                            "The current balance of every active liquid asset account is added together. Receivables, debts, cards and non-liquid assets are not included.",
                            balancesByAccount.map { (account, balance) -> FinancialDetailLine(state.accountName(account), money(balance, state.currencyCode, signed = true)) }
                        )
                    }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    QuietFigure("Personal", money(personalBalance, state.currencyCode, signed = true)) {
                        detail(
                            "Personal",
                            personalBalance,
                            "Your net worth: everything you own minus everything you owe. Borrowing or lending does not change it.",
                            "All asset accounts, shared-group balances, money you lent and investment value, minus cards and other liability accounts, borrowed principal and accrued interest.",
                            listOf(
                                FinancialDetailLine("Loan receivables", money(totalLoanReceivables(state, now), state.currencyCode, signed = true)),
                                FinancialDetailLine("Loan liabilities", money(-totalLoanLiabilities(state, now), state.currencyCode, signed = true))
                            )
                        )
                    }
                    QuietFigure("Owed to you", money(owedToYou, state.currencyCode)) {
                        val loanReceivables = totalLoanReceivables(state, now)
                        detail(
                            "Owed to you",
                            owedToYou,
                            "Money other people still need to repay you. It is a receivable, not money already available in Overall.",
                            "Positive unsettled shared-group balances and outstanding loans you made are added together. Amounts you owe are kept separate and never cancel this number.",
                            listOf(
                                FinancialDetailLine("Shared groups", money((owedToYou - loanReceivables).coerceAtLeast(0L), state.currencyCode)),
                                FinancialDetailLine("Loans you made", money(loanReceivables, state.currencyCode))
                            )
                        )
                    }
                }
            }
        }
        item {
            val nextDue = upcoming.firstOrNull { !it.incoming }
            val showCash = state.homePanels.showCashRequirement
            Column(Modifier.fillMaxWidth().padding(top = 8.dp).glass(RoundedCornerShape(24.dp)).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(auroraGradient(), CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text("TODAY · CALCULATED BY VENUSTA", style = MaterialTheme.typography.labelSmall, color = accents.muted, letterSpacing = .6.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    buildAnnotatedString {
                        if (nextDue != null) {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(nextDue.title) }
                            append(" of ${money(nextDue.amountMinor, state.currencyCode)} is ${dueWords(nextDue.dueDate, now)}. ")
                        }
                        append("You've spent ")
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(money(todaySpent, state.currencyCode)) }
                        append(" today and ")
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(money(monthExpense, state.currencyCode)) }
                        append(" this cycle")
                        if (showCash && cashRequirement.stillDueMinor > 0) {
                            append(", with ")
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(money(cashRequirement.stillDueMinor, state.currencyCode)) }
                            append(" still due")
                        }
                        append(".")
                    },
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (nextDue != null) {
                        GradientButton(if (nextDue.kind == UpcomingPaymentKind.LOAN) "Record payment" else "Mark paid", onClick = {
                            if (nextDue.kind == UpcomingPaymentKind.LOAN) state.loans.firstOrNull { it.id == nextDue.referenceId }?.let(onRecordLoanPayment)
                            else payingSchedule = state.scheduledPayments.firstOrNull { it.id == nextDue.referenceId }
                        })
                        Spacer(Modifier.width(4.dp))
                    }
                    TextButton(onClick = { showCycleBreakdown = !showCycleBreakdown }) {
                        Text(if (showCycleBreakdown) "Hide breakdown" else "Breakdown", color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                if (showCycleBreakdown) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CycleMetricBox("Spent this cycle", monthExpense, state.currencyCode, Modifier.weight(1f).fillMaxHeight(), outgoing = true) {
                            detail(
                                "Spent this cycle",
                                monthExpense,
                                "Your economic cost during the current cycle. It resets when the next personal cycle begins.",
                                "Personal expenses, expense-set expenses, your share of shared expenses, loan interest and other spending from ${cycle.start.format(DateTimeFormatter.ofPattern("d MMM"))} to today. Loan principal and transfers are excluded.",
                                listOf(FinancialDetailLine("Counted report lines", monthLines.count { it.spendingImpactMinor > 0L }.toString())),
                                outgoing = true
                            )
                        }
                        if (showCash) CycleMetricBox("Still due", cashRequirement.stillDueMinor, state.currencyCode, Modifier.weight(1f).fillMaxHeight(), outgoing = true) {
                            detail(
                                "Still due",
                                cashRequirement.stillDueMinor,
                                "Confirmed outgoing commitments through the end of this cycle that are not yet recorded as paid.",
                                "Outstanding loan instalments, subscriptions and schedules, and unsettled group amounts you owe, each added once.",
                                listOf(
                                    FinancialDetailLine("Loan instalments", money(-cashRequirement.loanPaymentsDueMinor, state.currencyCode, signed = true)),
                                    FinancialDetailLine("Subscriptions/schedules", money(-cashRequirement.scheduledPaymentsDueMinor, state.currencyCode, signed = true)),
                                    FinancialDetailLine("Group amounts owed", money(-cashRequirement.groupAmountsOwedMinor, state.currencyCode, signed = true))
                                ),
                                outgoing = true
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (showCash) {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CycleMetricBox("Expected outgo", cashRequirement.expectedOutgoMinor, state.currencyCode, Modifier.weight(1f).fillMaxHeight(), outgoing = true) {
                                detail(
                                    "Expected total outgo",
                                    cashRequirement.expectedOutgoMinor,
                                    "Everything already paid in this cycle plus confirmed obligations that are still due.",
                                    "Paid so far + Still due.",
                                    listOf(
                                        FinancialDetailLine("Paid so far", money(-cashRequirement.paidSoFarMinor, state.currencyCode, signed = true)),
                                        FinancialDetailLine("Still due", money(-cashRequirement.stillDueMinor, state.currencyCode, signed = true))
                                    ),
                                    outgoing = true
                                )
                            }
                            CycleMetricBox("Paid so far", cashRequirement.paidSoFarMinor, state.currencyCode, Modifier.weight(1f).fillMaxHeight(), outgoing = true) {
                                detail("Paid so far", cashRequirement.paidSoFarMinor, "Cash that has already left your asset accounts in this cycle.", "Confirmed asset-account outflows, without transfers between your own asset accounts.", outgoing = true)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (showCash) CycleMetricBox("After commitments", cashRequirement.availableAfterCommitmentsMinor, state.currencyCode, Modifier.weight(1f).fillMaxHeight()) {
                            detail(
                                "Available after commitments",
                                cashRequirement.availableAfterCommitmentsMinor,
                                "The money expected to remain usable after every still-due commitment in this cycle is paid.",
                                "Overall balance minus Still due. Already-paid amounts are not subtracted again."
                            )
                        }
                        CycleMetricBox("Account out", monthAccountOut, state.currencyCode, Modifier.weight(1f).fillMaxHeight(), outgoing = true) {
                            detail(
                                "Account out this cycle",
                                monthAccountOut,
                                "The gross amount that left your own asset accounts during this cycle.",
                                "All asset-account debits, including spending, transfers, full shared payments, loan principal, lending and investment contributions. It can be higher than Spent because not every cash movement is a cost.",
                                outgoing = true
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CycleMetricBox("Income, all time", totalIncome, state.currencyCode, Modifier.fillMaxWidth()) {
                        detail(
                            "Income",
                            totalIncome,
                            "All earned income recorded up to today. Borrowed principal and account transfers are not income.",
                            "Every report line with an earned-income impact, across your complete history. Shared income uses your share.",
                            listOf(FinancialDetailLine("Included entries", allExpenseLines.count { it.incomeImpactMinor > 0L }.toString()))
                        )
                    }
                }
            }
        }
        if (recent.isNotEmpty()) item {
            SectionTitle("Recent", "See all", onOpenActivity)
            Column(Modifier.fillMaxWidth()) {
                recent.forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(color = accents.glassEdge.copy(alpha = if (accents.dark) .6f else 1f))
                    ActivityRow(item, state.currencyCode)
                }
            }
        }
        if (state.homePanels.showUpcomingPayments && upcoming.size > 1) item {
            SectionTitle("Upcoming payments", icon = Icons.Default.EventRepeat, description = "Loans, subscriptions, and scheduled obligations")
            Spacer(Modifier.height(16.dp))
            AppCard(Modifier.fillMaxWidth()) {
                if (tomorrowOutgoing > 0L && tomorrowOutgoing > allBalance) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.WarningAmber, null, tint = ExpenseRed)
                        Spacer(Modifier.width(8.dp))
                        Text("Tomorrow's ${money(-tomorrowOutgoing, state.currencyCode, signed = true)} payments exceed your available ${money(allBalance, state.currencyCode, signed = true)}.", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(10.dp)); HorizontalDivider()
                }
                if (upcoming.isEmpty()) {
                    Text("No upcoming payments in your visible Home sections.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.homePanels.showSubscriptions) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onAddScheduledPayment, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.EventRepeat, null); Spacer(Modifier.width(6.dp)); Text("Add scheduled payment") }
                    }
                } else {
                    upcoming.forEach { payment ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(payment.title, fontWeight = FontWeight.SemiBold)
                                val dueText = when {
                                    payment.dueDate.isBefore(now) -> "Overdue • ${payment.dueDate.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}"
                                    payment.dueDate == now -> "Due today"
                                    payment.dueDate == now.plusDays(1) -> "Due tomorrow"
                                    else -> "Due ${payment.dueDate.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}"
                                }
                                Text("$dueText • ${state.accountName(payment.account)}", style = MaterialTheme.typography.bodySmall, color = if (payment.dueDate.isBefore(now)) ExpenseRed else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(money(if (payment.incoming) payment.amountMinor else -payment.amountMinor, state.currencyCode, signed = true), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            IconButton(onClick = {
                                if (payment.kind == UpcomingPaymentKind.LOAN) state.loans.firstOrNull { it.id == payment.referenceId }?.let(onRecordLoanPayment)
                                else payingSchedule = state.scheduledPayments.firstOrNull { it.id == payment.referenceId }
                            }) { Icon(if (payment.kind == UpcomingPaymentKind.LOAN) Icons.Default.Payments else Icons.Default.CheckCircle, if (payment.incoming) "Record received" else "Mark paid") }
                        }
                    }
                }
            }
        }
        if (state.homePanels.showInvestments) item {
            SectionTitle("Investments", action = "Open", onAction = onOpenInvestments, icon = Icons.Default.PieChart, description = "Stake value, cost basis and realised or unrealised return")
            Spacer(Modifier.height(16.dp))
            AppCard(Modifier.fillMaxWidth()) {
                if (investmentTotals.isEmpty()) {
                    Text("No investments yet", fontWeight = FontWeight.SemiBold)
                    Text("Track passive holdings or a startup without mixing company cash into personal Overall.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val value = investmentTotals.sumOf { it.currentValueMinor }
                    val basis = investmentTotals.sumOf { it.costBasisMinor }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Current stake value"); Text(money(value, state.currencyCode), fontWeight = FontWeight.Bold) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Remaining cost basis"); Text(money(basis, state.currencyCode)) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Total return"); Text(money(investmentTotals.sumOf { it.totalReturnMinor }, state.currencyCode, true), color = if (investmentTotals.sumOf { it.totalReturnMinor } >= 0) IncomeGreen else ExpenseRed) }
                }
            }
        }
        if (state.homePanels.showAccountBalances) item { SectionTitle("Available by account", icon = Icons.Default.AccountBalanceWallet, description = "Where your usable money is currently held") }
        if (state.homePanels.showAccountBalances) item {
            AppCard(Modifier.fillMaxWidth()) {
                balancesByAccount.forEach { (account, balance) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(state.accountName(account), fontWeight = FontWeight.SemiBold)
                        Text(money(balance, state.currencyCode, signed = true), fontWeight = FontWeight.Bold, color = if (balance < 0) ExpenseRed else IncomeGreen)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("This is where your available ${money(allBalance, state.currencyCode)} is held. Transfers between liquid assets keep this total unchanged; paying a card or moving value to a non-liquid account reduces available cash without reducing net worth.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state.homePanels.showCreditCards && liabilityBalances.isNotEmpty()) {
            item { SectionTitle("Cards and account liabilities", icon = Icons.Default.CreditCard, description = "Amounts owed; paying one moves money out of a liquid account") }
            item { AppCard(Modifier.fillMaxWidth()) { liabilityBalances.forEach { (account, balance) -> Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(state.accountName(account), fontWeight = FontWeight.SemiBold); Text(money(-balance, state.currencyCode, signed = true), fontWeight = FontWeight.Bold, color = if (balance > 0) ExpenseRed else IncomeGreen) } } } }
        }
        if (state.homePanels.showLoans) item {
            SectionTitle("Loans", "Add", { onAddLoan() }, Icons.Default.AccountBalance, "Remaining liabilities and receivables")
            Spacer(Modifier.height(16.dp))
            AppCard(Modifier.fillMaxWidth()) {
                val liabilities = totalLoanLiabilities(state, now)
                val receivables = totalLoanReceivables(state, now)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column { Text("You owe", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(money(-liabilities, state.currencyCode, signed = true), color = ExpenseRed, fontWeight = FontWeight.Bold) }
                    Column(horizontalAlignment = Alignment.End) { Text("Owed to you", color = MaterialTheme.colorScheme.onSurfaceVariant); Text(money(receivables, state.currencyCode), color = IncomeGreen, fontWeight = FontWeight.Bold) }
                }
                Text("Personal ${money(personalBalance, state.currencyCode, signed = true)} is your net worth. A loan adds the same amount to cash and to what is owed, so it changes Personal only through interest and how the money is spent.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.loans.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onAddLoan, modifier = Modifier.fillMaxWidth()) { Text("Add borrowing or lending") }
                } else {
                    Spacer(Modifier.height(10.dp)); HorizontalDivider(); Spacer(Modifier.height(4.dp))
                    state.loans.sortedByDescending { it.startEpochDay }.forEach { loan ->
                    val outstanding = loanBalanceWithAccruedInterest(loan, state, now)
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(loan.counterparty, fontWeight = FontWeight.SemiBold)
                                Text("${loan.purpose.label} • ${loan.planType.label} • ${money(outstanding, state.currencyCode)} left", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(loan.cashTreatment.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(enabled = outstanding > 0, onClick = { onRecordLoanPayment(loan) }) { Icon(Icons.Default.Payments, "Record payment") }
                            IconButton(onClick = { onEditLoan(loan) }) { Icon(Icons.Default.Edit, "Edit loan") }
                            IconButton(onClick = { deletingLoan = loan }) { Icon(Icons.Default.DeleteOutline, "Delete loan") }
                        }
                    }
                }
            }
        }
        if (state.homePanels.showSubscriptions) item {
            SectionTitle("Subscriptions & scheduled payments", "Add", { onAddScheduledPayment() }, Icons.Default.EventRepeat, "Repeating payments and reminder plans")
            Spacer(Modifier.height(16.dp))
            AppCard(Modifier.fillMaxWidth()) {
                if (state.scheduledPayments.isEmpty()) {
                    EmptyState("No scheduled payments", "Add subscriptions or any repeating payment and choose when Venusta should remind you.", "Add schedule", onAddScheduledPayment)
                } else state.scheduledPayments.sortedBy { it.title.lowercase() }.forEach { payment ->
                    val due = com.venusta.app.nextScheduledDue(payment)
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.EventRepeat, null, tint = if (payment.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(payment.title, fontWeight = FontWeight.SemiBold)
                            Text("${money(payment.amountMinor, state.currencyCode)} • ${if (payment.intervalCount == 1) "Every ${payment.intervalUnit.label.dropLastWhile { it == 's' }.lowercase()}" else "Every ${payment.intervalCount} ${payment.intervalUnit.label.lowercase()}"}${due?.let { " • next ${it.format(DateTimeFormatter.ofPattern("d MMM"))}" }.orEmpty()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onEditScheduledPayment(payment) }) { Icon(Icons.Default.Edit, "Edit schedule") }
                        IconButton(onClick = { deletingSchedule = payment }) { Icon(Icons.Default.DeleteOutline, "Delete schedule") }
                    }
                }
            }
        }
        if (state.homePanels.showCurrentCycleBudgets) item {
            SectionTitle("Current-cycle budgets", "Add", { addingBudget = true }, Icons.Default.Payments, "Category limits for ${cycle.start.format(DateTimeFormatter.ofPattern("d MMM"))}–${cycle.endInclusive.format(DateTimeFormatter.ofPattern("d MMM"))}")
            Spacer(Modifier.height(16.dp))
            AppCard(Modifier.fillMaxWidth()) {
                if (state.budgets.isEmpty()) {
                    EmptyState("No budgets yet", "Add a custom spending category and monthly limit.", "Add budget") { addingBudget = true }
                } else {
                    state.budgets.sortedBy { it.category }.forEachIndexed { index, budget ->
                        val spent = monthLines.filter { it.category.equals(budget.category, true) }.sumOf { it.spendingImpactMinor }
                        val progress = (spent.toFloat() / budget.monthlyLimitMinor.coerceAtLeast(1)).coerceIn(0f, 1f)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(budget.category, fontWeight = FontWeight.SemiBold)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${money(spent, state.currencyCode)} / ${money(budget.monthlyLimitMinor, state.currencyCode)}", style = MaterialTheme.typography.bodySmall)
                                IconButton(onClick = { editingBudget = budget }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Edit, "Edit ${budget.category} budget", modifier = Modifier.size(17.dp)) }
                                IconButton(onClick = { deletingBudget = budget }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.DeleteOutline, "Delete ${budget.category} budget", modifier = Modifier.size(17.dp)) }
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        LinearProgressIndicator(
                            progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = if (progress >= .9f) ExpenseRed else MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                        if (index != state.budgets.lastIndex) Spacer(Modifier.height(15.dp))
                    }
                }
            }
        }
        if (state.homePanels.showSpendingChart) item { SectionTitle("Overall spending by category", icon = Icons.Default.PieChart, description = "Personal, expense-set, and your shared-group portions") }
        if (state.homePanels.showSpendingChart) item {
            AppCard(Modifier.fillMaxWidth()) {
                if (allExpenseCategories.isEmpty()) EmptyState("No spending yet", "Personal, expense-set, and shared-group spending will appear here.", "Add entry", onAdd)
                else CategoryBreakdown(allExpenseCategories, state.currencyCode) { showSpendingDetails = true }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }

    editingBudget?.let { budget ->
        BudgetDialog(budget.category, budget.monthlyLimitMinor, { editingBudget = null }) { category, amount -> onSaveBudget(budget.category, category, amount) }
    }
    if (addingBudget) {
        BudgetDialog(null, null, { addingBudget = false }) { category, amount -> onSaveBudget(null, category, amount) }
    }
    deletingBudget?.let { budget ->
        AlertDialog(
            onDismissRequest = { deletingBudget = null },
            title = { Text("Delete ${budget.category} budget?") },
            text = { Text("Transactions in this category are kept. Only the monthly limit is removed.") },
            confirmButton = { TextButton(onClick = { onDeleteBudget(budget.category); deletingBudget = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deletingBudget = null }) { Text("Cancel") } }
        )
    }
    deletingLoan?.let { loan ->
        val paymentCount = state.loanPayments.count { it.loanId == loan.id }
        AlertDialog(
            onDismissRequest = { deletingLoan = null },
            title = { Text("Delete loan with ${loan.counterparty}?") },
            text = { Text("The loan and $paymentCount recorded payment(s) will be permanently removed.") },
            confirmButton = { TextButton(onClick = { onDeleteLoan(loan.id); deletingLoan = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deletingLoan = null }) { Text("Cancel") } }
        )
    }
    payingSchedule?.let { payment ->
        var paidDate by remember(payment.id) { mutableStateOf(LocalDate.now()) }
        AlertDialog(
            onDismissRequest = { payingSchedule = null },
            title = { Text("Mark ${payment.title} as paid?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("This creates a ${money(payment.amountMinor, state.currencyCode)} expense in ${payment.category} from ${state.accountName(payment.account)}. You can undo it immediately, and deleting the activity later reopens this due payment.")
                DateSelector("Actual payment date", paidDate, { paidDate = it })
            } },
            confirmButton = { TextButton(onClick = { onMarkScheduledPaymentPaid(payment.id, paidDate); payingSchedule = null }) { Text("Mark paid") } },
            dismissButton = { TextButton(onClick = { payingSchedule = null }) { Text("Cancel") } }
        )
    }
    deletingSchedule?.let { payment ->
        AlertDialog(
            onDismissRequest = { deletingSchedule = null },
            title = { Text("Delete ${payment.title} schedule?") },
            text = { Text("Previously recorded expenses are kept. Only future reminders are removed.") },
            confirmButton = { TextButton(onClick = { onDeleteScheduledPayment(payment.id); deletingSchedule = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deletingSchedule = null }) { Text("Cancel") } }
        )
    }
    metricDetail?.let { FinancialMetricDialog(it, state.currencyCode) { metricDetail = null } }
    if (showSpendingDetails) {
        SpendingCategorySheet(
            title = "Overall spending by category",
            lines = allExpenseLines,
            currency = state.currencyCode,
            amountOf = { it.spendingImpactMinor },
            onDismiss = { showSpendingDetails = false }
        )
    }
}

/**
 * Spending by category as one stacked bar and an aligned list: colour, name, amount, share.
 * It lines up at any width, which a donut with a loose legend did not.
 */
@Composable
private fun CategoryBreakdown(items: List<CategorySpend>, currency: String, onOpen: () -> Unit) {
    val accents = VenustaVisuals.accents
    val colors = reportChartColors()
    val total = items.sumOf { it.amount }.coerceAtLeast(1L)
    // Five named rows at most; the rest share one "Other" row in a neutral colour.
    val shown = if (items.size <= 5) items else items.take(4) + CategorySpend("Other", items.drop(4).sumOf { it.amount })
    val colorOf = { index: Int, item: CategorySpend -> if (item.category == "Other" && items.size > 5) accents.muted else colors[index % colors.size] }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(money(total, currency), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text("  spent", style = MaterialTheme.typography.bodyMedium, color = accents.muted, modifier = Modifier.padding(bottom = 3.dp))
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEachIndexed { index, item ->
                Box(Modifier.weight(item.amount.coerceAtLeast(1L).toFloat()).fillMaxHeight().background(colorOf(index, item)))
            }
        }
        Spacer(Modifier.height(14.dp))
        shown.forEachIndexed { index, item ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(colorOf(index, item), CircleShape))
                Spacer(Modifier.width(12.dp))
                Text(item.category, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(money(item.amount, currency), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "${(item.amount * 100 / total)}%", style = MaterialTheme.typography.bodySmall, color = accents.muted,
                    textAlign = TextAlign.End, modifier = Modifier.width(48.dp)
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text("Categories and entries", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** A secondary number under the balance: quiet label, tappable for its calculation. */
@Composable
private fun QuietFigure(label: String, value: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = VenustaVisuals.accents.muted)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

private fun dueWords(date: LocalDate, today: LocalDate): String = when {
    date.isBefore(today) -> "overdue since ${date.format(DateTimeFormatter.ofPattern("d MMM"))}"
    date == today -> "due today"
    date == today.plusDays(1) -> "due tomorrow"
    else -> "due ${date.format(DateTimeFormatter.ofPattern("d MMM"))}"
}

@Composable
private fun CycleMetricBox(
    label: String,
    amount: Long,
    currency: String,
    modifier: Modifier = Modifier,
    outgoing: Boolean = false,
    onClick: () -> Unit
) {
    val displayed = if (outgoing && amount > 0L) -amount else amount
    Column(
        modifier.fillMaxWidth().heightIn(min = 72.dp).glass(RoundedCornerShape(16.dp)).clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = VenustaVisuals.accents.muted)
        Spacer(Modifier.height(4.dp))
        FitText(money(displayed, currency, signed = true), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}
