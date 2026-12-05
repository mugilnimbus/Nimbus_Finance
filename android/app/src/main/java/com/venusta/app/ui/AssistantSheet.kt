package com.venusta.app.ui

import androidx.compose.ui.text.style.TextDecoration

import androidx.compose.material3.ButtonDefaults

import androidx.compose.material3.Button

import androidx.compose.material.icons.filled.Edit

import androidx.compose.material.icons.filled.Delete

import androidx.compose.material.icons.automirrored.filled.Undo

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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.venusta.app.AssistantEntryDraft
import com.venusta.app.AssistantEntryKind
import com.venusta.app.AssistantEntrySource
import com.venusta.app.AssistantMessageRole
import com.venusta.app.AssistantUiState
import com.venusta.app.data.FinanceState
import com.venusta.app.data.FinancialAccount
import com.venusta.app.savedEntryView
import com.venusta.app.compactLines
import com.venusta.app.data.LoanDirection
import com.venusta.app.ui.theme.IncomeGreen
import com.venusta.app.ui.theme.VenustaVisuals

@Composable
fun FinanceAssistantSheet(
    state: AssistantUiState,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit,
    /** Save, cancel, review and account choice act on one card, named by its draft id. */
    onConfirm: (String) -> Unit,
    onCancel: (String) -> Unit,
    onClear: () -> Unit,
    onOpenRuntime: () -> Unit,
    currencyCode: String = "",
    accounts: List<FinancialAccount> = emptyList(),
    onPhoto: (Uri) -> Unit = {},
    onReview: (AssistantEntryDraft) -> Unit = {},
    onDraftAccount: (draftId: String, accountId: String) -> Unit = { _, _ -> },
    onEditSaved: (SavedRecordRef) -> Unit = {},
    /** Puts back what an assistant change did, named by the chat message that reported it. */
    onUndo: (String) -> Unit = {},
    /** The ledger as it is now; saved-entry cards read their record from it. */
    ledger: FinanceState? = null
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
                if (state.settings.showTechnicalDetails) ContextRing(state.telemetry.estimatedContextTokens, state.telemetry.contextLimit) { showDetails = true }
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

            if (showDetails) TelemetryDialog(state) { showDetails = false }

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
                    val savedRef = message.saved
                    val undo = message.undo
                    if (savedRef != null && ledger != null) {
                        SavedEntryCard(savedRef, ledger, currencyCode, state.busy) { onEditSaved(savedRef) }
                        if (undo != null) UndoLine(undo.undone, state.busy) { onUndo(message.id) }
                        return@items
                    }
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
                        }
                    }
                    if (undo != null) UndoLine(undo.undone, state.busy) { onUndo(message.id) }
                }
                items(state.entryDrafts, key = { "draft-${it.id}" }) { draft ->
                    val change = draft.change
                    if (change != null) {
                        ChangeCard(draft, change, currencyCode, state.busy, onSave = { onConfirm(draft.id) }, onCancel = { onCancel(draft.id) })
                        return@items
                    }
                    EntryDraftCard(
                        draft, currencyCode, accounts, state.busy,
                        onSave = { onConfirm(draft.id) }, onReview = { onReview(draft) }, onCancel = { onCancel(draft.id) },
                        onAccount = { onDraftAccount(draft.id, it) }
                    )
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

/** Undo for an assistant change, kept until the chat is cleared. */
@Composable
private fun UndoLine(undone: Boolean, busy: Boolean, onUndo: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        TextButton(onClick = onUndo, enabled = !undone && !busy) {
            Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(18.dp))
            Text(if (undone) "  Undone" else "  Undo")
        }
    }
}

