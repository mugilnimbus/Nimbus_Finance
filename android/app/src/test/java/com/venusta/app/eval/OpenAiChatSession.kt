package com.venusta.app.eval

import android.net.Uri
import com.venusta.app.AiInferenceResponse
import com.venusta.app.AiInferenceSession
import com.venusta.app.AiInferenceUsage
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * A model session over an OpenAI-compatible chat API (LM Studio, llama.cpp), for the desktop eval only.
 * Like the private-server session, a tool result goes back as a user turn:
 * {"tool_call_id":…,"tool_result":…}. The whole history is resent on every call.
 */
class OpenAiChatSession(
    private val baseUrl: String,
    private val model: String,
    systemPrompt: String,
    private val maxOutputTokens: Int = 384,
    private val jsonMode: Boolean = true
) : AiInferenceSession {
    override val sessionId: String = java.util.UUID.randomUUID().toString()
    private val messages = JSONArray().put(JSONObject().put("role", "system").put("content", systemPrompt))
    var calls = 0
        private set
    var promptTokens = 0
        private set
    var outputTokens = 0
        private set
    var milliseconds = 0L
        private set

    override suspend fun sendUserMessageDetailed(prompt: String, attachmentUri: Uri?, onDelta: (String) -> Unit): AiInferenceResponse =
        complete(prompt)

    override suspend fun sendToolResultDetailed(toolCallId: String, resultJson: String, onDelta: (String) -> Unit): AiInferenceResponse {
        val result: Any = runCatching { JSONObject(resultJson) }.getOrElse { resultJson }
        return complete(JSONObject().put("tool_call_id", toolCallId).put("tool_result", result).toString())
    }

    override suspend fun close() {}

    private fun complete(userText: String): AiInferenceResponse {
        messages.put(JSONObject().put("role", "user").put("content", userText))
        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", 0.0)
            .put("top_k", 1)
            .put("top_p", 1.0)
            .put("seed", 0)
            .put("max_tokens", maxOutputTokens)
            .put("stream", false)
            // Thinking off, as on the phone and the server (llama.cpp reads this; other servers ignore it).
            .put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
        // Same effect as the app's JSON mode: the reply must be one JSON object. LM Studio accepts only a schema.
        if (jsonMode) body.put("response_format", JSONObject().put("type", "json_schema").put("json_schema",
            JSONObject().put("name", "directive").put("schema", JSONObject().put("type", "object"))))
        val started = System.nanoTime()
        val connection = (URL("$baseUrl/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5_000
            readTimeout = 600_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val status = connection.responseCode
        val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        check(status in 200..299) { "Model server returned $status: ${raw.take(300)}" }
        val reply = JSONObject(raw)
        val text = reply.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
        val usage = reply.optJSONObject("usage")
        val elapsed = (System.nanoTime() - started) / 1_000_000
        calls++
        promptTokens += usage?.optInt("prompt_tokens") ?: 0
        outputTokens += usage?.optInt("completion_tokens") ?: 0
        milliseconds += elapsed
        messages.put(JSONObject().put("role", "assistant").put("content", text))
        return AiInferenceResponse(
            text,
            AiInferenceUsage(model, model, "Eval", usage?.optInt("prompt_tokens") ?: 0, usage?.optInt("completion_tokens") ?: 0, 0, 0, elapsed)
        )
    }
}
