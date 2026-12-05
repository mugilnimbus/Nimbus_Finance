package com.venusta.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.venusta.app.data.*
import com.venusta.app.domain.ledgerCurrencyCodeOrNull
import com.venusta.app.sync.SyncManager
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

class FinanceViewModel(application: Application) : AndroidViewModel(application) {
    val entryDrafts = EntryDraftStore()
    private val repository = FinanceRepository.get(application)
    private val syncManager = SyncManager.get(application)
    private val json = Json { encodeDefaults = true }
    val state: StateFlow<FinanceState> = repository.state
    val localDataError: StateFlow<String?> = repository.localDataError
    val syncState: StateFlow<SyncUiState> = syncManager.uiState
    private val assistant = FinanceAssistantController(application, viewModelScope, repository).also { controller ->
        controller.settingApplier = { key, value -> applyAssistantSetting(key, value) }
    }
    val assistantState: StateFlow<AssistantUiState> = assistant.state

    fun sendAssistantMessage(text: String, screen: String) = assistant.send(text, screen, state.value)
    /**
     * Saves the entry the assistant prepared, through the same checks as a manual entry.
     * The account must still exist; a photo entry keeps its image as the attachment.
     */
    fun confirmAssistantAction(draftId: String) {
        val draft = assistant.state.value.entryDrafts.firstOrNull { it.id == draftId } ?: return
        // The ledger before this save, so the chat can keep exactly what changed for Undo.
        val ledgerBefore = state.value
        draft.change?.let { return applyAssistantChange(ledgerBefore, draft, it.command) }
        if (!draft.canSaveDirectly) return assistant.entrySaved(ledgerBefore, draft, false, "Open Review to check the highlighted details.")
        if (state.value.financialAccounts.none { it.id == draft.accountId && it.active }) {
            return assistant.entrySaved(ledgerBefore, draft, false, "The account ${draft.accountName} is no longer active.")
        }
        draft.loan?.let { loan ->
            val before = state.value.loans.size
            // One repayment, no interest; the user can change the plan later under Loans.
            val known = state.value.loans.map { it.id }.toSet()
            saveLoan(
                counterparty = loan.counterparty, direction = loan.direction, principalMinor = draft.amountMinor,
                account = draft.accountId, startDate = draft.date, planType = LoanPlanType.ONE_TIME, annualInterestBps = 0,
                termMonths = 1, dueDay = loan.dueDate.dayOfMonth, monthlyPaymentMinor = 0, note = draft.note,
                firstDueDate = loan.dueDate, reminderDaysBefore = 1, customRepayments = emptyList()
            )
            val created = state.value.loans.firstOrNull { it.id !in known }
            return assistant.entrySaved(ledgerBefore, draft, state.value.loans.size > before, record = created?.let { SavedRecordRef(SavedRecordKind.LOAN, it.id) }, currencyCode = state.value.currencyCode)
        }
        if (draft.kind == AssistantEntryKind.TRANSFER) {
            if (state.value.financialAccounts.none { it.id == draft.toAccountId && it.active }) {
                return assistant.entrySaved(ledgerBefore, draft, false, "The account ${draft.toAccountName} is no longer active.")
            }
            val id = java.util.UUID.randomUUID().toString()
            saveTransfer(id, draft.amountMinor, draft.accountId, draft.toAccountId, draft.date, draft.note)
            val saved = state.value.transfers.any { it.id == id }
            return assistant.entrySaved(ledgerBefore, draft, saved, record = SavedRecordRef(SavedRecordKind.TRANSFER, id).takeIf { saved }, currencyCode = state.value.currencyCode)
        }
        draft.loanPayment?.let { terms ->
            val loan = state.value.loans.firstOrNull { it.id == terms.loanId }
                ?: return assistant.entrySaved(ledgerBefore, draft, false, "The loan with ${terms.counterparty} no longer exists.")
            // Principal first; anything above the outstanding principal is interest.
            val principal = minOf(draft.amountMinor, loanOutstanding(loan, state.value))
            val id = java.util.UUID.randomUUID().toString()
            saveLoanPayment(loan.id, id, draft.amountMinor, principal, draft.amountMinor - principal, draft.accountId, draft.date, draft.note)
            val saved = state.value.loanPayments.any { it.id == id }
            return assistant.entrySaved(ledgerBefore, draft, saved, if (saved) "" else "Check the amount and date against the loan in Review.",
                record = SavedRecordRef(SavedRecordKind.LOAN_PAYMENT, id).takeIf { saved }, currencyCode = state.value.currencyCode)
        }
        draft.investment?.let { terms ->
            val investmentId = terms.investmentId ?: java.util.UUID.randomUUID().toString().also { newId ->
                saveInvestment(newId, terms.name, InvestmentKind.PASSIVE, 10_000, draft.date, "")
            }
            if (state.value.investments.none { it.id == investmentId }) return assistant.entrySaved(ledgerBefore, draft, false, "The investment ${terms.name} could not be saved.")
            val id = java.util.UUID.randomUUID().toString()
            saveInvestmentEntry(id, investmentId, InvestmentEntryType.CONTRIBUTION, draft.amountMinor, InvestmentEntryType.CONTRIBUTION.label,
                draft.accountId, null, null, 0, 0, "", draft.date, draft.note)
            val saved = state.value.investmentEntries.any { it.id == id }
            return assistant.entrySaved(ledgerBefore, draft, saved, record = SavedRecordRef(SavedRecordKind.INVESTMENT_ENTRY, id).takeIf { saved }, currencyCode = state.value.currencyCode)
        }
        viewModelScope.launch {
            when (draft.source) {
                AssistantEntrySource.CHAT -> {
                    val before = state.value.transactions.size
                    val known = state.value.transactions.map { it.id }.toSet()
                    saveTransaction(
                        amountMinor = draft.amountMinor, type = draft.type, category = draft.category, account = draft.accountId,
                        date = draft.date, note = draft.note, paymentMethod = draft.paymentMethod
                    )
                    val created = state.value.transactions.firstOrNull { it.id !in known }
                    assistant.entrySaved(ledgerBefore, draft, state.value.transactions.size > before, record = created?.let { SavedRecordRef(SavedRecordKind.TRANSACTION, it.id) }, currencyCode = state.value.currencyCode)
                }
                AssistantEntrySource.PHOTO -> {
                    val attachment = draft.imageUri?.let { com.venusta.app.ui.readAttachment(getApplication(), it).getOrNull() }
                    val known = state.value.transactions.map { it.id }.toSet()
                    val count = saveScannedInvoice(
                        draft.note, draft.date, draft.accountId, draft.lines, attachment, draft.type, "", draft.minuteOfDay, draft.paymentMethod
                    )
                    val created = state.value.transactions.firstOrNull { it.id !in known }
                    assistant.entrySaved(
                        ledgerBefore, draft, count > 0, if (count > 0 && draft.imageUri != null && attachment == null) "The photo was not attached." else "",
                        record = created?.let { SavedRecordRef(SavedRecordKind.TRANSACTION, it.id) }, currencyCode = state.value.currencyCode
                    )
                }
            }
        }
    }

