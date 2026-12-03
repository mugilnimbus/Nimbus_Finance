package com.nimbus.finance

import android.content.Context
import android.net.Uri
import com.nimbus.finance.sync.ApiException
import com.nimbus.finance.sync.SessionStore
import com.nimbus.finance.sync.normalizeServerBaseUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class RemoteInferenceStatus(
    val ready: Boolean,
    val inputTokens: Long,
    val cachedInputTokens: Long,
    val outputTokens: Long,
    val totalTokens: Long,
    val contextTokens: Int,
    val contextLimit: Int
)

class RemoteResponsesClient(context: Context) {
    private val sessions = SessionStore(context.applicationContext)
    @Volatile private var cachedStatus: RemoteInferenceStatus? = null
    @Volatile private var cachedStatusAtMillis: Long = 0

    fun isConfigured(): Boolean = sessions.serverUrl.isNotBlank() && sessions.load() != null

    suspend fun status(quick: Boolean = false): RemoteInferenceStatus {
        cachedStatus?.takeIf { System.currentTimeMillis() - cachedStatusAtMillis < 5_000L }?.let { return it }
        val credentials = credentials()
        val response = JSONObject(
            request(
                "GET",
                "/v1/inference/status",
                credentials,
                null,
                if (quick) 900 else 2_500,
                if (quick) 1_200 else 4_000
            )
        )
        return RemoteInferenceStatus(
            ready = response.optBoolean("ready"),
            inputTokens = response.optLong("inputTokens"),
            cachedInputTokens = response.optLong("cachedInputTokens"),
            outputTokens = response.optLong("outputTokens"),
            totalTokens = response.optLong("totalTokens"),
            contextTokens = response.optInt("contextTokens"),
            contextLimit = response.optInt("contextLimit")
        ).also {
            cachedStatus = it
            cachedStatusAtMillis = System.currentTimeMillis()
        }
    }

    suspend fun openSession(config: AiRuntimeSessionConfig): AiInferenceSession {
        val credentials = credentials()
        val body = JSONObject()
            .put("sessionId", config.sessionId)
            .put("systemPrompt", config.systemPrompt)
            .put("model", config.modelId ?: "gemma-4-e2b-it")
            .put("contextTokens", config.contextTokens ?: 4_096)
            .put("maxOutputTokens", config.maxOutputTokens)
            .put("temperature", config.temperature ?: 0.0)
            .put("topK", config.topK ?: 1)
            .put("topP", config.topP ?: 1.0)
            .put("seed", config.seed ?: 0)
            .put("responseFormat", config.enableResponseFormat ?: true)
            .toString()
        val opened = JSONObject(request("POST", "/v1/inference/sessions", credentials, body, 2_500, 8_000))
        require(opened.optString("sessionId") == config.sessionId) { "The private server opened a different session" }
        return RemoteResponsesSession(credentials, config, opened.optInt("contextLimit", config.contextTokens ?: 4_096))
    }

    private fun credentials(): RemoteCredentials {
        val session = sessions.load() ?: error("Sign in to your private Nimbus server before using server inference")
        val baseUrl = normalizeServerBaseUrl(sessions.serverUrl, BuildConfig.DEBUG)
        return RemoteCredentials(baseUrl, session.accessToken)
    }

