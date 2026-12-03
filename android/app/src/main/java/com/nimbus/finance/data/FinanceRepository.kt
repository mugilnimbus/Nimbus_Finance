package com.nimbus.finance.data

import android.annotation.SuppressLint
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.time.LocalDate

internal fun balanceLoanPaymentComponents(payment: LoanPayment): LoanPayment {
    val principal = when {
        payment.principalMinor in 0..payment.amountMinor -> payment.principalMinor
        payment.interestMinor in 0..payment.amountMinor -> payment.amountMinor - payment.interestMinor
        else -> payment.amountMinor.coerceAtLeast(0L)
    }
    return payment.copy(
        principalMinor = principal,
        interestMinor = (payment.amountMinor - principal).coerceAtLeast(0L)
    )
}

class FinanceRepository private constructor(context: Context) {
    private val legacyPreferences = context.getSharedPreferences("nimbus_finance", Context.MODE_PRIVATE)
    private val database = FinanceDatabase.get(context)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val localCipher = LocalCipher()
    private val initialSnapshot = loadOrMigrate()
    private val initialFinance = runCatching { decodeFinance(snapshotFinance(initialSnapshot)) }
    private val initialSync = runCatching { decodeSync(snapshotSync(initialSnapshot)) }
    private val _localDataError = MutableStateFlow(initialFinance.exceptionOrNull()?.message ?: initialSync.exceptionOrNull()?.message)
    val localDataError: StateFlow<String?> = _localDataError.asStateFlow()
    private val _state = MutableStateFlow(initialFinance.getOrElse { FinanceState() })
    val state: StateFlow<FinanceState> = _state.asStateFlow()
    private val _syncState = MutableStateFlow(initialSync.getOrElse { LocalSyncState() })
    val syncState: StateFlow<LocalSyncState> = _syncState.asStateFlow()

    @Synchronized
    fun update(operations: List<PendingOperation> = emptyList(), transform: (FinanceState) -> FinanceState) {
        ensureWritable()
        val next = normalizeFinanceState(transform(_state.value))
        val nextSync = queueOperations(_syncState.value, operations)
        persist(next, nextSync)
        _state.value = next
        _syncState.value = nextSync
        _localDataError.value = null
    }

    /**
     * Commits an assistant-originated command as one durable unit. The finance
     * snapshot, sync outbox, immutable receipt, balanced journal, and consumed
     * confirmation can never be partially applied.
     */
    @Synchronized
    fun executeAssistantCommand(
        spec: AssistantCommandSpec,
        operations: List<PendingOperation>,
        transform: (FinanceState) -> FinanceState
    ): AssistantCommandReceipt {
        ensureWritable()
        val assistant = database.assistant()
        fun existingReceipt(): AssistantCommandReceipt? = assistant.receipt(spec.commandId)?.let {
            AssistantCommandReceipt(
                commandId = it.commandId,
                resultJson = localCipher.decrypt(it.resultCiphertext),
                affectedEntityIds = it.affectedEntityIds.split(',').filter(String::isNotBlank),
                duplicate = true
            )
        }
        existingReceipt()?.let { return it }
        require(spec.commandId.isNotBlank() && spec.argumentsHash.isNotBlank()) { "Assistant command identity is required" }
        validateAssistantJournal(spec.postings)

        val next = normalizeFinanceState(transform(_state.value))
        val nextSync = queueOperations(_syncState.value, operations)
        val now = System.currentTimeMillis()
        val journalId = UUID.randomUUID().toString()
        val receipt = AssistantActionReceiptEntity(
            commandId = spec.commandId,
            conversationId = spec.conversationId,
            toolName = spec.toolName,
            argumentsHash = spec.argumentsHash,
            previewCiphertext = localCipher.encrypt(spec.preview),
            state = "COMMITTED_LOCALLY",
            resultCiphertext = localCipher.encrypt(spec.resultJson),
            affectedEntityIds = spec.affectedEntityIds.joinToString(","),
            createdAtMillis = now,
            updatedAtMillis = now
        )
        val completed = runBlocking {
            withContext(Dispatchers.IO) {
                database.runInTransaction<AssistantCommandReceipt> {
                    existingReceipt()?.let { return@runInTransaction it }
                    database.snapshots().save(encryptedSnapshot(next, nextSync))
                    if (spec.postings.isNotEmpty()) {
                        assistant.insertJournalEntry(
                            JournalEntryEntity(journalId, spec.commandId, localCipher.encrypt(spec.journalDescription), spec.journalEpochDay, now)
                        )
                        assistant.insertJournalPostings(spec.postings.map {
                            JournalPostingEntity(UUID.randomUUID().toString(), journalId, it.accountRef, it.direction, it.amountMinor)
                        })
                    }
                    assistant.insertReceipt(receipt)
                    assistant.updatePendingState(spec.pendingConfirmationId, "COMMITTED")
                    AssistantCommandReceipt(spec.commandId, spec.resultJson, spec.affectedEntityIds, duplicate = false)
                }
            }
        }
        if (!completed.duplicate) {
            _state.value = next
            _syncState.value = nextSync
            _localDataError.value = null
        }
        return completed
    }

