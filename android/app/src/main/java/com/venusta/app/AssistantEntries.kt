package com.venusta.app

import android.net.Uri
import com.venusta.app.data.FinanceState
import com.venusta.app.data.LoanDirection
import com.venusta.app.data.accountName
import com.venusta.app.data.TransactionType
import java.time.LocalDate
import java.util.UUID

/** Where an assistant entry came from. */
enum class AssistantEntrySource { CHAT, PHOTO }

/** What a prepared entry will become in the ledger. */
enum class AssistantEntryKind { EXPENSE, INCOME, TRANSFER, LOAN, LOAN_PAYMENT, INVESTMENT, CHANGE, SETTING }

/** A payment on an existing loan: paying back money borrowed, or receiving back money lent. */
data class AssistantLoanPaymentTerms(val loanId: String, val counterparty: String, val direction: LoanDirection)

/** Money put into an investment. A null [investmentId] creates a new investment named [name]. */
data class AssistantInvestmentTerms(val investmentId: String?, val name: String)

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
    val loan: AssistantLoanTerms? = null,
    /** Set for a transfer: the money goes from [accountId] to this account. */
    val toAccountId: String = "",
    val toAccountName: String = "",
    val loanPayment: AssistantLoanPaymentTerms? = null,
    val investment: AssistantInvestmentTerms? = null,
    /** An edit, a delete or another record kind, shown as a before → after card. */
    val change: AssistantRecordChange? = null,
    /** A basic app setting; it is applied at once, with Undo, and never shown as a card. */
    val setting: AssistantSettingChange? = null
) {
    val kind: AssistantEntryKind get() = when {
        change != null -> AssistantEntryKind.CHANGE
        setting != null -> AssistantEntryKind.SETTING
        loan != null -> AssistantEntryKind.LOAN
        loanPayment != null -> AssistantEntryKind.LOAN_PAYMENT
        investment != null -> AssistantEntryKind.INVESTMENT
        toAccountId.isNotBlank() -> AssistantEntryKind.TRANSFER
        type == TransactionType.INCOME -> AssistantEntryKind.INCOME
        else -> AssistantEntryKind.EXPENSE
    }

    /**
     * One tap saves only a clean entry; anything Finance is unsure about needs the full review screen.
     * A photo also needs two independent reads (vision model and OCR) that found the same total.
     */
    val canSaveDirectly: Boolean get() = if (change != null || setting != null) warnings.isEmpty() else warnings.isEmpty() && amountMinor > 0 && accountId.isNotBlank() && accountId != toAccountId &&
        (lines.isEmpty() || lines.sumOf { it.amountMinor } == amountMinor) &&
        (source != AssistantEntrySource.PHOTO || totalCrossChecked)
}

/** Plain words a small model uses for the entry type. */
internal fun entryTypeFrom(word: String): TransactionType? = when (word.trim().uppercase()) {
    "EXPENSE", "EXPENSES", "SPENT", "SPENDING", "SPEND", "PAYMENT", "PURCHASE", "ECONOMIC_EXPENSE" -> TransactionType.EXPENSE
    "INCOME", "EARNED", "EARNING", "EARNINGS", "RECEIVED", "SALARY", "ECONOMIC_INCOME" -> TransactionType.INCOME
    else -> null
}

/** One line on what a prepared or saved entry does, such as "a transfer of EUR 200.00 from Bank to Savings". */
internal fun entryDescription(draft: AssistantEntryDraft, money: (Long) -> String): String {
    val amount = money(draft.amountMinor)
    return when (draft.kind) {
        AssistantEntryKind.LOAN -> draft.loan!!.let { loan ->
            if (loan.direction == LoanDirection.BORROWED) "a loan: you borrowed $amount from ${loan.counterparty} into ${draft.accountName} on ${draft.date}, due ${loan.dueDate}"
            else "a loan: you lent $amount to ${loan.counterparty} from ${draft.accountName} on ${draft.date}, due ${loan.dueDate}"
        }
        AssistantEntryKind.LOAN_PAYMENT -> draft.loanPayment!!.let { payment ->
            if (payment.direction == LoanDirection.BORROWED) "a loan payment: you paid $amount back to ${payment.counterparty} from ${draft.accountName}"
            else "a loan payment: ${payment.counterparty} paid you $amount back into ${draft.accountName}"
        }
        AssistantEntryKind.INVESTMENT -> draft.investment!!.let { investment ->
            (if (investment.investmentId == null) "a new investment, ${investment.name}, with " else "money into ${investment.name}: ") + "$amount from ${draft.accountName}"
        }
        AssistantEntryKind.TRANSFER -> "a transfer of $amount from ${draft.accountName} to ${draft.toAccountName}"
        AssistantEntryKind.INCOME -> "income of $amount · ${draft.category} · ${draft.accountName}"
        AssistantEntryKind.EXPENSE -> "an expense of $amount · ${draft.category} · ${draft.accountName}"
        AssistantEntryKind.CHANGE -> draft.change!!.let { "${it.title.lowercase()}: ${it.subject}" }
        AssistantEntryKind.SETTING -> draft.setting!!.let { "${it.label}: ${it.after}" }
    } + if (draft.kind in setOf(AssistantEntryKind.LOAN, AssistantEntryKind.CHANGE, AssistantEntryKind.SETTING)) "" else " · ${draft.date}"
}

