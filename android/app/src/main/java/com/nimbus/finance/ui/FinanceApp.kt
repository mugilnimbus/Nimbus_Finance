package com.nimbus.finance.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nimbus.finance.AssistantEntryDraft
import com.nimbus.finance.AssistantEntrySource
import com.nimbus.finance.FinanceViewModel
import com.nimbus.finance.NimbusLink
import com.nimbus.finance.ui.theme.NimbusTheme
import com.nimbus.finance.ui.theme.NimbusVisuals
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.nimbus.finance.data.decryptBackup
import com.nimbus.finance.data.isEncryptedBackup
import com.nimbus.finance.data.incomeCategories
import com.nimbus.finance.data.DEFAULT_BANK_ACCOUNT_ID
import com.nimbus.finance.availableExpenseCategories
import com.nimbus.finance.categoryHistoryExamples

enum class AppTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    TRANSACTIONS("Activity", Icons.AutoMirrored.Filled.ReceiptLong),
    REPORTS("Reports", Icons.Default.BarChart),
    INVESTMENTS("Invest", Icons.Default.Assessment),
    GROUPS("Groups", Icons.Default.Groups),
    SETTINGS("Settings", Icons.Default.Settings)
}

@Composable
private fun FinanceNavigationDock(
    destinations: List<AppTab>,
    selected: AppTab,
    onSelected: (AppTab) -> Unit
) {
    val accents = NimbusVisuals.accents
    val dockShape = RoundedCornerShape(31.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .navigationBarsPadding()
            .shadow(
                elevation = 12.dp,
                shape = dockShape,
                clip = false,
                ambientColor = accents.glow.copy(alpha = .22f),
                spotColor = accents.glow.copy(alpha = .48f)
            )
            .background(
                brush = Brush.linearGradient(
                    listOf(
                        accents.glow.copy(alpha = .82f),
                        accents.navigationBorder.copy(alpha = .78f),
                        accents.glow.copy(alpha = .38f)
                    )
                ),
                shape = dockShape
            )
            .padding(1.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = accents.navigationGlass.copy(alpha = .84f),
            shape = RoundedCornerShape(30.dp),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(76.dp).padding(horizontal = 5.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                destinations.forEach { destination ->
                    val active = destination == selected
                    Surface(
                        onClick = { onSelected(destination) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        shape = RoundedCornerShape(20.dp),
                        color = Color.Transparent,
                        contentColor = if (active) accents.heroContent else accents.navigationUnselected,
                        tonalElevation = 0.dp
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Surface(
                                modifier = Modifier
                                    .size(38.dp)
                                    .then(
                                        if (active) Modifier.shadow(
                                            elevation = 8.dp,
                                            shape = CircleShape,
                                            clip = false,
                                            ambientColor = accents.glow.copy(alpha = .28f),
                                            spotColor = accents.glow.copy(alpha = .60f)
                                        ) else Modifier
                                    ),
                                shape = CircleShape,
                                color = if (active) accents.navigationIndicator else Color.Transparent,
                                contentColor = if (active) accents.heroContent else accents.navigationUnselected,
                                border = if (active) BorderStroke(1.dp, accents.glow.copy(alpha = .54f)) else null,
                                shadowElevation = 0.dp
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(destination.icon, null, modifier = Modifier.size(22.dp))
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                destination.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FinanceApp(viewModel: FinanceViewModel, incomingLink: NimbusLink? = null, onLinkConsumed: () -> Unit = {}) {
    CompositionLocalProvider(LocalEntryDraftStore provides viewModel.entryDrafts) {
        FinanceAppContent(viewModel, incomingLink, onLinkConsumed)
    }
}

@Composable
private fun FinanceAppContent(viewModel: FinanceViewModel, incomingLink: NimbusLink?, onLinkConsumed: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val localDataError by viewModel.localDataError.collectAsStateWithLifecycle()
    val assistantState by viewModel.assistantState.collectAsStateWithLifecycle()
    NimbusTheme(state.baseTheme, state.colorTheme) {
        if (localDataError != null) {
            LocalDataRecoveryScreen(viewModel, localDataError.orEmpty())
            return@NimbusTheme
        }
        var tab by rememberSaveable { mutableStateOf(AppTab.HOME) }
        var addMenu by remember { mutableStateOf(false) }
        var editingTransaction by remember { mutableStateOf<com.nimbus.finance.data.Transaction?>(null) }
        var assistantReview by remember { mutableStateOf<AssistantEntryDraft?>(null) }
        var addTransactionSetId by remember { mutableStateOf<String?>(null) }
        var sharedGroup by remember { mutableStateOf<com.nimbus.finance.data.FriendGroup?>(null) }
        var addTransfer by remember { mutableStateOf(false) }
        var editingTransfer by remember { mutableStateOf<com.nimbus.finance.data.AccountTransfer?>(null) }
        var editingShared by remember { mutableStateOf<Pair<com.nimbus.finance.data.FriendGroup, com.nimbus.finance.data.SharedExpense>?>(null) }
        var editingSettlement by remember { mutableStateOf<Pair<com.nimbus.finance.data.FriendGroup, com.nimbus.finance.data.Settlement>?>(null) }
        var addLoan by remember { mutableStateOf(false) }
        var editingLoan by remember { mutableStateOf<com.nimbus.finance.data.Loan?>(null) }
        var editingLoanPayment by remember { mutableStateOf<Pair<com.nimbus.finance.data.Loan, com.nimbus.finance.data.LoanPayment?>?>(null) }
        var addScheduledPayment by remember { mutableStateOf(false) }
        var scanInvoice by remember { mutableStateOf(false) }
        var editingScheduledPayment by remember { mutableStateOf<com.nimbus.finance.data.ScheduledPayment?>(null) }
        var editingInvestmentEntry by remember { mutableStateOf<com.nimbus.finance.data.InvestmentEntry?>(null) }
        var selectGroup by remember { mutableStateOf(false) }
        var selectExpenseSet by remember { mutableStateOf(false) }
        var selectedGroupId by rememberSaveable { mutableStateOf<String?>(null) }
        var scannedLink by remember { mutableStateOf<NimbusLink?>(null) }
        var requestedReportScope by remember { mutableStateOf<Pair<com.nimbus.finance.ReportScopeType, String?>?>(null) }
        var scanning by remember { mutableStateOf(false) }
        var assistantOpen by rememberSaveable { mutableStateOf(false) }
        val snackbarHostState = remember { SnackbarHostState() }
        val coroutineScope = rememberCoroutineScope()
        val activeLink = scannedLink ?: incomingLink
        val bottomDestinations = remember { AppTab.entries.filterNot { it == AppTab.SETTINGS } }

        LaunchedEffect(Unit) { viewModel.syncNow() }
        LaunchedEffect(activeLink) {
            if (activeLink != null) tab = AppTab.SETTINGS
        }
        LaunchedEffect(tab) { if (tab == AppTab.SETTINGS) assistantOpen = false }
        BackHandler(enabled = scanning) { scanning = false }
        BackHandler(enabled = !scanning && tab != AppTab.HOME) {
            tab = AppTab.HOME
            selectedGroupId = null
            requestedReportScope = null
        }

        Box(Modifier.fillMaxSize()) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                floatingActionButton = {
                    if (tab != AppTab.SETTINGS && !assistantOpen) {
                        Column(
                            modifier = Modifier.padding(bottom = 96.dp),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FloatingActionButton(onClick = { viewModel.refreshAssistantRuntime(); assistantOpen = true }) {
                                Icon(Icons.Default.AutoAwesome, "Open finance assistant")
                            }
                            if (tab == AppTab.HOME || tab == AppTab.TRANSACTIONS) {
                                // A round button keeps the content under it readable; the
                                // description is what screen readers announce.
                                FloatingActionButton(
                                    onClick = { addMenu = true },
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier.semantics { contentDescription = "Add entry" }
                                ) { Icon(Icons.Default.Add, null) }
                            }
                        }
                    }
                }
            ) { padding ->
                when (tab) {
                AppTab.HOME -> HomeScreen(
                    state, Modifier.padding(padding), onAdd = { addMenu = true },
                    onSaveBudget = viewModel::saveBudget, onDeleteBudget = viewModel::deleteBudget,
                    onAddLoan = { addLoan = true }, onEditLoan = { editingLoan = it }, onDeleteLoan = viewModel::deleteLoan,
                    onRecordLoanPayment = { editingLoanPayment = it to null },
                    onAddScheduledPayment = { addScheduledPayment = true },
                    onEditScheduledPayment = { editingScheduledPayment = it },
                    onDeleteScheduledPayment = viewModel::deleteScheduledPayment,
                    onMarkScheduledPaymentPaid = { id, date ->
                        viewModel.markScheduledPaymentPaid(id, date)?.let { transactionId ->
                            coroutineScope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = "Payment recorded",
                                    actionLabel = "Undo",
                                    withDismissAction = true,
                                    duration = SnackbarDuration.Long
                                )
                                if (result == SnackbarResult.ActionPerformed) viewModel.deleteTransaction(transactionId)
                            }
                        }
                    },
                    onOpenInvestments = { tab = AppTab.INVESTMENTS },
                    onOpenSettings = { tab = AppTab.SETTINGS }
                )
                AppTab.TRANSACTIONS -> TransactionsScreen(
                    state, Modifier.padding(padding), onAdd = { addMenu = true }, onDelete = viewModel::deleteTransaction,
                    onEdit = { editingTransaction = it }, onDeleteTransfer = viewModel::deleteTransfer,
                    onEditTransfer = { editingTransfer = it },
                    onDeleteSharedEntry = viewModel::deleteSharedEntry,
                    onEditSharedEntry = { group, entry -> editingShared = group to entry },
                    onDeleteSettlement = viewModel::deleteSettlement,
                    onEditSettlement = { group, settlement -> editingSettlement = group to settlement },
                    onDeleteLoan = viewModel::deleteLoan, onEditLoan = { editingLoan = it },
                    onDeleteLoanPayment = viewModel::deleteLoanPayment,
                    onEditLoanPayment = { loan, payment -> editingLoanPayment = loan to payment },
                    onDeleteInvestmentEntry = viewModel::deleteInvestmentEntry,
                    onEditInvestmentEntry = { editingInvestmentEntry = it }
                )
                AppTab.REPORTS -> ReportsScreen(state, Modifier.padding(padding), requestedReportScope) { requestedReportScope = null }
                AppTab.INVESTMENTS -> InvestmentsScreen(state, viewModel, Modifier.padding(padding))
                AppTab.GROUPS -> GroupsScreen(
                    state = state, modifier = Modifier.padding(padding), selectedGroupId = selectedGroupId,
                    onSelectGroup = { selectedGroupId = it }, onBack = { selectedGroupId = null },
                    onCreate = viewModel::createGroup, onDelete = viewModel::deleteGroup,
                    onSaveSharedEntry = viewModel::saveSharedEntry, onDeleteSharedEntry = viewModel::deleteSharedEntry,
                    onSettle = viewModel::addSettlement,
                    onSaveExpenseSet = viewModel::saveExpenseSet, onDeleteExpenseSet = viewModel::deleteExpenseSet,
                    onAddToExpenseSet = { setId -> addTransactionSetId = setId },
                    onEditTransaction = { editingTransaction = it },
                    onOpenReport = { type, id -> requestedReportScope = type to id; tab = AppTab.REPORTS },
                    serverUrl = viewModel.serverUrl(), onInvite = viewModel::createGroupInvite,
                    onScanQr = { scanning = true }
                )
                    AppTab.SETTINGS -> SettingsScreen(
                        state, viewModel, Modifier.padding(padding), activeLink,
                        onBack = { tab = AppTab.HOME },
                        onLinkConsumed = {
                            if (scannedLink != null) scannedLink = null else onLinkConsumed()
                        },
                        onScanQr = { scanning = true }
                    )
                }
            }
            if (!assistantOpen) {
                Box(Modifier.align(Alignment.BottomCenter)) {
                    FinanceNavigationDock(bottomDestinations, tab) { destination ->
                        tab = destination
                        if (destination != AppTab.GROUPS) selectedGroupId = null
                    }
                }
            }
        }

        if (assistantOpen && tab != AppTab.SETTINGS) {
            FinanceAssistantSheet(
                state = assistantState,
                onDismiss = { assistantOpen = false },
                onSend = { viewModel.sendAssistantMessage(it, tab.name) },
                onConfirm = viewModel::confirmAssistantAction,
                onCancel = viewModel::cancelAssistantAction,
                onClear = viewModel::clearAssistantConversation,
                onOpenRuntime = { viewModel.openAssistantRuntime() },
                currencyCode = state.currencyCode,
                accounts = state.financialAccounts,
                onPhoto = viewModel::scanAssistantPhoto,
                onReview = { assistantReview = assistantState.entryDraft },
                onDraftAccount = viewModel::changeAssistantDraftAccount
            )
        }

        if (addMenu) AddMenuSheet(state.groups.isNotEmpty(), state.expenseSets.isNotEmpty(), { addMenu = false }) { target ->
            addMenu = false
            when (target) {
                AddTarget.PERSONAL -> addTransactionSetId = ""
                AddTarget.SCAN_INVOICE -> scanInvoice = true
                AddTarget.SHARED_GROUP -> selectGroup = true
                AddTarget.EXPENSE_SET -> selectExpenseSet = true
                AddTarget.TRANSFER -> addTransfer = true
                AddTarget.LOAN -> addLoan = true
                AddTarget.SCHEDULED_PAYMENT -> addScheduledPayment = true
                AddTarget.INVESTMENT -> tab = AppTab.INVESTMENTS
            }
        }
        val incomeChoices = (incomeCategories + state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.INCOME && it.active }.map { it.name }).distinctBy { it.lowercase() }
        if (scanInvoice) {
            InvoiceScannerSheet(
                currencyCode = state.currencyCode,
                categories = state.availableExpenseCategories(),
                incomeCategories = incomeChoices,
                history = state.categoryHistoryExamples(),
                accounts = state.financialAccounts,
                scanMode = state.invoiceScanMode,
                onDismiss = { scanInvoice = false },
                onSave = viewModel::saveScannedInvoice,
                onSaved = { _, warning ->
                    scanInvoice = false
                    coroutineScope.launch { snackbarHostState.showSnackbar(warning ?: "Invoice saved as one itemized payment") }
                }
            )
        }
        // "Review and edit" on an assistant card opens the normal editor with the prepared values.
        assistantReview?.takeIf { it.source == AssistantEntrySource.PHOTO && it.analysis != null }?.let { draft ->
            InvoiceScannerSheet(
                currencyCode = state.currencyCode,
                categories = state.availableExpenseCategories(),
                incomeCategories = incomeChoices,
                history = state.categoryHistoryExamples(),
                accounts = state.financialAccounts,
                scanMode = state.invoiceScanMode,
                onDismiss = { assistantReview = null },
                onSave = viewModel::saveScannedInvoice,
                onSaved = { _, warning ->
                    assistantReview = null
                    viewModel.assistantDraftReviewed(warning)
                },
                initialUri = draft.imageUri,
                initialAnalysis = draft.analysis,
                initialAccount = draft.accountId.ifBlank { null }
            )
        }
        if (selectGroup) SelectItemDialog("Choose shared group", state.groups, { it.name }, { selectGroup = false }) { group -> selectGroup = false; sharedGroup = group }
        if (selectExpenseSet) SelectItemDialog("Choose expense set", state.expenseSets, { it.name }, { selectExpenseSet = false }) { set -> selectExpenseSet = false; addTransactionSetId = set.id }
        assistantReview?.takeIf { it.source == AssistantEntrySource.CHAT }?.let { draft ->
            TransactionEditorSheet(
                currencyCode = state.currencyCode,
                customExpenseCategories = (state.budgets.map { it.category } + state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.EXPENSE && it.active }.map { it.name }).distinct(),
                customIncomeCategories = state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.INCOME && it.active }.map { it.name },
                expenseSets = state.expenseSets,
                accounts = state.financialAccounts,
                existing = com.nimbus.finance.data.Transaction(
                    draft.id, draft.amountMinor, draft.type, draft.category, draft.accountId.ifBlank { DEFAULT_BANK_ACCOUNT_ID },
                    draft.date.toEpochDay(), note = draft.note, paymentMethod = draft.paymentMethod
                ),
                initialExpenseSetId = null,
                onDismiss = { assistantReview = null },
                onSave = { edited ->
                    val before = state.transactions.size
                    viewModel.saveTransaction(
                        null, edited.amountMinor, edited.type, edited.category, edited.account,
                        edited.date, edited.note, edited.expenseSetId, edited.attachments, edited.lineItems,
                        edited.minuteOfDay, edited.paymentMethod
                    )
                    assistantReview = null
                    if (viewModel.state.value.transactions.size > before) viewModel.assistantDraftReviewed()
                }
            )
        }
        if (addTransactionSetId != null || editingTransaction != null) {
            TransactionEditorSheet(
                currencyCode = state.currencyCode,
                customExpenseCategories = (state.budgets.map { it.category } + state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.EXPENSE && it.active }.map { it.name }).distinct(),
                customIncomeCategories = state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.INCOME && it.active }.map { it.name },
                expenseSets = state.expenseSets,
                accounts = state.financialAccounts,
                existing = editingTransaction,
                initialExpenseSetId = addTransactionSetId?.ifBlank { null },
                onDismiss = { addTransactionSetId = null; editingTransaction = null },
                onSave = { draft ->
                    viewModel.saveTransaction(
                        editingTransaction?.id, draft.amountMinor, draft.type, draft.category, draft.account,
                        draft.date, draft.note, draft.expenseSetId, draft.attachments, draft.lineItems,
                        draft.minuteOfDay, draft.paymentMethod
                    )
                    addTransactionSetId = null; editingTransaction = null
                }
            )
        }
        sharedGroup?.let { group ->
            SharedEntryEditorSheet(group = group, accounts = state.financialAccounts, customExpenseCategories = state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.EXPENSE && it.active }.map { it.name }, customIncomeCategories = state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.INCOME && it.active }.map { it.name }, onDismiss = { sharedGroup = null }) { draft ->
                viewModel.saveSharedEntry(group.id, title = draft.title, amountMinor = draft.amountMinor, type = draft.type, category = draft.category, account = draft.account, paidBy = draft.paidBy, participants = draft.participants, date = draft.date, note = draft.note, attachments = draft.attachments)
                sharedGroup = null
            }
        }
        editingShared?.let { (group, entry) ->
            SharedEntryEditorSheet(group = group, accounts = state.financialAccounts, customExpenseCategories = state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.EXPENSE && it.active }.map { it.name }, customIncomeCategories = state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.INCOME && it.active }.map { it.name }, existing = entry, onDismiss = { editingShared = null }) { draft ->
                viewModel.saveSharedEntry(group.id, entry.id, draft.title, draft.amountMinor, draft.type, draft.category, draft.account, draft.paidBy, draft.participants, draft.date, draft.note, draft.attachments)
                editingShared = null
            }
        }
        if (addTransfer || editingTransfer != null) {
            TransferDialog(accounts = state.financialAccounts, existing = editingTransfer, onDismiss = { addTransfer = false; editingTransfer = null }) { amount, from, to, date, note ->
                viewModel.saveTransfer(editingTransfer?.id, amount, from, to, date, note)
                addTransfer = false; editingTransfer = null
            }
        }
        if (addLoan || editingLoan != null) {
            LoanEditorSheet(state.currencyCode, state.financialAccounts, editingLoan, onDismiss = { addLoan = false; editingLoan = null }) { draft ->
                viewModel.saveLoan(
                    editingLoan?.id, draft.counterparty, draft.direction, draft.principalMinor, draft.account,
                    draft.startDate, draft.planType, draft.annualInterestBps, draft.termMonths, draft.dueDay,
                    draft.monthlyPaymentMinor, draft.note, draft.firstDueDate, draft.reminderDaysBefore,
                    draft.customRepayments, draft.paidInstallments, draft.cashTreatment,
                    draft.currentlyAvailableCashMinor, draft.reconciledBalanceMinor, draft.purpose, draft.downPaymentMinor,
                    draft.interestMode
                )
                addLoan = false; editingLoan = null
            }
        }
        if (addScheduledPayment || editingScheduledPayment != null) {
            ScheduledPaymentEditorSheet(
                currencyCode = state.currencyCode,
                customExpenseCategories = (state.budgets.map { it.category } + state.categories.filter { it.type == com.nimbus.finance.data.TransactionType.EXPENSE && it.active }.map { it.name }).distinct(),
                accounts = state.financialAccounts,
                existing = editingScheduledPayment,
                onDismiss = { addScheduledPayment = false; editingScheduledPayment = null }
            ) { draft ->
                viewModel.saveScheduledPayment(
                    editingScheduledPayment?.id, draft.title, draft.amountMinor, draft.category, draft.account,
                    draft.startDate, draft.intervalCount, draft.intervalUnit, draft.reminderDaysBefore, draft.note, draft.active
                )
                addScheduledPayment = false; editingScheduledPayment = null
            }
        }
        editingLoanPayment?.let { (loan, payment) ->
            val scheduledDue = payment?.scheduledDueEpochDay?.let(java.time.LocalDate::ofEpochDay) ?: com.nimbus.finance.nextLoanDue(loan, state)
            val expected = scheduledDue?.let { com.nimbus.finance.expectedLoanPayment(loan, state, it) }
            val expectedInterest = scheduledDue?.let { due ->
                com.nimbus.finance.loanAccruedInterest(loan, state, due).coerceAtMost(expected ?: Long.MAX_VALUE)
            }
            LoanPaymentEditorSheet(loan, com.nimbus.finance.loanOutstanding(loan, state), state.currencyCode, state.financialAccounts, payment, scheduledDue, expected, expectedInterest, onDismiss = { editingLoanPayment = null }) { draft ->
                viewModel.saveLoanPayment(loan.id, payment?.id, draft.amountMinor, draft.principalMinor, draft.interestMinor, draft.account, draft.date, draft.note, draft.scheduledDueEpochDay)
                editingLoanPayment = null
            }
        }
        editingSettlement?.let { (group, settlement) ->
            SettlementEditorDialog(group, settlement, state.currencyCode, state.ownerName, state.financialAccounts, onDismiss = { editingSettlement = null }) { from, to, amount, date, account ->
                viewModel.saveSettlement(group.id, settlement.id, from, to, amount, date, account)
                editingSettlement = null
            }
        }
        editingInvestmentEntry?.let { entry ->
            state.investments.firstOrNull { it.id == entry.investmentId }?.let { investment ->
                InvestmentEntryEditorSheet(state, investment, entry, onDismiss = { editingInvestmentEntry = null }) { draft ->
                    viewModel.saveInvestmentEntry(
                        entry.id, investment.id, draft.type, draft.amountMinor, draft.category, draft.personalAccountId,
                        draft.investmentAccountId, draft.toInvestmentAccountId, draft.basisMinor, draft.principalMinor,
                        draft.counterparty, draft.date, draft.note, draft.attachments
                    )
                    editingInvestmentEntry = null
                }
            }
        }
        if (scanning) {
            QrScannerScreen(
                onScanned = { link -> scanning = false; scannedLink = link; tab = AppTab.SETTINGS },
                onClose = { scanning = false }
            )
        }
    }
}