    fun exportJson(): String = json.encodeToString(_state.value)

    @Synchronized
    fun replaceFromJson(raw: String): Result<Unit> = runCatching {
        val next = normalizeFinanceState(json.decodeFromString<FinanceState>(raw))
        require(next.schemaVersion in 1..3) { "Unsupported backup version" }
        val nextSync = _syncState.value.copy(initialUploadQueued = false)
        persist(next, nextSync)
        _state.value = next
        _syncState.value = nextSync
        _localDataError.value = null
    }

    fun reset() {
        val emptyState = FinanceState()
        val emptySync = LocalSyncState()
        persist(emptyState, emptySync)
        _state.value = emptyState
        _syncState.value = emptySync
        _localDataError.value = null
    }

    @Synchronized
    fun adoptAuthenticatedUser(user: UserResponse) {
        ensureWritable()
        val cleanName = user.displayName.trim()
        if (cleanName.isBlank()) return
        val oldName = _state.value.ownerName
        val account = GroupMemberAccount(user.id, user.username, cleanName)
        val nextGroups = _state.value.groups.map { group ->
            group.copy(
                members = (group.members.map { if (it == oldName) cleanName else it } + cleanName).distinct(),
                memberAccounts = (group.memberAccounts.filterNot { it.userId == user.id } + account).distinctBy { it.userId },
                expenses = group.expenses.map { expense ->
                    expense.copy(
                        paidBy = if (expense.paidBy == oldName) cleanName else expense.paidBy,
                        participants = expense.participants.map { if (it == oldName) cleanName else it }
                    )
                },
                settlements = group.settlements.map { settlement ->
                    settlement.copy(
                        from = if (settlement.from == oldName) cleanName else settlement.from,
                        to = if (settlement.to == oldName) cleanName else settlement.to
                    )
                }
            )
        }
        val changedGroups = _state.value.groups.zip(nextGroups)
            .filter { (before, after) -> before != after }
            .map { it.second }
        if (oldName == cleanName && changedGroups.isEmpty()) return
        val nextState = _state.value.copy(ownerName = cleanName, groups = nextGroups)
        val operations = buildList {
            if (oldName != cleanName) {
                add(upsert("PROFILE", stableId("profile"), "PERSONAL", "SELF", json.encodeToString(ProfilePayload(cleanName, nextState.currencyCode, nextState.monthStartDay))))
            }
            changedGroups.forEach { group ->
                add(upsert("GROUP", group.id, "GROUP", group.id, json.encodeToString(group.copy(expenses = emptyList(), settlements = emptyList()))))
                group.expenses.forEach { add(upsert("GROUP_EXPENSE", it.id, "GROUP", group.id, json.encodeToString(it))) }
                group.settlements.forEach { add(upsert("SETTLEMENT", it.id, "GROUP", group.id, json.encodeToString(it))) }
            }
        }
        val nextSync = queueOperations(_syncState.value, operations)
        persist(nextState, nextSync)
        _state.value = nextState
        _syncState.value = nextSync
    }

    @Synchronized
    fun queueInitialUploadIfNeeded() {
        ensureWritable()
        if (_syncState.value.initialUploadQueued) return
        val operations = allEntityOperations(_state.value)
        val next = queueOperations(_syncState.value, operations).copy(initialUploadQueued = true)
        saveSync(next)
    }

