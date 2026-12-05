package com.venusta.app

import android.content.Context
import android.net.Uri
import com.venusta.app.data.TransactionType
import com.venusta.app.data.incomeCategories
import com.venusta.app.domain.CurrencyUnit
import com.venusta.app.domain.Money
import com.venusta.app.data.AssistantLocalStore
import com.venusta.app.data.FinanceRepository
import com.venusta.app.data.FinanceState
import com.venusta.app.data.InvoiceScanMode
import com.venusta.app.data.StoredPendingConfirmation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

enum class AssistantMessageRole { USER, ASSISTANT, STATUS }

data class AssistantUiMessage(
    val id: String,
    val role: AssistantMessageRole,
    val text: String,
    val authoritative: Boolean = false,
    /** The record this message saved; the chat shows it as a card that opens the record for editing. */
    val saved: SavedRecordRef? = null,
    /** What Undo puts back for the change this message reports, until the chat is cleared. */
    val undo: AssistantUndo? = null
)

enum class SavedRecordKind { TRANSACTION, LOAN, TRANSFER, LOAN_PAYMENT, INVESTMENT_ENTRY }

data class SavedRecordRef(val kind: SavedRecordKind, val id: String) {
    /** Stored form, "KIND:id". */
    fun encode(): String = "${kind.name}:$id"

    companion object {
        fun decode(value: String?): SavedRecordRef? {
            val kind = value?.substringBefore(':', "")?.let { name -> SavedRecordKind.entries.firstOrNull { it.name == name } } ?: return null
            return value.substringAfter(':').takeIf { it.isNotBlank() }?.let { SavedRecordRef(kind, it) }
        }
    }
}

data class AssistantUiState(
    val conversationId: String = "",
    val messages: List<AssistantUiMessage> = emptyList(),
    val partial: String = "",
    val busy: Boolean = false,
    val runtimeInstalled: Boolean = false,
    val remoteConfigured: Boolean = false,
    val remoteStatus: RemoteInferenceStatus? = null,
    val remoteStatusError: String? = null,
    val pending: StoredPendingConfirmation? = null,
    /** Entries prepared by the assistant, one card each, waiting for the user's Save. */
    val entryDrafts: List<AssistantEntryDraft> = emptyList(),
    /** A plain progress line, such as the invoice scan stage. Model output never goes here. */
    val progressLabel: String = "",
    val error: String? = null,
    val settings: FinanceAssistantSettings = FinanceAssistantSettings(),
    val telemetry: AssistantSessionTelemetry = AssistantSessionTelemetry(),
    val lifetimeTelemetry: AssistantLifetimeTelemetry = AssistantLifetimeTelemetry()
) {
    val inferenceAvailable: Boolean get() = runtimeInstalled || remoteConfigured
}

data class AssistantTraceEvent(
    val id: String = UUID.randomUUID().toString(),
    val timeMillis: Long = System.currentTimeMillis(),
    val label: String,
    val detail: String
)

data class AssistantSessionTelemetry(
    val modelId: String = "gemma-4-e2b-it",
    val modelName: String = "Gemma 4 E2B",
    val backend: String = "Not connected",
    val requestCount: Int = 0,
    val toolCallCount: Int = 0,
    val promptTokensProcessed: Int = 0,
    val cachedPromptTokens: Int = 0,
    val outputTokensGenerated: Int = 0,
    val totalTokensUsed: Int = 0,
    val estimatedContextTokens: Int = 0,
    val contextLimit: Int = 4_096,
    val lastGenerationMilliseconds: Long = 0,
    val totalGenerationMilliseconds: Long = 0,
    val lastTimeToFirstTokenMilliseconds: Long = 0,
    val lastQueueMilliseconds: Long = 0,
    val lastNetworkMilliseconds: Long = 0,
    val lastTokensPerSecond: Double = 0.0,
    val localRequestCount: Int = 0,
    val remoteRequestCount: Int = 0,
    val trace: List<AssistantTraceEvent> = emptyList()
)