    /** Runs a change card through the app's own save or delete, with all their checks and side effects. */
    private fun applyAssistantChange(before: FinanceState, draft: AssistantEntryDraft, command: LedgerCommand) {
        when (command) {
            is LedgerCommand.SaveTransaction -> command.item.let { t ->
                saveTransaction(t.id, t.amountMinor, t.type, t.category, t.account, LocalDate.ofEpochDay(t.epochDay), t.note, t.expenseSetId, t.attachments, t.lineItems, t.minuteOfDay, t.paymentMethod)
            }
            is LedgerCommand.SaveTransfer -> command.item.let { saveTransfer(it.id, it.amountMinor, it.fromAccount, it.toAccount, LocalDate.ofEpochDay(it.epochDay), it.note) }
            is LedgerCommand.SaveLoanPayment -> command.item.let {
                saveLoanPayment(it.loanId, it.id, it.amountMinor, it.principalMinor, it.interestMinor, it.account, LocalDate.ofEpochDay(it.epochDay), it.note, it.scheduledDueEpochDay)
            }
            is LedgerCommand.SaveLoanDetails -> command.item.let { loan ->
                if (state.value.loans.none { it.id == loan.id }) return assistant.entrySaved(null, draft, false, "That loan no longer exists.")
                repository.update(listOf(FinanceRepository.upsert("LOAN", loan.id, "PERSONAL", "SELF", json.encodeToString(loan)))) { current ->
                    current.copy(loans = current.loans.map { if (it.id == loan.id) loan else it })
                }
                syncManager.schedule()
            }
            is LedgerCommand.SaveInvestmentEntry -> command.item.let {
                saveInvestmentEntry(it.id, it.investmentId, it.type, it.amountMinor, it.category, it.personalAccountId, it.investmentAccountId, it.toInvestmentAccountId,
                    it.basisMinor, it.principalMinor, it.counterparty, LocalDate.ofEpochDay(it.epochDay), it.note, it.attachments)
            }
            is LedgerCommand.SaveSharedEntry -> command.item.let {
                saveSharedEntry(command.groupId, it.id, it.title, it.amountMinor, it.type, it.category, it.account, it.paidBy, it.participants, LocalDate.ofEpochDay(it.epochDay), it.note, it.attachments)
            }
            is LedgerCommand.SaveSettlement -> command.item.let { saveSettlement(command.groupId, it.id, it.from, it.to, it.amountMinor, LocalDate.ofEpochDay(it.epochDay), it.account) }
            is LedgerCommand.SaveSchedule -> command.item.let {
                saveScheduledPayment(it.id, it.title, it.amountMinor, it.category, it.account, LocalDate.ofEpochDay(it.startEpochDay), it.intervalCount, it.intervalUnit, it.reminderDaysBefore, it.note, it.active)
            }
            is LedgerCommand.SaveBudget -> saveBudget(command.originalCategory, command.item.category, command.item.monthlyLimitMinor)
            is LedgerCommand.Delete -> deleteByRef(command.ref)
        }
        val changed = LedgerRecords.diff(before, state.value).isNotEmpty()
        assistant.entrySaved(before, draft, changed, if (changed) "" else "Nothing changed; the entry may have been edited or removed meanwhile.")
    }

    /** Deletes the record a read-tool ref points to, through the screen's own delete. */
    private fun deleteByRef(ref: String) {
        val key = ref.substringAfter(':')
        when (ref.substringBefore(':')) {
            "personal" -> deleteTransaction(key)
            "transfer" -> deleteTransfer(key)
            "loan" -> deleteLoan(key)
            "loan-payment" -> deleteLoanPayment(key)
            "investment" -> deleteInvestmentEntry(key)
            "group" -> deleteSharedEntry(key.substringBefore(':'), key.substringAfter(':'))
            "settlement" -> deleteSettlement(key.substringBefore(':'), key.substringAfter(':'))
            "schedule" -> deleteScheduledPayment(key)
            "budget" -> deleteBudget(key)
        }
    }

    /** A basic setting the assistant changed, in the words of [AssistantSettings]. */
    private fun applyAssistantSetting(key: String, value: String): Boolean {
        fun panels(change: HomePanelPreferences.(Boolean) -> HomePanelPreferences) = updateHomePanels(state.value.homePanels.change(value == "on"))
        when (key) {
            "name" -> updateOwnerName(value)
            "currency" -> return updateCurrency(value)
            "color" -> AppColorTheme.entries.firstOrNull { it.name.equals(value, true) }?.let(::updateColorTheme) ?: return false
            "mode" -> updateBaseTheme(when (value) { "light" -> AppBaseTheme.LIGHT; "dark" -> AppBaseTheme.DARK; else -> AppBaseTheme.SYSTEM })
            "month_start" -> updateMonthStartDay(value.toIntOrNull() ?: return false)
            "scan_mode" -> updateInvoiceScanMode(if (value == "vision") InvoiceScanMode.LOCAL_VISION_AI else InvoiceScanMode.ENHANCED_OCR)
            "cash_needed" -> panels { copy(showCashRequirement = it) }
            "upcoming" -> panels { copy(showUpcomingPayments = it) }
            "investments" -> panels { copy(showInvestments = it) }
            "balances" -> panels { copy(showAccountBalances = it) }
            "credit_cards" -> panels { copy(showCreditCards = it) }
            "loans" -> panels { copy(showLoans = it) }
            "subscriptions" -> panels { copy(showSubscriptions = it) }
            "budgets" -> panels { copy(showCurrentCycleBudgets = it) }
            "spending_chart" -> panels { copy(showSpendingChart = it) }
            else -> return false
        }
        return AssistantSettings.current(state.value, key) == value
    }

    /**
     * Puts back what an assistant change replaced. It refuses when a record or setting changed again
     * since, so Undo never wipes out a later edit.
     */
    fun undoAssistantChange(messageId: String) {
        val undo = assistant.undoFor(messageId)?.takeIf { !it.undone } ?: return
        val key = undo.settingKey
        if (key != null) {
            if (AssistantSettings.current(state.value, key) != undo.settingAfter) {
                return assistant.undoFailed("Undo skipped: ${AssistantSettings.label(key)} was changed again after this.")
            }
            if (!applyAssistantSetting(key, undo.settingBefore ?: return)) return assistant.undoFailed("Venusta could not undo this setting.")
        } else {
            val restore = LedgerRecords.restore(undo.records, state.value)
                ?: return assistant.undoFailed("Undo skipped: this entry was changed again after this, and Undo would overwrite that. Change it in the app instead.")
            repository.update(restore.operations, restore.transform)
            syncManager.schedule()
        }
        assistant.markUndone(messageId)
    }

    /** The assistant reads an invoice photo and prepares an entry card. */
    fun scanAssistantPhoto(uri: android.net.Uri) = assistant.scanPhoto(uri, state.value, state.value.invoiceScanMode)

    /** The user corrected the entry on the full review screen and saved it there. */
    fun assistantDraftReviewed(draftId: String, detail: String? = null) {
        val draft = assistant.state.value.entryDrafts.firstOrNull { it.id == draftId } ?: return
        assistant.entrySaved(null, draft, true, listOfNotNull("Saved after your review.", detail).joinToString(" "))
    }

