package com.venusta.app

import android.net.Uri
import com.venusta.app.data.LoanDirection
import com.venusta.app.data.TransactionType
import java.time.LocalDate
import java.util.UUID

/** Where an assistant entry came from. */
enum class AssistantEntrySource { CHAT, PHOTO }

/** Loan details on a draft. Borrowed or lent money is debt, never income or spending. */
data class AssistantLoanTerms(
    val direction: LoanDirection,
    val counterparty: String,
    /** The single repayment date; the user can change the plan later under Loans. */
    val dueDate: LocalDate
)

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
    val analysis: InvoiceAnalysis? = null,
    /** Set for a loan card; then type only says which way the cash moves. */
    val loan: AssistantLoanTerms? = null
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
    val loan = draft.loan
    when {
        loan?.direction == LoanDirection.BORROWED -> append("Ready to add a loan: you borrowed ").append(money(draft.amountMinor)).append(" from ").append(loan.counterparty).append(", due ").append(loan.dueDate)
        loan != null -> append("Ready to add a loan: you lent ").append(money(draft.amountMinor)).append(" to ").append(loan.counterparty).append(", due ").append(loan.dueDate)
        draft.type == TransactionType.INCOME -> append("Ready to add income of ").append(money(draft.amountMinor))
        else -> append("Ready to add an expense of ").append(money(draft.amountMinor))
    }
    if (draft.source == AssistantEntrySource.PHOTO) append(" from ").append(draft.note.lineSequence().first())
    append(". Check the card and tap Save; nothing is saved yet.")
}

/** What a saved entry contains, in one line, so the chat shows exactly what went into the ledger. */
internal fun savedSummary(draft: AssistantEntryDraft, money: (Long) -> String): String = buildString {
    val loan = draft.loan
    when {
        loan?.direction == LoanDirection.BORROWED -> append("Saved a loan: you borrowed ").append(money(draft.amountMinor)).append(" from ").append(loan.counterparty)
            .append(" into ").append(draft.accountName).append(", due ").append(loan.dueDate).append(".")
        loan != null -> append("Saved a loan: you lent ").append(money(draft.amountMinor)).append(" to ").append(loan.counterparty)
            .append(" from ").append(draft.accountName).append(", due ").append(loan.dueDate).append(".")
        else -> append("Saved ").append(if (draft.type == TransactionType.INCOME) "income" else "expense").append(": ").append(money(draft.amountMinor))
            .append(" · ").append(draft.category).append(" · ").append(draft.accountName).append(" · ").append(draft.date).append(".")
    }
    append(" Tap Edit to change it.")
}