class FinanceAssistantController(
    context: Context,
    private val scope: CoroutineScope,
    private val repository: FinanceRepository = FinanceRepository.get(context)
) {
    private val appContext = context.applicationContext
    private val runtime = AiRuntimeClient(appContext)
    private val remote = RemoteResponsesClient(appContext)
    private val store = AssistantLocalStore(appContext)
    private val settingsStore = FinanceAssistantSettingsStore(appContext)
    private val telemetryStore = AssistantTelemetryStore(appContext)
    private val tools = FinanceAssistantTools(repository)
    private val _state = MutableStateFlow(
        AssistantUiState(
            runtimeInstalled = runtime.isInstalled(),
            remoteConfigured = remote.isConfigured(),
            settings = settingsStore.load(),
            lifetimeTelemetry = telemetryStore.load()
        )
    )
    val state: StateFlow<AssistantUiState> = _state.asStateFlow()
    private var inferenceSession: AiInferenceSession? = null
    // The ledger overview already in the current session, so it is sent again only when it changes.
    private var overviewSession: AiInferenceSession? = null
    private var overviewSent: String? = null
    private var activeJob: Job? = null

    /** Applies a basic app setting for the assistant; the ViewModel sets it, since it owns the setters. */
    var settingApplier: ((key: String, value: String) -> Boolean)? = null

    init {
        scope.launch(Dispatchers.IO) {
            val id = store.latestConversationId() ?: UUID.randomUUID().toString().also {
                store.openConversation(it, "Assistant", System.currentTimeMillis())
            }
            val messages = store.messages(id).mapNotNull { stored ->
                val role = when (stored.role) {
                    "USER" -> AssistantMessageRole.USER
                    "ASSISTANT" -> AssistantMessageRole.ASSISTANT
                    else -> null
                } ?: return@mapNotNull null
                AssistantUiMessage(stored.id, role, stored.content, stored.state == "AUTHORITATIVE", SavedRecordRef.decode(stored.savedRecord), AssistantUndo.decode(stored.undo))
            }
            // Confirmations from older builds used a different command path. Retire them;
            // entries prepared now live only in memory until the user taps Save.
            store.activePending(id)?.let { store.setPendingState(it.id, "CANCELLED") }
            _state.value = _state.value.copy(conversationId = id, messages = messages, pending = null)
        }
    }

    fun refreshRuntimeStatus() {
        val configured = remote.isConfigured()
        _state.value = _state.value.copy(
            runtimeInstalled = runtime.isInstalled(),
            remoteConfigured = configured,
            remoteStatus = _state.value.remoteStatus.takeIf { configured },
            remoteStatusError = _state.value.remoteStatusError.takeIf { configured }
        )
        if (configured) testRemoteInference()
    }

    fun testRemoteInference() {
        if (!remote.isConfigured()) {
            _state.value = _state.value.copy(remoteConfigured = false, remoteStatus = null, remoteStatusError = "Sign in to Venusta sync first")
            return
        }
        scope.launch {
            runCatching { remote.status() }
                .onSuccess { _state.value = _state.value.copy(remoteConfigured = true, remoteStatus = it, remoteStatusError = null) }
                .onFailure { _state.value = _state.value.copy(remoteConfigured = true, remoteStatus = null, remoteStatusError = userError(it)) }
        }
    }

    fun resetLifetimeTelemetry() {
        _state.value = _state.value.copy(lifetimeTelemetry = telemetryStore.reset())
    }

    fun openRuntimeApp(): Boolean = runtime.openRuntime()

    fun updateSettings(value: FinanceAssistantSettings) {
        val bounded = value.copy(
            systemPrompt = value.systemPrompt.take(32_000),
            contextTokens = value.contextTokens.coerceIn(512, 16_384),
            maxOutputTokens = value.maxOutputTokens.coerceIn(64, 1_024),
            temperature = value.temperature.coerceIn(0.0, 2.0),
            topK = value.topK.coerceIn(1, 128),
            topP = value.topP.coerceIn(0.01, 1.0),
            maxToolCalls = value.maxToolCalls.coerceIn(1, 10)
        )
        settingsStore.save(bounded)
        activeJob?.cancel()
        scope.launch {
            inferenceSession?.close()
            inferenceSession = null
            _state.value = _state.value.copy(
                settings = bounded,
                busy = false,
                partial = "",
                telemetry = AssistantSessionTelemetry(contextLimit = bounded.contextTokens)
            )
        }
    }

    fun restoreSettings() = updateSettings(settingsStore.restoreDefaults())

    fun send(text: String, screen: String, financeState: FinanceState) {
        val clean = text.trim().take(2_000)
        if (clean.isBlank() || _state.value.busy) return
        // Busy is set before the coroutine starts, so a quick second tap cannot send the turn twice.
        _state.value = _state.value.copy(busy = true, partial = "", error = null)
        activeJob = scope.launch {
            try {
                ensureConversation()
                val message = AssistantUiMessage(UUID.randomUUID().toString(), AssistantMessageRole.USER, clean)
                _state.value = _state.value.copy(messages = _state.value.messages + message)
                withContext(Dispatchers.IO) { store.saveMessage(message.id, _state.value.conversationId, "USER", clean, "DELIVERED", message.id, System.currentTimeMillis()) }
                try {
                    runToolLoop(clean, screen, financeState)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    // A failed turn can leave the session full, closed, disconnected, or
                    // waiting on an unanswered tool call. Open a fresh one next time.
                    runCatching { inferenceSession?.close() }
                    inferenceSession = null
                    val error = userError(failure)
                    addAssistantMessage(error, authoritative = false)
                    _state.value = _state.value.copy(error = error)
                }
            } finally {
                _state.value = _state.value.copy(busy = false, partial = "", progressLabel = "")
            }
        }
    }

    /**
     * The ViewModel saves the draft through the normal Finance checks, then reports here. With the ledger
     * [before] the save, the message keeps exactly what changed, so Undo can put it back later.
     */
    fun entrySaved(before: com.venusta.app.data.FinanceState?, draft: AssistantEntryDraft, saved: Boolean, detail: String = "", record: SavedRecordRef? = null, currencyCode: String = "") {
        if (_state.value.entryDrafts.none { it.id == draft.id }) return
        if (saved) _state.value = _state.value.copy(entryDrafts = _state.value.entryDrafts.filterNot { it.id == draft.id })
        val changes = if (saved && before != null) LedgerRecords.diff(before, repository.state.value) else emptyList()
        scope.launch {
            val text = when {
                saved && draft.change != null -> draft.change.doneText() + detail.let { if (it.isBlank()) "" else " $it" }
                saved && record != null -> savedSummary(draft) { money(it, currencyCode) } + detail.let { if (it.isBlank()) "" else " $it" }
                saved -> "Saved to your ledger." + detail.let { if (it.isBlank()) "" else " $it" }
                draft.change != null -> "Venusta could not make this change. ${detail.ifBlank { "Check it in the app." }}"
                else -> "Venusta could not save this entry. ${detail.ifBlank { "Open Review to correct it." }}"
            }
            addAssistantMessage(text, authoritative = saved, saved = record, undo = changes.takeIf { it.isNotEmpty() }?.let { AssistantUndo(text, records = it) })
        }
    }

    /** Applies a setting the assistant changed, and reports it with Undo. */
    private suspend fun applySetting(change: AssistantSettingChange) {
        val applied = settingApplier?.invoke(change.key, change.after) == true
        val text = if (applied) change.doneText() else "Venusta could not change ${change.label}."
        addAssistantMessage(text, authoritative = applied, undo = if (applied) AssistantUndo(text, settingKey = change.key, settingBefore = change.before, settingAfter = change.after) else null)
    }

    fun undoFor(messageId: String): AssistantUndo? = _state.value.messages.firstOrNull { it.id == messageId }?.undo

    /** The change behind [messageId] was undone: its button becomes "Undone", and the chat says so. */
    fun markUndone(messageId: String) {
        val message = _state.value.messages.firstOrNull { it.id == messageId } ?: return
        val undone = message.undo?.copy(undone = true) ?: return
        _state.value = _state.value.copy(messages = _state.value.messages.map { if (it.id == messageId) it.copy(undo = undone) else it })
        scope.launch {
            withContext(Dispatchers.IO) { store.saveUndo(messageId, undone.encode()) }
            addAssistantMessage("Undid \u201c" + undone.label.removePrefix("Saved ").replaceFirstChar(Char::lowercase).substringBefore(" Tap Edit").removeSuffix(".") + "\u201d.", authoritative = true)
        }
    }

    fun undoFailed(reason: String) {
        scope.launch { addAssistantMessage(reason, authoritative = false) }
    }

    /** The user picked another account on the card. Finance checks it again on Save. */
    fun changeDraftAccount(draftId: String, accountId: String, accountName: String) {
        _state.value = _state.value.copy(entryDrafts = _state.value.entryDrafts.map { draft ->
            if (draft.id != draftId) draft else draft.copy(
                accountId = accountId, accountName = accountName,
                warnings = draft.warnings.filterNot { it.startsWith("No account was named") || it == "There is no active account." }
            )
        })
    }

    /** Cancels one card, or every card and any pending action when [draftId] is null. */
    fun cancelPending(draftId: String? = null) {
        val before = _state.value.entryDrafts
        val remaining = if (draftId == null) emptyList() else before.filterNot { it.id == draftId }
        _state.value = _state.value.copy(pending = if (draftId == null) null else _state.value.pending, entryDrafts = remaining)
        if (remaining.size < before.size) scope.launch { addAssistantMessage("Cancelled. Nothing was saved.", false) }
    }

    /**
     * Reads an invoice photo with the same pipeline as Scan invoice. When the AI Runtime is installed,
     * the vision model and OCR read it independently and their totals are compared.
     */
    fun scanPhoto(uri: Uri, financeState: FinanceState, mode: InvoiceScanMode) {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, progressLabel = "Reading the invoice", error = null, entryDrafts = emptyList())
        activeJob = scope.launch {
            try {
                ensureConversation()
                val message = AssistantUiMessage(UUID.randomUUID().toString(), AssistantMessageRole.USER, "Invoice photo")
                _state.value = _state.value.copy(messages = _state.value.messages + message)
                withContext(Dispatchers.IO) { store.saveMessage(message.id, _state.value.conversationId, "USER", message.text, "DELIVERED", message.id, System.currentTimeMillis()) }
                // Scanned documents start as expenses, so lines get expense categories; Review can switch to Income.
                val categories = financeState.availableExpenseCategories()
                val scanMode = if (runtime.isInstalled()) InvoiceScanMode.LOCAL_VISION_AI else mode
                OnDeviceInvoiceScanner(appContext).scan(
                    uri, categories, financeState.categoryHistoryExamples(), scanMode,
                    crossCheck = true, currencyCode = financeState.currencyCode
                ) { progress ->
                    _state.value = _state.value.copy(progressLabel = progress.stage.title)
                }.onSuccess { analysis ->
                    val draft = invoiceDraft(analysis, uri, financeState)
                    _state.value = _state.value.copy(entryDrafts = listOf(draft))
                    addAssistantMessage(entryReadyMessage(draft) { money(it, financeState.currencyCode) } +
                        if (draft.canSaveDirectly) "" else " Some details need your review first.", authoritative = true)
                }.onFailure { failure ->
                    if (failure is CancellationException) throw failure
                    addAssistantMessage(failure.message ?: "This invoice could not be read. Try a sharper photo.", false)
                }
            } finally {
                _state.value = _state.value.copy(busy = false, partial = "", progressLabel = "")
            }
        }
    }

    fun clearConversation() {
        activeJob?.cancel()
        scope.launch {
            inferenceSession?.close()
            inferenceSession = null
            val oldId = _state.value.conversationId
            withContext(Dispatchers.IO) { if (oldId.isNotBlank()) store.closeAndClear(oldId, System.currentTimeMillis()) }
            val id = UUID.randomUUID().toString()
            withContext(Dispatchers.IO) { store.openConversation(id, "Assistant", System.currentTimeMillis()) }
            val settings = settingsStore.load()
            _state.value = AssistantUiState(
                conversationId = id,
                runtimeInstalled = runtime.isInstalled(),
                remoteConfigured = remote.isConfigured(),
                settings = settings,
                telemetry = AssistantSessionTelemetry(contextLimit = settings.contextTokens),
                lifetimeTelemetry = telemetryStore.load()
            )
        }
    }

    fun shutdown() {
        activeJob?.cancel()
        scope.launch { inferenceSession?.close(); inferenceSession = null }
    }

    private suspend fun ensureConversation() {
        if (_state.value.conversationId.isNotBlank()) return
        val id = UUID.randomUUID().toString()
        withContext(Dispatchers.IO) { store.openConversation(id, "Assistant", System.currentTimeMillis()) }
        _state.value = _state.value.copy(conversationId = id)
    }

    private suspend fun ensureInferenceSession(overview: String? = null): AiInferenceSession {
        inferenceSession?.let { return it }
        val settings = _state.value.settings
        // The overview is background for the whole session, so user turns stay short requests.
        val config = AiRuntimeSessionConfig(
            clientName = "Venusta assistant",
            systemPrompt = assistantSystemPrompt(settings, overview),
            modelId = "gemma-4-e2b-it",
            capabilities = setOf("TEXT"),
            enableMtp = settings.enableMtp,
            enableResponseFormat = settings.enableResponseFormat,
            maxOutputTokens = settings.maxOutputTokens,
            contextTokens = settings.contextTokens,
            temperature = settings.temperature,
            topK = settings.topK,
            topP = settings.topP,
            seed = settings.seed,
            sessionId = _state.value.conversationId
        )
        val opened = when (settings.inferenceLocation) {
            FinanceAssistantInferenceLocation.ON_DEVICE -> {
                require(runtime.isInstalled()) { "Install or open Nimbus AI Runtime to use on-device inference" }
                trace("Session", "Opening retained on-device Gemma 4 E2B session")
                runtime.openSession(config)
            }
            FinanceAssistantInferenceLocation.PRIVATE_SERVER -> {
                require(remote.isConfigured()) { "Sign in to your private Venusta server before using server inference" }
                val status = remote.status()
                require(status.ready) { "Private inference is preparing. Try again shortly." }
                _state.value = _state.value.copy(
                    remoteStatus = status,
                    remoteStatusError = null,
                    telemetry = _state.value.telemetry.copy(contextLimit = status.contextLimit)
                )
                trace("Session", "Opening retained private-server Responses session")
                remote.openSession(config)
            }
            FinanceAssistantInferenceLocation.AUTOMATIC -> {
                val remoteAttempt = if (remote.isConfigured()) runCatching {
                    val status = remote.status(quick = true)
                    require(status.ready) { "Private inference is preparing. Try again shortly." }
                    _state.value = _state.value.copy(
                        remoteStatus = status,
                        remoteStatusError = null,
                        telemetry = _state.value.telemetry.copy(contextLimit = status.contextLimit)
                    )
                    trace("Session", "Automatic mode selected the private server")
                    remote.openSession(config)
                } else null
                remoteAttempt?.getOrNull() ?: run {
                    remoteAttempt?.exceptionOrNull()?.let {
                        trace("Fallback", "Private server was unavailable before session start; using this phone")
                        _state.value = _state.value.copy(remoteStatusError = userError(it))
                    }
                    require(runtime.isInstalled()) {
                        remoteAttempt?.exceptionOrNull()?.message
                            ?: "Install Nimbus AI Runtime or sign in to a private Venusta server"
                    }
                    trace("Session", "Opening retained on-device Gemma 4 E2B session")
                    runtime.openSession(config)
                }
            }
        }
        return opened.also {
            inferenceSession = it
            if (overview != null) {
                overviewSession = it
                overviewSent = overview
                trace("Context", "Gave the session a ledger overview: accounts, balances, loans, investments and categories")
            }
        }
    }

    private suspend fun runToolLoop(userText: String, screen: String, financeState: FinanceState) {
        val overview = FinanceAssistantTools.ledgerOverview(financeState, LocalDate.now())
        val session = ensureInferenceSession(overview)
        // Within a session, only a changed ledger is sent again, as a short update.
        val sendUpdate = overviewSession !== session || overviewSent != overview
        val request = assistantTurnRequest(
            financeState, screen, LocalDate.now(), repository.syncState.value.pending.size,
            overview.takeIf { sendUpdate }, userText
        )
        if (sendUpdate) {
            overviewSession = session
            overviewSent = overview
            trace("Context", "The ledger changed; sent the new overview")
        }
        trace("Model", "Understanding the request on the ${screen.lowercase()} screen")
        val settings = _state.value.settings
        val runner = AssistantTurnRunner(
            tools, settings.maxToolCalls,
            assistantToolResultLimit(settings.contextTokens, settings.maxOutputTokens, settings.systemPrompt.length)
        )
        // Cards from this turn replace unsaved cards from an earlier one.
        val turnDrafts = mutableListOf<AssistantEntryDraft>()
        val outcome = runner.run(session, request, userText, _state.value.conversationId, object : AssistantTurnListener {
            override fun onDelta(text: String) {
                _state.value = _state.value.copy(partial = (_state.value.partial + text).takeLast(4_000))
            }
            override fun onUsage(usage: AiInferenceUsage) = recordUsage(usage)
            override fun onTrace(label: String, detail: String) = trace(label, detail)
            override fun onToolCall(name: String, arguments: JSONObject) {
                _state.value = _state.value.copy(
                    telemetry = _state.value.telemetry.copy(toolCallCount = _state.value.telemetry.toolCallCount + 1)
                )
            }
            override fun onToolResult(draft: AssistantEntryDraft?) {
                _state.value = _state.value.copy(partial = "")
                // A setting is applied when the turn ends; it never shows as a card.
                if (draft != null && draft.setting == null) {
                    turnDrafts += draft
                    _state.value = _state.value.copy(entryDrafts = turnDrafts.toList())
                }
            }
        })
        when (outcome) {
            is AssistantTurnOutcome.Answer -> addAssistantMessage(outcome.text, outcome.authoritative)
            is AssistantTurnOutcome.Clarification -> addAssistantMessage(outcome.text, false)
            is AssistantTurnOutcome.Entries -> {
                val cards = outcome.drafts.filter { it.setting == null }
                _state.value = _state.value.copy(entryDrafts = cards)
                outcome.drafts.mapNotNull { it.setting }.forEach { applySetting(it) }
                if (cards.isNotEmpty()) addAssistantMessage(entriesReadyMessage(cards) { money(it, financeState.currencyCode) }, authoritative = true)
                outcome.question?.let { addAssistantMessage(it, false) }
            }
        }
    }

    private suspend fun addAssistantMessage(text: String, authoritative: Boolean, saved: SavedRecordRef? = null, undo: AssistantUndo? = null) {
        val clean = text.trim().take(4_000)
        if (clean.isBlank()) return
        val message = AssistantUiMessage(UUID.randomUUID().toString(), AssistantMessageRole.ASSISTANT, clean, authoritative, saved, undo)
        _state.value = _state.value.copy(messages = _state.value.messages + message)
        withContext(Dispatchers.IO) {
            store.saveMessage(message.id, _state.value.conversationId, "ASSISTANT", clean, if (authoritative) "AUTHORITATIVE" else "DELIVERED", null, System.currentTimeMillis(), saved?.encode(), undo?.encode())
        }
    }

    private fun userError(failure: Throwable): String = failure.message?.substringAfterLast(": ")?.take(300)
        ?.ifBlank { null } ?: "The assistant could not complete that request safely"

    private fun recordUsage(usage: AiInferenceUsage) {
        val current = _state.value.telemetry
        val remoteRequest = usage.backend.contains("Private server", ignoreCase = true)
        val lifetime = telemetryStore.record(usage)
        _state.value = _state.value.copy(telemetry = current.copy(
            modelId = usage.modelId.ifBlank { current.modelId },
            modelName = usage.modelName.ifBlank { current.modelName },
            backend = usage.backend.ifBlank { current.backend },
            requestCount = current.requestCount + 1,
            promptTokensProcessed = current.promptTokensProcessed + usage.promptTokens,
            cachedPromptTokens = current.cachedPromptTokens + usage.cachedPromptTokens,
            outputTokensGenerated = current.outputTokensGenerated + usage.outputTokens,
            totalTokensUsed = current.totalTokensUsed + usage.totalTokens,
            estimatedContextTokens = usage.estimatedContextTokens,
            contextLimit = usage.contextLimit.takeIf { it > 0 } ?: current.contextLimit,
            lastGenerationMilliseconds = usage.generationMilliseconds,
            totalGenerationMilliseconds = current.totalGenerationMilliseconds + usage.generationMilliseconds,
            lastTimeToFirstTokenMilliseconds = usage.timeToFirstTokenMilliseconds,
            lastQueueMilliseconds = usage.queueMilliseconds,
            lastNetworkMilliseconds = usage.networkMilliseconds,
            lastTokensPerSecond = usage.tokensPerSecond,
            localRequestCount = current.localRequestCount + if (remoteRequest) 0 else 1,
            remoteRequestCount = current.remoteRequestCount + if (remoteRequest) 1 else 0
        ), lifetimeTelemetry = lifetime)
    }

    private fun trace(label: String, detail: String) {
        val current = _state.value.telemetry
        _state.value = _state.value.copy(
            telemetry = current.copy(trace = (current.trace + AssistantTraceEvent(label = label, detail = detail)).takeLast(40))
        )
    }
}

