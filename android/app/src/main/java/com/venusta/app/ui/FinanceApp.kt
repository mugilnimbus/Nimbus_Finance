package com.venusta.app.ui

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
import androidx.lifecycle.repeatOnLifecycle
import com.venusta.app.AssistantEntryDraft
import com.venusta.app.AssistantEntryKind
import com.venusta.app.AssistantEntrySource
import com.venusta.app.FinanceViewModel
import com.venusta.app.VenustaLink
import com.venusta.app.ui.theme.VenustaTheme
import com.venusta.app.ui.theme.VenustaVisuals
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.venusta.app.data.decryptBackup
import com.venusta.app.data.isEncryptedBackup
import com.venusta.app.data.incomeCategories
import com.venusta.app.data.DEFAULT_BANK_ACCOUNT_ID
import com.venusta.app.availableExpenseCategories
import com.venusta.app.categoryHistoryExamples

/** How often the open app pulls changes from the private server. */
private const val FOREGROUND_SYNC_INTERVAL_MS = 60_000L

enum class AppTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    TRANSACTIONS("Activity", Icons.AutoMirrored.Filled.ReceiptLong),
    REPORTS("Reports", Icons.Default.BarChart),
    INVESTMENTS("Invest", Icons.Default.Assessment),
    GROUPS("Groups", Icons.Default.Groups),
    SETTINGS("Settings", Icons.Default.Settings)
}

@Composable
fun FinanceApp(viewModel: FinanceViewModel, incomingLink: VenustaLink? = null, onLinkConsumed: () -> Unit = {}) {
    CompositionLocalProvider(LocalEntryDraftStore provides viewModel.entryDrafts) {
        FinanceAppContent(viewModel, incomingLink, onLinkConsumed)
    }
}

