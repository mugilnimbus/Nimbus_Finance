package com.venusta.app

import com.venusta.app.data.AccountTransfer
import com.venusta.app.data.Budget
import com.venusta.app.data.InvestmentEntry
import com.venusta.app.data.Loan
import com.venusta.app.data.LoanPayment
import com.venusta.app.data.ScheduledPayment
import com.venusta.app.data.Settlement
import com.venusta.app.data.SharedExpense
import com.venusta.app.data.Transaction
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What an assistant change does to a ledger record. */
enum class AssistantChangeAction { ADD, EDIT, DELETE }

/** One line on a change card: a field as it is now, and as it will be. */
data class AssistantChangeRow(val label: String, val before: String?, val after: String?)

/**
 * The exact ledger write behind a change card. The app runs it through its normal save or delete,
 * with all of their checks and side effects; the model only chose the values.
 */
sealed interface LedgerCommand {
    data class SaveTransaction(val item: Transaction) : LedgerCommand
    data class SaveTransfer(val item: AccountTransfer) : LedgerCommand
    data class SaveLoanPayment(val item: LoanPayment) : LedgerCommand
    /** Only the name and note of a loan; its amounts and plan change in the Loans editor. */
    data class SaveLoanDetails(val item: Loan) : LedgerCommand
    data class SaveInvestmentEntry(val item: InvestmentEntry) : LedgerCommand
    data class SaveSharedEntry(val groupId: String, val item: SharedExpense) : LedgerCommand
    data class SaveSettlement(val groupId: String, val item: Settlement) : LedgerCommand
    data class SaveSchedule(val item: ScheduledPayment) : LedgerCommand
    data class SaveBudget(val originalCategory: String?, val item: Budget) : LedgerCommand
    /** A reference from the read tools, such as "transfer:ID" or "group:GROUP:ENTRY". */
    data class Delete(val ref: String) : LedgerCommand
}

/** A change to an existing record, or a new kind of record, waiting on a card for the user's tap. */
data class AssistantRecordChange(
    val action: AssistantChangeAction,
    /** What the record is, such as "Expense" or "Shared expense". */
    val what: String,
    /** Which one, such as "sandwich · €6.00 · 5 Dec". */
    val subject: String,
    val rows: List<AssistantChangeRow>,
    val command: LedgerCommand
) {
    val title: String get() = when (action) {
        AssistantChangeAction.ADD -> "New ${what.lowercase()}"
        AssistantChangeAction.EDIT -> "Edit ${what.lowercase()}"
        AssistantChangeAction.DELETE -> "Delete ${what.lowercase()}"
    }

    /** The chat line after the user saved it. */
    fun doneText(): String = when (action) {
        AssistantChangeAction.ADD -> "Added ${what.lowercase()}: $subject."
        AssistantChangeAction.DELETE -> "Deleted ${what.lowercase()}: $subject."
        AssistantChangeAction.EDIT -> "Changed $subject: " + rows.joinToString("; ") { "${it.label.lowercase()} ${it.before ?: "—"} → ${it.after ?: "—"}" } + "."
    }
}

/** A basic app setting the assistant changes at once; Undo puts the old value back. */
data class AssistantSettingChange(val key: String, val label: String, val before: String, val after: String) {
    fun doneText(): String = "Changed $label from ${AssistantSettings.text(key, before)} to ${AssistantSettings.text(key, after)}."
}

/**
 * What an assistant change can undo, kept with its chat message until the chat is cleared.
 * [records] restores ledger records; [settingKey] puts a setting back to [settingBefore].
 */
