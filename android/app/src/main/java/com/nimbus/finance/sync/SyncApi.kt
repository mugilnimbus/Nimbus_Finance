package com.nimbus.finance.sync

import com.nimbus.finance.BuildConfig
import com.nimbus.finance.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class ApiException(val statusCode: Int, message: String) : Exception(message)

class SyncApi(serverUrl: String) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serverUrl = normalizeServerBaseUrl(serverUrl, BuildConfig.DEBUG)

    suspend fun register(invite: String, username: String, displayName: String, password: String): TokenResponse =
        decode(post("/v1/auth/register", json.encodeToString(RegisterBody(invite, username, displayName, password))))

    suspend fun login(username: String, password: String): TokenResponse =
        decode(post("/v1/auth/login", json.encodeToString(LoginBody(username, password))))

    suspend fun usernameAvailability(username: String): UsernameAvailabilityResponse =
        decode(getPublic("/v1/auth/username-availability?username=${URLEncoder.encode(username.trim(), StandardCharsets.UTF_8.name())}"))

    suspend fun updateProfile(accessToken: String, displayName: String): UserResponse =
        decode(post("/v1/me/profile", json.encodeToString(UpdateProfileBody(displayName)), accessToken))

    suspend fun createRegistrationInvite(accessToken: String): InviteResponse =
        decode(post("/v1/registration-invites", "{\"expiresInHours\":24}", accessToken))

    suspend fun deleteAccount(accessToken: String, username: String, password: String, mode: String): AccountDeletionResponse =
        decode(request("DELETE", "/v1/me/account", json.encodeToString(DeleteAccountBody(username, password, mode)), accessToken))

    suspend fun refresh(refreshToken: String): TokenResponse =
        decode(post("/v1/auth/refresh", json.encodeToString(RefreshBody(refreshToken))))

    suspend fun logout(accessToken: String) { post("/v1/auth/logout", "{}", accessToken) }

    suspend fun push(accessToken: String, operations: List<SyncOperation>): SyncPushResponse =
        decode(post("/v1/sync/push", json.encodeToString(SyncPushRequest(operations)), accessToken))

    suspend fun pull(accessToken: String, after: Long): SyncPullResponse =
        decode(get("/v1/sync/pull?after=$after&limit=200", accessToken))

    suspend fun bootstrap(accessToken: String, after: Long = 0): SyncBootstrapResponse =
        decode(get("/v1/sync/bootstrap?after=$after&limit=200", accessToken))

    suspend fun acceptGroupInvite(accessToken: String, code: String): AcceptInviteResponse =
        decode(post("/v1/group-invites/accept", json.encodeToString(AcceptInviteBody(code)), accessToken))

    suspend fun createGroupInvite(accessToken: String, groupId: String): InviteResponse =
        decode(post("/v1/groups/$groupId/invites", "{}", accessToken))

    private suspend fun get(path: String, token: String): String = request("GET", path, null, token)
    private suspend fun getPublic(path: String): String = request("GET", path, null, null)
    private suspend fun post(path: String, body: String, token: String? = null): String = request("POST", path, body, token)

    private suspend fun request(method: String, path: String, body: String?, token: String?): String = withContext(Dispatchers.IO) {
        val bodyBytes = body?.encodeToByteArray()
        require(bodyBytes == null || bodyBytes.size <= MAX_REQUEST_BYTES) { "This sync batch is larger than 24 MB" }
        val connection = (URL(serverUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (bodyBytes != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(bodyBytes.size)
                outputStream.use { it.write(bodyBytes) }
            }
        }
        val status = connection.responseCode
        val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (status !in 200..299) {
            val message = runCatching { json.decodeFromString<ApiError>(raw).message }.getOrDefault("Server returned $status")
            throw ApiException(status, message)
        }
        raw
    }

    private inline fun <reified T> decode(raw: String): T = json.decodeFromString(raw)

    @kotlinx.serialization.Serializable private data class RegisterBody(
        val inviteCode: String, val username: String, val displayName: String, val password: String, val deviceName: String = "Android phone"
    )
    @kotlinx.serialization.Serializable private data class LoginBody(val username: String, val password: String, val deviceName: String = "Android phone")
    @kotlinx.serialization.Serializable private data class RefreshBody(val refreshToken: String)
    @kotlinx.serialization.Serializable private data class UpdateProfileBody(val displayName: String)
    @kotlinx.serialization.Serializable private data class DeleteAccountBody(val username: String, val password: String, val mode: String)
    @kotlinx.serialization.Serializable private data class AcceptInviteBody(val code: String)

    private companion object { const val MAX_REQUEST_BYTES = 24 * 1024 * 1024 }
}

internal fun normalizeServerBaseUrl(raw: String, allowLocalDebugHttp: Boolean): String {
    val value = raw.trim().trimEnd('/')
    val uri = runCatching { URI(value) }.getOrElse { throw IllegalArgumentException("Enter a valid server address") }
    require(uri.userInfo == null && uri.query == null && uri.fragment == null && (uri.path.isNullOrEmpty() || uri.path == "/")) {
        "Enter only the server address without credentials, a path, query, or fragment"
    }
    require(!uri.host.isNullOrBlank() && uri.port in -1..65535) { "Enter a complete server address" }
    val localDebugHost = uri.host.lowercase() in setOf("localhost", "127.0.0.1", "10.0.2.2")
    require(uri.scheme.equals("https", true) ||
        (allowLocalDebugHttp && uri.scheme.equals("http", true) && localDebugHost)) {
        "Use an HTTPS server address. HTTP is allowed only for local debug testing."
    }
    return URI(uri.scheme.lowercase(), null, uri.host.lowercase(), uri.port, null, null, null).toString().trimEnd('/')
}
