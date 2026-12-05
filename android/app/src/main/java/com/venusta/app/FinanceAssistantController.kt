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
    /** The record this message saved, so the chat can open it for editing. Kept only for this app run. */
    val saved: SavedRecordRef? = null
)

enum class SavedRecordKind { TRANSACTION, LOAN }

data class SavedRecordRef(val kind: SavedRecordKind, val id: String)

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
    /** An entry prepared by the assistant, waiting for the user's Save. */
    val entryDraft: AssistantEntryDraft? = null,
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
                AssistantUiMessage(stored.id, role, stored.content, stored.state == "AUTHORITATIVE")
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

    /** The ViewModel saves the draft through the normal Finance checks, then reports here. */
    fun entrySaved(draft: AssistantEntryDraft, saved: Boolean, detail: String = "", record: SavedRecordRef? = null, currencyCode: String = "") {
        if (_state.value.entryDraft?.id != draft.id) return
        _state.value = _state.value.copy(entryDraft = if (saved) null else draft)
        scope.launch {
            addAssistantMessage(
                when {
                    saved && record != null -> savedSummary(draft) { money(it, currencyCode) } + detail.let { if (it.isBlank()) "" else " $it" }
                    saved -> "Saved to your ledger." + detail.let { if (it.isBlank()) "" else " $it" }
                    else -> "Venusta could not save this entry. ${detail.ifBlank { "Open Review to correct it." }}"
                },
                authoritative = saved,
                saved = record
            )
        }
    }

    /** The user picked another account on the card. Finance checks it again on Save. */
    fun changeDraftAccount(accountId: String, accountName: String) {
        val draft = _state.value.entryDraft ?: return
        _state.value = _state.value.copy(entryDraft = draft.copy(
            accountId = accountId, accountName = accountName,
            warnings = draft.warnings.filterNot { it.startsWith("No account was named") || it == "There is no active account." }
        ))
    }

    fun cancelPending() {
        val hadDraft = _state.value.entryDraft != null
        _state.value = _state.value.copy(pending = null, entryDraft = null)
        if (hadDraft) scope.launch { addAssistantMessage("Cancelled. Nothing was saved.", false) }
    }

    /**
     * Reads an invoice photo with the same pipeline as Scan invoice. When the AI Runtime is installed,
     * the vision model and OCR read it independently and their totals are compared.
     */
    fun scanPhoto(uri: Uri, financeState: FinanceState, mode: InvoiceScanMode) {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, progressLabel = "Reading the invoice", error = null, entryDraft = null)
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
                    _state.value = _state.value.copy(entryDraft = draft)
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
        val background = overview?.let { "\nLedger overview (background facts, not a request):\n$it" }.orEmpty()
        val config = AiRuntimeSessionConfig(
            clientName = "Venusta assistant",
            systemPrompt = settings.systemPrompt + "\nResponse style: " + settings.responseStyle.instruction + background,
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
        val request = JSONObject()
            .put("session_context", JSONObject(FinanceAssistantTools.contextJson(financeState, screen, LocalDate.now(), repository.syncState.value.pending.size)))
            .apply { if (sendUpdate) put("ledger_update", overview) }
            .put("user_message", userText)
            .toString()
        if (sendUpdate) {
            overviewSession = session
            overviewSent = overview
            trace("Context", "The ledger changed; sent the new overview")
        }
        trace("Model", "Understanding the request on the ${screen.lowercase()} screen")
        var response = session.sendUserMessageDetailed(request) { delta ->
            _state.value = _state.value.copy(partial = (_state.value.partial + delta).takeLast(4_000))
        }
        recordUsage(response.usage)
        var raw = response.text
        var usedFinanceData = false
        val toolResults = StringBuilder()
        var awaitingToolCorrection = false
        var auditedUngroundedFinal = false
        var preparedDraft: AssistantEntryDraft? = null
        repeat(_state.value.settings.maxToolCalls) {
            val parsed = runCatching { AssistantDirectiveParser.parse(raw) }
            if (parsed.isFailure) {
                trace("Protocol", "The model response needed a bounded JSON repair: " + raw.replace('\n', ' ').take(160))
                response = session.sendUserMessageDetailed(directiveRepairRequest(parsed.exceptionOrNull())) { delta ->
                    _state.value = _state.value.copy(partial = (_state.value.partial + delta).takeLast(4_000))
                }
                recordUsage(response.usage)
                raw = response.text
                return@repeat
            }
            when (val directive = parsed.getOrThrow()) {
                is AssistantModelDirective.Clarification -> {
                    if (!usedFinanceData && !auditedUngroundedFinal) {
                        // A named group, loan or account can usually be looked up instead of asked about.
                        auditedUngroundedFinal = true
                        trace("Grounding", "Gemma asked a question before using a tool; checking once")
                        response = session.sendUserMessageDetailed(ungroundedFinalAuditRequest(userText)) { delta ->
                            _state.value = _state.value.copy(partial = (_state.value.partial + delta).takeLast(4_000))
                        }
                        recordUsage(response.usage)
                        raw = response.text
                        return@repeat
                    }
                    trace("Clarification", "The model requested one missing detail")
                    addAssistantMessage(directive.message, false)
                    return
                }
                is AssistantModelDirective.Final -> {
                    if (awaitingToolCorrection) {
                        trace("Correction", "Gemma tried to answer before correcting the failed tool call")
                        response = session.sendUserMessageDetailed(
                            "{\"protocol_error\":\"The previous tool call failed.\",\"instruction\":\"Use the supplied mistake and correction, then send a corrected tool_call before answering.\"}"
                        ) { delta ->
                            _state.value = _state.value.copy(partial = (_state.value.partial + delta).takeLast(4_000))
                        }
                        recordUsage(response.usage)
                        raw = response.text
                        return@repeat
                    }
                    // Every tool-free answer is checked once, even when its numbers appear in the overview:
                    // the model may describe an entry it never prepared.
                    if (!usedFinanceData && !auditedUngroundedFinal) {
                        auditedUngroundedFinal = true
                        trace("Grounding", "Gemma produced a tool-free final; checking it in the same retained session")
                        response = session.sendUserMessageDetailed(ungroundedFinalAuditRequest(userText)) { delta ->
                            _state.value = _state.value.copy(partial = (_state.value.partial + delta).takeLast(4_000))
                        }
                        recordUsage(response.usage)
                        raw = response.text
                        return@repeat
                    }
                    preparedDraft?.let { draft ->
                        // The card is the truth; a model's wording could claim the entry was saved.
                        trace("Entry", "Prepared an entry for the user to confirm")
                        addAssistantMessage(entryReadyMessage(draft) { money(it, financeState.currencyCode) }, authoritative = true)
                        return
                    }
                    val grounded = usedFinanceData && numbersAreGrounded(directive.message, toolResults.toString())
                    trace("Answer", when {
                        grounded -> "Answered from Finance tool results"
                        usedFinanceData -> "Answer contains numbers that are not in the Finance results"
                        else -> "Answered without a financial claim"
                    })
                    addAssistantMessage(directive.message, authoritative = grounded)
                    return
                }
                is AssistantModelDirective.ToolCall -> {
                    trace("Tool", "${directive.name} ${directive.arguments.toString().take(200)}")
                    _state.value = _state.value.copy(
                        telemetry = _state.value.telemetry.copy(toolCallCount = _state.value.telemetry.toolCallCount + 1)
                    )
                    val result = withContext(Dispatchers.IO) {
                        tools.execute(_state.value.conversationId, directive.name, directive.arguments)
                    }
                    _state.value = _state.value.copy(partial = "")
                    val settings = _state.value.settings
                    val deliveredResult = compactAssistantToolResult(
                        result.resultJson,
                        assistantToolResultLimit(settings.contextTokens, settings.maxOutputTokens, settings.systemPrompt.length)
                    )
                    val status = runCatching { JSONObject(deliveredResult).optString("status") }.getOrDefault("ERROR")
                    result.draft?.takeIf { status == "OK" }?.let { draft ->
                        preparedDraft = draft
                        _state.value = _state.value.copy(entryDraft = draft)
                    }
                    if (status == "OK") {
                        usedFinanceData = true
                        toolResults.append(deliveredResult)
                        awaitingToolCorrection = false
                        trace("Venusta", if (result.draft != null) "Prepared an unsaved entry" else "Returned validated read-only data to Gemma")
                    } else {
                        val retryable = runCatching { JSONObject(deliveredResult).optBoolean("retryable", false) }.getOrDefault(false)
                        awaitingToolCorrection = retryable
                        val problem = runCatching {
                            JSONObject(deliveredResult).getJSONObject("error").getString("mistake")
                        }.getOrDefault("Tool arguments did not match the contract")
                        trace(if (retryable) "Correction" else "Venusta", if (retryable) "$problem Gemma can retry in this session" else problem)
                    }
                    response = session.sendToolResultDetailed(directive.id, deliveredResult) { delta ->
                        _state.value = _state.value.copy(partial = (_state.value.partial + delta).takeLast(4_000))
                    }
                    recordUsage(response.usage)
                    raw = response.text
                    preparedDraft?.let { draft ->
                        // The card is the result. The model's reply stays in the session history, but its
                        // wording is not shown: it could be malformed or claim the entry was saved.
                        trace("Entry", "Prepared an entry for the user to confirm")
                        addAssistantMessage(entryReadyMessage(draft) { money(it, financeState.currencyCode) }, authoritative = true)
                        return
                    }
                }
            }
        }
        error("The assistant exceeded the safe tool-call limit")
    }

    private suspend fun addAssistantMessage(text: String, authoritative: Boolean, saved: SavedRecordRef? = null) {
        val clean = text.trim().take(4_000)
        if (clean.isBlank()) return
        val message = AssistantUiMessage(UUID.randomUUID().toString(), AssistantMessageRole.ASSISTANT, clean, authoritative, saved)
        _state.value = _state.value.copy(messages = _state.value.messages + message)
        withContext(Dispatchers.IO) {
            store.saveMessage(message.id, _state.value.conversationId, "ASSISTANT", clean, if (authoritative) "AUTHORITATIVE" else "DELIVERED", null, System.currentTimeMillis())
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
