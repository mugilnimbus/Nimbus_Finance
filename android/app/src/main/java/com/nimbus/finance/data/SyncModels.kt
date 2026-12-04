package com.nimbus.finance.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class PendingOperation(
    val operationId: String,
    val entityType: String,
    val entityId: String,
    val action: String,
    val scopeType: String,
    val scopeId: String,
    val payloadJson: String? = null,
    val baseVersion: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Serializable
data class LocalSyncState(
    val cursor: Long = 0,
    val pending: List<PendingOperation> = emptyList(),
    val initialUploadQueued: Boolean = false,
    /** Last server version observed for scope/type/entity. */
    val entityVersions: Map<String, Long> = emptyMap(),
    /** Changes the server refused for good. They stay on this device and no longer block other changes. */
    val held: List<HeldOperation> = emptyList()
)

@Serializable
data class HeldOperation(val operation: PendingOperation, val errorCode: String)

@Serializable
data class SyncOperation(
    val operationId: String,
    val entityType: String,
    val entityId: String,
    val action: String,
    val scopeType: String,
    val scopeId: String,
    val baseVersion: Long? = null,
    val payload: JsonElement? = null
)

@Serializable data class SyncPushRequest(val operations: List<SyncOperation>)
@Serializable data class SyncOperationResult(
    val operationId: String,
    val status: String,
    val serverVersion: Long? = null,
    val serverSeq: Long? = null,
    val authoritativePayload: JsonElement? = null,
    val errorCode: String? = null
)
@Serializable data class SyncPushResponse(val results: List<SyncOperationResult>)

@Serializable
data class SyncChange(
    val serverSeq: Long,
    val operationId: String? = null,
    val scopeType: String,
    val scopeId: String,
    val entityType: String,
    val entityId: String,
    val action: String,
    val serverVersion: Long,
    val payload: JsonElement? = null
)

@Serializable data class SyncPullResponse(val changes: List<SyncChange>, val nextCursor: Long, val hasMore: Boolean)
@Serializable data class SyncBootstrapResponse(val records: List<SyncChange>, val cursor: Long, val hasMore: Boolean = false)

@Serializable data class UserResponse(val id: String, val username: String, val displayName: String)
@Serializable data class TokenResponse(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Int,
    val user: UserResponse
)
@Serializable data class InviteResponse(val code: String, val expiresAt: String)
@Serializable data class AcceptInviteResponse(val groupId: String, val bootstrapRequired: Boolean)
@Serializable data class UsernameAvailabilityResponse(val username: String, val available: Boolean, val valid: Boolean, val message: String)
@Serializable data class AccountDeletionResponse(val status: String, val purgeAfter: String? = null)
@Serializable data class ApiError(val code: String, val message: String)

enum class SyncPhase { SIGNED_OUT, OFFLINE, SYNCING, UP_TO_DATE, ATTENTION }

data class SyncUiState(
    val phase: SyncPhase = SyncPhase.SIGNED_OUT,
    val pendingCount: Int = 0,
    val accountName: String? = null,
    val message: String = "Sign in to sync shared expenses",
    val lastSyncMillis: Long? = null,
    val accountUsername: String? = null,
    val accountUserId: String? = null
)
