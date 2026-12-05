package com.venusta.app

import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class EntryDraftStoreTest {
    @Test fun closingAndReopeningRetainsRawInputAndSelections() {
        val store = EntryDraftStore()
        val key = EntryDraftKey("transaction")
        val first = store.open(key)
        first.remember("amount") { mutableStateOf("") }.value = "12."
        first.remember("note") { mutableStateOf("") }.value = "Unfinished expense"
        first.remember("date") { mutableStateOf(LocalDate.of(2026, 9, 4)) }
        val reopened = store.open(key)
        assertSame(first, reopened)
        assertEquals("12.", reopened.remember("amount") { mutableStateOf("0") }.value)
        assertEquals("Unfinished expense", reopened.remember("note") { mutableStateOf("") }.value)
        assertEquals(LocalDate.of(2026, 9, 4), reopened.remember("date") { mutableStateOf(LocalDate.MIN) }.value)
    }

    @Test fun draftsAreIsolatedByFormRecordAndParent() {
        val store = EntryDraftStore()
        val keys = listOf(EntryDraftKey("transaction"), EntryDraftKey("transfer"),
            EntryDraftKey("transaction", "record-1"), EntryDraftKey("transaction", "record-2"),
            EntryDraftKey("shared-entry", parentId = "group-1"), EntryDraftKey("shared-entry", parentId = "group-2"),
            EntryDraftKey("transaction", parentId = "trip-1"), EntryDraftKey("transaction", parentId = "trip-2"))
        keys.forEachIndexed { index, key -> store.open(key).remember("note") { mutableStateOf(index.toString()) } }
        keys.forEachIndexed { index, key -> assertEquals(index.toString(), store.open(key).remember("note") { mutableStateOf("") }.value) }
    }

    @Test fun clearRestoresDefaultsWithoutClearingOtherDrafts() {
        val store = EntryDraftStore()
        val key = EntryDraftKey("loan")
        val first = store.open(key)
        val other = store.open(EntryDraftKey("schedule"))
        first.remember("amount") { mutableStateOf("99") }
        first.clear()
        val reset = store.open(key)
        assertNotSame(first, reset)
        assertEquals("", reset.remember("amount") { mutableStateOf("") }.value)
        assertSame(other, store.open(EntryDraftKey("schedule")))
        first.clear() // An old callback must not remove a replacement draft.
        assertSame(reset, store.open(key))
    }

    @Test fun successfulSaveDiscardsDraftButRejectedSaveKeepsIt() {
        val store = EntryDraftStore()
        val key = EntryDraftKey("transaction")
        val draft = store.open(key)
        assertThrows(IllegalArgumentException::class.java) { draft.save { require(false) } }
        assertSame(draft, store.open(key))
        var saved = false
        draft.save { saved = true }
        assertTrue(saved)
        assertNotSame(draft, store.open(key))
    }

    @Test fun accountOrDataReplacementClearsEveryDraft() {
        val store = EntryDraftStore()
        val keys = listOf(EntryDraftKey("transaction"), EntryDraftKey("invoice"), EntryDraftKey("shared-entry", parentId = "g"))
        val originals = keys.map(store::open)
        store.clearAll()
        keys.forEachIndexed { index, key -> assertNotSame(originals[index], store.open(key)) }
    }

    @Test fun rescanClearsReviewFieldsWithoutLosingScanNote() {
        val draft = EntryDraftStore().open(EntryDraftKey("invoice"))
        draft.remember("scanNote") { mutableStateOf("Lunch") }
        draft.remember("review:total") { mutableStateOf("12.") }
        draft.forgetFields("review:")
        assertEquals("Lunch", draft.remember("scanNote") { mutableStateOf("") }.value)
        assertEquals("24.00", draft.remember("review:total") { mutableStateOf("24.00") }.value)
    }

    @Test
    fun undoAfterClearBringsBackWhatWasTyped() {
        val store = EntryDraftStore()
        val key = EntryDraftKey("transaction")
        val draft = store.open(key)
        draft.remember("amount") { androidx.compose.runtime.mutableStateOf("12.40") }
        draft.clear()
        assertNotSame(draft, store.open(key))
        draft.restore()
        assertSame(draft, store.open(key))
        assertEquals("12.40", store.open(key).remember("amount") { androidx.compose.runtime.mutableStateOf("") }.value)
    }
}
