package com.venusta.app.ui

import androidx.compose.ui.graphics.compositeOver

import androidx.compose.ui.layout.onSizeChanged

import androidx.compose.ui.platform.LocalDensity

import com.venusta.app.SavedRecordRef

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.venusta.app.AssistantEntryDraft
import com.venusta.app.AssistantEntrySource
import com.venusta.app.AssistantMessageRole
import com.venusta.app.AssistantUiState
import com.venusta.app.data.FinancialAccount
import com.venusta.app.data.LoanDirection
import com.venusta.app.data.TransactionType
import com.venusta.app.ui.theme.IncomeGreen
import com.venusta.app.ui.theme.VenustaVisuals

@Composable
fun FinanceAssistantSheet(
    state: AssistantUiState,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onClear: () -> Unit,
    onOpenRuntime: () -> Unit,
    currencyCode: String = "",
    accounts: List<FinancialAccount> = emptyList(),
    onPhoto: (Uri) -> Unit = {},
    onReview: () -> Unit = {},
    onDraftAccount: (String) -> Unit = {},
    onEditSaved: (SavedRecordRef) -> Unit = {}
) {
    // Chat moves in small steps (cursor, spinner, streamed words), so a low rate is enough.
    MicroMotionScreen()
    var input by remember { mutableStateOf("") }
    var photoMenu by remember { mutableStateOf(false) }
    var photoError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = cameraUri
        if (captured && uri != null) onPhoto(uri)
    }
    fun openCamera() {
        runCatching { createInvoiceCaptureUri(context) }
            .onSuccess { uri -> cameraUri = uri; camera.launch(uri) }
            .onFailure { photoError = it.message ?: "The camera could not be opened" }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera() else photoError = "Camera permission is needed to take a photo. You can still choose an image."
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onPhoto(uri) }
    var showDetails by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    fun submit() {
        val value = input.trim()
        if (value.isNotBlank() && !state.busy) {
            input = ""
            onSend(value)
        }
    }
    LaunchedEffect(state.messages.size, state.partial) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }
    BackHandler(onBack = onDismiss)

    Box(Modifier.fillMaxSize()) {
        AuroraBackground()
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassIconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close assistant", Modifier.size(20.dp)) }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(34.dp).background(auroraGradient(), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = Color.White)
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text("Assistant", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Private · numbers calculated by Venusta",
                        style = MaterialTheme.typography.labelMedium,
                        color = VenustaVisuals.accents.muted
                    )
                }
                IconButton(onClick = onClear, enabled = !state.busy) { Icon(Icons.Default.DeleteSweep, "Clear session", tint = VenustaVisuals.accents.muted) }
            }

            if (!state.inferenceAvailable) {
                Card(Modifier.fillMaxWidth().padding(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Install Nimbus AI Runtime or sign in to a private Venusta server.", Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                        TextButton(onClick = onOpenRuntime) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Text(" Open") }
                    }
                }
            }

            if (state.settings.showTechnicalDetails) {
                Surface(
                    onClick = { showDetails = !showDetails },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = VenustaVisuals.accents.glass,
                    border = BorderStroke(1.dp, VenustaVisuals.accents.glassEdge)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Info, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("  Session telemetry", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text("${state.telemetry.totalTokensUsed} tokens", style = MaterialTheme.typography.labelLarge)
                            Icon(if (showDetails) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                        }
                        Text("${state.telemetry.estimatedContextTokens} / ${state.telemetry.contextLimit} context tokens", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (showDetails) {
                            HorizontalDivider()
                            DetailRow("Prompt processed", "${state.telemetry.promptTokensProcessed} tokens")
                            DetailRow("Cached prompt", "${state.telemetry.cachedPromptTokens} tokens")
                            DetailRow("Output generated", "${state.telemetry.outputTokensGenerated} tokens")
                            DetailRow("Session total", "${state.telemetry.totalTokensUsed} tokens")
                            DetailRow("Lifetime total", "${state.lifetimeTelemetry.totalTokens} tokens")
                            DetailRow("Retained context", "${state.telemetry.estimatedContextTokens} / ${state.telemetry.contextLimit}")
                            if (state.telemetry.trace.isNotEmpty()) {
                                HorizontalDivider()
                                Text("Steps, newest last", style = MaterialTheme.typography.labelLarge)
                                state.telemetry.trace.takeLast(12).forEach { event ->
                                    Text("${event.label}: ${event.detail}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // The composer floats over the messages; they scroll behind its frosted glass.
            val chatBackdrop = rememberBackdropState()
            var composerHeight by remember { mutableIntStateOf(0) }
            val density = LocalDensity.current
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().backdropSource(chatBackdrop),
                state = listState,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp + with(density) { composerHeight.toDp() }),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.messages.isEmpty()) item(key = "welcome") {
                    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp))) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("What would you like to know?", fontWeight = FontWeight.SemiBold)
                            Text("Ask naturally about spending, cash flow, this cycle, balances, loans, credit cards, subscriptions, investments, groups, or upcoming payments.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("To add an entry, write \"Spent 250 on lunch from Cash\" or attach an invoice photo. You check every entry on a card before it is saved.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(state.messages, key = { it.id }) { message ->
                    val user = message.role == AssistantMessageRole.USER
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
                        val bubble = if (user) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
                        Column(
                            Modifier.widthIn(max = if (user) 300.dp else 340.dp)
                                .then(if (user) Modifier.clip(bubble).background(auroraGradient()) else Modifier.glass(bubble))
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                                Text(message.text, color = if (user) Color.White else MaterialTheme.colorScheme.onSurface)
                                if (message.authoritative) Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(6.dp).background(auroraGradient(), CircleShape))
                                    Text("  Calculated by Venusta", style = MaterialTheme.typography.labelSmall, color = VenustaVisuals.accents.muted)
                                }
                                message.saved?.let { record ->
                                    OutlinedButton(onClick = { onEditSaved(record) }, enabled = !state.busy) {
                                        Icon(Icons.Default.Edit, null, Modifier.size(18.dp))
                                        Text("  Edit")
                                    }
                                }
                        }
                    }
                }
                state.entryDraft?.let { draft ->
                    item(key = "draft-${draft.id}") {
                        EntryDraftCard(draft, currencyCode, accounts, state.busy, onConfirm, onReview, onCancel, onDraftAccount)
                    }
                }
                if (state.partial.isNotBlank() || state.busy) item(key = "working") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("  " + state.progressLabel.ifBlank { "Working privately" } + "…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                photoError?.let { message -> item(key = "photo-error") { Text(message, color = MaterialTheme.colorScheme.error) } }
            }

            val composerShape = RoundedCornerShape(30.dp)
            val accents = VenustaVisuals.accents
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { composerHeight = it.height }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .aiGlow(30.dp)
                    .clip(composerShape)
                    .backdropBlur(chatBackdrop, 24.dp, accents.glassStrong, accents.glassStrong.copy(alpha = .94f).compositeOver(accents.background))
                    .aiEdge(composerShape)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.take(2_000) },
                    modifier = Modifier.fillMaxWidth(),
                    leadingIcon = {
                        Box {
                            IconButton(onClick = { photoError = null; photoMenu = true }, enabled = !state.busy) {
                                Icon(Icons.Default.AddAPhoto, "Add an invoice photo")
                            }
                            DropdownMenu(expanded = photoMenu, onDismissRequest = { photoMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Take photo") },
                                    leadingIcon = { Icon(Icons.Default.PhotoCamera, null) },
                                    onClick = {
                                        photoMenu = false
                                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
                                        else cameraPermission.launch(Manifest.permission.CAMERA)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Choose image or PDF") },
                                    leadingIcon = { Icon(Icons.Default.PhotoLibrary, null) },
                                    onClick = { photoMenu = false; gallery.launch(arrayOf("image/*", "application/pdf")) }
                                )
                            }
                        }
                    },
                    placeholder = {
                        Text(
                            "Ask, or add an entry…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .78f)
                        )
                    },
                    trailingIcon = {
                        val canSend = input.isNotBlank() && !state.busy
                        IconButton(
                            onClick = ::submit,
                            enabled = canSend,
                            modifier = Modifier.padding(end = 4.dp).size(44.dp).clip(CircleShape)
                                .background(if (canSend) auroraGradient() else androidx.compose.ui.graphics.SolidColor(Color.Transparent))
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = if (canSend) Color.White else accents.muted.copy(alpha = .6f))
                        }
                    },
                    shape = composerShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary
                    ),
                    maxLines = 4,
                    minLines = 1,
                    enabled = !state.busy,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() })
                )
            }
            }
        }
    }
    }
}