    fun changeAssistantDraftAccount(draftId: String, accountId: String) {
        val account = state.value.financialAccounts.firstOrNull { it.id == accountId && it.active } ?: return
        assistant.changeDraftAccount(draftId, account.id, account.name)
    }
    fun cancelAssistantAction(draftId: String? = null) = assistant.cancelPending(draftId)
    fun clearAssistantConversation() = assistant.clearConversation()
    fun refreshAssistantRuntime() = assistant.refreshRuntimeStatus()
    fun testAssistantServer() = assistant.testRemoteInference()
    fun resetAssistantTelemetry() = assistant.resetLifetimeTelemetry()
    fun openAssistantRuntime(): Boolean = assistant.openRuntimeApp()
    fun updateAssistantSettings(value: FinanceAssistantSettings) = assistant.updateSettings(value)
    fun restoreAssistantSettings() = assistant.restoreSettings()

    fun saveTransaction(
        id: String? = null,
        amountMinor: Long,
        type: TransactionType,
        category: String,
        account: String,
        date: LocalDate,
        note: String,
        expenseSetId: String? = null,
        attachments: List<EntryAttachment> = emptyList(),
        lineItems: List<TransactionLineItem> = emptyList(),
        minuteOfDay: Int? = null,
        paymentMethod: String = ""
    ) {
        if (amountMinor <= 0) return
        val cleanLines = lineItems.mapNotNull { line ->
            val description = line.description.trim().take(160)
            val categoryName = line.category.trim().take(80)
            if (description.isBlank() || categoryName.isBlank() || line.amountMinor <= 0) null
            else line.copy(description = description, category = categoryName)
        }
        if (lineItems.isNotEmpty() && (cleanLines.size != lineItems.size || cleanLines.sumOf { it.amountMinor } != amountMinor)) return
        val parentCategory = cleanLines.map { it.category }.distinctBy { it.lowercase() }.let { categories ->
            if (categories.isEmpty()) category else categories.singleOrNull() ?: "Mixed"
        }
        val existing = id?.let { transactionId -> state.value.transactions.firstOrNull { it.id == transactionId } }
        val item = Transaction(
            id = id ?: UUID.randomUUID().toString(), amountMinor = amountMinor, type = type,
            category = parentCategory, account = account, epochDay = date.toEpochDay(), note = note.trim(),
            expenseSetId = expenseSetId, attachments = attachments.take(3),
            lineItems = cleanLines,
            scheduledPaymentId = existing?.scheduledPaymentId,
            scheduledDueEpochDay = existing?.scheduledDueEpochDay,
            minuteOfDay = minuteOfDay?.takeIf { it in 0..1439 },
            paymentMethod = paymentMethod.trim().take(80)
        )
        repository.update(listOf(FinanceRepository.upsert("TRANSACTION", item.id, "PERSONAL", "SELF", json.encodeToString(item)))) {
            it.copy(transactions = listOf(item) + it.transactions.filterNot { existing -> existing.id == item.id })
        }
        syncManager.schedule()
    }

    fun addTransaction(amountMinor: Long, type: TransactionType, category: String, account: String, date: LocalDate, note: String) =
        saveTransaction(amountMinor = amountMinor, type = type, category = category, account = account, date = date, note = note)

    /** Saves one real payment. Item rows allocate that payment for detail, budgets, and reports. */
    fun saveScannedInvoice(
        merchant: String,
        date: LocalDate,
        account: String,
        lines: List<InvoiceLineCandidate>,
        attachment: EntryAttachment?,
        type: TransactionType,
        scanNote: String,
        minuteOfDay: Int?,
        paymentMethod: String
    ): Int {
        if (lines.isEmpty() || lines.any { it.amountMinor <= 0 }) return 0
        val cleanLines = lines.map { line -> TransactionLineItem(
            id = line.id,
            description = line.description.trim().take(160),
            amountMinor = line.amountMinor,
            category = line.category.trim().take(80)
        ) }
        if (cleanLines.any { it.description.isBlank() || it.category.isBlank() } || cleanLines.sumOf { it.amountMinor } <= 0) return 0
        val categories = cleanLines.map { it.category }.distinctBy { it.lowercase() }
        val item = Transaction(
            id = UUID.randomUUID().toString(),
            amountMinor = cleanLines.sumOf { it.amountMinor },
            type = type,
            category = categories.singleOrNull() ?: "Mixed",
            account = account,
            epochDay = date.toEpochDay(),
            note = buildString {
                append(merchant.trim().take(100).ifBlank { "Scanned invoice" })
                scanNote.trim().take(1_500).takeIf(String::isNotBlank)?.let { append("\nScan note: ").append(it) }
            },
            attachments = listOfNotNull(attachment).take(1),
            lineItems = cleanLines,
            minuteOfDay = minuteOfDay?.takeIf { it in 0..1439 },
            paymentMethod = paymentMethod.trim().take(80)
        )
        val operation = FinanceRepository.upsert("TRANSACTION", item.id, "PERSONAL", "SELF", json.encodeToString(item))
        repository.update(listOf(operation)) { current -> current.copy(transactions = listOf(item) + current.transactions) }
        syncManager.schedule()
        return 1
    }