/**
 * True when every number in the answer also appears in the Finance tool results,
 * ignoring thousands separators. Only then is the answer labelled as calculated by Finance.
 */
/** The same format as the entry card, so the message and the card show one amount the same way. */
private fun money(minor: Long, currencyCode: String): String = com.venusta.app.ui.money(minor, currencyCode)

/** Turns a scanned invoice into a draft. Only a clean, balanced scan can be saved with one tap. */
internal fun invoiceDraft(analysis: InvoiceAnalysis, uri: Uri?, state: FinanceState): AssistantEntryDraft {
    val account = state.financialAccounts.firstOrNull { it.active }
    val type = if (analysis.suggestedRecordType == ScannedRecordType.INCOME) TransactionType.INCOME else TransactionType.EXPENSE
    val warnings = buildList {
        addAll(analysis.warnings)
        if (!analysis.balancesExactly) add("The items do not add up to the printed total.")
        if (analysis.suggestedRecordType !in setOf(ScannedRecordType.EXPENSE, ScannedRecordType.INCOME)) {
            add("This looks like a ${analysis.suggestedRecordType.label.lowercase()}, not a plain expense or income.")
        }
        if (account == null) add("There is no active account.")
    }.distinct()
    val categories = analysis.lines.map { it.category }.distinctBy { it.lowercase() }
    return AssistantEntryDraft(
        source = AssistantEntrySource.PHOTO, type = type, amountMinor = analysis.totalMinor,
        category = categories.singleOrNull() ?: "Mixed", accountId = account?.id.orEmpty(), accountName = account?.name.orEmpty(),
        date = analysis.date, note = analysis.merchant, paymentMethod = analysis.paymentMethod,
        minuteOfDay = analysis.transactionMinuteOfDay, lines = analysis.lines, imageUri = uri,
        warnings = warnings, totalCrossChecked = analysis.totalCrossChecked, analysis = analysis
    )
}

internal fun numbersAreGrounded(message: String, toolResults: String): Boolean {
    val source = toolResults.replace(",", "")
    return Regex("\\d[\\d,]*(?:\\.\\d+)?").findAll(message)
        .map { it.value.replace(",", "") }
        .all { it in source }
}

internal fun directiveRepairRequest(failure: Throwable?): String {
    val error = jsonString(failure?.message?.take(160) ?: "Invalid assistant directive")
    val instruction = jsonString(
        "Output exactly one JSON object and nothing else. Use {\"type\":\"tool_call\",\"id\":\"1\",\"name\":\"tool\",\"arguments\":{}} " +
            "or {\"type\":\"final\",\"message\":\"answer\"} or {\"type\":\"clarification\",\"message\":\"question\"}. Retry the same request."
    )
    return "{\"protocol_error\":$error,\"instruction\":$instruction}"
}

private fun jsonString(value: String): String = buildString(value.length + 2) {
    append('"')
    value.forEach { character ->
        when (character) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (character.code < 0x20) append("\\u%04x".format(character.code)) else append(character)
        }
    }
    append('"')
}
