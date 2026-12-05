package com.venusta.app.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.venusta.app.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

class SyncManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val repository = FinanceRepository.get(appContext)
    private val sessions = SessionStore(appContext)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val refreshMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(initialUiState())
    val uiState: StateFlow<SyncUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            repository.syncState.collect { local ->
                val current = _uiState.value
                _uiState.value = current.copy(pendingCount = local.pending.size)
            }
        }
    }

    fun serverUrl(): String = sessions.serverUrl
    fun isSignedIn(): Boolean = sessions.load() != null
    fun currentUser(): UserResponse? = sessions.load()?.user

    suspend fun register(serverUrl: String, invite: String, username: String, displayName: String, password: String): Result<Unit> = runCatching {
        sessions.serverUrl = serverUrl
        val response = SyncApi(sessions.serverUrl).register(invite.trim(), username.trim(), displayName.trim(), password)
        sessions.save(response)
        repository.adoptAuthenticatedUser(response.user)
        repository.queueInitialUploadIfNeeded()
        _uiState.value = SyncUiState(SyncPhase.OFFLINE, repository.syncState.value.pending.size, response.user.displayName, "Account created; waiting to sync", accountUsername = response.user.username, accountUserId = response.user.id)
        syncNow().getOrThrow()
    }

    suspend fun login(serverUrl: String, username: String, password: String): Result<Unit> = runCatching {
        sessions.serverUrl = serverUrl
        val response = SyncApi(sessions.serverUrl).login(username.trim(), password)
        sessions.save(response)
        bootstrapAll()
        repository.adoptAuthenticatedUser(response.user)
        repository.queueInitialUploadIfNeeded()
        _uiState.value = SyncUiState(SyncPhase.OFFLINE, repository.syncState.value.pending.size, response.user.displayName, "Signed in; waiting to sync", accountUsername = response.user.username, accountUserId = response.user.id)
        syncNow().getOrThrow()
    }

    suspend fun logout() {
        val session = sessions.load()
        if (session != null && sessions.serverUrl.isNotBlank()) runCatching { SyncApi(sessions.serverUrl).logout(session.accessToken) }
        sessions.clearSession()
        _uiState.value = SyncUiState(pendingCount = repository.syncState.value.pending.size)
    }

    /**
     * Pulls what other phones and group members changed, for the app in the foreground.
     * Skips when signed out or when a sync is already running, so calls never pile up.
     */
    suspend fun refreshIfIdle() {
        if (sessions.load() == null || sessions.serverUrl.isBlank() || mutex.isLocked) return
        syncNow()
    }

    suspend fun syncNow(): Result<Unit> = mutex.withLock {
        runCatching {
            val session = sessions.load() ?: error("Sign in first")
            require(sessions.serverUrl.isNotBlank()) { "Enter the server address" }
            _uiState.value = _uiState.value.copy(phase = SyncPhase.SYNCING, accountName = session.user.displayName, message = "Syncing…")
            repository.queueInitialUploadIfNeeded()

            pushPending(repository.syncState.value.pending)

            var more: Boolean
            do {
                val response = withAccess { api, token -> api.pull(token, repository.syncState.value.cursor) }
                repository.applyRemote(response.changes, response.nextCursor)
                more = response.hasMore
            } while (more)

            val held = repository.syncState.value.held
            _uiState.value = SyncUiState(
                if (held.isEmpty()) SyncPhase.UP_TO_DATE else SyncPhase.ATTENTION,
                repository.syncState.value.pending.size, sessions.load()?.user?.displayName,
                if (held.isEmpty()) "Up to date" else heldMessage(held),
                System.currentTimeMillis(), sessions.load()?.user?.username, sessions.load()?.user?.id
            )
        }.onFailure { error ->
            val authenticationFailed = error is ApiException && error.statusCode == 401
            if (authenticationFailed) sessions.clearSession()
            val signedIn = sessions.load() != null
            val needsAttention = (error is ApiException && error.statusCode in 400..499) ||
                error.message in setOf("NOT_GROUP_MEMBER", "NOT_GROUP_ADMIN", "STALE_VERSION", "ENTITY_MISSING")
            _uiState.value = _uiState.value.copy(
                phase = when {
                    !signedIn -> SyncPhase.SIGNED_OUT
                    needsAttention -> SyncPhase.ATTENTION
                    else -> SyncPhase.OFFLINE
                },
                pendingCount = repository.syncState.value.pending.size,
                message = when {
                    authenticationFailed -> "Session expired — please sign in again"
                    needsAttention -> "A queued change needs attention: ${error.message}"
                    signedIn -> "Offline — changes are safely queued"
                    else -> error.message ?: "Sign in to sync"
                }
            )
        }
    }

    suspend fun joinGroup(code: String): Result<String> = runCatching {
        val accepted = withAccess { api, token -> api.acceptGroupInvite(token, code.trim()) }
        bootstrapAll()
        _uiState.value = _uiState.value.copy(phase = SyncPhase.UP_TO_DATE, message = "Shared group joined")
        accepted.groupId
    }

    suspend fun createGroupInvite(groupId: String): Result<String> = runCatching {
        syncGroup(groupId)
        withAccess { api, token -> api.createGroupInvite(token, groupId) }.code
    }

    suspend fun createAccountInvite(): Result<InviteResponse> = runCatching {
        withAccess { api, token -> api.createRegistrationInvite(token) }
    }

    suspend fun deleteAccount(username: String, password: String, permanent: Boolean): Result<AccountDeletionResponse> = runCatching {
        val result = withAccess { api, token -> api.deleteAccount(token, username.trim(), password, if (permanent) "PERMANENT" else "TRASH") }
        sessions.clearSession()
        repository.reset()
        _uiState.value = SyncUiState(message = if (permanent) "Account permanently deleted" else "Account moved to Trash for 90 days")
        result
    }

    suspend fun usernameAvailability(serverUrl: String, username: String): Result<UsernameAvailabilityResponse> = runCatching {
        SyncApi(serverUrl.trim().trimEnd('/')).usernameAvailability(username)
    }

    suspend fun updateDisplayName(displayName: String): Result<Unit> = runCatching {
        val updated = withAccess { api, token -> api.updateProfile(token, displayName.trim()) }
        val session = sessions.load() ?: error("Sign in first")
        sessions.save(session.copy(user = updated))
        repository.adoptAuthenticatedUser(updated)
        _uiState.value = _uiState.value.copy(accountName = updated.displayName, accountUsername = updated.username, accountUserId = updated.id)
        syncNow().getOrThrow()
    }

    private suspend fun syncGroup(groupId: String) {
        sessions.load() ?: error("Sign in first")
        pushPending(pendingForGroup(repository.syncState.value.pending, groupId)) { pending -> pendingForGroup(pending, groupId) }
        repository.syncState.value.held.firstOrNull { it.operation.scopeId == groupId }?.let { error(it.errorCode) }
    }

    /**
     * Pushes queued changes in batches. Conflicts are rebased and sent again; refused changes are held aside.
     * Stops when the queue is empty or a round makes no progress, so one bad change never blocks the pull.
     */
    private suspend fun pushPending(
        initial: List<PendingOperation>,
        select: (List<PendingOperation>) -> List<PendingOperation> = { it }
    ) {
        var candidates = initial
        repeat(MAX_PUSH_ROUNDS) {
            val batch = pendingBatch(candidates)
            if (batch.isEmpty()) return
            val request = batch.map { pending ->
                SyncOperation(
                    pending.operationId, pending.entityType, pending.entityId, pending.action,
                    pending.scopeType, pending.scopeId,
                    baseVersion = pending.baseVersion,
                    payload = pending.payloadJson?.let(json::parseToJsonElement)
                )
            }
            val response = withAccess { api, token -> api.push(token, request) }
            val outcome = repository.completePush(response.results)
            if (!outcome.progressed && outcome.newlyHeld.isEmpty()) return
            candidates = select(outcome.sync.pending)
        }
    }

    fun schedule() {
        if (sessions.load() == null || sessions.serverUrl.isBlank()) return
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    private suspend fun <T> withAccess(block: suspend (SyncApi, String) -> T): T {
        val api = SyncApi(sessions.serverUrl)
        val session = sessions.load() ?: error("Sign in first")
        return try {
            block(api, session.accessToken)
        } catch (error: ApiException) {
            if (error.statusCode != 401) throw error
            block(api, refreshedToken(api, session.accessToken))
        }
    }

    /** A new access token after the server rejected [rejectedAccessToken]. The assistant uses this too. */
    suspend fun refreshAccessToken(rejectedAccessToken: String): String =
        refreshedToken(SyncApi(sessions.serverUrl), rejectedAccessToken)

    /** One refresh at a time: the server rotates the refresh token, so a second parallel refresh would sign the user out. */
    private suspend fun refreshedToken(api: SyncApi, rejectedAccessToken: String): String = refreshMutex.withLock {
        val current = sessions.load() ?: error("Sign in first")
        if (current.accessToken != rejectedAccessToken) return@withLock current.accessToken
        sessions.save(api.refresh(current.refreshToken))
        sessions.load()?.accessToken ?: error("Session could not be refreshed")
    }

    private suspend fun bootstrapAll() {
        var after = 0L
        do {
            val page = withAccess { api, token -> api.bootstrap(token, after) }
            repository.applyRemote(page.records, page.cursor)
            after = page.cursor
        } while (page.hasMore)
    }

    private fun initialUiState(): SyncUiState {
        val session = sessions.load()
        return if (session == null) SyncUiState(pendingCount = repository.syncState.value.pending.size)
        else SyncUiState(SyncPhase.OFFLINE, repository.syncState.value.pending.size, session.user.displayName, "Ready to sync", accountUsername = session.user.username, accountUserId = session.user.id)
    }

    companion object {
        const val WORK_NAME = "venusta-sync"
        private const val MAX_PUSH_ROUNDS = 20
        @Volatile private var instance: SyncManager? = null
        fun get(context: Context): SyncManager = instance ?: synchronized(this) {
            instance ?: SyncManager(context).also { instance = it }
        }
    }
}