/** The entry the assistant prepared. Nothing is saved until the user taps Save. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryDraftCard(
    draft: AssistantEntryDraft,
    currencyCode: String,
    accounts: List<FinancialAccount>,
    busy: Boolean,
    onSave: () -> Unit,
    onReview: () -> Unit,
    onCancel: () -> Unit,
    onAccount: (String) -> Unit
) {
    var accountMenu by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .35f), RoundedCornerShape(24.dp))
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (draft.source == AssistantEntrySource.PHOTO) Icons.Default.ReceiptLong else Icons.Default.EditNote, null)
                val loan = draft.loan
                Text(
                    when {
                        loan?.direction == LoanDirection.BORROWED -> "  New loan · you borrowed"
                        loan != null -> "  New loan · you lent"
                        draft.type == TransactionType.INCOME -> "  New income"
                        else -> "  New expense"
                    },
                    Modifier.weight(1f), fontWeight = FontWeight.Bold
                )
                Text(
                    money(draft.amountMinor, currencyCode),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    // A loan is debt, not earnings, so it never shows in the income colour.
                    color = if (draft.type == TransactionType.INCOME && loan == null) IncomeGreen else MaterialTheme.colorScheme.onSurface
                )
            }
            if (draft.note.isNotBlank()) Text(draft.note.lineSequence().first(), style = MaterialTheme.typography.bodyMedium)
            draft.loan?.let { loan ->
                DetailRow(if (loan.direction == LoanDirection.BORROWED) "From" else "To", loan.counterparty)
                DetailRow("Repay by", loan.dueDate.toString())
                DetailRow("Plan", "One repayment, no interest")
            } ?: DetailRow("Category", draft.category)
            DetailRow("Date", draft.date.toString())
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Account", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Box {
                    TextButton(onClick = { accountMenu = true }, enabled = !busy) {
                        Text(draft.accountName.ifBlank { "Choose account" })
                        Icon(Icons.Default.ArrowDropDown, "Change account")
                    }
                    DropdownMenu(expanded = accountMenu, onDismissRequest = { accountMenu = false }) {
                        accounts.filter { it.active }.forEach { account ->
                            DropdownMenuItem(text = { Text(account.name) }, onClick = { accountMenu = false; onAccount(account.id) })
                        }
                    }
                }
            }
            if (draft.lines.size > 1) {
                HorizontalDivider()
                draft.lines.forEach { line ->
                    Row(Modifier.fillMaxWidth()) {
                        Text("${line.description} · ${line.category}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text(money(line.amountMinor, currencyCode), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (draft.source == AssistantEntrySource.PHOTO) {
                AssistChip(
                    onClick = {}, enabled = false,
                    leadingIcon = { Icon(if (draft.totalCrossChecked) Icons.Default.Verified else Icons.Default.Info, null, Modifier.size(18.dp)) },
                    label = { Text(if (draft.totalCrossChecked) "Total confirmed by two separate reads" else "Total read once; check it") }
                )
            }
            if (draft.warnings.isNotEmpty()) {
                Text("Check first", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                draft.warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GradientButton("Save", onClick = onSave, enabled = draft.canSaveDirectly && !busy)
                OutlinedButton(onClick = onReview, enabled = !busy) { Text("Review and edit") }
                TextButton(onClick = onCancel, enabled = !busy) { Text("Cancel") }
            }
            if (!draft.canSaveDirectly) Text(
                "Open Review to check the details before saving.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}