@Serializable
data class AssistantUndo(
    val label: String,
    val records: List<RecordChange> = emptyList(),
    val settingKey: String? = null,
    val settingBefore: String? = null,
    val settingAfter: String? = null,
    val undone: Boolean = false
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        fun decode(raw: String?): AssistantUndo? = raw?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/**
 * The basic app settings the assistant may change. Security settings (sign-in, server, password,
 * sync, backups, app lock, erasing data) are not here, so no tool can reach them.
 */
internal object AssistantSettings {
    /** Home panels, by the short name the model uses. */
    val panels: Map<String, String> = linkedMapOf(
        "cash_needed" to "the cash-needed panel", "upcoming" to "the upcoming-payments panel", "investments" to "the investments panel",
        "balances" to "the account-balances panel", "credit_cards" to "the credit-cards panel", "loans" to "the loans panel",
        "subscriptions" to "the subscriptions panel", "budgets" to "the budgets panel", "spending_chart" to "the spending chart"
    )
    val keys: List<String> = listOf("name", "currency", "color", "mode", "month_start", "scan_mode") + panels.keys

    fun label(key: String): String = when (key) {
        "name" -> "your name"
        "currency" -> "the currency"
        "color" -> "the colour theme"
        "mode" -> "light or dark mode"
        "month_start" -> "the day your month starts"
        "scan_mode" -> "the receipt scanner"
        else -> panels[key] ?: key
    }

    /** The current value, in the same words [normalize] returns. */
    fun current(state: com.venusta.app.data.FinanceState, key: String): String = with(state.homePanels) {
        when (key) {
            "name" -> state.ownerName
            "currency" -> state.currencyCode
            "color" -> state.colorTheme.name.lowercase()
            "mode" -> when (state.baseTheme) { com.venusta.app.data.AppBaseTheme.LIGHT -> "light"; com.venusta.app.data.AppBaseTheme.DARK -> "dark"; else -> "system" }
            "month_start" -> state.monthStartDay.toString()
            "scan_mode" -> if (state.invoiceScanMode == com.venusta.app.data.InvoiceScanMode.LOCAL_VISION_AI) "vision" else "ocr"
            "cash_needed" -> onOff(showCashRequirement)
            "upcoming" -> onOff(showUpcomingPayments)
            "investments" -> onOff(showInvestments)
            "balances" -> onOff(showAccountBalances)
            "credit_cards" -> onOff(showCreditCards)
            "loans" -> onOff(showLoans)
            "subscriptions" -> onOff(showSubscriptions)
            "budgets" -> onOff(showCurrentCycleBudgets)
            "spending_chart" -> onOff(showSpendingChart)
            else -> throw IllegalArgumentException("unknown setting")
        }
    }

    /** The value in its standard words, or an error message that tells the model what to send. */
    fun normalize(key: String, raw: String): Result<String> = runCatching {
        val value = raw.trim()
        when (key) {
            "name" -> value.take(80).also { require(it.isNotBlank()) { "Send the new name as plain text." } }
            "currency" -> com.venusta.app.domain.ledgerCurrencyCodeOrNull(value) ?: error("Send a three-letter currency code such as EUR, USD or INR.")
            "color" -> value.lowercase().takeIf { v -> com.venusta.app.data.AppColorTheme.entries.any { it.name.lowercase() == v } }
                ?: error("Send color as one of: ${com.venusta.app.data.AppColorTheme.entries.joinToString { it.name.lowercase() }}.")
            "mode" -> when (value.lowercase()) { "light", "pearl" -> "light"; "dark", "night" -> "dark"; "system", "auto", "default" -> "system"; else -> error("Send mode=light, dark or system.") }
            "month_start" -> value.toIntOrNull()?.takeIf { it in 1..28 }?.toString() ?: error("Send month_start as a day from 1 to 28.")
            "scan_mode" -> when (value.lowercase()) { "ocr", "on_device", "on-device", "text" -> "ocr"; "vision", "ai", "local_vision_ai" -> "vision"; else -> error("Send scan_mode=ocr or vision.") }
            in panels -> when (value.lowercase()) { "on", "show", "true", "yes", "visible" -> "on"; "off", "hide", "false", "no", "hidden" -> "off"; else -> error("Send on or off.") }
            else -> error("Unknown setting.")
        }
    }

    /** How a value reads in chat. */
    fun text(key: String, value: String): String = when (key) {
        "color" -> value.replaceFirstChar(Char::uppercase)
        "mode" -> when (value) { "light" -> "Pearl (light)"; "dark" -> "Night (dark)"; else -> "System default" }
        "scan_mode" -> if (value == "vision") "local vision AI" else "on-device OCR"
        "month_start" -> "day $value"
        in panels -> if (value == "on") "shown" else "hidden"
        else -> value
    }

    private fun onOff(value: Boolean) = if (value) "on" else "off"
}