    private suspend fun request(
        method: String,
        path: String,
        credentials: RemoteCredentials,
        body: String?,
        connectTimeout: Int,
        readTimeout: Int
    ): String = withContext(Dispatchers.IO) {
        val bytes = body?.encodeToByteArray()
        val connection = (URL(credentials.baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            this.connectTimeout = connectTimeout
            this.readTimeout = readTimeout
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer ${credentials.accessToken}")
            if (bytes != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(bytes.size)
                outputStream.use { it.write(bytes) }
            }
        }
        try {
            val status = connection.responseCode
            val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw ApiException(status, remoteError(raw, status))
            raw
        } finally {
            connection.disconnect()
        }
    }
}

private data class RemoteCredentials(val baseUrl: String, val accessToken: String)

private class RemoteResponsesSession(
    private val credentials: RemoteCredentials,
    private val config: AiRuntimeSessionConfig,
    private val negotiatedContextLimit: Int
) : AiInferenceSession {
    override val sessionId: String = config.sessionId
    @Volatile private var closed = false
    @Volatile private var activeConnection: HttpURLConnection? = null

    override suspend fun sendUserMessageDetailed(prompt: String, attachmentUri: Uri?, onDelta: (String) -> Unit): AiInferenceResponse {
        require(attachmentUri == null) { "Remote Finance chat currently accepts text only" }
        return send(prompt, onDelta)
    }

    override suspend fun sendToolResultDetailed(toolCallId: String, resultJson: String, onDelta: (String) -> Unit): AiInferenceResponse {
        val result = runCatching { JSONObject(resultJson) }.getOrElse { resultJson }
        return send(
            JSONObject()
                .put("tool_call_id", toolCallId)
                .put("tool_result", result)
                .toString(),
            onDelta
        )
    }

    private suspend fun send(input: String, onDelta: (String) -> Unit): AiInferenceResponse = withContext(Dispatchers.IO) {
        check(!closed) { "The private-server inference session is closed" }
        val requestBody = JSONObject()
            .put("model", config.modelId ?: "gemma-4-e2b-it")
            .put("input", input)
            .put("stream", true)
            .put("store", false)
            .toString()
        val bytes = requestBody.encodeToByteArray()
        val startedAt = System.nanoTime()
        var firstTokenAt = 0L
        val accumulated = StringBuilder()
        var completed: JSONObject? = null
        val connection = (URL(credentials.baseUrl + "/v1/responses").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 3_000
            readTimeout = 180_000
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer ${credentials.accessToken}")
            setRequestProperty("X-Nimbus-Session-Id", sessionId)
            doOutput = true
            setFixedLengthStreamingMode(bytes.size)
            outputStream.use { it.write(bytes) }
        }
        activeConnection = connection
        val cancellation = currentCoroutineContext().job.invokeOnCompletion { connection.disconnect() }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                val raw = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw ApiException(status, remoteError(raw, status))
            }
            val data = StringBuilder()
            connection.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.startsWith("data:")) data.append(line.substringAfter("data:").trim())
                    if (line.isEmpty() && data.isNotEmpty()) {
                        val payload = data.toString()
                        data.clear()
                        if (payload == "[DONE]") continue
                        val event = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                        when (event.optString("type")) {
                            "response.output_text.delta" -> {
                                val delta = event.optString("delta")
                                if (delta.isNotEmpty()) {
                                    if (firstTokenAt == 0L) firstTokenAt = System.nanoTime()
                                    accumulated.append(delta)
                                    onDelta(delta)
                                }
                            }
                            "response.completed" -> completed = event.optJSONObject("response")
                            "response.failed", "response.incomplete", "error" -> {
                                val message = event.optJSONObject("error")?.optString("message")
                                    ?: event.optJSONObject("response")?.optJSONObject("error")?.optString("message")
                                    ?: "The private model could not complete the response"
                                error(message)
                            }
                        }
                    }
                }
            }
            val response = completed ?: error("The private model stream ended before completion")
            val text = accumulated.toString().ifBlank { responsesOutputText(response) }
                .ifBlank {
                    val outputTokens = response.optJSONObject("usage")?.optInt("output_tokens") ?: 0
                    if (outputTokens > 0) {
                        error("The private model generated reasoning but no final answer")
                    }
                    error("The private model returned an empty response")
                }
            val usage = response.optJSONObject("usage") ?: JSONObject()
            val telemetry = response.optJSONObject("nimbus_telemetry") ?: JSONObject()
            val inputTokens = usage.optInt("input_tokens", usage.optInt("prompt_tokens"))
            val outputTokens = usage.optInt("output_tokens", usage.optInt("completion_tokens"))
            val totalTokens = usage.optInt("total_tokens", inputTokens + outputTokens)
            val cachedTokens = usage.optJSONObject("input_tokens_details")?.optInt("cached_tokens")
                ?: usage.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens") ?: 0
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            val firstTokenMs = telemetry.optLong(
                "time_to_first_token_milliseconds",
                if (firstTokenAt > 0L) (firstTokenAt - startedAt) / 1_000_000L else 0L
            )
            val generationMs = telemetry.optLong("generation_milliseconds", elapsedMs)
            AiInferenceResponse(
                text = text,
                usage = AiInferenceUsage(
                    modelId = response.optString("model", config.modelId ?: "gemma-4-e2b-it"),
                    modelName = "Gemma 4 E2B",
                    backend = "Private server · OpenAI Responses",
                    promptTokens = inputTokens,
                    cachedPromptTokens = cachedTokens,
                    outputTokens = outputTokens,
                    totalTokens = totalTokens,
                    estimatedContextTokens = inputTokens,
                    contextLimit = negotiatedContextLimit,
                    generationMilliseconds = generationMs,
                    timeToFirstTokenMilliseconds = firstTokenMs,
                    queueMilliseconds = telemetry.optLong("queue_milliseconds"),
                    networkMilliseconds = (elapsedMs - generationMs - telemetry.optLong("queue_milliseconds")).coerceAtLeast(0),
                    tokensPerSecond = telemetry.optDouble(
                        "tokens_per_second",
                        if (generationMs > 0L) outputTokens * 1_000.0 / generationMs else 0.0
                    )
                )
            )
        } finally {
            cancellation.dispose()
            activeConnection = null
            connection.disconnect()
        }
    }

    override suspend fun close() {
        if (closed) return
        closed = true
        activeConnection?.disconnect()
        withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL(credentials.baseUrl + "/v1/inference/sessions/$sessionId").openConnection() as HttpURLConnection).apply {
                    requestMethod = "DELETE"
                    instanceFollowRedirects = false
                    connectTimeout = 2_000
                    readTimeout = 3_000
                    setRequestProperty("Authorization", "Bearer ${credentials.accessToken}")
                }
                try { connection.responseCode } finally { connection.disconnect() }
            }
        }
    }
}

internal fun responsesOutputText(response: JSONObject): String {
    response.optString("output_text").takeIf { it.isNotBlank() }?.let { return it }
    val output = response.optJSONArray("output") ?: return ""
    val text = StringBuilder()
    for (index in 0 until output.length()) {
        val content = output.optJSONObject(index)?.optJSONArray("content") ?: continue
        for (contentIndex in 0 until content.length()) {
            val block = content.optJSONObject(contentIndex) ?: continue
            if (block.optString("type") == "output_text") text.append(block.optString("text"))
        }
    }
    return text.toString()
}

private fun remoteError(raw: String, status: Int): String = runCatching {
    val objectValue = JSONObject(raw)
    objectValue.optString("message").ifBlank { objectValue.optJSONObject("error")?.optString("message").orEmpty() }
}.getOrNull()?.takeIf { !it.isNullOrBlank() } ?: when (status) {
    401 -> "Your private-server session expired. Sign in again."
    503 -> "The private model is unavailable or still loading."
    else -> "The private server returned $status"
}
