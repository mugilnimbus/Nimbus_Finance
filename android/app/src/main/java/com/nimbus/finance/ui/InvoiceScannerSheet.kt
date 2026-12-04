package com.nimbus.finance.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import com.nimbus.finance.*
import com.nimbus.finance.data.EntryAttachment
import com.nimbus.finance.data.FinancialAccount
import com.nimbus.finance.data.DEFAULT_BANK_ACCOUNT_ID
import com.nimbus.finance.data.InvoiceScanMode
import com.nimbus.finance.data.TransactionType
import com.nimbus.finance.ui.theme.IncomeGreen
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoiceScannerSheet(
    currencyCode: String,
    categories: List<String>,
    history: List<CategoryHistoryExample>,
    accounts: List<FinancialAccount>,
    scanMode: InvoiceScanMode,
    onDismiss: () -> Unit,
    onSave: (merchant: String, date: LocalDate, account: String, lines: List<InvoiceLineCandidate>, attachment: EntryAttachment?, type: TransactionType, scanNote: String, minuteOfDay: Int?, paymentMethod: String) -> Int,
    /** Called with the number of saved entries and a warning the user must still see, such as a failed attachment. */
    onSaved: (Int, String?) -> Unit,
    incomeCategories: List<String> = emptyList(),
    /** An invoice the assistant already read; the sheet opens on its review. */
    initialUri: Uri? = null,
    initialAnalysis: InvoiceAnalysis? = null,
    initialAccount: String? = null
) {
    val draft = rememberEntryDraft(if (initialAnalysis != null) "assistant-invoice" else "invoice")
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scanner = remember(context) { OnDeviceInvoiceScanner(context.applicationContext) }
    val runtimeAvailable = remember { AiRuntimeClient(context.applicationContext).isInstalled() }
    var sourceUri by draft.remember("sourceUri") { mutableStateOf<Uri?>(null) }
    var cameraUri by draft.remember("cameraUri") { mutableStateOf<Uri?>(null) }
    var analysis by draft.remember("analysis") { mutableStateOf<InvoiceAnalysis?>(null) }
    var account by draft.remember("account") { mutableStateOf(initialAccount ?: accounts.firstOrNull { it.active }?.id ?: DEFAULT_BANK_ACCOUNT_ID) }
    LaunchedEffect(initialAnalysis) {
        if (initialAnalysis != null) { analysis = initialAnalysis; sourceUri = initialUri }
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attachmentWarning by draft.remember("attachmentWarning") { mutableStateOf<String?>(null) }
    var scanNote by draft.remember("scanNote") { mutableStateOf("") }
    var progress by remember { mutableStateOf(InvoiceScanProgress(InvoiceScanStage.PREPARING, "Waiting to start")) }

    fun scan(uri: Uri) {
        draft.forgetFields("review:")
        sourceUri = uri
        busy = true
        error = null
        analysis = null
        scope.launch {
            scanner.scan(uri, categories, history, scanMode, scanNote, currencyCode = currencyCode) { progress = it }
                .onSuccess { analysis = it }
                .onFailure { error = it.message ?: "This invoice could not be read" }
            busy = false
        }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = cameraUri
        if (captured && uri != null) scan(uri) else if (captured) error = "The camera image could not be opened"
    }
    fun openCamera() {
        runCatching { createInvoiceCaptureUri(context) }
            .onSuccess { uri -> cameraUri = uri; camera.launch(uri) }
            .onFailure { error = it.message ?: "The camera could not be opened" }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera() else error = "Camera permission is required to take an invoice photo. You can still choose an existing image."
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scan(uri)
    }

    ProtectedEntrySheet {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.96f).navigationBarsPadding().imePadding().padding(horizontal = 18.dp)) {
            EntryEditorHeader("Scan invoice", draft, false, onDismiss, enabled = !busy)
            when {
                busy -> InvoiceProgressTimeline(progress, scanMode, Modifier.fillMaxWidth().weight(1f))
                analysis == null -> InvoiceSourceChooser(
                    modelAvailable = runtimeAvailable,
                    scanMode = scanMode,
                    error = error,
                    scanNote = scanNote,
                    onScanNote = { scanNote = it.take(1_500) },
                    onCamera = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
                        else cameraPermission.launch(Manifest.permission.CAMERA)
                    },
                    onGallery = { gallery.launch(arrayOf("image/*", "application/pdf")) }
                )
                else -> {
                    val current = analysis!!
                    InvoiceReview(
                        draft = draft,
                        analysis = current,
                        currencyCode = currencyCode,
                        categories = if (current.suggestedRecordType == ScannedRecordType.INCOME && incomeCategories.isNotEmpty()) incomeCategories else categories,
                        accounts = accounts,
                        account = account,
                        attachmentWarning = attachmentWarning,
                        onAccount = { account = it },
                        onAnalysis = { changed ->
                            // Lines keep only categories of the chosen record type.
                            val typeChanged = changed.suggestedRecordType != current.suggestedRecordType &&
                                ScannedRecordType.INCOME in setOf(changed.suggestedRecordType, current.suggestedRecordType)
                            analysis = if (!typeChanged) changed else {
                                val allowed = if (changed.suggestedRecordType == ScannedRecordType.INCOME && incomeCategories.isNotEmpty()) incomeCategories else categories
                                val fallback = allowed.firstOrNull { it.equals("Other", true) } ?: allowed.first()
                                changed.copy(lines = changed.lines.map { line ->
                                    if (allowed.any { it.equals(line.category, true) }) line
                                    else line.copy(category = fallback, confidence = 0f, categoryReason = "Choose a category for this record type", source = CategorySuggestionSource.USER_REVIEW)
                                })
                            }
                        },
                        onRescan = { analysis = null; sourceUri = null; error = null },
                        modifier = Modifier.weight(1f)
                    )
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = current.balancesExactly && current.lines.isNotEmpty() && current.lines.all { it.amountMinor > 0 && it.category.isNotBlank() } &&
                            current.suggestedRecordType in setOf(ScannedRecordType.EXPENSE, ScannedRecordType.INCOME),
                        onClick = {
                            // A second tap before the screen changes must not save the invoice twice.
                            if (busy) return@Button
                            val uri = sourceUri
                            busy = true
                            scope.launch {
                                var warning: String? = null
                                val attachment = if (uri == null) null else readAttachment(context, uri)
                                    .onFailure { warning = "Saved, but the image was not attached: ${it.message}" }
                                    .getOrNull()
                                val type = if (current.suggestedRecordType == ScannedRecordType.INCOME) TransactionType.INCOME else TransactionType.EXPENSE
                                val count = onSave(current.merchant, current.date, account, current.lines, attachment, type, scanNote, current.transactionMinuteOfDay, current.paymentMethod)
                                busy = false
                                if (count > 0) { draft.clear(); onSaved(count, warning) } else error = "The reviewed invoice could not be saved"
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(54.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (current.suggestedRecordType in setOf(ScannedRecordType.EXPENSE, ScannedRecordType.INCOME)) "Save one itemized ${current.suggestedRecordType.label.lowercase()}" else "Choose Expense or Income to save")
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun InvoiceProgressTimeline(progress: InvoiceScanProgress, mode: InvoiceScanMode, modifier: Modifier = Modifier) {
    val stages = if (mode == InvoiceScanMode.LOCAL_VISION_AI && progress.fallbackMessage == null) listOf(
        InvoiceScanStage.PREPARING, InvoiceScanStage.CONNECTING_AI, InvoiceScanStage.AI_READING,
        InvoiceScanStage.PARSING, InvoiceScanStage.CATEGORISING, InvoiceScanStage.VALIDATING, InvoiceScanStage.READY
    ) else listOf(
        InvoiceScanStage.PREPARING, InvoiceScanStage.READING_IMAGE, InvoiceScanStage.IMPROVING_OCR,
        InvoiceScanStage.PARSING, InvoiceScanStage.CATEGORISING, InvoiceScanStage.VALIDATING, InvoiceScanStage.READY
    )
    LazyColumn(modifier, contentPadding = PaddingValues(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(progress.stage.title, fontWeight = FontWeight.Bold)
                        Text(progress.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { ((stages.indexOf(progress.stage).coerceAtLeast(0) + .35f) / stages.size).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        progress.fallbackMessage?.let { fallback -> item { Text(fallback, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall) } }
        items(stages) { stage ->
            val complete = stage in progress.completed || progress.stage == InvoiceScanStage.READY
            val active = progress.stage == stage
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    when { complete -> Icons.Default.CheckCircle; active -> Icons.Default.RadioButtonChecked; else -> Icons.Default.RadioButtonUnchecked },
                    null,
                    tint = if (complete || active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.width(12.dp))
                Text(stage.title, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active || complete) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text("The invoice stays on this phone. Nothing is added to your ledger until you review and save it.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.InvoiceSourceChooser(
    modelAvailable: Boolean,
    scanMode: InvoiceScanMode,
    error: String?,
    scanNote: String,
    onScanNote: (String) -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit
) {
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Security, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Processed only on this phone", fontWeight = FontWeight.Bold)
                    Text(
                        if (scanMode == InvoiceScanMode.LOCAL_VISION_AI && modelAvailable) "Your active local vision model reads this image, then Nimbus validates every item and category before review."
                        else if (scanMode == InvoiceScanMode.LOCAL_VISION_AI) "Direct vision is selected, but AI Runtime is not installed. Change the reading method in Settings or install Runtime 2.1."
                        else if (modelAvailable) "Two OCR passes read the invoice; the separate AI Runtime prefers existing categories and may show one review-only proposal."
                        else "Bundled OCR and safe matching are ready. The optional Nimbus AI Runtime can be installed separately.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        ActionTile("Take invoice photo", "Use a bright, flat image with the complete total visible", Icons.Default.PhotoCamera, onCamera)
        OutlinedTextField(
            value = scanNote,
            onValueChange = onScanNote,
            label = { Text("Note for this scan (optional)") },
            placeholder = { Text("Example: This is a yearly software renewal paid for work") },
            supportingText = { Text("Sent only to the local AI as context and saved with the payment. Printed amounts still control the total.") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
        ActionTile("Choose invoice image or PDF", "Open a photo or the first three pages of a PDF", Icons.Default.PhotoLibrary, onGallery)
        AppCard(Modifier.fillMaxWidth()) {
            Text("Review rule", fontWeight = FontWeight.Bold)
            Text("Existing categories are preferred. The local model may suggest one new category only when none fits, but you must accept it. It can also suggest the record type; loans, subscriptions, and transfers must use their dedicated setup because their accounting is different.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun InvoiceReview(
    draft: com.nimbus.finance.EntryDraft,
    analysis: InvoiceAnalysis,
    currencyCode: String,
    categories: List<String>,
    accounts: List<FinancialAccount>,
    account: String,
    attachmentWarning: String?,
    onAccount: (String) -> Unit,
    onAnalysis: (InvoiceAnalysis) -> Unit,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier
) {
    var timeText by draft.remember("review:time") {
        mutableStateOf(analysis.transactionMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty())
    }
    LazyColumn(modifier, contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AppCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    analysis.merchant, { onAnalysis(analysis.copy(merchant = it.take(100))) },
                    label = { Text("Merchant") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                DateSelector("Invoice date", analysis.date, { onAnalysis(analysis.copy(date = it)) })
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = timeText,
                        onValueChange = { value ->
                            timeText = value.take(5)
                            // An unreadable time is left out rather than silently keeping the old time.
                            onAnalysis(analysis.copy(transactionMinuteOfDay = if (value.isBlank()) null else InvoiceIntelligence.parseTimeMinute(value)))
                        },
                        label = { Text("Time") },
                        placeholder = { Text("14:32") },
                        supportingText = { Text(if (timeText.isNotBlank() && InvoiceIntelligence.parseTimeMinute(timeText) == null) "Use HH:MM, or it is left out" else "Optional") },
                        isError = timeText.isNotBlank() && InvoiceIntelligence.parseTimeMinute(timeText) == null,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = analysis.paymentMethod,
                        onValueChange = { onAnalysis(analysis.copy(paymentMethod = it.take(80))) },
                        label = { Text("Payment method") },
                        placeholder = { Text("Card / cash") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("Paid from", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(accounts.filter { it.active || it.id == account }, key = { it.id }) { item ->
                        FilterChip(selected = account == item.id, onClick = { onAccount(item.id) }, label = { Text(item.name) })
                    }
                }
            }
        }
        item {
            AppCard(Modifier.fillMaxWidth()) {
                Text("What kind of record is this?", fontWeight = FontWeight.Bold)
                Text(
                    "Local AI suggestion: ${analysis.suggestedRecordType.label} • ${(analysis.recordTypeConfidence * 100).toInt()}% • ${analysis.recordTypeReason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ScannedRecordType.entries) { type ->
                        FilterChip(
                            selected = analysis.suggestedRecordType == type,
                            onClick = { onAnalysis(analysis.copy(suggestedRecordType = type, recordTypeConfidence = 1f, recordTypeReason = "Confirmed during review")) },
                            label = { Text(type.label) }
                        )
                    }
                }
                if (analysis.suggestedRecordType !in setOf(ScannedRecordType.EXPENSE, ScannedRecordType.INCOME)) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "This cannot be posted as a normal payment. Use its dedicated Add flow so debt, recurrence, or both sides of a transfer are calculated correctly.",
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Review recognised items", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("All items stay inside one payment. Review categories and explicitly accept any new-category suggestion.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = onRescan) { Text("Scan again") }
            }
        }
        items(analysis.lines, key = { it.id }) { line ->
            InvoiceLineEditor(
                draft = draft,
                line = line,
                currencyCode = currencyCode,
                categories = categories,
                onChange = { changed ->
                    onAnalysis(analysis.copy(lines = analysis.lines.map { if (it.id == line.id) changed else it }))
                },
                onDelete = { onAnalysis(analysis.copy(lines = analysis.lines.filterNot { it.id == line.id })) }
            )
        }
        item {
            val difference = (analysis.totalMinor - analysis.allocatedMinor).coerceAtLeast(0)
            OutlinedButton(
                onClick = {
                    val fallback = categories.firstOrNull { it.equals("Other", true) } ?: categories.first()
                    onAnalysis(analysis.copy(lines = analysis.lines + InvoiceLineCandidate(
                        description = "Missing invoice item",
                        amountMinor = difference,
                        category = fallback,
                        confidence = 0f,
                        categoryReason = "Added for manual review",
                        source = CategorySuggestionSource.USER_REVIEW
                    )))
                },
                modifier = Modifier.fillMaxWidth()
            ) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Add missing item") }
        }
        item {
            var totalText by draft.remember("review:total") { mutableStateOf("%.2f".format(analysis.totalMinor / 100.0)) }
            AppCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    totalText,
                    {
                        totalText = it
                        onAnalysis(analysis.copy(totalMinor = InvoiceIntelligence.parseAmountMinor(it)?.coerceAtLeast(0) ?: 0))
                    },
                    label = { Text("Printed invoice total") }, prefix = { Text("$currencyCode ") },
                    supportingText = { Text("Correct this if OCR read the printed total incorrectly") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Reviewed items", fontWeight = FontWeight.SemiBold)
                    Text(money(analysis.allocatedMinor, currencyCode), fontWeight = FontWeight.Bold)
                }
                val difference = analysis.totalMinor - analysis.allocatedMinor
                Text(
                    if (difference == 0L) "Balanced exactly. Ready to save." else "Difference: ${money(kotlin.math.abs(difference), currencyCode)}. Edit the item amounts until they equal the invoice total.",
                    color = if (difference == 0L) IncomeGreen else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (analysis.warnings.isNotEmpty() || attachmentWarning != null) item {
            AppCard(Modifier.fillMaxWidth()) {
                Text("Found while reading the invoice", fontWeight = FontWeight.Bold)
                Text("These notes come from the scan. The balance line above shows the current state.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                analysis.warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                attachmentWarning?.let { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InvoiceLineEditor(
    draft: com.nimbus.finance.EntryDraft,
    line: InvoiceLineCandidate,
    currencyCode: String,
    categories: List<String>,
    onChange: (InvoiceLineCandidate) -> Unit,
    onDelete: () -> Unit
) {
    var categoryMenu by remember { mutableStateOf(false) }
    var amountText by draft.remember("review:line:${line.id}") { mutableStateOf("%.2f".format(line.amountMinor / 100.0)) }
    AppCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            OutlinedTextField(
                line.description, { onChange(line.copy(description = it.take(160), source = CategorySuggestionSource.USER_REVIEW)) },
                label = { Text("Item") }, modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDelete) { Icon(Icons.Default.DeleteOutline, "Remove item") }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            OutlinedTextField(
                amountText,
                {
                    amountText = it
                    val value = InvoiceIntelligence.parseAmountMinor(it)?.takeIf { parsed -> parsed > 0 } ?: 0
                    onChange(line.copy(amountMinor = value, source = CategorySuggestionSource.USER_REVIEW))
                },
                label = { Text("Amount") }, prefix = { Text("$currencyCode ") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                modifier = Modifier.weight(1f)
            )
            ExposedDropdownMenuBox(expanded = categoryMenu, onExpandedChange = { categoryMenu = it }, modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    line.category, {}, readOnly = true, label = { Text("Category") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(categoryMenu) },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                    categories.forEach { category -> DropdownMenuItem(text = { Text(category) }, onClick = {
                        categoryMenu = false
                        onChange(line.copy(category = category, confidence = 1f, categoryReason = "Confirmed during review", source = CategorySuggestionSource.USER_REVIEW))
                    }) }
                }
            }
        }
        Text(
            "${if (line.source == CategorySuggestionSource.ON_DEVICE_LLM) "Local model" else "Private matcher"} • ${(line.confidence * 100).toInt()}% • ${line.categoryReason}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        line.suggestedNewCategory?.let { suggestion ->
            Spacer(Modifier.height(6.dp))
            AssistChip(
                onClick = { onChange(line.copy(category = suggestion, suggestedNewCategory = null, confidence = 1f, categoryReason = "New category accepted during review", source = CategorySuggestionSource.USER_REVIEW)) },
                label = { Text("Use new category: $suggestion") },
                leadingIcon = { Icon(Icons.Default.Add, null) }
            )
        }
    }
}

internal fun createInvoiceCaptureUri(context: android.content.Context): Uri {
    val directory = File(context.cacheDir, "invoice_captures").apply { mkdirs() }
    val file = File.createTempFile("invoice-", ".jpg", directory)
    return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}