/** A deterministic reply for prepared entries, so the chat never claims they were saved. */
internal fun entriesReadyMessage(drafts: List<AssistantEntryDraft>, money: (Long) -> String): String = when {
    drafts.size == 1 -> entryReadyMessage(drafts.single(), money)
    drafts.any { it.change != null } -> "${drafts.size} changes are ready: " + drafts.joinToString("; ") { entryDescription(it, money) } +
        ". Check each card and tap to confirm; nothing has changed yet."
    else -> "Ready to add ${drafts.size} entries: " + drafts.joinToString("; ") { entryDescription(it, money) } +
        ". Check each card and tap Save; nothing is saved yet."
}

/** A deterministic reply for a prepared entry, so the chat never claims it was saved. */
internal fun entryReadyMessage(draft: AssistantEntryDraft, money: (Long) -> String): String = if (draft.change != null) {
    val change = draft.change
    when (change.action) {
        AssistantChangeAction.DELETE -> "Ready to delete ${change.what.lowercase()}: ${change.subject}. Tap Delete on the card to confirm; nothing is deleted yet."
        AssistantChangeAction.EDIT -> "Ready to change ${change.subject}. Check the card and tap Save; nothing has changed yet."
        AssistantChangeAction.ADD -> "Ready to add ${change.what.lowercase()}: ${change.subject}. Check the card and tap Save; nothing is saved yet."
    }
} else buildString {
    append("Ready to add ").append(entryDescription(draft, money))
    if (draft.source == AssistantEntrySource.PHOTO) append(" from ").append(draft.note.lineSequence().first())
    append(". Check the card and tap Save; nothing is saved yet.")
}

/** What a saved entry contains, in one line, so the chat shows exactly what went into the ledger. */
internal fun savedSummary(draft: AssistantEntryDraft, money: (Long) -> String): String =
    "Saved " + entryDescription(draft, money) + ". Tap Edit to change it."

/** What a saved-entry card shows, read from the ledger as it is now, so an edit shows up on the card. */
data class SavedEntryView(val title: String, val amountMinor: Long, val income: Boolean, val rows: List<Pair<String, String>>)

/** The card for a saved record, or null when the record is no longer in the ledger. */
fun savedEntryView(ref: SavedRecordRef, state: FinanceState): SavedEntryView? {
    fun day(epochDay: Long) = LocalDate.ofEpochDay(epochDay).toString()
    return when (ref.kind) {
        SavedRecordKind.TRANSACTION -> state.transactions.firstOrNull { it.id == ref.id }?.let { t ->
            val income = t.type == TransactionType.INCOME
            SavedEntryView(if (income) "Income" else "Expense", t.amountMinor, income, listOfNotNull(
                t.note.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }?.let { "Note" to it },
                "Category" to t.category, "Account" to state.accountName(t.account), "Date" to day(t.epochDay)
            ))
        }
        SavedRecordKind.LOAN -> state.loans.firstOrNull { it.id == ref.id }?.let { loan ->
            val borrowed = loan.direction == LoanDirection.BORROWED
            SavedEntryView(if (borrowed) "Loan · you borrowed" else "Loan · you lent", loan.principalMinor, false, listOfNotNull(
                (if (borrowed) "From" else "To") to loan.counterparty, "Account" to state.accountName(loan.account),
                "Date" to day(loan.startEpochDay), nextLoanDue(loan, state)?.let { "Next due" to it.toString() }
            ))
        }
        SavedRecordKind.TRANSFER -> state.transfers.firstOrNull { it.id == ref.id }?.let { transfer ->
            SavedEntryView("Transfer", transfer.amountMinor, false, listOf(
                "From" to state.accountName(transfer.fromAccount), "To" to state.accountName(transfer.toAccount), "Date" to day(transfer.epochDay)
            ))
        }
        SavedRecordKind.LOAN_PAYMENT -> state.loanPayments.firstOrNull { it.id == ref.id }?.let { payment ->
            val loan = state.loans.firstOrNull { it.id == payment.loanId }
            val paidBack = loan?.direction == LoanDirection.LENT
            SavedEntryView(if (paidBack) "Loan payment · paid back to you" else "Loan payment", payment.amountMinor, false, listOfNotNull(
                loan?.let { "Loan with" to it.counterparty }, "Account" to state.accountName(payment.account), "Date" to day(payment.epochDay)
            ))
        }
        SavedRecordKind.INVESTMENT_ENTRY -> state.investmentEntries.firstOrNull { it.id == ref.id }?.let { entry ->
            SavedEntryView(entry.type.label, entry.amountMinor, false, listOfNotNull(
                state.investments.firstOrNull { it.id == entry.investmentId }?.let { "Investment" to it.name },
                entry.personalAccountId?.let { "Account" to state.accountName(it) }, "Date" to day(entry.epochDay)
            ))
        }
    }
}

/**
 * The card in two short lines: a headline (the note, person or investment) and the rest joined,
 * such as "Transport · Cash · 5 Dec". A transfer reads "Bank → Cash".
 */
fun SavedEntryView.compactLines(): Pair<String, String> {
    val values = rows.toMap()
    val headline = values["Note"] ?: values["Loan with"] ?: values["Investment"]
        ?: values["From"]?.takeIf { "To" !in values } ?: values["To"]?.takeIf { "From" !in values } ?: title
    val date = values["Date"]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let {
        it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.getDefault()))
    }
    val details = buildList {
        if (headline != title) add(title)
        if ("From" in values && "To" in values) add("${values["From"]} → ${values["To"]}")
        values["Category"]?.let(::add)
        values["Account"]?.let(::add)
        values["Next due"]?.let { add("due $it") }
        date?.let(::add)
    }
    return headline to details.joinToString(" · ")
}