    @Synchronized
    fun completePush(results: List<SyncOperationResult>) {
        ensureWritable()
        val completed = results.filter { it.status in setOf("ACCEPTED", "DUPLICATE") }.map { it.operationId }.toSet()
        val pendingById = _syncState.value.pending.associateBy { it.operationId }
        val versions = _syncState.value.entityVersions.toMutableMap()
        results.filter { it.status in setOf("ACCEPTED", "DUPLICATE") }.forEach { result ->
            val operation = pendingById[result.operationId] ?: return@forEach
            result.serverVersion?.let { versions[operation.entityKey()] = it }
        }
        val next = _syncState.value.copy(
            pending = _syncState.value.pending.filterNot { it.operationId in completed },
            entityVersions = versions
        )
        saveSync(next)
    }

    @Synchronized
    fun applyRemote(changes: List<SyncChange>, cursor: Long) {
        ensureWritable()
        var nextState = _state.value
        changes.sortedBy { it.serverSeq }.forEach { change -> nextState = merge(nextState, change) }
        nextState = normalizeFinanceState(nextState)
        val versions = _syncState.value.entityVersions.toMutableMap()
        changes.forEach { versions[it.entityKey()] = it.serverVersion }
        val nextSync = _syncState.value.copy(cursor = maxOf(_syncState.value.cursor, cursor), entityVersions = versions)
        persist(nextState, nextSync)
        _state.value = nextState
        _syncState.value = nextSync
    }