internal fun heldMessage(held: List<HeldOperation>): String {
    val reason = when (held.last().errorCode) {
        "NOT_GROUP_MEMBER" -> "you are no longer in that group"
        "NOT_GROUP_ADMIN" -> "only a group admin can change that group"
        "INVALID_CHANGE" -> "the server found invalid data"
        else -> held.last().errorCode
    }
    val count = if (held.size == 1) "1 change" else "${held.size} changes"
    return "$count could not sync: $reason. Other changes synced."
}

internal fun pendingForGroup(pending: List<PendingOperation>, groupId: String): List<PendingOperation> =
    pending.filter { it.scopeType == "GROUP" && it.scopeId == groupId }

internal fun pendingBatch(pending: List<PendingOperation>, maxOperations: Int = 100, maxPayloadChars: Int = 22_000_000): List<PendingOperation> {
    val result = mutableListOf<PendingOperation>()
    var payloadChars = 0
    for (operation in orderedPendingOperations(pending)) {
        val size = operation.payloadJson?.length ?: 0
        if (result.isNotEmpty() && (result.size >= maxOperations || payloadChars + size > maxPayloadChars)) break
        result += operation
        payloadChars += size
        if (result.size >= maxOperations) break
    }
    return result
}

/** Parents are uploaded before referencing children; deletions are reversed. */
internal fun orderedPendingOperations(pending: List<PendingOperation>): List<PendingOperation> =
    pending.withIndex()
        .sortedWith(compareBy<IndexedValue<PendingOperation>>(
            { if (it.value.action.equals("DELETE", ignoreCase = true)) 1 else 0 },
            {
                val rank = syncEntityDependencyRank(it.value.entityType)
                if (it.value.action.equals("DELETE", ignoreCase = true)) -rank else rank
            },
            { it.index }
        ))
        .map { it.value }

private fun syncEntityDependencyRank(entityType: String): Int = when (entityType.uppercase()) {
    "PROFILE", "GROUP" -> 0
    "FINANCIAL_ACCOUNT", "CATEGORY", "INVESTMENT" -> 10
    "EXPENSE_SET", "SCHEDULED_PAYMENT", "LOAN", "BUDGET" -> 20
    "TRANSFER", "INVESTMENT_ACCOUNT", "GROUP_EXPENSE", "SETTLEMENT" -> 30
    "TRANSACTION", "LOAN_PAYMENT", "INVESTMENT_ENTRY", "INVESTMENT_VALUATION" -> 40
    else -> 50
}
