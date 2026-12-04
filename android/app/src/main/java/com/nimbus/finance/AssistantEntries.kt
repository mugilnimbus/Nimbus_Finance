package com.nimbus.finance

import android.net.Uri
import com.nimbus.finance.data.TransactionType
import java.time.LocalDate
import java.util.UUID

/** Where an assistant entry came from. */
enum class AssistantEntrySource { CHAT, PHOTO }

/**
 * A ledger entry the assistant prepared. Nothing is saved until the user taps Save on the card.
 * Finance builds every value here; the model only names them, and Finance checks each one.
 */
data class AssistantEntryDraft(
    val id: String = UUID.randomUUID().toString(),
    val source: AssistantEntrySource,
    val type: TransactionType,
    val amountMinor: Long,
    val category: String,
    val accountId: String,
    val accountName: String,
    val date: LocalDate,
    val note: String,
    val paymentMethod: String = "",
    val minuteOfDay: Int? = null,
    val lines: List<InvoiceLineCandidate> = emptyList(),
    val imageUri: Uri? = null,
    val warnings: List<String> = emptyList(),
    /** Two independent reads (vision model and OCR) found the same total. */
    val totalCrossChecked: Boolean = false,
    val analysis: InvoiceAnalysis? = null
) {
    /**
     * One tap saves only a clean entry; anything Finance is unsure about needs the full review screen.
     * A photo also needs two independent reads (vision model and OCR) that found the same total.
     */
    val canSaveDirectly: Boolean get() = warnings.isEmpty() && amountMinor > 0 && accountId.isNotBlank() &&
        (lines.isEmpty() || lines.sumOf { it.amountMinor } == amountMinor) &&
        (source != AssistantEntrySource.PHOTO || totalCrossChecked)
}

/** Plain words a small model uses for the entry type. */
internal fun entryTypeFrom(word: String): TransactionType? = when (word.trim().uppercase()) {
    "EXPENSE", "EXPENSES", "SPENT", "SPENDING", "SPEND", "PAYMENT", "PURCHASE", "ECONOMIC_EXPENSE" -> TransactionType.EXPENSE
    "INCOME", "EARNED", "EARNING", "EARNINGS", "RECEIVED", "SALARY", "ECONOMIC_INCOME" -> TransactionType.INCOME
    else -> null
}

/** A deterministic reply for a prepared entry, so the chat never claims it was saved. */
internal fun entryReadyMessage(draft: AssistantEntryDraft, money: (Long) -> String): String = buildString {
    append(if (draft.type == TransactionType.INCOME) "Ready to add income of " else "Ready to add an expense of ")
    append(money(draft.amountMinor))
    if (draft.source == AssistantEntrySource.PHOTO) append(" from ").append(draft.note.lineSequence().first())
    append(". Check the card and tap Save; nothing is saved yet.")
}
