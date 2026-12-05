package com.venusta.app.ui

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.biometric.BiometricManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.venusta.app.EnrollmentLink
import com.venusta.app.FinanceViewModel
import com.venusta.app.GroupInviteLink
import com.venusta.app.VenustaLink
import com.venusta.app.enrollmentDeepLink
import com.venusta.app.monthlyCycle
import com.venusta.app.PaymentReminderScheduler
import com.venusta.app.AiRuntimeClient
import com.venusta.app.data.AppBaseTheme
import com.venusta.app.data.AppColorTheme
import com.venusta.app.data.FinanceState
import com.venusta.app.data.FinancialAccount
import com.venusta.app.data.FinancialAccountType
import com.venusta.app.data.TransactionLineItem
import com.venusta.app.data.AccountNature
import com.venusta.app.data.AccountLiquidity
import com.venusta.app.data.InvoiceScanMode
import com.venusta.app.data.SyncPhase
import com.venusta.app.data.TransactionType
import com.venusta.app.data.activeFinancialAccounts
import com.venusta.app.data.accountName
import com.venusta.app.data.encryptBackup
import com.venusta.app.data.decryptBackup
import com.venusta.app.data.isEncryptedBackup
import com.venusta.app.domain.ledgerCurrencyCodeOrNull
import com.venusta.app.ui.theme.themeAccentPalette
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private enum class SettingsPage(val title: String, val subtitle: String) {
    OVERVIEW("Settings", "Everything organised in one place"),
    APPEARANCE_HOME("Appearance & Home", "Theme, accent colour, and dashboard layout"),
    PROFILE_ACCOUNTS("Profile & accounts", "Identity, currency, banks, cash, cards, and wallets"),
    CYCLE_REMINDERS("Cycle & reminders", "Monthly boundaries and payment alerts"),
    SYNC_BACKUP("Sync & backup", "Private cloud connection and portable copies"),
    PRIVACY_SECURITY("Privacy & security", "App lock, screen protection, and local storage"),
    ADVANCED("Advanced options", "AI assistant, invoice intelligence, and Runtime controls"),
    ABOUT("About", "Build information and local reset")
}

private fun SettingsPage.icon() = when (this) {
    SettingsPage.OVERVIEW -> Icons.Default.Settings
    SettingsPage.APPEARANCE_HOME -> Icons.Default.Palette
    SettingsPage.PROFILE_ACCOUNTS -> Icons.Default.AccountBalance
    SettingsPage.CYCLE_REMINDERS -> Icons.Default.NotificationsActive
    SettingsPage.SYNC_BACKUP -> Icons.Default.CloudSync
    SettingsPage.PRIVACY_SECURITY -> Icons.Default.Security
    SettingsPage.ADVANCED -> Icons.Default.Tune
    SettingsPage.ABOUT -> Icons.Default.Info
}

@Composable
private fun SettingsDestinationRow(
    page: SettingsPage,
    onClick: () -> Unit,
    divider: Boolean = true
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Open ${page.title}" }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CategoryBadge(page.icon(), MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(page.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                Text(page.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (divider) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.58f))
}

@Composable
private fun SettingsOverview(onOpen: (SettingsPage) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        SettingsOverviewSection(
            title = "Personalisation",
            description = "Make Venusta fit how you manage money",
            icon = Icons.Default.DashboardCustomize
        ) {
            SettingsDestinationRow(SettingsPage.APPEARANCE_HOME, { onOpen(SettingsPage.APPEARANCE_HOME) })
            SettingsDestinationRow(SettingsPage.PROFILE_ACCOUNTS, { onOpen(SettingsPage.PROFILE_ACCOUNTS) })
            SettingsDestinationRow(SettingsPage.CYCLE_REMINDERS, { onOpen(SettingsPage.CYCLE_REMINDERS) }, divider = false)
        }
        SettingsOverviewSection(
            title = "Data & protection",
            description = "Control storage, transfer, and access",
            icon = Icons.Default.Shield
        ) {
            SettingsDestinationRow(SettingsPage.SYNC_BACKUP, { onOpen(SettingsPage.SYNC_BACKUP) })
            SettingsDestinationRow(SettingsPage.PRIVACY_SECURITY, { onOpen(SettingsPage.PRIVACY_SECURITY) }, divider = false)
        }
        SettingsOverviewSection(
            title = "More",
            description = "Power-user controls and app information",
            icon = Icons.Default.MoreHoriz
        ) {
            SettingsDestinationRow(SettingsPage.ADVANCED, { onOpen(SettingsPage.ADVANCED) })
            SettingsDestinationRow(SettingsPage.ABOUT, { onOpen(SettingsPage.ABOUT) }, divider = false)
        }
    }
}