    fun deleteTransaction(id: String) {
        val transaction = state.value.transactions.firstOrNull { it.id == id }
        val schedule = transaction?.scheduledPaymentId?.let { scheduleId -> state.value.scheduledPayments.firstOrNull { it.id == scheduleId } }
        val reopenedSchedule = if (schedule != null && transaction.scheduledDueEpochDay != null) {
            reopenScheduledOccurrence(schedule, transaction.scheduledDueEpochDay)
        } else null
        val operations = buildList {
            add(FinanceRepository.delete("TRANSACTION", id, "PERSONAL", "SELF"))
            reopenedSchedule?.let { add(FinanceRepository.upsert("SCHEDULED_PAYMENT", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        }
        repository.update(operations) { current ->
            current.copy(
                transactions = current.transactions.filterNot { it.id == id },
                scheduledPayments = reopenedSchedule?.let { reopened ->
                    listOf(reopened) + current.scheduledPayments.filterNot { it.id == reopened.id }
                } ?: current.scheduledPayments
            )
        }
        syncManager.schedule()
        PaymentReminderScheduler.schedule(getApplication())
    }

    fun saveBudget(originalCategory: String?, category: String, amountMinor: Long) {
        val clean = category.trim()
        if (clean.isBlank() || clean.length > 80 || amountMinor <= 0) return
        val original = originalCategory?.trim()
        val operations = buildList {
            if (original != null && !original.equals(clean, true)) {
                add(FinanceRepository.delete("BUDGET", FinanceRepository.stableId("budget:$original"), "PERSONAL", "SELF"))
            }
            val budget = Budget(clean, amountMinor)
            add(FinanceRepository.upsert("BUDGET", FinanceRepository.stableId("budget:$clean"), "PERSONAL", "SELF", json.encodeToString(budget)))
        }
        repository.update(operations) { state ->
            state.copy(budgets = state.budgets.filterNot {
                it.category.equals(clean, true) || (original != null && it.category.equals(original, true))
            } + Budget(clean, amountMinor))
        }
        syncManager.schedule()
    }

    fun deleteBudget(category: String) {
        repository.update(listOf(FinanceRepository.delete("BUDGET", FinanceRepository.stableId("budget:$category"), "PERSONAL", "SELF"))) { state ->
            state.copy(budgets = state.budgets.filterNot { it.category == category })
        }
        syncManager.schedule()
    }

    fun saveExpenseSet(id: String? = null, name: String, description: String) {
        val clean = name.trim()
        if (clean.isBlank() || clean.length > 120) return
        val item = ExpenseSet(id ?: UUID.randomUUID().toString(), clean, description.trim().take(500))
        repository.update(listOf(FinanceRepository.upsert("EXPENSE_SET", item.id, "PERSONAL", "SELF", json.encodeToString(item)))) { state ->
            state.copy(expenseSets = listOf(item) + state.expenseSets.filterNot { it.id == item.id })
        }
        syncManager.schedule()
    }

    fun deleteExpenseSet(id: String, deleteEntries: Boolean = true) {
        val members = state.value.transactions.filter { it.expenseSetId == id }
        val operations = buildList {
            members.forEach { transaction ->
                if (deleteEntries) add(FinanceRepository.delete("TRANSACTION", transaction.id, "PERSONAL", "SELF"))
                else {
                    val detached = transaction.copy(expenseSetId = null)
                    add(FinanceRepository.upsert("TRANSACTION", detached.id, "PERSONAL", "SELF", json.encodeToString(detached)))
                }
            }
            // Parent last keeps remote readers consistent even when a very large cascade spans
            // more than one bounded sync batch.
            add(FinanceRepository.delete("EXPENSE_SET", id, "PERSONAL", "SELF"))
        }
        repository.update(operations) { current ->
            deleteExpenseSetFromState(current, id, deleteEntries)
        }
        syncManager.schedule()
    }

    fun saveTransfer(id: String? = null, amountMinor: Long, fromAccount: String, toAccount: String, date: LocalDate, note: String) {
        if (amountMinor <= 0 || fromAccount == toAccount) return
        val item = AccountTransfer(id ?: UUID.randomUUID().toString(), amountMinor, fromAccount, toAccount, date.toEpochDay(), note.trim())
        repository.update(listOf(FinanceRepository.upsert("TRANSFER", item.id, "PERSONAL", "SELF", json.encodeToString(item)))) { current ->
            current.copy(transfers = listOf(item) + current.transfers.filterNot { it.id == item.id })
        }
        syncManager.schedule()
    }

    fun deleteTransfer(id: String) {
        repository.update(listOf(FinanceRepository.delete("TRANSFER", id, "PERSONAL", "SELF"))) { current ->
            current.copy(transfers = current.transfers.filterNot { it.id == id })
        }
        syncManager.schedule()
    }

    fun saveLoan(
        id: String? = null,
        counterparty: String,
        direction: LoanDirection,
        principalMinor: Long,
        account: String,
        startDate: LocalDate,
        planType: LoanPlanType,
        annualInterestBps: Int,
        termMonths: Int,
        dueDay: Int,
        monthlyPaymentMinor: Long,
        note: String,
        firstDueDate: LocalDate,
        reminderDaysBefore: Int,
        customRepayments: List<PlannedLoanPayment>,
        paidInstallments: Int = 0,
        cashTreatment: LoanCashTreatment = LoanCashTreatment.FULL_HISTORY,
        currentlyAvailableCashMinor: Long = principalMinor,
        reconciledBalanceMinor: Long? = null,
        purpose: LoanPurpose = LoanPurpose.CASH,
        downPaymentMinor: Long = 0,
        interestMode: LoanInterestMode = LoanInterestMode.KNOWN_RATE
    ) {
        val cleanCounterparty = counterparty.trim()
        val priorLoan = id?.let { loanId -> state.value.loans.firstOrNull { it.id == loanId } }
        val alreadyRepaid = id?.let { loanId -> state.value.loanPayments.filter { it.loanId == loanId }.sumOf { it.principalMinor } } ?: 0L
        if (cleanCounterparty.isBlank() || principalMinor <= 0 || principalMinor < alreadyRepaid || annualInterestBps !in 0..1_000_000 || termMonths !in 1..1_200 || dueDay !in 1..31 || monthlyPaymentMinor < 0 || reminderDaysBefore !in setOf(1, 3) || paidInstallments !in 0..1_200 || firstDueDate.isBefore(startDate)) return
        if (currentlyAvailableCashMinor !in 0..principalMinor || reconciledBalanceMinor?.let { it < 0 } == true || downPaymentMinor < 0) return
        if (purpose != LoanPurpose.CASH && direction != LoanDirection.BORROWED) return
        if (purpose != LoanPurpose.CASH && cashTreatment == LoanCashTreatment.CURRENT_REMAINDER) return
        if (planType == LoanPlanType.CUSTOM && customRepayments.isEmpty()) return
        if (customRepayments.any { it.dueEpochDay < startDate.toEpochDay() || it.amountMinor <= 0 }) return
        val unsignedCashImpact = when {
            purpose != LoanPurpose.CASH -> 0L
            cashTreatment == LoanCashTreatment.FULL_HISTORY -> principalMinor
            cashTreatment == LoanCashTreatment.LIABILITY_ONLY -> 0L
            else -> currentlyAvailableCashMinor
        }
        val initialAccountChange = when {
            purpose != LoanPurpose.CASH && cashTreatment == LoanCashTreatment.FULL_HISTORY -> -downPaymentMinor
            purpose != LoanPurpose.CASH -> 0L
            direction == LoanDirection.BORROWED -> unsignedCashImpact
            else -> -unsignedCashImpact
        }
        val reconciliationDate = reconciledBalanceMinor?.let {
            priorLoan?.takeIf { prior -> prior.reconciledBalanceMinor == reconciledBalanceMinor }?.reconciledEpochDay
                ?: LocalDate.now().toEpochDay()
        }
        val item = Loan(
            id = id ?: UUID.randomUUID().toString(), counterparty = cleanCounterparty.take(120), direction = direction,
            principalMinor = principalMinor, account = account, startEpochDay = startDate.toEpochDay(), planType = planType,
            annualInterestBps = annualInterestBps, termMonths = termMonths, dueDay = dueDay,
            interestMode = interestMode,
            monthlyPaymentMinor = monthlyPaymentMinor, note = note.trim().take(2_000),
            firstDueEpochDay = firstDueDate.toEpochDay(), reminderDaysBefore = reminderDaysBefore,
            customRepayments = customRepayments.sortedBy { it.dueEpochDay },
            cashTreatment = cashTreatment, initialCashImpactMinor = unsignedCashImpact,
            reconciledBalanceMinor = reconciledBalanceMinor, reconciledEpochDay = reconciliationDate,
            purpose = purpose, downPaymentMinor = downPaymentMinor, initialAccountChangeMinor = initialAccountChange
        )
        val historical = if (id == null) historicalLoanPayments(item, paidInstallments) else emptyList()
        val reclassifiedHistorical = if (id != null) {
            state.value.loanPayments.filter { payment ->
                payment.loanId == id && (payment.origin == LoanPaymentOrigin.HISTORICAL_RECONCILIATION || payment.note.startsWith("Historical instalment"))
            }.map { payment ->
                payment.copy(
                    affectsCashBalance = cashTreatment == LoanCashTreatment.FULL_HISTORY,
                    origin = LoanPaymentOrigin.HISTORICAL_RECONCILIATION
                )
            }
        } else emptyList()
        val updatedPayments = historical + reclassifiedHistorical
        val operations = buildList {
            add(FinanceRepository.upsert("LOAN", item.id, "PERSONAL", "SELF", json.encodeToString(item)))
            updatedPayments.forEach { add(FinanceRepository.upsert("LOAN_PAYMENT", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        }
        repository.update(operations) { current ->
            current.copy(
                loans = listOf(item) + current.loans.filterNot { it.id == item.id },
                loanPayments = updatedPayments + current.loanPayments.filterNot { payment -> updatedPayments.any { it.id == payment.id } }
            )
        }
        syncManager.schedule()
        PaymentReminderScheduler.schedule(getApplication())
    }

    fun deleteLoan(id: String) {
        val operations = buildList {
            add(FinanceRepository.delete("LOAN", id, "PERSONAL", "SELF"))
            state.value.loanPayments.filter { it.loanId == id }.forEach { add(FinanceRepository.delete("LOAN_PAYMENT", it.id, "PERSONAL", "SELF")) }
        }
        repository.update(operations) { current ->
            current.copy(loans = current.loans.filterNot { it.id == id }, loanPayments = current.loanPayments.filterNot { it.loanId == id })
        }
        syncManager.schedule()
        PaymentReminderScheduler.schedule(getApplication())
    }

    fun saveLoanPayment(
        loanId: String,
        id: String? = null,
        amountMinor: Long,
        principalMinor: Long,
        interestMinor: Long,
        account: String,
        date: LocalDate,
        note: String,
        scheduledDueEpochDay: Long? = null
    ) {
        val loan = state.value.loans.firstOrNull { it.id == loanId } ?: return
        val priorPrincipal = id?.let { paymentId -> state.value.loanPayments.firstOrNull { it.id == paymentId }?.principalMinor } ?: 0L
        val availablePrincipal = loanOutstanding(loan, state.value) + priorPrincipal
        if (amountMinor <= 0 || principalMinor < 0 || interestMinor < 0 || principalMinor + interestMinor != amountMinor || principalMinor > availablePrincipal || date.toEpochDay() < loan.startEpochDay) return
        val item = LoanPayment(id ?: UUID.randomUUID().toString(), loanId, amountMinor, principalMinor, interestMinor, account, date.toEpochDay(), note.trim().take(2_000), scheduledDueEpochDay)
        repository.update(listOf(FinanceRepository.upsert("LOAN_PAYMENT", item.id, "PERSONAL", "SELF", json.encodeToString(item)))) { current ->
            current.copy(loanPayments = listOf(item) + current.loanPayments.filterNot { it.id == item.id })
        }
        syncManager.schedule()
        PaymentReminderScheduler.schedule(getApplication())
    }

    fun deleteLoanPayment(id: String) {
        repository.update(listOf(FinanceRepository.delete("LOAN_PAYMENT", id, "PERSONAL", "SELF"))) { current ->
            current.copy(loanPayments = current.loanPayments.filterNot { it.id == id })
        }
        syncManager.schedule()
        PaymentReminderScheduler.schedule(getApplication())
    }

    fun saveScheduledPayment(
        id: String? = null,
        title: String,
        amountMinor: Long,
        category: String,
        account: String,
        startDate: LocalDate,
        intervalCount: Int,
        intervalUnit: ScheduleIntervalUnit,
        reminderDaysBefore: Int,
        note: String,
        active: Boolean = true
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank() || amountMinor <= 0 || intervalCount !in 1..10_000 || reminderDaysBefore !in setOf(1, 3)) return
        val existing = id?.let { currentId -> state.value.scheduledPayments.firstOrNull { it.id == currentId } }
        val item = ScheduledPayment(
            id = id ?: UUID.randomUUID().toString(), title = cleanTitle.take(160), amountMinor = amountMinor,
            category = category.trim().take(80), account = account.trim().take(80), startEpochDay = startDate.toEpochDay(),
            intervalCount = intervalCount, intervalUnit = intervalUnit, reminderDaysBefore = reminderDaysBefore,
            note = note.trim().take(2_000), active = active
        ).let { edited -> existing?.let { rebaseScheduledCompletions(it, edited) } ?: edited }
        repository.update(listOf(FinanceRepository.upsert("SCHEDULED_PAYMENT", item.id, "PERSONAL", "SELF", json.encodeToString(item)))) { current ->
            current.copy(scheduledPayments = listOf(item) + current.scheduledPayments.filterNot { it.id == item.id })
        }
        syncManager.schedule()
        PaymentReminderScheduler.schedule(getApplication())
    }

    fun deleteScheduledPayment(id: String) {
        repository.update(listOf(FinanceRepository.delete("SCHEDULED_PAYMENT", id, "PERSONAL", "SELF"))) { current ->
            current.copy(scheduledPayments = current.scheduledPayments.filterNot { it.id == id })
        }
        syncManager.schedule()
        PaymentReminderScheduler.schedule(getApplication())
    }

    fun markScheduledPaymentPaid(id: String, paymentDate: LocalDate = LocalDate.now()): String? {
        val schedule = state.value.scheduledPayments.firstOrNull { it.id == id } ?: return null
        val due = nextScheduledDue(schedule) ?: return null
        val transaction = Transaction(
            id = UUID.randomUUID().toString(), amountMinor = schedule.amountMinor, type = TransactionType.EXPENSE,
            category = schedule.category, account = schedule.account, epochDay = paymentDate.toEpochDay(),
            note = listOf(schedule.title, schedule.note).filter(String::isNotBlank).distinct().joinToString(" • "), scheduledPaymentId = schedule.id,
            scheduledDueEpochDay = due.toEpochDay(),
            minuteOfDay = if (paymentDate == LocalDate.now()) LocalTime.now().let { it.hour * 60 + it.minute } else null
        )
        val completed = completeScheduledOccurrence(schedule, due.toEpochDay())
        repository.update(listOf(
            FinanceRepository.upsert("TRANSACTION", transaction.id, "PERSONAL", "SELF", json.encodeToString(transaction)),
            FinanceRepository.upsert("SCHEDULED_PAYMENT", completed.id, "PERSONAL", "SELF", json.encodeToString(completed))
        )) { current ->
            current.copy(
                transactions = listOf(transaction) + current.transactions,
                scheduledPayments = listOf(completed) + current.scheduledPayments.filterNot { it.id == completed.id }
            )
        }
        syncManager.schedule()
        PaymentReminderScheduler.schedule(getApplication())
        return transaction.id
    }

    fun saveFinancialAccount(
        id: String? = null,
        name: String,
        type: FinancialAccountType,
        openingBalanceMinor: Long = 0,
        openingDate: LocalDate? = null,
        nature: AccountNature = if (type == FinancialAccountType.CREDIT_CARD) AccountNature.LIABILITY else AccountNature.ASSET,
        liquidity: AccountLiquidity = if (nature == AccountNature.ASSET) AccountLiquidity.LIQUID else AccountLiquidity.NON_LIQUID
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank() || cleanName.length > 80 || openingBalanceMinor < 0) return
        val existing = id?.let { accountId -> state.value.financialAccounts.firstOrNull { it.id == accountId } }
        if (state.value.financialAccounts.any { it.id != id && it.name.equals(cleanName, true) }) return
        val account = FinancialAccount(
            id ?: UUID.randomUUID().toString(), cleanName, type, existing?.active ?: true,
            openingBalanceMinor, openingDate?.toEpochDay(), nature,
            if (nature == AccountNature.LIABILITY) AccountLiquidity.NON_LIQUID else liquidity
        )
        repository.update(listOf(FinanceRepository.upsert("FINANCIAL_ACCOUNT", account.id, "PERSONAL", "SELF", json.encodeToString(account)))) { current ->
            current.copy(financialAccounts = listOf(account) + current.financialAccounts.filterNot { it.id == account.id })
        }
        syncManager.schedule()
    }

    fun setFinancialAccountActive(id: String, active: Boolean) {
        val account = state.value.financialAccounts.firstOrNull { it.id == id } ?: return
        if (!active && state.value.activeFinancialAccounts().size <= 1) return
        val updated = account.copy(active = active)
        repository.update(listOf(FinanceRepository.upsert("FINANCIAL_ACCOUNT", updated.id, "PERSONAL", "SELF", json.encodeToString(updated)))) { current ->
            current.copy(financialAccounts = listOf(updated) + current.financialAccounts.filterNot { it.id == updated.id })
        }
        syncManager.schedule()
    }

    fun createGroup(name: String, members: List<String>) {
        val cleanName = name.trim()
        val owner = state.value.ownerName
        val cleanMembers = (listOf(owner) + members.map(String::trim)).filter(String::isNotBlank).distinct()
        if (cleanName.isBlank() || cleanMembers.isEmpty()) return
        val cloudUser = syncManager.currentUser()
        val group = FriendGroup(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            members = cleanMembers,
            memberAccounts = cloudUser?.let { listOf(GroupMemberAccount(it.id, it.username, it.displayName)) }.orEmpty()
        )
        repository.update(listOf(FinanceRepository.upsert("GROUP", group.id, "GROUP", group.id, json.encodeToString(group)))) { it.copy(groups = it.groups + group) }
        syncManager.schedule()
    }

    fun deleteGroup(id: String) {
        repository.update(listOf(FinanceRepository.delete("GROUP", id, "GROUP", id))) { state ->
            state.copy(groups = state.groups.filterNot { it.id == id })
        }
        syncManager.schedule()
    }

    fun saveSharedEntry(
        groupId: String,
        id: String? = null,
        title: String,
        amountMinor: Long,
        type: TransactionType,
        category: String,
        account: String,
        paidBy: String,
        participants: List<String>,
        date: LocalDate,
        note: String,
        attachments: List<EntryAttachment> = emptyList()
    ) {
        if (title.isBlank() || amountMinor <= 0 || participants.isEmpty()) return
        val group = state.value.groups.firstOrNull { it.id == groupId } ?: return
        fun userIdFor(displayName: String): String? = group.memberAccounts.firstOrNull { it.displayName == displayName }?.userId
            ?: syncManager.currentUser()?.takeIf { it.displayName == displayName }?.id
        val expense = SharedExpense(
            id = id ?: UUID.randomUUID().toString(), title = title.trim(), amountMinor = amountMinor, paidBy = paidBy,
            participants = participants.distinct(), epochDay = date.toEpochDay(), note = note.trim(), type = type,
            category = category, account = account, attachments = attachments.take(3),
            paidByUserId = userIdFor(paidBy), participantUserIds = participants.mapNotNull(::userIdFor).distinct()
        )
        repository.update(listOf(FinanceRepository.upsert("GROUP_EXPENSE", expense.id, "GROUP", groupId, json.encodeToString(expense)))) { state ->
            state.copy(groups = state.groups.map { group ->
                if (group.id == groupId) group.copy(expenses = listOf(expense) + group.expenses.filterNot { it.id == expense.id }) else group
            })
        }
        syncManager.schedule()
    }

    fun addSharedExpense(groupId: String, title: String, amountMinor: Long, paidBy: String, participants: List<String>, date: LocalDate, note: String) =
        saveSharedEntry(groupId, title = title, amountMinor = amountMinor, type = TransactionType.EXPENSE, category = "Other", account = DEFAULT_BANK_ACCOUNT_ID, paidBy = paidBy, participants = participants, date = date, note = note)

    fun deleteSharedEntry(groupId: String, id: String) {
        repository.update(listOf(FinanceRepository.delete("GROUP_EXPENSE", id, "GROUP", groupId))) { current ->
            current.copy(groups = current.groups.map { group -> if (group.id == groupId) group.copy(expenses = group.expenses.filterNot { it.id == id }) else group })
        }
        syncManager.schedule()
    }

    fun saveSettlement(groupId: String, id: String? = null, from: String, to: String, amountMinor: Long, date: LocalDate = LocalDate.now(), account: String? = null) {
        if (amountMinor <= 0 || from == to) return
        val group = state.value.groups.firstOrNull { it.id == groupId } ?: return
        fun userIdFor(displayName: String): String? = group.memberAccounts.firstOrNull { it.displayName == displayName }?.userId
            ?: syncManager.currentUser()?.takeIf { it.displayName == displayName }?.id
        val settlement = Settlement(
            id ?: UUID.randomUUID().toString(), from, to, amountMinor, date.toEpochDay(),
            fromUserId = userIdFor(from), toUserId = userIdFor(to),
            account = account?.takeIf { state.value.ownerName == from || state.value.ownerName == to }
        )
        repository.update(listOf(FinanceRepository.upsert("SETTLEMENT", settlement.id, "GROUP", groupId, json.encodeToString(settlement)))) { state ->
            state.copy(groups = state.groups.map { group ->
                if (group.id == groupId) group.copy(settlements = listOf(settlement) + group.settlements.filterNot { it.id == settlement.id }) else group
            })
        }
        syncManager.schedule()
    }

    fun addSettlement(groupId: String, from: String, to: String, amountMinor: Long, account: String?) =
        saveSettlement(groupId, from = from, to = to, amountMinor = amountMinor, account = account)

    fun deleteSettlement(groupId: String, id: String) {
        repository.update(listOf(FinanceRepository.delete("SETTLEMENT", id, "GROUP", groupId))) { current ->
            current.copy(groups = current.groups.map { group -> if (group.id == groupId) group.copy(settlements = group.settlements.filterNot { it.id == id }) else group })
        }
        syncManager.schedule()
    }

    fun saveInvestment(
        id: String? = null,
        name: String,
        kind: InvestmentKind,
        ownershipBps: Int,
        startDate: LocalDate,
        description: String,
        ledgerScope: BusinessLedgerScope = BusinessLedgerScope.WHOLE_COMPANY
    ) {
        val clean = name.trim()
        if (clean.isBlank() || clean.length > 120 || ownershipBps !in 1..10_000) return
        val old = id?.let { key -> state.value.investments.firstOrNull { it.id == key } }
        val item = Investment(
            id = id ?: UUID.randomUUID().toString(),
            name = clean,
            kind = kind,
            ownershipBps = ownershipBps,
            startEpochDay = startDate.toEpochDay(),
            description = description.trim().take(2_000),
            archived = old?.archived ?: false,
            ledgerScope = ledgerScope
        )
        val defaultAccount = if (id == null && kind == InvestmentKind.STARTUP) InvestmentAccount(UUID.randomUUID().toString(), item.id, "Business bank", InvestmentAccountType.BANK) else null
        val operations = buildList {
            add(FinanceRepository.upsert("INVESTMENT", item.id, "PERSONAL", "SELF", json.encodeToString(item)))
            defaultAccount?.let { add(FinanceRepository.upsert("INVESTMENT_ACCOUNT", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        }
        repository.update(operations) { current ->
            current.copy(
                investments = listOf(item) + current.investments.filterNot { it.id == item.id },
                investmentAccounts = listOfNotNull(defaultAccount) + current.investmentAccounts
            )
        }
        syncManager.schedule()
    }

    fun setInvestmentArchived(id: String, archived: Boolean) {
        val item = state.value.investments.firstOrNull { it.id == id } ?: return
        val updated = item.copy(archived = archived)
        repository.update(listOf(FinanceRepository.upsert("INVESTMENT", updated.id, "PERSONAL", "SELF", json.encodeToString(updated)))) { current ->
            current.copy(investments = listOf(updated) + current.investments.filterNot { it.id == updated.id })
        }
        syncManager.schedule()
    }

    /** Deletes the workspace and every child ledger object in one local transaction/outbox batch. */
    fun deleteInvestment(id: String) {
        val accounts = state.value.investmentAccounts.filter { it.investmentId == id }
        val entries = state.value.investmentEntries.filter { it.investmentId == id }
        val valuations = state.value.investmentValuations.filter { it.investmentId == id }
        val operations = buildList {
            entries.forEach { add(FinanceRepository.delete("INVESTMENT_ENTRY", it.id, "PERSONAL", "SELF")) }
            valuations.forEach { add(FinanceRepository.delete("INVESTMENT_VALUATION", it.id, "PERSONAL", "SELF")) }
            accounts.forEach { add(FinanceRepository.delete("INVESTMENT_ACCOUNT", it.id, "PERSONAL", "SELF")) }
            // Parent last avoids exposing orphaned remote children between bounded batches.
            add(FinanceRepository.delete("INVESTMENT", id, "PERSONAL", "SELF"))
        }
        repository.update(operations) { current -> current.copy(
            investments = current.investments.filterNot { it.id == id },
            investmentAccounts = current.investmentAccounts.filterNot { it.investmentId == id },
            investmentEntries = current.investmentEntries.filterNot { it.investmentId == id },
            investmentValuations = current.investmentValuations.filterNot { it.investmentId == id }
        ) }
        syncManager.schedule()
    }

    fun saveInvestmentAccount(id: String? = null, investmentId: String, name: String, type: InvestmentAccountType) {
        val clean = name.trim()
        if (clean.isBlank() || clean.length > 80 || state.value.investments.none { it.id == investmentId }) return
        val old = id?.let { key -> state.value.investmentAccounts.firstOrNull { it.id == key } }
        val item = InvestmentAccount(id ?: UUID.randomUUID().toString(), investmentId, clean, type, old?.active ?: true)
        repository.update(listOf(FinanceRepository.upsert("INVESTMENT_ACCOUNT", item.id, "PERSONAL", "SELF", json.encodeToString(item)))) { current ->
            current.copy(investmentAccounts = listOf(item) + current.investmentAccounts.filterNot { it.id == item.id })
        }
        syncManager.schedule()
    }

    fun setInvestmentAccountActive(id: String, active: Boolean) {
        val item = state.value.investmentAccounts.firstOrNull { it.id == id } ?: return
        val updated = item.copy(active = active)
        repository.update(listOf(FinanceRepository.upsert("INVESTMENT_ACCOUNT", updated.id, "PERSONAL", "SELF", json.encodeToString(updated)))) { current ->
            current.copy(investmentAccounts = listOf(updated) + current.investmentAccounts.filterNot { it.id == updated.id })
        }
        syncManager.schedule()
    }

    fun saveInvestmentEntry(
        id: String? = null, investmentId: String, type: InvestmentEntryType, amountMinor: Long, category: String,
        personalAccountId: String?, investmentAccountId: String?, toInvestmentAccountId: String?, basisMinor: Long,
        principalMinor: Long, counterparty: String, date: LocalDate, note: String, attachments: List<EntryAttachment> = emptyList()
    ) {
        if (amountMinor <= 0 || basisMinor < 0 || principalMinor < 0 || basisMinor > 999_999_999_999L || principalMinor > amountMinor) return
        if (type == InvestmentEntryType.BUSINESS_TRANSFER && (investmentAccountId == null || toInvestmentAccountId == null || investmentAccountId == toInvestmentAccountId)) return
        val crossesPersonal = type in setOf(InvestmentEntryType.CONTRIBUTION, InvestmentEntryType.DIVIDEND, InvestmentEntryType.OWNER_SALARY, InvestmentEntryType.CAPITAL_RETURN, InvestmentEntryType.INVESTMENT_SALE, InvestmentEntryType.INVESTMENT_FEE)
        if (crossesPersonal && personalAccountId == null) return
        val item = InvestmentEntry(
            id ?: UUID.randomUUID().toString(), investmentId, type, amountMinor, category.trim().ifBlank { type.label }.take(80),
            personalAccountId, investmentAccountId, toInvestmentAccountId, basisMinor, principalMinor,
            counterparty.trim().take(120), date.toEpochDay(), note.trim().take(2_000), attachments.take(3)
        )
        repository.update(listOf(FinanceRepository.upsert("INVESTMENT_ENTRY", item.id, "PERSONAL", "SELF", json.encodeToString(item)))) { current ->
            current.copy(investmentEntries = listOf(item) + current.investmentEntries.filterNot { it.id == item.id })
        }
        syncManager.schedule()
    }

    fun deleteInvestmentEntry(id: String) {
        repository.update(listOf(FinanceRepository.delete("INVESTMENT_ENTRY", id, "PERSONAL", "SELF"))) { current ->
            current.copy(investmentEntries = current.investmentEntries.filterNot { it.id == id })
        }
        syncManager.schedule()
    }

    fun saveInvestmentValuation(id: String? = null, investmentId: String, valueMinor: Long, date: LocalDate, note: String) {
        if (valueMinor < 0) return
        val item = InvestmentValuation(id ?: UUID.randomUUID().toString(), investmentId, valueMinor, date.toEpochDay(), note.trim().take(500))
        repository.update(listOf(FinanceRepository.upsert("INVESTMENT_VALUATION", item.id, "PERSONAL", "SELF", json.encodeToString(item)))) { current ->
            current.copy(investmentValuations = listOf(item) + current.investmentValuations.filterNot { it.id == item.id })
        }
        syncManager.schedule()
    }

    fun deleteInvestmentValuation(id: String) {
        repository.update(listOf(FinanceRepository.delete("INVESTMENT_VALUATION", id, "PERSONAL", "SELF"))) { current ->
            current.copy(investmentValuations = current.investmentValuations.filterNot { it.id == id })
        }
        syncManager.schedule()
    }

    fun updateOwnerName(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        val old = state.value.ownerName
        val profile = ProfilePayload(clean, state.value.currencyCode, state.value.monthStartDay)
        repository.update(listOf(FinanceRepository.upsert("PROFILE", FinanceRepository.stableId("profile"), "PERSONAL", "SELF", json.encodeToString(profile)))) { current ->
            current.copy(
                ownerName = clean,
                groups = current.groups.map { group ->
                    group.copy(
                        members = group.members.map { if (it == old) clean else it },
                        memberAccounts = group.memberAccounts.map { account ->
                            if (account.userId == syncManager.currentUser()?.id) account.copy(displayName = clean) else account
                        },
                        expenses = group.expenses.map { expense ->
                            expense.copy(
                                paidBy = if (expense.paidBy == old) clean else expense.paidBy,
                                participants = expense.participants.map { if (it == old) clean else it }
                            )
                        },
                        settlements = group.settlements.map { settlement ->
                            settlement.copy(
                                from = if (settlement.from == old) clean else settlement.from,
                                to = if (settlement.to == old) clean else settlement.to
                            )
                        }
                    )
                }
            )
        }
        syncManager.schedule()
    }

    /** Saves the profile currency; returns false and changes nothing for a non-ISO code. */
    fun updateCurrency(code: String): Boolean {
        val clean = ledgerCurrencyCodeOrNull(code) ?: return false
        val profile = ProfilePayload(state.value.ownerName, clean, state.value.monthStartDay)
        repository.update(listOf(FinanceRepository.upsert("PROFILE", FinanceRepository.stableId("profile"), "PERSONAL", "SELF", json.encodeToString(profile)))) { it.copy(currencyCode = clean) }
        syncManager.schedule()
        return true
    }

    fun updateColorTheme(theme: AppColorTheme) {
        repository.update { it.copy(colorTheme = theme) }
    }

    fun updateBaseTheme(theme: AppBaseTheme) {
        repository.update { it.copy(baseTheme = theme) }
    }

    fun updateHomePanels(preferences: HomePanelPreferences) {
        repository.update { it.copy(homePanels = preferences) }
    }

    fun updatePrivacyPreferences(preferences: PrivacyPreferences) {
        repository.update { it.copy(privacy = preferences) }
    }

    fun updateInvoiceScanMode(mode: InvoiceScanMode) {
        repository.update { it.copy(invoiceScanMode = mode) }
    }

    fun updateMonthStartDay(day: Int) {
        if (day !in 1..31) return
        val profile = ProfilePayload(state.value.ownerName, state.value.currencyCode, day)
        repository.update(listOf(FinanceRepository.upsert("PROFILE", FinanceRepository.stableId("profile"), "PERSONAL", "SELF", json.encodeToString(profile)))) {
            it.copy(monthStartDay = day)
        }
        syncManager.schedule()
    }

    fun exportJson(): String = repository.exportJson()
    fun importJson(raw: String): Result<Unit> = repository.replaceFromJson(raw).onSuccess {
        entryDrafts.clearAll(); repository.queueInitialUploadIfNeeded(); syncManager.schedule()
    }
    fun reset() { entryDrafts.clearAll(); repository.reset(); viewModelScope.launch { syncManager.logout() } }

    fun serverUrl(): String = syncManager.serverUrl()
    fun register(serverUrl: String, invite: String, username: String, displayName: String, password: String, done: (Result<Unit>) -> Unit) {
        viewModelScope.launch { done(syncManager.register(serverUrl, invite, username, displayName, password).onSuccess { entryDrafts.clearAll() }) }
    }
    fun login(serverUrl: String, username: String, password: String, done: (Result<Unit>) -> Unit) {
        viewModelScope.launch { done(syncManager.login(serverUrl, username, password).onSuccess { entryDrafts.clearAll() }) }
    }
    fun checkUsername(serverUrl: String, username: String, done: (Result<UsernameAvailabilityResponse>) -> Unit) {
        viewModelScope.launch { done(syncManager.usernameAvailability(serverUrl, username)) }
    }
    fun saveProfile(name: String, currency: String, done: (Result<Unit>) -> Unit = {}) {
        if (!updateCurrency(currency)) {
            done(Result.failure(IllegalArgumentException("Enter a valid ISO currency code, such as EUR, USD or INR")))
            return
        }
        if (syncManager.currentUser() == null) {
            updateOwnerName(name)
            done(Result.success(Unit))
        } else viewModelScope.launch { done(syncManager.updateDisplayName(name)) }
    }
    fun logout() { entryDrafts.clearAll(); viewModelScope.launch { syncManager.logout() } }
    fun syncNow(done: (Result<Unit>) -> Unit = {}) { viewModelScope.launch { done(syncManager.syncNow()) } }
    /** Runs in the view model's scope, so leaving the screen never cuts a sync short. */
    fun refreshFromServer() { viewModelScope.launch { syncManager.refreshIfIdle() } }
    fun joinGroup(code: String, done: (Result<String>) -> Unit) { viewModelScope.launch { done(syncManager.joinGroup(code)) } }
    fun createGroupInvite(groupId: String, done: (Result<String>) -> Unit) { viewModelScope.launch { done(syncManager.createGroupInvite(groupId)) } }
    fun createAccountInvite(done: (Result<InviteResponse>) -> Unit) { viewModelScope.launch { done(syncManager.createAccountInvite()) } }
    fun deleteCloudAccount(username: String, password: String, permanent: Boolean, done: (Result<AccountDeletionResponse>) -> Unit) {
        viewModelScope.launch { done(syncManager.deleteAccount(username, password, permanent).onSuccess { entryDrafts.clearAll() }) }
    }

    override fun onCleared() {
        entryDrafts.clearAll()
        assistant.shutdown()
        super.onCleared()
    }
}

internal fun deleteExpenseSetFromState(state: FinanceState, id: String, deleteEntries: Boolean): FinanceState = state.copy(
    expenseSets = state.expenseSets.filterNot { it.id == id },
    transactions = if (deleteEntries) state.transactions.filterNot { it.expenseSetId == id }
    else state.transactions.map { if (it.expenseSetId == id) it.copy(expenseSetId = null) else it }
)

fun simplifyDebts(group: FriendGroup): List<Debt> {
    val balances = groupBalances(group)
    val debtors = balances.filterValues { it < 0 }.map { it.key to -it.value }.toMutableList()
    val creditors = balances.filterValues { it > 0 }.map { it.key to it.value }.toMutableList()
    val result = mutableListOf<Debt>()
    var d = 0
    var c = 0
    while (d < debtors.size && c < creditors.size) {
        val amount = minOf(debtors[d].second, creditors[c].second)
        if (amount > 0) result += Debt(debtors[d].first, creditors[c].first, amount)
        debtors[d] = debtors[d].copy(second = debtors[d].second - amount)
        creditors[c] = creditors[c].copy(second = creditors[c].second - amount)
        if (debtors[d].second == 0L) d++
        if (creditors[c].second == 0L) c++
    }
    return result
}