/**
 * A change to the ledger the assistant prepared: an edit, a delete, or a new record of a kind
 * without its own entry card. It shows each field as it is and as it will be; nothing changes
 * until the user taps the button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChangeCard(
    draft: AssistantEntryDraft,
    change: com.venusta.app.AssistantRecordChange,
    @Suppress("UNUSED_PARAMETER") currencyCode: String,
    busy: Boolean,
    onSave: () -> Unit,
    onCancel: () -> Unit
) {
    val delete = change.action == com.venusta.app.AssistantChangeAction.DELETE
    val edge = if (delete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).border(1.dp, edge.copy(alpha = .4f), RoundedCornerShape(24.dp))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    when (change.action) {
                        com.venusta.app.AssistantChangeAction.DELETE -> Icons.Default.Delete
                        com.venusta.app.AssistantChangeAction.EDIT -> Icons.Default.Edit
                        com.venusta.app.AssistantChangeAction.ADD -> Icons.Default.EditNote
                    },
                    null, tint = if (delete) edge else LocalContentColor.current
                )
                Text("  " + change.title, Modifier.weight(1f), fontWeight = FontWeight.Bold)
            }
            Text(change.subject, style = MaterialTheme.typography.bodyMedium)
            change.rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(row.label, Modifier.width(96.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Column(Modifier.weight(1f)) {
                        when {
                            row.before != null && row.after != null -> {
                                Text(row.before, style = MaterialTheme.typography.bodySmall, color = VenustaVisuals.accents.muted, textDecoration = TextDecoration.LineThrough)
                                Text(row.after, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            }
                            row.after != null -> Text(row.after, style = MaterialTheme.typography.bodyMedium)
                            else -> Text(row.before.orEmpty(), style = MaterialTheme.typography.bodyMedium, textDecoration = if (delete) TextDecoration.LineThrough else null)
                        }
                    }
                }
            }
            if (draft.warnings.isNotEmpty()) {
                Text("Check first", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                draft.warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (delete) Button(
                    onClick = onSave, enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
                ) { Text("Delete") }
                else GradientButton(if (change.action == com.venusta.app.AssistantChangeAction.ADD) "Save" else "Save change", onClick = onSave, enabled = !busy)
                TextButton(onClick = onCancel, enabled = !busy) { Text("Cancel") }
            }
            Text("You can undo this from the chat.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    when (draft.kind) {
                        AssistantEntryKind.LOAN -> if (loan?.direction == LoanDirection.BORROWED) "  New loan · you borrowed" else "  New loan · you lent"
                        AssistantEntryKind.LOAN_PAYMENT -> if (draft.loanPayment?.direction == LoanDirection.BORROWED) "  Loan payment · you pay back" else "  Loan payment · paid back to you"
                        AssistantEntryKind.INVESTMENT -> if (draft.investment?.investmentId == null) "  New investment" else "  Money into an investment"
                        AssistantEntryKind.TRANSFER -> "  Transfer between your accounts"
                        AssistantEntryKind.INCOME -> "  New income"
                        AssistantEntryKind.EXPENSE -> "  New expense"
                        AssistantEntryKind.CHANGE -> "  " + (draft.change?.title ?: "Change")
                        AssistantEntryKind.SETTING -> "  Setting"
                    },
                    Modifier.weight(1f), fontWeight = FontWeight.Bold
                )
                Text(
                    money(draft.amountMinor, currencyCode),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    // A loan is debt, not earnings, so it never shows in the income colour.
                    color = if (draft.kind == AssistantEntryKind.INCOME) IncomeGreen else MaterialTheme.colorScheme.onSurface
                )
            }
            if (draft.note.isNotBlank()) Text(draft.note.lineSequence().first(), style = MaterialTheme.typography.bodyMedium)
            when (draft.kind) {
                AssistantEntryKind.LOAN -> draft.loan?.let { loan ->
                    DetailRow(if (loan.direction == LoanDirection.BORROWED) "From" else "To", loan.counterparty)
                    DetailRow("Repay by", loan.dueDate.toString())
                    DetailRow("Plan", "One repayment, no interest")
                }
                AssistantEntryKind.LOAN_PAYMENT -> draft.loanPayment?.let { DetailRow("Loan with", it.counterparty) }
                AssistantEntryKind.INVESTMENT -> draft.investment?.let { DetailRow("Investment", it.name) }
                AssistantEntryKind.TRANSFER -> Unit // "To" follows the From account below.
                else -> DetailRow("Category", draft.category)
            }
            DetailRow("Date", draft.date.toString())
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (draft.kind == AssistantEntryKind.TRANSFER) "From" else "Account", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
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
            if (draft.kind == AssistantEntryKind.TRANSFER) DetailRow("To", draft.toAccountName)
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

/** How full the model's context is, as a ring. Tapping it opens the full telemetry. */
@Composable
private fun ContextRing(used: Int, limit: Int, onClick: () -> Unit) {
    val fraction = if (limit > 0) (used.toFloat() / limit).coerceIn(0f, 1f) else 0f
    val accents = VenustaVisuals.accents
    val track = accents.glassEdge
    // Calm while there is room; amber, then red, as the conversation nears the limit.
    val colors = when {
        fraction >= .9f -> listOf(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error)
        fraction >= .7f -> listOf(Color(0xFFF5B841), Color(0xFFF08A3C))
        else -> listOf(accents.gradientStart, accents.gradientEnd)
    }
    val percent = (fraction * 100).toInt()
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Show telemetry", onClick = onClick)
            .semantics { contentDescription = "Context $percent percent used. Show telemetry" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(30.dp)) {
            val stroke = 3.5.dp.toPx()
            val inset = stroke / 2
            val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
            val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            if (fraction > 0f) drawArc(
                Brush.sweepGradient(colors + colors.first()), -90f, 360f * fraction.coerceAtLeast(.02f), false, topLeft, arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Text("$percent", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Everything the session measured, in one place: context, tokens, speed and the last steps. */
@Composable
private fun TelemetryDialog(state: AssistantUiState, onDismiss: () -> Unit) {
    val t = state.telemetry
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Session telemetry") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DetailRow("Model", t.modelName)
                DetailRow("Runs on", t.backend)
                DetailRow("Context in use", "${t.estimatedContextTokens} / ${t.contextLimit} tokens")
                HorizontalDivider()
                DetailRow("Requests", "${t.requestCount}")
                DetailRow("Tool calls", "${t.toolCallCount}")
                DetailRow("Prompt processed", "${t.promptTokensProcessed} tokens")
                DetailRow("Cached prompt", "${t.cachedPromptTokens} tokens")
                DetailRow("Output generated", "${t.outputTokensGenerated} tokens")
                DetailRow("Session total", "${t.totalTokensUsed} tokens")
                DetailRow("Lifetime total", "${state.lifetimeTelemetry.totalTokens} tokens")
                if (t.requestCount > 0) {
                    HorizontalDivider()
                    DetailRow("Last reply", "${t.lastGenerationMilliseconds} ms")
                    DetailRow("First word after", "${t.lastTimeToFirstTokenMilliseconds} ms")
                    DetailRow("Speed", String.format(java.util.Locale.ROOT, "%.1f tokens/s", t.lastTokensPerSecond))
                }
                if (t.trace.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Steps, newest last", style = MaterialTheme.typography.labelLarge)
                    t.trace.takeLast(12).forEach { event ->
                        Text("${event.label}: ${event.detail}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    )
}

/** A saved entry, shown from the ledger as it is now, with Edit opening the normal editor. */
@Composable
private fun SavedEntryCard(ref: SavedRecordRef, ledger: FinanceState, currencyCode: String, busy: Boolean, onEdit: () -> Unit) {
    val view = remember(ref, ledger) { savedEntryView(ref, ledger) }
    val lines = remember(view) { view?.compactLines() }
    Row(
        Modifier.widthIn(max = 360.dp).fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.CheckCircle, "Saved", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (view == null || lines == null) {
                Text("Saved entry removed", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("It is no longer in your ledger.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(lines.first, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        money(view.amountMinor, currencyCode), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                        color = if (view.income) IncomeGreen else MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(lines.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (view != null) IconButton(onClick = onEdit, enabled = !busy, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.Edit, "Edit saved entry", Modifier.size(18.dp), tint = VenustaVisuals.accents.muted)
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
