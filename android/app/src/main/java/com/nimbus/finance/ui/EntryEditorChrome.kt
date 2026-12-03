package com.nimbus.finance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nimbus.finance.EntryDraft
import com.nimbus.finance.EntryDraftKey
import com.nimbus.finance.EntryDraftStore

internal val LocalEntryDraftStore = staticCompositionLocalOf<EntryDraftStore> {
    error("Entry editors require the Finance draft store")
}

@Composable
internal fun rememberEntryDraft(form: String, recordId: String? = null, parentId: String? = null): EntryDraft =
    LocalEntryDraftStore.current.open(EntryDraftKey(form, recordId, parentId))

/** Only explicit Close/Save removes a form; scrim taps, Back and downward drags cannot. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProtectedEntrySheet(content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = {},
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden }
        ),
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
        dragHandle = null,
        content = content
    )
}

@Composable
internal fun EntryEditorHeader(title: String, draft: EntryDraft, editing: Boolean, onClose: () -> Unit, enabled: Boolean = true) {
    var confirmingReset by remember(draft) { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose, enabled = enabled) { Icon(Icons.Default.Close, "Close and keep draft") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Draft kept while app is running", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = { confirmingReset = true }, enabled = enabled) { Text(if (editing) "Reset" else "Clear all") }
        }
    }
    if (confirmingReset) AlertDialog(
        onDismissRequest = { confirmingReset = false },
        title = { Text(if (editing) "Reset changes?" else "Clear this draft?") },
        text = { Text(if (editing) "Restore this form to its saved values. No saved entry will be changed."
            else "Clear the information entered in this form and return to its defaults. Other drafts are kept.") },
        confirmButton = { TextButton(onClick = { confirmingReset = false; draft.clear() }) {
            Text(if (editing) "Reset" else "Clear all")
        } },
        dismissButton = { TextButton(onClick = { confirmingReset = false }) { Text("Keep editing") } }
    )
}

@Composable
internal fun EditorSheetContent(
    draft: EntryDraft,
    editing: Boolean,
    onDismiss: () -> Unit,
    title: String,
    actionLabel: String,
    actionEnabled: Boolean,
    onAction: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier.fillMaxWidth().fillMaxHeight(0.92f).navigationBarsPadding().imePadding().padding(horizontal = 20.dp)
    ) {
        EntryEditorHeader(title, draft, editing, onDismiss)
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
        HorizontalDivider()
        Spacer(Modifier.height(10.dp))
        Button(onClick = { draft.save(onAction) }, enabled = actionEnabled, modifier = Modifier.fillMaxWidth().height(54.dp)) {
            Text(actionLabel)
        }
        Spacer(Modifier.height(8.dp))
    }
}