@Composable
private fun SettingsOverviewSection(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    Column {
        SectionTitle(title, icon = icon, description = description)
        Spacer(Modifier.height(12.dp))
        AppCard(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun HomePanelSwitch(
    title: String,
    description: String,
    checked: Boolean,
    divider: Boolean = true,
    onChecked: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
    if (divider) HorizontalDivider()
}

@Composable
fun SettingsScreen(
    state: FinanceState,
    viewModel: FinanceViewModel,
    modifier: Modifier = Modifier,
    venustaLink: VenustaLink? = null,
    onBack: () -> Unit = {},
    onLinkConsumed: () -> Unit = {},
    onScanQr: () -> Unit = {}
) {
    val context = LocalContext.current
    val aiRuntime = remember(context) { AiRuntimeClient(context.applicationContext) }
    var aiRuntimeInstalled by remember { mutableStateOf(aiRuntime.isInstalled()) }
    val assistantState by viewModel.assistantState.collectAsStateWithLifecycle()
    var owner by remember(state.ownerName) { mutableStateOf(state.ownerName) }
    var currency by remember(state.currencyCode) { mutableStateOf(state.currencyCode) }
    var resetDialog by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var createBackupPassword by remember { mutableStateOf(false) }
    var encryptedBackupToRestore by remember { mutableStateOf<String?>(null) }
    // An encrypted backup waiting for the user to choose where it goes.
    var readyBackup by remember { mutableStateOf<String?>(null) }
    var choosingBackupFile by remember { mutableStateOf(false) }
    val saveBackupFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val encrypted = readyBackup
        choosingBackupFile = false
        // A cancelled save dialog brings back the choice, so the password need not be typed again.
        if (uri != null && encrypted != null) saveBackup(context, uri, encrypted)
            .onSuccess { readyBackup = null; message = "Encrypted backup saved" }
            .onFailure { message = it.message ?: "Backup could not be saved" }
    }
    val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) readBackup(context, uri)
            .onSuccess { raw ->
                if (isEncryptedBackup(raw)) encryptedBackupToRestore = raw
                else viewModel.importJson(raw)
                    .onSuccess { message = "Legacy JSON backup restored. Save a new encrypted backup when convenient." }
                    .onFailure { message = it.message ?: "That backup could not be read" }
            }
            .onFailure { message = it.message ?: "That backup could not be read" }
    }
    val sync by viewModel.syncState.collectAsStateWithLifecycle()
    var authDialog by remember { mutableStateOf(false) }
    var registerMode by remember { mutableStateOf(false) }
    var joinDialog by remember { mutableStateOf(false) }
    var enrollmentServer by remember { mutableStateOf("") }
    var enrollmentInvite by remember { mutableStateOf("") }
    var pendingGroupInvite by remember { mutableStateOf("") }
    var accountInvite by remember { mutableStateOf<com.venusta.app.data.InviteResponse?>(null) }
    var accountInviteBusy by remember { mutableStateOf(false) }
    var accountDeletionPermanent by remember { mutableStateOf<Boolean?>(null) }
    var accountDeletionBusy by remember { mutableStateOf(false) }
    var monthStartDay by remember(state.monthStartDay) { mutableStateOf(state.monthStartDay.toString()) }
    var addingFinancialAccount by remember { mutableStateOf(false) }
    var editingFinancialAccount by remember { mutableStateOf<FinancialAccount?>(null) }
    var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.OVERVIEW) }
    var notificationsAllowed by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    val privacyAuthenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    val privacyAuthenticationAvailable = remember {
        BiometricManager.from(context).canAuthenticate(privacyAuthenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsAllowed = granted
        if (granted) PaymentReminderScheduler.schedule(context)
    }
    LaunchedEffect(venustaLink) {
        venustaLink?.let { link ->
            when (link) {
                is EnrollmentLink -> {
                    if (sync.phase == SyncPhase.SIGNED_OUT) {
                        enrollmentServer = link.serverUrl
                        enrollmentInvite = link.inviteCode.orEmpty()
                        registerMode = link.inviteCode != null
                        authDialog = true
                    } else {
                        message = "This QR is for a new account. Sign out before using it on this phone."
                    }
                }
                is GroupInviteLink -> {
                    pendingGroupInvite = link.inviteCode
                    if (sync.phase == SyncPhase.SIGNED_OUT) {
                        enrollmentServer = link.serverUrl
                        registerMode = false
                        authDialog = true
                    } else if (viewModel.serverUrl().trimEnd('/') == link.serverUrl.trimEnd('/')) {
                        joinDialog = true
                    } else {
                        message = "This group belongs to another server. Sign out before joining it."
                    }
                }
            }
            onLinkConsumed()
        }
    }

    BackHandler(enabled = settingsPage != SettingsPage.OVERVIEW) {
        settingsPage = SettingsPage.OVERVIEW
    }
    val settingsListState = remember(settingsPage) { androidx.compose.foundation.lazy.LazyListState() }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = settingsListState,
        // Settings shows no dock, so it needs only the usual bottom space.
        contentPadding = PaddingValues(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 36.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        item {
            PageHeader(settingsPage.title, settingsPage.subtitle, settingsPage.icon()) {
                if (settingsPage == SettingsPage.OVERVIEW) {
                    IconButton(onClick = onBack) { Icon(Icons.Default.Close, "Close settings") }
                } else {
                    IconButton(onClick = { settingsPage = SettingsPage.OVERVIEW }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to Settings")
                    }
                }
            }
        }
        if (settingsPage == SettingsPage.OVERVIEW) {
            item { SettingsOverview { settingsPage = it } }
        }
        if (settingsPage == SettingsPage.APPEARANCE_HOME) {
        item { SectionTitle("Appearance", icon = Icons.Default.Palette, description = "Night or Pearl, and the glow colour") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Palette, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Look", fontWeight = FontWeight.Bold)
                        Text("Choose Night or Pearl, then the colour of the glow.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Base theme", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "System default follows your phone. Pearl and Night stay fixed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppBaseTheme.entries.forEach { theme ->
                        FilterChip(
                            selected = state.baseTheme == theme,
                            onClick = { viewModel.updateBaseTheme(theme) },
                            label = { Text(theme.label) },
                            leadingIcon = {
                                Icon(
                                    when (theme) {
                                        AppBaseTheme.SYSTEM -> Icons.Default.SettingsBrightness
                                        AppBaseTheme.LIGHT -> Icons.Default.LightMode
                                        AppBaseTheme.DARK -> Icons.Default.DarkMode
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Glow colour", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "Changes the glow behind the glass and the colour of main actions. Money colours stay the same.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppColorTheme.entries.forEach { theme ->
                        val palette = themeAccentPalette(theme)
                        FilterChip(
                            selected = state.colorTheme == theme,
                            onClick = { viewModel.updateColorTheme(theme) },
                            label = { Text(theme.label) },
                            leadingIcon = {
                                Box(
                                    Modifier.size(16.dp).background(
                                        Brush.linearGradient(listOf(palette.glowA, palette.glowB)),
                                        CircleShape
                                    )
                                )
                            }
                        )
                    }
                }
                Text(
                    "Both choices update immediately. They are saved on this phone and included in backups.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item { SectionTitle("Home layout", icon = Icons.Default.ViewAgenda, description = "Show only the panels that are useful to you") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Text("Your Overview card always stays visible. Everything below it can be switched on or off without deleting any money or history.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                HomePanelSwitch("This cycle cash requirement", "Paid, still due, expected outgo, and money left after commitments", state.homePanels.showCashRequirement) { viewModel.updateHomePanels(state.homePanels.copy(showCashRequirement = it)) }
                HomePanelSwitch("Upcoming payments", "Next loan and scheduled-payment reminders", state.homePanels.showUpcomingPayments) { viewModel.updateHomePanels(state.homePanels.copy(showUpcomingPayments = it)) }
                HomePanelSwitch("Investments summary", "Portfolio value and return preview", state.homePanels.showInvestments) { viewModel.updateHomePanels(state.homePanels.copy(showInvestments = it)) }
                HomePanelSwitch("Available by account", "Cash, bank, savings, and wallet balances", state.homePanels.showAccountBalances) { viewModel.updateHomePanels(state.homePanels.copy(showAccountBalances = it)) }
                HomePanelSwitch("Cards and liabilities", "Credit cards and other account balances you owe", state.homePanels.showCreditCards) { viewModel.updateHomePanels(state.homePanels.copy(showCreditCards = it)) }
                HomePanelSwitch("Loans", "Borrowing and lending balances", state.homePanels.showLoans) { viewModel.updateHomePanels(state.homePanels.copy(showLoans = it)) }
                HomePanelSwitch("Subscriptions and schedules", "Manage repeating payments", state.homePanels.showSubscriptions) { viewModel.updateHomePanels(state.homePanels.copy(showSubscriptions = it)) }
                HomePanelSwitch("Current-cycle budgets", "Category limits for your custom monthly cycle", state.homePanels.showCurrentCycleBudgets) { viewModel.updateHomePanels(state.homePanels.copy(showCurrentCycleBudgets = it)) }
                HomePanelSwitch("Spending chart", "Overall category donut and legend", state.homePanels.showSpendingChart, divider = false) { viewModel.updateHomePanels(state.homePanels.copy(showSpendingChart = it)) }
            }
        }
        }
        if (settingsPage == SettingsPage.PROFILE_ACCOUNTS) {
        item { SectionTitle("Profile", icon = Icons.Default.Person, description = "Your identity and display currency") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                if (sync.accountUsername != null) Text("Signed in as @${sync.accountUsername}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(owner, { owner = it }, label = { Text("Name") }, supportingText = { Text("Shown to friends inside shared groups") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                val currencyValid = ledgerCurrencyCodeOrNull(currency) != null
                val currencyError = currency.length == 3 && !currencyValid
                OutlinedTextField(currency, { currency = it.uppercase().take(3) }, label = { Text("Currency code") }, supportingText = { Text(if (currencyError) "Not a known ISO currency code" else "Examples: EUR, GBP, USD") }, isError = currencyError, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        viewModel.saveProfile(owner, currency) { result ->
                            result.onSuccess { message = "Profile and cloud name updated" }
                                .onFailure { message = it.message ?: "Profile could not be updated" }
                        }
                    },
                    enabled = owner.isNotBlank() && currencyValid,
                    modifier = Modifier.align(Alignment.End)
                ) { Text("Save") }
            }
        }
        item { SectionTitle("Financial accounts", "Add", { addingFinancialAccount = true }, Icons.Default.AccountBalance, "Banks, cash, cards, savings, and wallets you own") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Text("Each transaction uses one account. Add separate records for every bank account so Home shows where your available money is held.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                state.financialAccounts.sortedWith(compareByDescending<FinancialAccount> { it.active }.thenBy { it.name.lowercase() }).forEachIndexed { index, account ->
                    val canToggleActive = !account.active || state.activeFinancialAccounts().size > 1
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when (account.type) {
                                FinancialAccountType.BANK -> Icons.Default.AccountBalance
                                FinancialAccountType.CASH -> Icons.Default.Payments
                                FinancialAccountType.SAVINGS -> Icons.Default.Savings
                                FinancialAccountType.CREDIT_CARD -> Icons.Default.CreditCard
                                FinancialAccountType.DIGITAL_WALLET -> Icons.Default.AccountBalanceWallet
                                FinancialAccountType.OTHER -> Icons.Default.Wallet
                            }, null, tint = if (account.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(account.name, fontWeight = FontWeight.SemiBold)
                            val opening = if (account.openingBalanceMinor == 0L) "" else " • opening ${money(account.openingBalanceMinor, state.currencyCode)}"
                            Text("${account.type.label} • ${account.nature.label}$opening${if (account.active) "" else " • archived"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { editingFinancialAccount = account }) { Icon(Icons.Default.Edit, "Edit ${account.name}") }
                        IconButton(enabled = canToggleActive, onClick = { viewModel.setFinancialAccountActive(account.id, !account.active) }) {
                            Icon(if (account.active) Icons.Default.Archive else Icons.Default.Unarchive, if (account.active) "Archive ${account.name}" else "Restore ${account.name}")
                        }
                    }
                    if (index != state.financialAccounts.lastIndex) HorizontalDivider()
                }
                Text("Archiving hides an account from new-entry forms but keeps all of its history and balances.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        }
        if (settingsPage == SettingsPage.ADVANCED) {
        item { SectionTitle("Venusta assistant", icon = Icons.Default.AutoAwesome, description = "Control its prompt, style, session profile, and telemetry") }
        item {
            AssistantSettingsCard(
                settings = assistantState.settings,
                runtimeInstalled = aiRuntimeInstalled,
                remoteConfigured = assistantState.remoteConfigured,
                remoteStatus = assistantState.remoteStatus,
                remoteStatusError = assistantState.remoteStatusError,
                lifetimeTelemetry = assistantState.lifetimeTelemetry,
                onSave = viewModel::updateAssistantSettings,
                onRestore = viewModel::restoreAssistantSettings,
                onTestRemote = viewModel::testAssistantServer,
                onResetTelemetry = viewModel::resetAssistantTelemetry,
                onOpenRuntime = {
                    aiRuntimeInstalled = aiRuntime.isInstalled()
                    if (!aiRuntime.openRuntime()) message = "Install the Nimbus AI Runtime APK first."
                }
            )
        }
        item { SectionTitle("Invoice scanning", icon = Icons.Default.DocumentScanner, description = "Choose how receipt images are read on this phone") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Text("Reading method", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                InvoiceScanMode.entries.forEach { option ->
                    Surface(
                        onClick = { viewModel.updateInvoiceScanMode(option) },
                        shape = MaterialTheme.shapes.large,
                        color = if (state.invoiceScanMode == option) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = state.invoiceScanMode == option, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(option.label, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (option == InvoiceScanMode.ENHANCED_OCR) "Fast multi-pass OCR, then optional text categorisation. Works without the Runtime app."
                                    else "A compatible vision model reads the image directly. It remains on this phone and falls back to OCR if unavailable.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp)); HorizontalDivider(); Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (aiRuntimeInstalled) Icons.Default.CheckCircle else Icons.Default.PhoneAndroid, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (aiRuntimeInstalled) "Nimbus AI Runtime installed" else "Safe invoice scanner ready", fontWeight = FontWeight.Bold)
                        Text(
                            if (aiRuntimeInstalled) "Models and inference are managed in the separate Runtime app."
                            else "Enhanced OCR and existing-category rules work without any model app.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Every scan uses your current category list and recent choices. A model may suggest only an existing category; it cannot create categories or save transactions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        aiRuntimeInstalled = aiRuntime.isInstalled()
                        if (!aiRuntime.openRuntime()) message = "Install the Nimbus AI Runtime APK first. Invoice OCR and safe matching still work without it."
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(if (aiRuntimeInstalled) Icons.AutoMirrored.Filled.Launch else Icons.Default.Info, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (aiRuntimeInstalled) "Open AI Runtime" else "About AI Runtime")
                }
                Text(
                    if (state.invoiceScanMode == InvoiceScanMode.LOCAL_VISION_AI) "Venusta grants one-time read access to the selected invoice image. The Runtime receives no ledger access and cannot save transactions."
                    else "Venusta sends only recognised item text for optional categorisation. The Runtime receives no image or ledger access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        }
        if (settingsPage == SettingsPage.CYCLE_REMINDERS) {
        item { SectionTitle("Monthly cycle & reminders", icon = Icons.Default.NotificationsActive, description = "Control resets and upcoming-payment alerts") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                val cycle = monthlyCycle(LocalDate.now(), state.monthStartDay)
                Text("Monthly totals reset day", fontWeight = FontWeight.Bold)
                Text(
                    "Spent and budgets currently cover ${cycle.start.format(DateTimeFormatter.ofPattern("d MMM yyyy"))} to ${cycle.endInclusive.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}. Income remains your all-time earned total.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        monthStartDay, { monthStartDay = it.filter(Char::isDigit).take(2) },
                        label = { Text("Start day (1–31)") }, singleLine = true, modifier = Modifier.weight(1f)
                    )
                    Button(enabled = monthStartDay.toIntOrNull() in 1..31, onClick = {
                        viewModel.updateMonthStartDay(monthStartDay.toInt())
                        message = "Monthly cycle updated"
                    }) { Text("Save") }
                }
                Text("For short months, day 29–31 uses that month's final day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp)); HorizontalDivider(); Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (notificationsAllowed) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Payment reminders", fontWeight = FontWeight.Bold)
                        Text(if (notificationsAllowed) "Enabled for loan and scheduled-payment due dates" else "Permission is needed before Venusta can alert you", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!notificationsAllowed && Build.VERSION.SDK_INT >= 33) {
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.fillMaxWidth()) { Text("Enable reminders") }
                }
            }
        }
        }
        if (settingsPage == SettingsPage.SYNC_BACKUP) {
        item { SectionTitle("Private cloud sync", icon = Icons.Default.CloudSync, description = "Your self-hosted encrypted account connection") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        when (sync.phase) {
                            SyncPhase.UP_TO_DATE -> Icons.Default.CloudDone
                            SyncPhase.SYNCING -> Icons.Default.Sync
                            SyncPhase.SIGNED_OUT -> Icons.Default.CloudOff
                            else -> Icons.Default.CloudQueue
                        }, null, tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(sync.accountName ?: "Not signed in", fontWeight = FontWeight.Bold)
                        sync.accountUsername?.let { Text("@$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                        Text(sync.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (sync.pendingCount > 0) Text("${sync.pendingCount} change(s) safely waiting on this phone", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (sync.phase == SyncPhase.SIGNED_OUT) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = {
                            enrollmentServer = ""; enrollmentInvite = ""; registerMode = false; authDialog = true
                        }, modifier = Modifier.weight(1f)) { Text("Sign in") }
                        OutlinedButton(onClick = {
                            enrollmentServer = ""; enrollmentInvite = ""; registerMode = true; authDialog = true
                        }, modifier = Modifier.weight(1f)) { Text("Create account") }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onScanQr, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(8.dp)); Text("Scan Venusta QR") }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(enabled = sync.phase != SyncPhase.SYNCING, onClick = {
                            viewModel.syncNow { it.onFailure { error -> message = error.message ?: "Sync failed" } }
                        }, modifier = Modifier.weight(1f)) { Text("Sync now") }
                        OutlinedButton(onClick = { joinDialog = true }, modifier = Modifier.weight(1f)) { Text("Join group") }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onScanQr, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(8.dp)); Text("Scan group QR") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        enabled = !accountInviteBusy,
                        onClick = {
                            accountInviteBusy = true
                            viewModel.createAccountInvite { result ->
                                accountInviteBusy = false
                                result.onSuccess { accountInvite = it }.onFailure { message = it.message ?: "Could not create invitation" }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text(if (accountInviteBusy) "Creating…" else "Invite a new user") }
                    TextButton(onClick = viewModel::logout, modifier = Modifier.align(Alignment.End)) { Text("Sign out") }
                }
            }
        }
        if (sync.phase != SyncPhase.SIGNED_OUT) {
            item { SectionTitle("Account and data", icon = Icons.Default.ManageAccounts, description = "Cloud-account lifecycle and retention") }
            item {
                AppCard(Modifier.fillMaxWidth()) {
                    Text("Delete your cloud account", fontWeight = FontWeight.Bold)
                    Text("Trash signs out every phone and retains your server data for 90 days. Permanent deletion removes your account and personal records immediately; joint group history is anonymized for the other members.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { accountDeletionPermanent = false }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text("Move account to Trash")
                    }
                    TextButton(onClick = { accountDeletionPermanent = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error), modifier = Modifier.align(Alignment.End)) {
                        Text("Delete permanently now")
                    }
                }
            }
        }
        item { SectionTitle("Export and backup", icon = Icons.Default.Backup, description = "Portable copies you control") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                SettingsAction(Icons.Default.TableView, "Export transactions", "Share a CSV copy of your personal transactions") {
                    shareText(context, "Venusta transactions", transactionsCsv(state), "text/csv")
                }
                HorizontalDivider()
                SettingsAction(Icons.Default.Backup, "Save encrypted backup", "Choose a password, then save or share a portable .venustabackup file") { createBackupPassword = true }
                HorizontalDivider()
                SettingsAction(Icons.Default.Restore, "Restore a backup file", "Choose an encrypted .venustabackup or older .nimbusbackup file, or an older JSON backup") { restoreBackup.launch("*/*") }
            }
        }
        }
        if (settingsPage == SettingsPage.PRIVACY_SECURITY) {
        item { SectionTitle("Sharing and privacy", icon = Icons.Default.Security, description = "How local and synced information is protected") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                HomePanelSwitch(
                    title = "App lock",
                    description = if (privacyAuthenticationAvailable) "Require phone authentication after Venusta has been in the background" else "Set a phone PIN, password, pattern, face, or fingerprint before enabling this",
                    checked = state.privacy.appLockEnabled,
                    onChecked = { enabled ->
                        if (privacyAuthenticationAvailable) viewModel.updatePrivacyPreferences(state.privacy.copy(appLockEnabled = enabled))
                    }
                )
                HomePanelSwitch(
                    title = "Hide app preview",
                    description = "Prevent financial screens appearing in the recent-apps preview on supported Android versions",
                    checked = state.privacy.hideInRecents,
                    onChecked = { viewModel.updatePrivacyPreferences(state.privacy.copy(hideInRecents = it)) }
                )
                HomePanelSwitch(
                    title = "Block screenshots and screen sharing",
                    description = "Use Android secure-window protection while Venusta is visible",
                    checked = state.privacy.blockScreenshots,
                    onChecked = { viewModel.updatePrivacyPreferences(state.privacy.copy(blockScreenshots = it)) }
                )
                if (state.privacy.appLockEnabled) {
                    Text("Relock after ${state.privacy.relockAfterSeconds} seconds in the background", fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = state.privacy.relockAfterSeconds.toFloat(),
                        onValueChange = { viewModel.updatePrivacyPreferences(state.privacy.copy(relockAfterSeconds = (it / 15).toInt() * 15)) },
                        valueRange = 0f..300f,
                        steps = 19
                    )
                    Text("0 seconds locks immediately. The maximum is 5 minutes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PhoneAndroid, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Local-first storage", fontWeight = FontWeight.Bold)
                        Text("Personal records remain in this app and work offline.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Encrypted private connection", fontWeight = FontWeight.Bold)
                        Text("Sign-in tokens are protected by this phone's secure key store. The app queues changes while your computer is offline.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        }
        if (settingsPage == SettingsPage.ABOUT) {
        item { SectionTitle("About", icon = Icons.Default.Info, description = "Build information and local reset") }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Text("Venusta", fontWeight = FontWeight.Bold)
                Text("Private build ${com.venusta.app.BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { resetDialog = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.Default.DeleteForever, null); Spacer(Modifier.width(8.dp)); Text("Erase all app data")
                }
            }
        }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }

    if (authDialog) {
        var serverUrl by remember(authDialog, enrollmentServer) {
            mutableStateOf(enrollmentServer.ifBlank { viewModel.serverUrl() })
        }
        var username by remember { mutableStateOf("") }
        var displayName by remember { mutableStateOf(state.ownerName.takeUnless { it == "You" } ?: "") }
        var password by remember { mutableStateOf("") }
        var inviteCode by remember(authDialog, enrollmentInvite) { mutableStateOf(enrollmentInvite) }
        var busy by remember { mutableStateOf(false) }
        var availability by remember { mutableStateOf<com.venusta.app.data.UsernameAvailabilityResponse?>(null) }
        val latestUsername by rememberUpdatedState(username)
        LaunchedEffect(username, serverUrl, registerMode) {
            availability = null
            if (registerMode && serverUrl.isNotBlank() && username.matches(Regex("[A-Za-z0-9._-]{3,64}"))) {
                delay(450)
                val checked = username
                viewModel.checkUsername(serverUrl, checked) { result ->
                    if (latestUsername == checked) availability = result.getOrNull()
                }
            }
        }
        AlertDialog(
            onDismissRequest = {
                if (!busy) { authDialog = false; enrollmentServer = ""; enrollmentInvite = ""; pendingGroupInvite = "" }
            },
            title = { Text(if (registerMode) "Create private account" else "Sign in") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(serverUrl, { serverUrl = it }, label = { Text("Server address") }, placeholder = { Text("https://finance.your-tailnet.ts.net") }, singleLine = true)
                    if (registerMode) {
                        OutlinedTextField(inviteCode, { inviteCode = it }, label = { Text("Registration invite code") }, singleLine = true)
                    }
                    OutlinedTextField(
                        username, { username = it.trim() }, label = { Text("Username") }, singleLine = true,
                        supportingText = {
                            Text(if (registerMode) availability?.message ?: "Your unique sign-in ID" else "Your unique sign-in ID")
                        },
                        isError = registerMode && availability?.let { !it.available } == true
                    )
                    if (registerMode) OutlinedTextField(displayName, { displayName = it }, label = { Text("Name") }, supportingText = { Text("Shown to friends; it does not need to be unique") }, singleLine = true)
                    OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Text("Your password is sent only to your private server. It is not stored on this phone.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && serverUrl.isNotBlank() && username.isNotBlank() && password.length >= 12 && (!registerMode || (inviteCode.isNotBlank() && displayName.isNotBlank() && availability?.available == true)), onClick = {
                    busy = true
                    val done: (Result<Unit>) -> Unit = { result ->
                        busy = false
                        result.onSuccess {
                            authDialog = false; enrollmentServer = ""; enrollmentInvite = ""
                            if (pendingGroupInvite.isNotBlank()) {
                                val groupCode = pendingGroupInvite
                                viewModel.joinGroup(groupCode) { joined ->
                                    joined.onSuccess { pendingGroupInvite = ""; message = "Signed in and joined the shared group" }
                                        .onFailure { message = it.message ?: "Signed in, but the group could not be joined" }
                                }
                            } else message = if (registerMode) "Account created and synced" else "Signed in and synced"
                        }
                            .onFailure { message = it.message ?: "Could not connect" }
                    }
                    if (registerMode) viewModel.register(serverUrl, inviteCode, username, displayName, password, done)
                    else viewModel.login(serverUrl, username, password, done)
                }) { Text(if (busy) "Connecting…" else if (registerMode) "Create" else "Sign in") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = {
                authDialog = false; enrollmentServer = ""; enrollmentInvite = ""; pendingGroupInvite = ""
            }) { Text("Cancel") } }
        )
    }

    if (joinDialog) {
        var code by remember(joinDialog, pendingGroupInvite) { mutableStateOf(pendingGroupInvite) }
        AlertDialog(
            onDismissRequest = { joinDialog = false; pendingGroupInvite = "" },
            title = { Text("Join a shared group") },
            text = { OutlinedTextField(code, { code = it }, label = { Text("Invite code") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = code.isNotBlank(), onClick = {
                    viewModel.joinGroup(code) { result ->
                        result.onSuccess { joinDialog = false; pendingGroupInvite = ""; message = "Shared group joined" }
                            .onFailure { message = it.message ?: "Could not join group" }
                    }
                }) { Text("Join") }
            },
            dismissButton = { TextButton(onClick = { joinDialog = false; pendingGroupInvite = "" }) { Text("Cancel") } }
        )
    }

    accountInvite?.let { invite ->
        AccountInviteQrDialog(viewModel.serverUrl(), invite.code, onDismiss = { accountInvite = null })
    }

    if (addingFinancialAccount || editingFinancialAccount != null) {
        FinancialAccountDialog(
            existing = editingFinancialAccount,
            existingNames = state.financialAccounts.filterNot { it.id == editingFinancialAccount?.id }.map { it.name },
            onDismiss = { addingFinancialAccount = false; editingFinancialAccount = null },
            onSave = { name, type, opening, openingDate, nature, liquidity ->
                viewModel.saveFinancialAccount(editingFinancialAccount?.id, name, type, opening, openingDate, nature, liquidity)
                addingFinancialAccount = false
                editingFinancialAccount = null
            }
        )
    }

    accountDeletionPermanent?.let { permanent ->
        DeleteCloudAccountDialog(
            username = sync.accountUsername.orEmpty(),
            permanent = permanent,
            busy = accountDeletionBusy,
            onDismiss = { if (!accountDeletionBusy) accountDeletionPermanent = null },
            onDelete = { username, password ->
                accountDeletionBusy = true
                viewModel.deleteCloudAccount(username, password, permanent) { result ->
                    accountDeletionBusy = false
                    result.onSuccess {
                        accountDeletionPermanent = null
                        message = if (permanent) "Account permanently deleted and phone data erased" else "Account moved to Trash for 90 days and phone data erased"
                    }.onFailure { message = it.message ?: "Account could not be deleted" }
                }
            }
        )
    }

    if (resetDialog) {
        AlertDialog(
            onDismissRequest = { resetDialog = false },
            title = { Text("Erase everything?") },
            text = { Text("All transactions, budgets, groups, and settings will be removed from this phone. Copy a backup first if you may need them later.") },
            confirmButton = { TextButton(onClick = { viewModel.reset(); resetDialog = false; message = "All app data erased" }) { Text("Erase") } },
            dismissButton = { TextButton(onClick = { resetDialog = false }) { Text("Cancel") } }
        )
    }
    if (createBackupPassword) BackupPasswordDialog(
        title = "Protect this backup", confirmLabel = "Save backup", requireConfirmation = true,
        onDismiss = { createBackupPassword = false }
    ) { password ->
        runCatching { encryptBackup(viewModel.exportJson(), password) }
            .onSuccess { encrypted -> readyBackup = encrypted }
            .onFailure { message = it.message ?: "Backup could not be saved" }
        createBackupPassword = false
    }
    if (readyBackup != null && !choosingBackupFile) AlertDialog(
        onDismissRequest = { readyBackup = null },
        title = { Text("Backup ready") },
        text = { Text("Save the encrypted file on this phone, or share it to OneDrive, Google Drive or another app.", color = MaterialTheme.colorScheme.onSurfaceVariant) },
        confirmButton = { TextButton(onClick = { choosingBackupFile = true; saveBackupFile.launch(backupFileName()) }) { Text("Save to phone") } },
        dismissButton = { TextButton(onClick = {
            readyBackup?.let { shareBackup(context, it).onFailure { error -> message = error.message ?: "Backup could not be shared" } }
            readyBackup = null
        }) { Text("Share") } }
    )
    encryptedBackupToRestore?.let { encrypted -> BackupPasswordDialog(
        title = "Unlock backup", confirmLabel = "Restore", requireConfirmation = false,
        onDismiss = { encryptedBackupToRestore = null }
    ) { password ->
        runCatching { decryptBackup(encrypted, password) }
            .onSuccess { raw -> viewModel.importJson(raw)
                .onSuccess { message = "Backup restored"; encryptedBackupToRestore = null }
                .onFailure { message = "This backup contains unsupported or damaged data" }
            }
            .onFailure { message = "Wrong password or damaged backup" }
    } }
    message?.let { text ->
        AlertDialog(onDismissRequest = { message = null }, title = { Text(text) }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } })
    }
}

@Composable
private fun AccountInviteQrDialog(serverUrl: String, code: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val link = remember(serverUrl, code) { enrollmentDeepLink(serverUrl, code) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite a new Venusta user") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                VenustaQrCode(link, "One-use Venusta account invitation", Modifier.fillMaxWidth().aspectRatio(1f))
                Text("Ask your friend to scan this with Venusta. It fills the server address and one-use signup code, but never includes a password.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(code, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = { TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }) { Text("Copy code") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun DeleteCloudAccountDialog(username: String, permanent: Boolean, busy: Boolean, onDismiss: () -> Unit, onDelete: (String, String) -> Unit) {
    var confirmation by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (permanent) "Delete account permanently?" else "Move account to Trash?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (permanent) "This cannot be undone. Personal cloud data is removed immediately, all phones are signed out, and joint group records are anonymized."
                    else "Your account and cloud data will be inaccessible and automatically deleted after 90 days. The server owner can restore it before then."
                )
                Text("Type @$username and enter your password to confirm.", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(confirmation, { confirmation = it.trim() }, enabled = !busy, label = { Text("Username") }, singleLine = true)
                OutlinedTextField(password, { password = it }, enabled = !busy, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && confirmation.equals(username, true) && password.length >= 12,
                onClick = { onDelete(confirmation, password) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text(if (busy) "Deleting…" else if (permanent) "Delete forever" else "Move to Trash") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SettingsAction(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, action: () -> Unit) {
    SettingsActionRow(title, subtitle, icon, action)
}

private fun shareText(context: android.content.Context, subject: String, body: String, type: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        this.type = type
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }, "Share"))
}

private fun transactionsCsv(state: FinanceState): String = buildString {
    appendLine("date,time,parent_transaction_id,line_item,type,category,account,amount,currency,payment_method,note")
    state.transactions.sortedByDescending { it.epochDay }.forEach { item ->
        val allocations = item.lineItems.takeIf { it.isNotEmpty() && it.sumOf { line -> line.amountMinor } == item.amountMinor }
            ?: listOf(TransactionLineItem("", "", item.amountMinor, item.category))
        allocations.forEach { line ->
            val amount = (if (item.type == TransactionType.INCOME) line.amountMinor else -line.amountMinor) / 100.0
            appendLine(listOf(
                LocalDate.ofEpochDay(item.epochDay).format(DateTimeFormatter.ISO_DATE),
                item.minuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty(), item.id, line.description,
                item.type.name.lowercase(), line.category, state.accountName(item.account),
                "%.2f".format(java.util.Locale.ROOT, amount), state.currencyCode, item.paymentMethod, item.note
            ).joinToString(",") { csvCell(it) })
        }
    }
}

@Composable
private fun FinancialAccountDialog(
    existing: FinancialAccount?,
    existingNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (String, FinancialAccountType, Long, LocalDate?, AccountNature, AccountLiquidity) -> Unit
) {
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var type by remember(existing) { mutableStateOf(existing?.type ?: FinancialAccountType.BANK) }
    var nature by remember(existing) { mutableStateOf(existing?.nature ?: AccountNature.ASSET) }
    var liquidity by remember(existing) { mutableStateOf(existing?.liquidity ?: AccountLiquidity.LIQUID) }
    var useOpeningBalance by remember(existing) { mutableStateOf(existing?.openingEpochDay != null) }
    var opening by remember(existing) { mutableStateOf(existing?.openingBalanceMinor?.takeIf { it != 0L }?.let { minorInput(it) }.orEmpty()) }
    var openingDate by remember(existing) { mutableStateOf(existing?.openingEpochDay?.let(LocalDate::ofEpochDay) ?: LocalDate.now()) }
    val openingMinor = opening.takeIf { it.isNotBlank() }?.let(::parseMinor) ?: 0L
    val duplicate = existingNames.any { it.equals(name.trim(), true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add financial account" else "Edit financial account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(80) }, label = { Text("Account name") },
                    placeholder = { Text("AIB current account") }, singleLine = true, isError = duplicate,
                    supportingText = { Text(if (duplicate) "That account name already exists" else "Use the name you recognise on statements") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Account type", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FinancialAccountType.entries.forEach { option -> FilterChip(selected = type == option, onClick = {
                        type = option
                        if (option == FinancialAccountType.CREDIT_CARD) { nature = AccountNature.LIABILITY; liquidity = AccountLiquidity.NON_LIQUID }
                    }, label = { Text(option.label) }) }
                }
                Text("Balance nature", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccountNature.entries.forEach { option -> FilterChip(selected = nature == option, onClick = {
                        nature = option
                        if (option == AccountNature.LIABILITY) liquidity = AccountLiquidity.NON_LIQUID
                    }, label = { Text(option.label) }) }
                }
                if (nature == AccountNature.ASSET) {
                    Text("Availability", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { AccountLiquidity.entries.forEach { option -> FilterChip(selected = liquidity == option, onClick = { liquidity = option }, label = { Text(option.label) }) } }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Start from a known balance"); Text("Use this for an existing account without replaying older history", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Switch(useOpeningBalance, { useOpeningBalance = it })
                }
                if (useOpeningBalance) {
                    OutlinedTextField(opening, { opening = it }, label = { Text(if (nature == AccountNature.ASSET) "Opening balance" else "Amount already owed") }, supportingText = { Text("Balance immediately before entries recorded on the chosen date") }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                    DateSelector("Start tracking on", openingDate, { openingDate = it })
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank() && !duplicate && openingMinor >= 0, onClick = { onSave(name.trim(), type, if (useOpeningBalance) openingMinor else 0L, openingDate.takeIf { useOpeningBalance }, nature, liquidity) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun csvCell(value: String): String = "\"${value.replace("\"", "\"\"")}\""

@Composable
private fun BackupPasswordDialog(
    title: String,
    confirmLabel: String,
    requireConfirmation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val minimumLength = if (requireConfirmation) 12 else 1
    val strength = listOf(
        password.any(Char::isLowerCase),
        password.any(Char::isUpperCase),
        password.any(Char::isDigit),
        password.any { !it.isLetterOrDigit() }
    ).count { it } + if (password.length >= 16) 1 else 0
    val valid = password.length >= minimumLength && (!requireConfirmation || (password == confirmation && strength >= 3))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Venusta cannot recover this backup password. Store it separately.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(password, { password = it }, label = { Text("Backup password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            if (requireConfirmation) Text(
                "Strength: ${when { password.length < 12 -> "too short"; strength >= 5 -> "strong"; strength >= 3 -> "good"; else -> "weak" }} · use 12+ characters and at least three character types",
                style = MaterialTheme.typography.bodySmall,
                color = if (valid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (requireConfirmation) OutlinedTextField(confirmation, { confirmation = it }, label = { Text("Confirm password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, isError = confirmation.isNotEmpty() && confirmation != password)
        } },
        confirmButton = { TextButton(enabled = valid, onClick = { onConfirm(password) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