    private fun allEntityOperations(state: FinanceState): List<PendingOperation> = buildList {
        add(upsert("PROFILE", stableId("profile"), "PERSONAL", "SELF", json.encodeToString(ProfilePayload(state.ownerName, state.currencyCode, state.monthStartDay))))
        state.financialAccounts.forEach { add(upsert("FINANCIAL_ACCOUNT", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.categories.forEach { add(upsert("CATEGORY", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.expenseSets.forEach { add(upsert("EXPENSE_SET", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.loans.forEach { add(upsert("LOAN", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.scheduledPayments.forEach { add(upsert("SCHEDULED_PAYMENT", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.investments.forEach { add(upsert("INVESTMENT", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.investmentAccounts.forEach { add(upsert("INVESTMENT_ACCOUNT", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.transfers.forEach { add(upsert("TRANSFER", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.transactions.forEach { add(upsert("TRANSACTION", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.loanPayments.forEach { add(upsert("LOAN_PAYMENT", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.investmentEntries.forEach { add(upsert("INVESTMENT_ENTRY", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.investmentValuations.forEach { add(upsert("INVESTMENT_VALUATION", it.id, "PERSONAL", "SELF", json.encodeToString(it))) }
        state.budgets.forEach { add(upsert("BUDGET", stableId("budget:${it.category}"), "PERSONAL", "SELF", json.encodeToString(it))) }
        state.groups.forEach { group ->
            add(upsert("GROUP", group.id, "GROUP", group.id, json.encodeToString(group.copy(expenses = emptyList(), settlements = emptyList()))))
            group.expenses.forEach { add(upsert("GROUP_EXPENSE", it.id, "GROUP", group.id, json.encodeToString(it))) }
            group.settlements.forEach { add(upsert("SETTLEMENT", it.id, "GROUP", group.id, json.encodeToString(it))) }
        }
    }

    private fun merge(state: FinanceState, change: SyncChange): FinanceState {
        val delete = change.action == "DELETE"
        return when (change.entityType) {
                "PROFILE" -> if (delete) state else json.decodeFromJsonElement(ProfilePayload.serializer(), change.payload!!).let {
                    state.copy(ownerName = it.ownerName, currencyCode = it.currencyCode, monthStartDay = it.monthStartDay.coerceIn(1, 31))
                }
                "FINANCIAL_ACCOUNT" -> {
                    if (delete) state.copy(financialAccounts = state.financialAccounts.map {
                        if (it.id == change.entityId) it.copy(active = false) else it
                    }) else state.copy(financialAccounts = mergeItem(state.financialAccounts, change.entityId, false, change.payload) {
                        json.decodeFromJsonElement(FinancialAccount.serializer(), it)
                    })
                }
                "CATEGORY" -> state.copy(categories = mergeItem(state.categories, change.entityId, delete, change.payload) { json.decodeFromJsonElement(LedgerCategory.serializer(), it) })
                "TRANSACTION" -> state.copy(transactions = mergeItem(state.transactions, change.entityId, delete, change.payload) { json.decodeFromJsonElement(Transaction.serializer(), it) })
                "EXPENSE_SET" -> state.copy(expenseSets = mergeItem(state.expenseSets, change.entityId, delete, change.payload) { json.decodeFromJsonElement(ExpenseSet.serializer(), it) })
                "TRANSFER" -> state.copy(transfers = mergeItem(state.transfers, change.entityId, delete, change.payload) { json.decodeFromJsonElement(AccountTransfer.serializer(), it) })
                "LOAN" -> state.copy(loans = mergeItem(state.loans, change.entityId, delete, change.payload) { json.decodeFromJsonElement(Loan.serializer(), it) })
                "LOAN_PAYMENT" -> state.copy(loanPayments = mergeItem(state.loanPayments, change.entityId, delete, change.payload) { json.decodeFromJsonElement(LoanPayment.serializer(), it) })
                "SCHEDULED_PAYMENT" -> state.copy(scheduledPayments = mergeItem(state.scheduledPayments, change.entityId, delete, change.payload) { json.decodeFromJsonElement(ScheduledPayment.serializer(), it) })
                "INVESTMENT" -> state.copy(investments = mergeItem(state.investments, change.entityId, delete, change.payload) { json.decodeFromJsonElement(Investment.serializer(), it) })
                "INVESTMENT_ACCOUNT" -> state.copy(investmentAccounts = mergeItem(state.investmentAccounts, change.entityId, delete, change.payload) { json.decodeFromJsonElement(InvestmentAccount.serializer(), it) })
                "INVESTMENT_ENTRY" -> state.copy(investmentEntries = mergeItem(state.investmentEntries, change.entityId, delete, change.payload) { json.decodeFromJsonElement(InvestmentEntry.serializer(), it) })
                "INVESTMENT_VALUATION" -> state.copy(investmentValuations = mergeItem(state.investmentValuations, change.entityId, delete, change.payload) { json.decodeFromJsonElement(InvestmentValuation.serializer(), it) })
                "BUDGET" -> {
                    val incoming = if (delete) null else json.decodeFromJsonElement(Budget.serializer(), change.payload!!)
                    state.copy(budgets = state.budgets.filterNot { stableId("budget:${it.category}") == change.entityId } + listOfNotNull(incoming))
                }
                "GROUP" -> {
                    if (delete) state.copy(groups = state.groups.filterNot { it.id == change.entityId }) else {
                        val incoming = json.decodeFromJsonElement(FriendGroup.serializer(), change.payload!!)
                        val local = state.groups.firstOrNull { it.id == incoming.id }
                        val merged = incoming.copy(
                            members = (incoming.members + (local?.members ?: emptyList())).distinct(),
                            memberAccounts = (incoming.memberAccounts + (local?.memberAccounts ?: emptyList())).distinctBy { it.userId },
                            expenses = local?.expenses ?: incoming.expenses,
                            settlements = local?.settlements ?: incoming.settlements
                        )
                        state.copy(groups = state.groups.filterNot { it.id == incoming.id } + merged)
                    }
                }
                "GROUP_EXPENSE" -> state.copy(groups = state.groups.map { group ->
                    if (group.id != change.scopeId) group else group.copy(expenses = mergeItem(group.expenses, change.entityId, delete, change.payload) { json.decodeFromJsonElement(SharedExpense.serializer(), it) })
                })
                "SETTLEMENT" -> state.copy(groups = state.groups.map { group ->
                    if (group.id != change.scopeId) group else group.copy(settlements = mergeItem(group.settlements, change.entityId, delete, change.payload) { json.decodeFromJsonElement(Settlement.serializer(), it) })
                })
                "GROUP_MEMBER" -> {
                    val member = json.decodeFromJsonElement(GroupMemberPayload.serializer(), change.payload!!)
                    if (delete) {
                        state.copy(groups = state.groups.map {
                            if (it.id == change.scopeId) it.copy(
                                members = it.members.filterNot { name -> name == member.displayName },
                                memberAccounts = it.memberAccounts.filterNot { account -> account.userId == member.userId }
                            ) else it
                        })
                    } else {
                        val account = GroupMemberAccount(member.userId, member.username, member.displayName)
                        state.copy(groups = state.groups.map {
                            if (it.id == change.scopeId) it.copy(
                                members = (it.members + member.displayName).distinct(),
                                memberAccounts = (it.memberAccounts.filterNot { existing -> existing.userId == member.userId } + account).distinctBy { existing -> existing.userId }
                            ) else it
                        })
                    }
                }
                else -> error("Unsupported synchronized entity type: ${change.entityType}")
            }
    }

    private inline fun <reified T : Any> mergeItem(items: List<T>, id: String, delete: Boolean, payload: JsonElement?, decode: (JsonElement) -> T): List<T> {
        val kept = items.filterNot { itemId(it) == id }
        return if (delete || payload == null) kept else listOf(decode(payload)) + kept
    }

    private fun itemId(item: Any): String = when (item) {
        is Transaction -> item.id
        is FinancialAccount -> item.id
        is LedgerCategory -> item.id
        is ExpenseSet -> item.id
        is AccountTransfer -> item.id
        is Loan -> item.id
        is LoanPayment -> item.id
        is ScheduledPayment -> item.id
        is Investment -> item.id
        is InvestmentAccount -> item.id
        is InvestmentEntry -> item.id
        is InvestmentValuation -> item.id
        is SharedExpense -> item.id
        is Settlement -> item.id
        else -> ""
    }

    private fun saveSync(next: LocalSyncState) {
        persist(_state.value, next)
        _syncState.value = next
    }

    private fun queueOperations(current: LocalSyncState, operations: List<PendingOperation>): LocalSyncState {
        val prepared = operations.map { operation ->
            val prior = current.pending.lastOrNull { it.entityKey() == operation.entityKey() }
            operation.copy(baseVersion = prior?.baseVersion ?: current.entityVersions[operation.entityKey()])
        }
        val replacedKeys = prepared.map { it.entityKey() }.toSet()
        return current.copy(pending = current.pending.filterNot { it.entityKey() in replacedKeys } + prepared)
    }

    private fun ensureWritable() {
        check(_localDataError.value == null) { "Local data is locked for recovery and was not overwritten" }
    }

    private fun persist(state: FinanceState, sync: LocalSyncState) = runBlocking {
        withContext(Dispatchers.IO) {
            database.runInTransaction {
                database.snapshots().save(encryptedSnapshot(state, sync))
            }
        }
    }

    private fun encryptedSnapshot(state: FinanceState, sync: LocalSyncState) = AppSnapshot(
        financeStateJson = ENCRYPTED_MARKER,
        syncStateJson = ENCRYPTED_MARKER,
        financeStateCiphertext = localCipher.encrypt(json.encodeToString(state)),
        syncStateCiphertext = localCipher.encrypt(json.encodeToString(sync))
    )

    @SuppressLint("ApplySharedPref") // Synchronous removal is intentional after the durable encrypted copy.
    private fun loadOrMigrate(): AppSnapshot = runBlocking {
        withContext(Dispatchers.IO) {
            val snapshot = database.snapshots().load()?.let { existing ->
                if (existing.financeStateCiphertext != null && existing.syncStateCiphertext != null) existing
                else AppSnapshot(
                    financeStateJson = ENCRYPTED_MARKER,
                    syncStateJson = ENCRYPTED_MARKER,
                    financeStateCiphertext = localCipher.encrypt(existing.financeStateJson),
                    syncStateCiphertext = localCipher.encrypt(existing.syncStateJson)
                ).also(database.snapshots()::save)
            } ?: run {
                val state = legacyPreferences.getString(KEY_STATE, null)?.let(::decodeFinance) ?: FinanceState()
                val sync = legacyPreferences.getString(KEY_SYNC, null)?.let(::decodeSync) ?: LocalSyncState()
                AppSnapshot(
                    financeStateJson = ENCRYPTED_MARKER,
                    syncStateJson = ENCRYPTED_MARKER,
                    financeStateCiphertext = localCipher.encrypt(json.encodeToString(state)),
                    syncStateCiphertext = localCipher.encrypt(json.encodeToString(sync))
                ).also {
                    database.snapshots().save(it)
                }
            }
            // Legacy SharedPreferences contained plaintext JSON. Remove it only after the encrypted Room copy is durable.
            legacyPreferences.edit().remove(KEY_STATE).remove(KEY_SYNC).commit()
            snapshot
        }
    }

    private fun snapshotFinance(snapshot: AppSnapshot): String = snapshot.financeStateCiphertext?.let(localCipher::decrypt)
        ?: snapshot.financeStateJson

    private fun snapshotSync(snapshot: AppSnapshot): String = snapshot.syncStateCiphertext?.let(localCipher::decrypt)
        ?: snapshot.syncStateJson

    private fun decodeFinance(raw: String): FinanceState = normalizeFinanceState(
        runCatching { json.decodeFromString<FinanceState>(raw) }
            .getOrElse { throw IllegalStateException("Local finance data is unreadable. It was not replaced or erased.", it) }
    )

    /**
     * Upgrades legacy name-based account references to stable IDs. Unknown legacy
     * names are preserved as user accounts instead of losing their ledger history.
     */
    private fun normalizeFinanceState(source: FinanceState): FinanceState {
        require(source.schemaVersion in 1..3) { "Unsupported finance schema version ${source.schemaVersion}" }
        val accounts = linkedMapOf<String, FinancialAccount>()
        source.financialAccounts.forEach { accounts[it.id] = it }
        if (accounts.isEmpty()) FinanceState.defaultFinancialAccounts.forEach { accounts[it.id] = it }

        val byName = accounts.values.associateBy { it.name.trim().lowercase() }.toMutableMap()
        fun inferType(name: String): FinancialAccountType = when {
            name.contains("cash", true) -> FinancialAccountType.CASH
            name.contains("saving", true) -> FinancialAccountType.SAVINGS
            name.contains("credit", true) || name.contains("card", true) -> FinancialAccountType.CREDIT_CARD
            name.contains("wallet", true) -> FinancialAccountType.DIGITAL_WALLET
            name.contains("bank", true) || name.contains("current", true) || name.contains("checking", true) -> FinancialAccountType.BANK
            else -> FinancialAccountType.OTHER
        }
        fun resolve(reference: String): String {
            val clean = reference.trim()
            if (clean.isBlank()) return DEFAULT_BANK_ACCOUNT_ID
            if (accounts.containsKey(clean)) return clean
            byName[clean.lowercase()]?.let { return it.id }
            val incomingId = runCatching { UUID.fromString(clean).toString() }.getOrNull()
            val id = incomingId ?: stableId("financial-account:$clean")
            val defaultName = FinanceState.defaultFinancialAccounts.firstOrNull { it.id == id }?.name
            val created = FinancialAccount(id, defaultName ?: if (incomingId != null) "Synced account" else clean.take(80), inferType(defaultName ?: clean))
            accounts[id] = created
            byName[clean.lowercase()] = created
            return id
        }
        fun resolveShared(reference: String): String {
            val clean = reference.trim()
            if (clean.isBlank()) return DEFAULT_BANK_ACCOUNT_ID
            if (accounts.containsKey(clean)) return clean
            return byName[clean.lowercase()]?.id ?: clean
        }
        fun completedOccurrences(payment: ScheduledPayment): List<Long> {
            if (payment.completedDueEpochDays.isNotEmpty() || payment.lastCompletedDueEpochDay == null) {
                return payment.completedDueEpochDays.distinct().sorted()
            }
            val start = LocalDate.ofEpochDay(payment.startEpochDay)
            val cutoff = payment.lastCompletedDueEpochDay
            return buildList {
                for (occurrence in 0 until 20_000) {
                    val multiplier = payment.intervalCount.toLong() * occurrence
                    val due = when (payment.intervalUnit) {
                        ScheduleIntervalUnit.DAYS -> start.plusDays(multiplier)
                        ScheduleIntervalUnit.WEEKS -> start.plusWeeks(multiplier)
                        ScheduleIntervalUnit.MONTHS -> start.plusMonths(multiplier)
                        ScheduleIntervalUnit.YEARS -> start.plusYears(multiplier)
                    }.toEpochDay()
                    if (due > cutoff) break
                    add(due)
                }
            }
        }

        return source.copy(
            schemaVersion = 3,
            categories = (source.categories + FinanceState.defaultCategories).distinctBy { "${it.type}:${it.name.trim().lowercase()}" },
            transactions = source.transactions.map { transaction ->
                val cleanLines = transaction.lineItems.mapNotNull { line ->
                    val description = line.description.trim().take(160)
                    val category = line.category.trim().take(80)
                    if (description.isBlank() || category.isBlank() || line.amountMinor <= 0) null
                    else line.copy(description = description, category = category)
                }.take(200)
                transaction.copy(
                    account = resolve(transaction.account),
                    lineItems = cleanLines.takeIf { it.size == transaction.lineItems.size && it.sumOf { line -> line.amountMinor } == transaction.amountMinor }.orEmpty(),
                    minuteOfDay = transaction.minuteOfDay?.takeIf { it in 0..1439 },
                    paymentMethod = transaction.paymentMethod.trim().take(80)
                )
            },
            transfers = source.transfers.map { it.copy(fromAccount = resolve(it.fromAccount), toAccount = resolve(it.toAccount)) },
            // A friend's group entry may carry their owner-scoped account UUID.
            // Keep unknown shared references out of this user's private account catalogue.
            groups = source.groups.map { group -> group.copy(expenses = group.expenses.map { it.copy(account = resolveShared(it.account)) }) },
            loans = source.loans.map { it.copy(account = resolve(it.account)) },
            loanPayments = source.loanPayments.map { payment ->
                // The payment total is canonical. Earlier builds could persist a
                // one-cent component mismatch after independently rounding principal
                // and interest. Preserve a valid principal and derive the exact
                // interest remainder so every downstream calculation balances.
                balanceLoanPaymentComponents(payment).copy(account = resolve(payment.account))
            },
            scheduledPayments = source.scheduledPayments.map { payment ->
                val completed = completedOccurrences(payment)
                payment.copy(account = resolve(payment.account), completedDueEpochDays = completed, lastCompletedDueEpochDay = completed.maxOrNull())
            },
            investmentEntries = source.investmentEntries.map { entry ->
                entry.copy(personalAccountId = entry.personalAccountId?.let(::resolve))
            },
            financialAccounts = accounts.values.toList()
        )
    }
    private fun decodeSync(raw: String): LocalSyncState = runCatching { json.decodeFromString<LocalSyncState>(raw) }
        .getOrElse { throw IllegalStateException("Local sync queue is unreadable. It was not replaced or erased.", it) }

    companion object {
        @Volatile private var instance: FinanceRepository? = null
        fun get(context: Context): FinanceRepository = instance ?: synchronized(this) {
            instance ?: FinanceRepository(context.applicationContext).also { instance = it }
        }
        const val KEY_STATE = "state_v1"
        const val KEY_SYNC = "sync_v1"
        private const val ENCRYPTED_MARKER = "encrypted:v2"
        fun stableId(value: String): String = UUID.nameUUIDFromBytes(value.toByteArray(StandardCharsets.UTF_8)).toString()
        fun upsert(type: String, id: String, scopeType: String, scopeId: String, payloadJson: String) = PendingOperation(
            UUID.randomUUID().toString(), type, id, "UPSERT", scopeType, scopeId, payloadJson
        )
        fun delete(type: String, id: String, scopeType: String, scopeId: String) = PendingOperation(
            UUID.randomUUID().toString(), type, id, "DELETE", scopeType, scopeId
        )
    }
}

private fun PendingOperation.entityKey(): String = "$scopeType:$scopeId:$entityType:$entityId"
private fun SyncChange.entityKey(): String = "$scopeType:$scopeId:$entityType:$entityId"

@kotlinx.serialization.Serializable data class ProfilePayload(val ownerName: String, val currencyCode: String, val monthStartDay: Int = 1)
@kotlinx.serialization.Serializable data class GroupMemberPayload(val userId: String, val username: String = "", val displayName: String)
