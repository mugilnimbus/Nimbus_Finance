package com.venusta.app

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.MutableState

/** UI-only drafts: never ledger records, synchronized data, or saved-state Bundle contents. */
data class EntryDraftKey(val form: String, val recordId: String? = null, val parentId: String? = null)

class EntryDraftStore {
    private val drafts = mutableStateMapOf<EntryDraftKey, EntryDraft>()

    fun open(key: EntryDraftKey): EntryDraft = drafts.getOrPut(key) {
        EntryDraft(remove = { current -> if (drafts[key] === current) drafts.remove(key) }, restore = { old -> drafts[key] = old })
    }

    fun clearAll() = drafts.clear()
}

/** Owned by FinanceViewModel, so dismiss/reopen and activity recreation do not lose input. */
class EntryDraft internal constructor(private val remove: (EntryDraft) -> Unit, private val restore: (EntryDraft) -> Unit = {}) {
    private val fields = mutableMapOf<String, MutableState<*>>()

    // Each field name has one fixed state type within its form, including raw invalid input.
    @Suppress("UNCHECKED_CAST")
    fun <T> remember(name: String, initial: () -> MutableState<T>): MutableState<T> =
        fields.getOrPut(name, initial) as MutableState<T>

    fun clear() = remove(this)

    /** Undo for [clear]: this draft, with everything typed into it, becomes the open form again. */
    fun restore() = restore(this)

    fun forgetFields(prefix: String) {
        fields.keys.removeAll { it.startsWith(prefix) }
    }

    fun save(action: () -> Unit) {
        action() // A rejected/throwing domain save must not discard the draft.
        clear()
    }
}
