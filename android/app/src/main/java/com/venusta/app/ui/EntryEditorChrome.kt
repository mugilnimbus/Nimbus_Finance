package com.venusta.app.ui

import androidx.compose.runtime.getValue

import androidx.compose.material3.BottomSheetDefaults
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
import com.venusta.app.EntryDraft
import com.venusta.app.EntryDraftKey
import com.venusta.app.EntryDraftStore

internal val LocalEntryDraftStore = staticCompositionLocalOf<EntryDraftStore> {
    error("Entry editors require the Finance draft store")
}

@Composable
internal fun rememberEntryDraft(form: String, recordId: String? = null, parentId: String? = null): EntryDraft =
    LocalEntryDraftStore.current.open(EntryDraftKey(form, recordId, parentId))

/**
 * An editor sheet. Swipe down, Back and the close button all close it the same way:
 * the draft stays, so nothing typed is lost, and only Save or Clear removes it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProtectedEntrySheet(onDismiss: () -> Unit, locked: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    // While [locked] (a scan is running), swipe and Back leave the sheet open.
    val isLocked by androidx.compose.runtime.rememberUpdatedState(locked)
    ModalBottomSheet(
        onDismissRequest = { if (!isLocked) onDismiss() },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != androidx.compose.material3.SheetValue.Hidden || !isLocked }
        ),
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = com.venusta.app.ui.theme.VenustaVisuals.accents.background
    ) {
        // The same aurora as the main screens, so an editor feels like part of the app.
        Box {
            AuroraBackground(Modifier.matchParentSize())
            Column(content = content)
        }
    }
}

@Composable
internal fun EntryEditorHeader(title: String, draft: EntryDraft, editing: Boolean, onClose: () -> Unit, enabled: Boolean = true) {
    // One tap clears; Undo stays for a few seconds instead of a confirmation dialog.
    var cleared by remember { mutableStateOf<EntryDraft?>(null) }
    LaunchedEffect(cleared) { if (cleared != null) { kotlinx.coroutines.delay(5_000); cleared = null } }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, modifier = Modifier.weight(1f))
        val undo = cleared
        if (undo != null) TextButton(onClick = { undo.restore(); cleared = null }, enabled = enabled) { Text("Undo") }
        else TextButton(onClick = { cleared = draft; draft.clear() }, enabled = enabled) { Text(if (editing) "Reset" else "Clear") }
        IconButton(onClick = onClose, enabled = enabled) { Icon(Icons.Default.Close, "Close and keep draft") }
    }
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
