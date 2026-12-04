package com.nimbus.finance.data

/** What one push round did to the local queue. */
data class PushOutcome(val sync: LocalSyncState, val progressed: Boolean, val newlyHeld: List<HeldOperation>)

private val COMPLETED = setOf("ACCEPTED", "DUPLICATE")

/**
 * Applies the server's answer to a push.
 * - Accepted: removed from the queue.
 * - Stale version: the server has a newer copy. The local change is rebased on it and sent again (last writer wins).
 *   This also recovers a push whose response was lost.
 * - Missing entity: an update is sent again as a create; a delete is dropped.
 * - Rolled back with another change in the batch: kept and sent again.
 * - Any other refusal: moved to [LocalSyncState.held], so it no longer blocks the queue.
 */
internal fun resolvePush(current: LocalSyncState, results: List<SyncOperationResult>): PushOutcome {
    val pendingById = current.pending.associateBy { it.operationId }
    val versions = current.entityVersions.toMutableMap()
    val removed = mutableSetOf<String>()
    val rebased = mutableMapOf<String, PendingOperation>()
    val held = mutableListOf<HeldOperation>()
    var progressed = false
    results.forEach { result ->
        val operation = pendingById[result.operationId] ?: return@forEach
        val key = operation.entityKey()
        when {
            result.status in COMPLETED -> {
                removed += operation.operationId
                result.serverVersion?.let { versions[key] = it }
                progressed = true
            }
            result.status == "CONFLICT" && result.errorCode == "STALE_VERSION" && result.serverVersion != null -> {
                versions[key] = result.serverVersion
                rebased[operation.operationId] = operation.copy(baseVersion = result.serverVersion)
                progressed = true
            }
            result.status == "CONFLICT" && result.errorCode == "ENTITY_MISSING" -> {
                versions.remove(key)
                if (operation.action == "DELETE") removed += operation.operationId
                else rebased[operation.operationId] = operation.copy(baseVersion = null)
                progressed = true
            }
            result.errorCode == "BATCH_ROLLED_BACK" -> Unit
            else -> {
                removed += operation.operationId
                held += HeldOperation(operation, result.errorCode ?: result.status)
            }
        }
    }
    val pending = current.pending.filterNot { it.operationId in removed }.map { rebased[it.operationId] ?: it }
    return PushOutcome(current.copy(pending = pending, entityVersions = versions, held = current.held + held), progressed, held)
}