@Composable
private fun LocalDataRecoveryScreen(viewModel: FinanceViewModel, error: String) {
    val context = LocalContext.current
    var encryptedBackup by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmErase by remember { mutableStateOf(false) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) readBackup(context, uri).onSuccess { raw ->
            if (isEncryptedBackup(raw)) encryptedBackup = raw
            else viewModel.importJson(raw).onFailure { message = "That legacy backup could not be read" }
        }.onFailure { message = it.message ?: "Backup could not be opened" }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(28.dp).navigationBarsPadding(), verticalArrangement = Arrangement.Center) {
            Icon(Icons.Default.HealthAndSafety, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(54.dp))
            Spacer(Modifier.height(18.dp))
            Text("Your local ledger needs recovery", style = MaterialTheme.typography.headlineMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text("Nimbus could not safely read the encrypted local database. It locked the ledger instead of replacing it with an empty account.")
            Spacer(Modifier.height(12.dp))
            Text("Do not clear app storage if this phone contains your only copy. Recover from your private server or an encrypted .nimbusbackup file, or preserve the phone data for support.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(20.dp))
            Button(onClick = { restore.launch("*/*") }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Restore, null); Spacer(Modifier.width(8.dp)); Text("Restore a backup") }
            TextButton(onClick = { confirmErase = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Erase unreadable local copy") }
        }
    }
    encryptedBackup?.let { encrypted -> AlertDialog(
        onDismissRequest = { encryptedBackup = null; password = "" },
        title = { Text("Unlock backup") },
        text = { OutlinedTextField(password, { password = it }, label = { Text("Backup password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true) },
        confirmButton = { TextButton(enabled = password.length >= 8, onClick = {
            runCatching { decryptBackup(encrypted, password) }.onSuccess { raw ->
                viewModel.importJson(raw).onSuccess { encryptedBackup = null; password = "" }.onFailure { message = "Backup data is unsupported or damaged" }
            }.onFailure { message = "Wrong password or damaged backup" }
        }) { Text("Restore") } },
        dismissButton = { TextButton(onClick = { encryptedBackup = null; password = "" }) { Text("Cancel") } }
    ) }
    if (confirmErase) {
        var confirmation by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text("Erase unreadable local copy?") },
            text = { Column { Text("Only do this after confirming the private server or a backup contains your data. Type ERASE to continue."); OutlinedTextField(confirmation, { confirmation = it }, label = { Text("ERASE") }, singleLine = true) } },
            confirmButton = { TextButton(enabled = confirmation == "ERASE", onClick = { viewModel.reset(); confirmErase = false }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Erase") } },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } }
        )
    }
    message?.let { AlertDialog(onDismissRequest = { message = null }, title = { Text(it) }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }) }
}
