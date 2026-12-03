package com.nimbus.finance.ui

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nimbus.finance.data.*
import com.nimbus.finance.ui.theme.ExpenseRed
import com.nimbus.finance.ui.theme.IncomeGreen
import com.nimbus.finance.ui.theme.NimbusVisuals
import com.nimbus.finance.financeActivity
import com.nimbus.finance.reportLines
import com.nimbus.finance.ReportQuery
import com.nimbus.finance.overallBalance
import com.nimbus.finance.amountOwedToUser
import com.nimbus.finance.accountBalances
import com.nimbus.finance.accountOutflowMinor
import com.nimbus.finance.loanOutstanding
import com.nimbus.finance.loanBalanceWithAccruedInterest
import com.nimbus.finance.netPosition
import com.nimbus.finance.personalNetWorth
import com.nimbus.finance.totalLoanLiabilities
import com.nimbus.finance.totalLoanReceivables
import com.nimbus.finance.monthlyCycle
import com.nimbus.finance.upcomingPayments
import com.nimbus.finance.UpcomingPaymentKind
import com.nimbus.finance.cycleCashRequirement
import com.nimbus.finance.investmentSummaries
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
    onOpenSettings: () -> Unit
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
    val accents = NimbusVisuals.accents
    var editingBudget by remember { mutableStateOf<Budget?>(null) }
    var addingBudget by remember { mutableStateOf(false) }
    var deletingBudget by remember { mutableStateOf<Budget?>(null) }
    var deletingLoan by remember { mutableStateOf<Loan?>(null) }
    var payingSchedule by remember { mutableStateOf<ScheduledPayment?>(null) }
    var deletingSchedule by remember { mutableStateOf<ScheduledPayment?>(null) }
    var metricDetail by remember { mutableStateOf<FinancialMetricDetail?>(null) }
    var showSpendingDetails by remember { mutableStateOf(false) }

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
            PageHeader("Hello, ${state.ownerName}", now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), Icons.Default.Dashboard) {
                IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Open settings") }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth().shadow(18.dp, MaterialTheme.shapes.extraLarge, ambientColor = accents.glow, spotColor = accents.glow)
            ) {
                Column(
                    Modifier.background(Brush.linearGradient(listOf(accents.heroStart, accents.heroMiddle, accents.heroEnd))).padding(22.dp)
                ) {
                    Column(Modifier.fillMaxWidth().clickable {
                        detail(
                            "Overall balance",
                            allBalance,
                            "Money currently available to use across your liquid asset accounts.",
                            "The current balance of every active liquid asset account is added together. Receivables, debts, cards and non-liquid assets are not included.",
                            balancesByAccount.map { (account, balance) -> FinancialDetailLine(state.accountName(account), money(balance, state.currencyCode, signed = true)) }
                        )
                    }) {
                        Text("Overall balance", color = accents.heroMuted)
                        Text(money(allBalance, state.currencyCode, signed = true), color = accents.heroContent, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                        Text("Money currently available to use", color = accents.heroMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BalancePart("Personal", personalBalance, state.currencyCode, Modifier.weight(1f)) {
                            detail(
                                "Personal",
                                personalBalance,
                                "Your economic position after earned income, your own spending, debts, receivables and investment value are considered.",
                                "Opening assets minus liabilities, plus earned income, minus your economic spending, plus receivables, minus remaining borrowing and interest, plus investment gains.",
                                listOf(
                                    FinancialDetailLine("Loan receivables", money(totalLoanReceivables(state, now), state.currencyCode, signed = true)),
                                    FinancialDetailLine("Loan liabilities", money(-totalLoanLiabilities(state, now), state.currencyCode, signed = true))
                                )
                            )
                        }
                        BalancePart("Owed to you", owedToYou, state.currencyCode, Modifier.weight(1f)) {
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
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SummaryMini("Income", totalIncome, state.currencyCode, true, Modifier.weight(1f)) {
                            detail(
                                "Income",
                                totalIncome,
                                "All earned income recorded up to today. Borrowed principal and account transfers are not income.",
                                "Every report line with an earned-income impact is added across your complete history. Shared income uses your allocated share in the all-finances view.",
                                listOf(FinancialDetailLine("Included entries", allExpenseLines.count { it.incomeImpactMinor > 0L }.toString()))
                            )
                        }
                        SummaryMini("Spent", monthExpense, state.currencyCode, false, Modifier.weight(1f)) {
                            detail(
                                "Spent this cycle",
                                monthExpense,
                                "Your economic cost during the current cycle. It resets when the next personal cycle begins.",
                                "Personal expenses, expense-set expenses, your allocated share of shared expenses, loan interest and other spending impacts from ${cycle.start.format(DateTimeFormatter.ofPattern("d MMM"))} to today are added. Loan principal and transfers are excluded.",
                                listOf(
                                    FinancialDetailLine("Cycle", "${cycle.start.format(DateTimeFormatter.ofPattern("d MMM"))}–${cycle.endInclusive.format(DateTimeFormatter.ofPattern("d MMM"))}"),
                                    FinancialDetailLine("Counted report lines", monthLines.count { it.spendingImpactMinor > 0L }.toString())
                                ),
                                outgoing = true
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    HeroOutlineMetric("Account out this cycle", -monthAccountOut, state.currencyCode) {
                        detail(
                            "Account out this cycle",
                            monthAccountOut,
                            "The gross amount that actually left your owned asset accounts during this cycle.",
                            "Asset-account debits are added, including spending, transfers, full shared payments, loan principal, lending and investment contributions. It can be higher than Spent because not every cash movement is an economic cost.",
                            outgoing = true
                        )
                    }
                }
            }
        }
        if (state.homePanels.showCashRequirement) item {
            SectionTitle(
                "This cycle",
                icon = Icons.Default.CalendarMonth,
                description = "${cashRequirement.cycle.start.format(DateTimeFormatter.ofPattern("d MMM"))}–${cashRequirement.cycle.endInclusive.format(DateTimeFormatter.ofPattern("d MMM"))} • ${cashRequirement.dueOccurrenceCount} payment${if (cashRequirement.dueOccurrenceCount == 1) "" else "s"} due"
            )
            Spacer(Modifier.height(16.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary.copy(alpha = .035f),
                shape = MaterialTheme.shapes.extraLarge,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .55f))
            ) {
                Column(Modifier.padding(22.dp)) {
                    Column(Modifier.fillMaxWidth().clickable {
                        detail(
                            "Expected total outgo",
                            cashRequirement.expectedOutgoMinor,
                            "Everything already paid externally in this cycle plus confirmed obligations that are still due.",
                            "Paid so far + full loan instalments due + subscriptions and scheduled payments due + unsettled group amounts you owe.",
                            listOf(
                                FinancialDetailLine("Paid so far", money(-cashRequirement.paidSoFarMinor, state.currencyCode, signed = true)),
                                FinancialDetailLine("Still due", money(-cashRequirement.stillDueMinor, state.currencyCode, signed = true))
                            ),
                            outgoing = true
                        )
                    }) {
                        Text("Expected total outgo", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            money(-cashRequirement.expectedOutgoMinor, state.currencyCode, signed = true),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Paid and confirmed commitments for this cycle",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CycleMetricBox("Paid so far", cashRequirement.paidSoFarMinor, state.currencyCode, Modifier.weight(1f).fillMaxHeight(), outgoing = true) {
                            detail("Paid so far", cashRequirement.paidSoFarMinor, "External cash that has already left your asset accounts in this cycle.", "The app adds confirmed asset-account outflows and excludes transfers between your own asset accounts.", outgoing = true)
                        }
                        CycleMetricBox("Still due", cashRequirement.stillDueMinor, state.currencyCode, Modifier.weight(1f).fillMaxHeight(), outgoing = true) {
                            detail(
                                "Still due",
                                cashRequirement.stillDueMinor,
                                "Confirmed outgoing commitments through the end of this cycle that are not yet recorded as paid.",
                                "Outstanding loan occurrences, subscriptions/schedules and unsettled shared-group payables are added once.",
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
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CycleMetricBox("After commitments", cashRequirement.availableAfterCommitmentsMinor, state.currencyCode, Modifier.weight(1f).fillMaxHeight()) {
                            detail(
                                "Available after commitments",
                                cashRequirement.availableAfterCommitmentsMinor,
                                "The money expected to remain usable after every still-due cycle commitment is paid.",
                                "Overall balance minus Still due. Already-paid amounts are not subtracted again."
                            )
                        }
                        CycleMetricBox("Spent this cycle", monthExpense, state.currencyCode, Modifier.weight(1f).fillMaxHeight(), outgoing = true) {
                            detail("Current-cycle Spent", monthExpense, "Your economic consumption during this cycle.", "Personal spending, your shared portions and loan interest are included; loan principal and internal transfers are excluded.", outgoing = true)
                        }
                    }
                }
            }
        }
        if (state.homePanels.showUpcomingPayments) item {
            SectionTitle("Upcoming payments", icon = Icons.Default.EventRepeat, description = "Loans, subscriptions, and scheduled obligations")
            Spacer(Modifier.height(16.dp))
            AppCard(Modifier.fillMaxWidth()) {
                if (tomorrowOutgoing > allBalance) {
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
                Text("Personal ${money(personalBalance, state.currencyCode, signed = true)} starts from balances you explicitly enter, adds earned income and investment gains, subtracts your economic spending, then adds lending receivables and subtracts borrowed principal plus accrued interest. Borrowed cash remains usable in Overall but is never treated as earned Personal value.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    EmptyState("No scheduled payments", "Add subscriptions or any repeating payment and choose when Nimbus should remind you.", "Add schedule", onAddScheduledPayment)
                } else state.scheduledPayments.sortedBy { it.title.lowercase() }.forEach { payment ->
                    val due = com.nimbus.finance.nextScheduledDue(payment)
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
                else {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val compact = maxWidth < 340.dp
                        if (compact) {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                DonutChart(allExpenseCategories, state.currencyCode, reportChartColors(), Modifier.size(142.dp).clickable { showSpendingDetails = true })
                                Spacer(Modifier.height(16.dp))
                                CategoryLegend(allExpenseCategories)
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                DonutChart(allExpenseCategories, state.currencyCode, reportChartColors(), Modifier.size(142.dp).clickable { showSpendingDetails = true })
                                Column(Modifier.weight(1f)) { CategoryLegend(allExpenseCategories) }
                            }
                        }
                    }
                    TextButton(onClick = { showSpendingDetails = true }, modifier = Modifier.align(Alignment.End)) { Text("View categories and transactions") }
                }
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

@Composable
private fun CategoryLegend(items: List<CategorySpend>) {
    val total = items.sumOf { it.amount }.coerceAtLeast(1L)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        items.take(6).forEach { item ->
            Text("${item.category} • ${(item.amount * 100 / total)}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun BalancePart(label: String, amount: Long, currency: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accents = NimbusVisuals.accents
    Surface(modifier.clickable(onClick = onClick), color = accents.heroContent.copy(alpha = .11f), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(11.dp)) {
            Text(label, color = accents.heroMuted, style = MaterialTheme.typography.bodySmall)
            Text(money(amount, currency, signed = true), color = accents.heroContent, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SummaryMini(label: String, amount: Long, currency: String, income: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accents = NimbusVisuals.accents
    Surface(modifier.clickable(onClick = onClick), color = accents.heroContent.copy(alpha = .1f), shape = MaterialTheme.shapes.large) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (income) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward, null, tint = if (income) Color(0xFF76E2AA) else Color(0xFFFFA3A3))
            Spacer(Modifier.width(8.dp))
            Column {
                Text(label, color = accents.heroContent.copy(alpha = .72f), style = MaterialTheme.typography.bodySmall)
                Text(money(if (income) amount else -amount, currency, signed = true), color = accents.heroContent, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun HeroOutlineMetric(label: String, amount: Long, currency: String, onClick: () -> Unit) {
    val accents = NimbusVisuals.accents
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        color = Color.Transparent,
        shape = MaterialTheme.shapes.large,
        border = androidx.compose.foundation.BorderStroke(1.dp, accents.heroContent.copy(alpha = .38f))
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = accents.heroMuted)
            Text(money(amount, currency, signed = true), color = accents.heroContent, fontWeight = FontWeight.Bold)
        }
    }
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
    val accents = NimbusVisuals.accents
    Surface(
        modifier = modifier.fillMaxWidth().heightIn(min = 82.dp).clickable(onClick = onClick),
        color = Color.Transparent,
        shape = MaterialTheme.shapes.large,
        border = androidx.compose.foundation.BorderStroke(1.dp, accents.heroContent.copy(alpha = .34f))
    ) {
        Column(
            Modifier.fillMaxHeight().background(
                Brush.linearGradient(
                    listOf(
                        accents.heroStart.copy(alpha = .88f),
                        accents.heroMiddle.copy(alpha = .68f),
                        accents.heroEnd.copy(alpha = .54f)
                    )
                )
            ).padding(horizontal = 13.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = accents.heroMuted)
            Spacer(Modifier.height(5.dp))
            Text(
                money(displayed, currency, signed = true),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accents.heroContent
            )
        }
    }
}