@Composable
private fun FinanceAppContent(viewModel: FinanceViewModel, incomingLink: VenustaLink?, onLinkConsumed: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val localDataError by viewModel.localDataError.collectAsStateWithLifecycle()
    val assistantState by viewModel.assistantState.collectAsStateWithLifecycle()
    VenustaTheme(state.baseTheme, state.colorTheme) {
        if (localDataError != null) {
            LocalDataRecoveryScreen(viewModel, localDataError.orEmpty())
            return@VenustaTheme
        }
        var tab by rememberSaveable { mutableStateOf(AppTab.HOME) }
        var addMenu by remember { mutableStateOf(false) }
        // Categories used lately lead the category chips in the entry editor.
        val recentCategories = remember(state.transactions) {
            state.transactions.sortedByDescending { it.epochDay }.take(60).map { it.category }.distinct()
        }
        val recentAccounts = remember(state.transactions) {
            state.transactions.sortedByDescending { it.epochDay }.take(60).map { it.account }.distinct()
        }
        var editingTransaction by remember { mutableStateOf<com.venusta.app.data.Transaction?>(null) }
        var assistantReview by remember { mutableStateOf<AssistantEntryDraft?>(null) }
        var addTransactionSetId by remember { mutableStateOf<String?>(null) }
        var sharedGroup by remember { mutableStateOf<com.venusta.app.data.FriendGroup?>(null) }
        var addTransfer by remember { mutableStateOf(false) }
        var editingTransfer by remember { mutableStateOf<com.venusta.app.data.AccountTransfer?>(null) }
        var editingShared by remember { mutableStateOf<Pair<com.venusta.app.data.FriendGroup, com.venusta.app.data.SharedExpense>?>(null) }
        var editingSettlement by remember { mutableStateOf<Pair<com.venusta.app.data.FriendGroup, com.venusta.app.data.Settlement>?>(null) }
        var addLoan by remember { mutableStateOf(false) }
        var editingLoan by remember { mutableStateOf<com.venusta.app.data.Loan?>(null) }
        var editingLoanPayment by remember { mutableStateOf<Pair<com.venusta.app.data.Loan, com.venusta.app.data.LoanPayment?>?>(null) }
        var addScheduledPayment by remember { mutableStateOf(false) }
        var scanInvoice by remember { mutableStateOf(false) }
        var editingScheduledPayment by remember { mutableStateOf<com.venusta.app.data.ScheduledPayment?>(null) }
        var editingInvestmentEntry by remember { mutableStateOf<com.venusta.app.data.InvestmentEntry?>(null) }
        var selectGroup by remember { mutableStateOf(false) }
        var selectExpenseSet by remember { mutableStateOf(false) }
        var selectedGroupId by rememberSaveable { mutableStateOf<String?>(null) }
        var scannedLink by remember { mutableStateOf<VenustaLink?>(null) }
        var requestedReportScope by remember { mutableStateOf<Pair<com.venusta.app.ReportScopeType, String?>?>(null) }
        var scanning by remember { mutableStateOf(false) }
        var assistantOpen by rememberSaveable { mutableStateOf(false) }
        val snackbarHostState = remember { SnackbarHostState() }
        val coroutineScope = rememberCoroutineScope()
        val activeLink = scannedLink ?: incomingLink
        val bottomDestinations = remember { AppTab.entries.filterNot { it == AppTab.SETTINGS } }

        LaunchedEffect(Unit) { viewModel.syncNow() }
        // Other phones and group members change shared data too: pull when the app returns to the
        // foreground and once a minute while it stays there. Stops while the app is in the background.
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        LaunchedEffect(lifecycleOwner) {
            lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                while (true) {
                    viewModel.refreshFromServer()
                    kotlinx.coroutines.delay(FOREGROUND_SYNC_INTERVAL_MS)
                }
            }
        }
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

        val backdrop = rememberBackdropState()
        var sectionMenu by remember { mutableStateOf(false) }
        LaunchedEffect(assistantOpen) { if (assistantOpen) sectionMenu = false }
        // Settings has its own close button, so the dock stays out of the way there.
        val showDock = !assistantOpen && tab != AppTab.SETTINGS
        fun openTab(destination: AppTab) {
            tab = destination
            sectionMenu = false
            if (destination != AppTab.GROUPS) selectedGroupId = null
        }
        Box(Modifier.fillMaxSize()) {
            // Everything inside this box is what the glass dock blurs.
            Box(Modifier.fillMaxSize().backdropSource(backdrop)) {
                AuroraBackground()
                Scaffold(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    // Content runs to the bottom edge, behind the dock and the gesture bar; lists add their own bottom space.
                    contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    snackbarHost = { SnackbarHost(snackbarHostState, Modifier.padding(bottom = DockClearance)) }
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
                    onOpenSettings = { tab = AppTab.SETTINGS },
                    onOpenActivity = { tab = AppTab.TRANSACTIONS }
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
            }
            SectionMenu(
                visible = sectionMenu && showDock,
                current = tab,
                sections = AppTab.entries,
                badges = emptyMap(),
                onSelect = ::openTab,
                onDismiss = { sectionMenu = false }
            )
            if (showDock) {
                GlassDock(
                    current = tab,
                    sections = bottomDestinations,
                    backdrop = backdrop,
                    menuOpen = sectionMenu,
                    onToggleMenu = { sectionMenu = !sectionMenu },
                    onSwipe = { step ->
                        val index = bottomDestinations.indexOf(tab).coerceAtLeast(0)
                        openTab(bottomDestinations[(index + step).coerceIn(0, bottomDestinations.lastIndex)])
                    },
                    onAsk = { viewModel.refreshAssistantRuntime(); assistantOpen = true },
                    onPhoto = { uri -> viewModel.refreshAssistantRuntime(); assistantOpen = true; viewModel.scanAssistantPhoto(uri) },
                    onAdd = { sectionMenu = false; addMenu = true },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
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
                onReview = { assistantReview = it },
                onDraftAccount = viewModel::changeAssistantDraftAccount,
                onUndo = viewModel::undoAssistantChange,
                ledger = state,
                // Edit opens the normal editor on the saved record, over the chat.
                onEditSaved = { record ->
                    when (record.kind) {
                        com.venusta.app.SavedRecordKind.TRANSACTION -> state.transactions.firstOrNull { it.id == record.id }?.let { editingTransaction = it }
                        com.venusta.app.SavedRecordKind.LOAN -> state.loans.firstOrNull { it.id == record.id }?.let { editingLoan = it }
                        com.venusta.app.SavedRecordKind.TRANSFER -> state.transfers.firstOrNull { it.id == record.id }?.let { editingTransfer = it }
                        com.venusta.app.SavedRecordKind.LOAN_PAYMENT -> state.loanPayments.firstOrNull { it.id == record.id }?.let { payment ->
                            state.loans.firstOrNull { it.id == payment.loanId }?.let { editingLoanPayment = it to payment }
                        }
                        com.venusta.app.SavedRecordKind.INVESTMENT_ENTRY -> state.investmentEntries.firstOrNull { it.id == record.id }?.let { editingInvestmentEntry = it }
                    }
                }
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
        val incomeChoices = (incomeCategories + state.categories.filter { it.type == com.venusta.app.data.TransactionType.INCOME && it.active }.map { it.name }).distinctBy { it.lowercase() }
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
                    viewModel.assistantDraftReviewed(draft.id, warning)
                },
                initialUri = draft.imageUri,
                initialAnalysis = draft.analysis,
                initialAccount = draft.accountId.ifBlank { null }
            )
        }
        if (selectGroup) SelectItemDialog("Choose shared group", state.groups, { it.name }, { selectGroup = false }) { group -> selectGroup = false; sharedGroup = group }
        if (selectExpenseSet) SelectItemDialog("Choose expense set", state.expenseSets, { it.name }, { selectExpenseSet = false }) { set -> selectExpenseSet = false; addTransactionSetId = set.id }
        // A loan card reviews in the normal loan editor, filled with the prepared values.
        assistantReview?.let { draft -> draft.loan?.let { loan -> draft to loan } }?.let { (draft, loan) ->
            LoanEditorSheet(
                state.currencyCode, state.financialAccounts,
                com.venusta.app.data.Loan(
                    id = draft.id, counterparty = loan.counterparty, direction = loan.direction, principalMinor = draft.amountMinor,
                    account = draft.accountId, startEpochDay = draft.date.toEpochDay(), dueDay = loan.dueDate.dayOfMonth,
                    note = draft.note, firstDueEpochDay = loan.dueDate.toEpochDay()
                ),
                onDismiss = { assistantReview = null }
            ) { edited ->
                val before = state.loans.size
                viewModel.saveLoan(
                    null, edited.counterparty, edited.direction, edited.principalMinor, edited.account,
                    edited.startDate, edited.planType, edited.annualInterestBps, edited.termMonths, edited.dueDay,
                    edited.monthlyPaymentMinor, edited.note, edited.firstDueDate, edited.reminderDaysBefore,
                    edited.customRepayments, edited.paidInstallments, edited.cashTreatment,
                    edited.currentlyAvailableCashMinor, edited.reconciledBalanceMinor, edited.purpose, edited.downPaymentMinor,
                    edited.interestMode
                )
                assistantReview = null
                if (viewModel.state.value.loans.size > before) viewModel.assistantDraftReviewed(draft.id)
            }
        }
        assistantReview?.takeIf { it.source == AssistantEntrySource.CHAT && it.kind in setOf(AssistantEntryKind.EXPENSE, AssistantEntryKind.INCOME) }?.let { draft ->
            TransactionEditorSheet(
                recentCategories = recentCategories,
                recentAccounts = recentAccounts,
                currencyCode = state.currencyCode,
                customExpenseCategories = (state.budgets.map { it.category } + state.categories.filter { it.type == com.venusta.app.data.TransactionType.EXPENSE && it.active }.map { it.name }).distinct(),
                customIncomeCategories = state.categories.filter { it.type == com.venusta.app.data.TransactionType.INCOME && it.active }.map { it.name },
                expenseSets = state.expenseSets,
                accounts = state.financialAccounts,
                existing = com.venusta.app.data.Transaction(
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
                    if (viewModel.state.value.transactions.size > before) viewModel.assistantDraftReviewed(draft.id)
                }
            )
        }
        // Transfers, loan payments and investments review in their normal editors, filled with the prepared values.
        assistantReview?.takeIf { it.kind == AssistantEntryKind.TRANSFER }?.let { draft ->
            TransferDialog(
                accounts = state.financialAccounts,
                currencyCode = state.currencyCode,
                existing = com.venusta.app.data.AccountTransfer(draft.id, draft.amountMinor, draft.accountId, draft.toAccountId, draft.date.toEpochDay(), draft.note),
                onDismiss = { assistantReview = null }
            ) { amount, from, to, date, note ->
                val before = viewModel.state.value.transfers.size
                viewModel.saveTransfer(null, amount, from, to, date, note)
                assistantReview = null
                if (viewModel.state.value.transfers.size > before) viewModel.assistantDraftReviewed(draft.id)
            }
        }
        assistantReview?.let { draft -> draft.loanPayment?.let { terms -> state.loans.firstOrNull { it.id == terms.loanId }?.let { draft to it } } }?.let { (draft, loan) ->
            val outstanding = com.venusta.app.loanOutstanding(loan, state)
            val principal = minOf(draft.amountMinor, outstanding)
            LoanPaymentEditorSheet(
                loan, outstanding, state.currencyCode, state.financialAccounts,
                existing = com.venusta.app.data.LoanPayment(draft.id, loan.id, draft.amountMinor, principal, draft.amountMinor - principal, draft.accountId, draft.date.toEpochDay(), draft.note),
                onDismiss = { assistantReview = null }
            ) { edited ->
                val before = viewModel.state.value.loanPayments.size
                viewModel.saveLoanPayment(loan.id, null, edited.amountMinor, edited.principalMinor, edited.interestMinor, edited.account, edited.date, edited.note, edited.scheduledDueEpochDay)
                assistantReview = null
                if (viewModel.state.value.loanPayments.size > before) viewModel.assistantDraftReviewed(draft.id)
            }
        }
        assistantReview?.let { draft -> draft.investment?.let { draft to it } }?.let { (draft, terms) ->
            val investment = terms.investmentId?.let { id -> state.investments.firstOrNull { it.id == id } }
                ?: com.venusta.app.data.Investment(draft.id, terms.name, com.venusta.app.data.InvestmentKind.PASSIVE, startEpochDay = draft.date.toEpochDay())
            val contribution = com.venusta.app.data.InvestmentEntryType.CONTRIBUTION
            InvestmentEntryEditorSheet(
                state, investment,
                com.venusta.app.data.InvestmentEntry(draft.id, investment.id, contribution, draft.amountMinor, contribution.label,
                    personalAccountId = draft.accountId, epochDay = draft.date.toEpochDay(), note = draft.note),
                onDismiss = { assistantReview = null }
            ) { edited ->
                // A new investment is created only when its first entry is saved.
                if (terms.investmentId == null) viewModel.saveInvestment(investment.id, terms.name, com.venusta.app.data.InvestmentKind.PASSIVE, 10_000, edited.date, "")
                val before = viewModel.state.value.investmentEntries.size
                viewModel.saveInvestmentEntry(
                    null, investment.id, edited.type, edited.amountMinor, edited.category, edited.personalAccountId,
                    edited.investmentAccountId, edited.toInvestmentAccountId, edited.basisMinor, edited.principalMinor,
                    edited.counterparty, edited.date, edited.note, edited.attachments
                )
                assistantReview = null
                if (viewModel.state.value.investmentEntries.size > before) viewModel.assistantDraftReviewed(draft.id)
            }
        }
        if (addTransactionSetId != null || editingTransaction != null) {
            TransactionEditorSheet(
                recentCategories = recentCategories,
                recentAccounts = recentAccounts,
                currencyCode = state.currencyCode,
                customExpenseCategories = (state.budgets.map { it.category } + state.categories.filter { it.type == com.venusta.app.data.TransactionType.EXPENSE && it.active }.map { it.name }).distinct(),
                customIncomeCategories = state.categories.filter { it.type == com.venusta.app.data.TransactionType.INCOME && it.active }.map { it.name },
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
            SharedEntryEditorSheet(group = group, accounts = state.financialAccounts, currencyCode = state.currencyCode, selfName = state.ownerName, customExpenseCategories = state.categories.filter { it.type == com.venusta.app.data.TransactionType.EXPENSE && it.active }.map { it.name }, customIncomeCategories = state.categories.filter { it.type == com.venusta.app.data.TransactionType.INCOME && it.active }.map { it.name }, onDismiss = { sharedGroup = null }) { draft ->
                viewModel.saveSharedEntry(group.id, title = draft.title, amountMinor = draft.amountMinor, type = draft.type, category = draft.category, account = draft.account, paidBy = draft.paidBy, participants = draft.participants, date = draft.date, note = draft.note, attachments = draft.attachments)
                sharedGroup = null
            }
        }
        editingShared?.let { (group, entry) ->
            SharedEntryEditorSheet(group = group, accounts = state.financialAccounts, currencyCode = state.currencyCode, selfName = state.ownerName, customExpenseCategories = state.categories.filter { it.type == com.venusta.app.data.TransactionType.EXPENSE && it.active }.map { it.name }, customIncomeCategories = state.categories.filter { it.type == com.venusta.app.data.TransactionType.INCOME && it.active }.map { it.name }, existing = entry, onDismiss = { editingShared = null }) { draft ->
                viewModel.saveSharedEntry(group.id, entry.id, draft.title, draft.amountMinor, draft.type, draft.category, draft.account, draft.paidBy, draft.participants, draft.date, draft.note, draft.attachments)
                editingShared = null
            }
        }
        if (addTransfer || editingTransfer != null) {
            TransferDialog(accounts = state.financialAccounts, existing = editingTransfer, currencyCode = state.currencyCode, onDismiss = { addTransfer = false; editingTransfer = null }) { amount, from, to, date, note ->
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
                customExpenseCategories = (state.budgets.map { it.category } + state.categories.filter { it.type == com.venusta.app.data.TransactionType.EXPENSE && it.active }.map { it.name }).distinct(),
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
            val scheduledDue = payment?.scheduledDueEpochDay?.let(java.time.LocalDate::ofEpochDay) ?: com.venusta.app.nextLoanDue(loan, state)
            val expected = scheduledDue?.let { com.venusta.app.expectedLoanPayment(loan, state, it) }
            val expectedInterest = scheduledDue?.let { due ->
                com.venusta.app.loanAccruedInterest(loan, state, due).coerceAtMost(expected ?: Long.MAX_VALUE)
            }
            LoanPaymentEditorSheet(loan, com.venusta.app.loanOutstanding(loan, state), state.currencyCode, state.financialAccounts, payment, scheduledDue, expected, expectedInterest, onDismiss = { editingLoanPayment = null }) { draft ->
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
            Text("Venusta could not safely read the encrypted local database. It locked the ledger instead of replacing it with an empty account.")
            Spacer(Modifier.height(12.dp))
            Text("Do not clear app storage if this phone contains your only copy. Recover from your private server or an encrypted .venustabackup file, or preserve the phone data for support.", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
