package com.venusta.app

import android.content.Context
import com.venusta.app.data.LocalCipher
import org.json.JSONObject

enum class FinanceAssistantResponseStyle(val label: String, val instruction: String) {
    NATURAL("Natural", "Use warm, direct everyday language. Avoid robotic labels and unnecessary repetition."),
    CONCISE("Concise", "Be brief and direct while remaining clear."),
    DETAILED("Detailed", "Explain what the trusted result means and include useful context without inventing values.")
}

enum class FinanceAssistantInferenceLocation(val label: String, val description: String) {
    AUTOMATIC(
        "Automatic",
        "Prefer your private server when it is ready, otherwise start a new on-device session. A running session never changes backend."
    ),
    ON_DEVICE("On device", "Run Gemma in Nimbus AI Runtime on this phone."),
    PRIVATE_SERVER("Private server", "Stream through your signed-in Venusta server over its existing private connection.")
}

data class FinanceAssistantSettings(
    val systemPrompt: String = FinanceAssistantTools.systemPrompt(),
    val responseStyle: FinanceAssistantResponseStyle = FinanceAssistantResponseStyle.NATURAL,
    val inferenceLocation: FinanceAssistantInferenceLocation = FinanceAssistantInferenceLocation.AUTOMATIC,
    val contextTokens: Int = 8_192,
    val maxOutputTokens: Int = 384,
    val temperature: Double = 0.0,
    val topK: Int = 1,
    val topP: Double = 1.0,
    val seed: Int = 0,
    val enableMtp: Boolean = false,
    val enableResponseFormat: Boolean = true,
    val maxToolCalls: Int = 6,
    val showTechnicalDetails: Boolean = true
)

class FinanceAssistantSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("finance_assistant_settings_v1", Context.MODE_PRIVATE)

    fun load(): FinanceAssistantSettings {
        val defaults = FinanceAssistantSettings()
        val storedPrompt = preferences.getString("system_prompt", null)
        val promptVersion = preferences.getInt("prompt_contract_version", 1)
        val storedContext = preferences.getInt("context_tokens", defaults.contextTokens)
        val contextTokens = if (
            preferences.getInt("context_default_version", 0) < CONTEXT_DEFAULT_VERSION && storedContext in OLD_CONTEXT_DEFAULTS
        ) defaults.contextTokens else storedContext
        val shouldUpgradeOldDefault = promptVersion < PROMPT_CONTRACT_VERSION && storedPrompt?.let {
            it.contains("All propose tools only create") || it.contains("assistant_help(); search_entities") ||
                it.contains("Never ask the user for start or end dates when a named period applies") ||
                // Every earlier default named propose_entry; the current one offers one add tool per entry kind.
                it.contains("propose_entry(") ||
                // The add-only default from before the assistant could edit, delete and change settings.
                it.contains("You cannot change settings, edit or delete saved entries")
        } == true
        return FinanceAssistantSettings(
            systemPrompt = if (shouldUpgradeOldDefault) defaults.systemPrompt else storedPrompt
                ?.takeIf(String::isNotBlank)?.take(32_000) ?: defaults.systemPrompt,
            responseStyle = runCatching {
                FinanceAssistantResponseStyle.valueOf(preferences.getString("response_style", defaults.responseStyle.name)!!)
            }.getOrDefault(defaults.responseStyle),
            inferenceLocation = runCatching {
                FinanceAssistantInferenceLocation.valueOf(
                    preferences.getString("inference_location", defaults.inferenceLocation.name)!!
                )
            }.getOrDefault(defaults.inferenceLocation),
            contextTokens = contextTokens.coerceIn(512, 16_384),
            maxOutputTokens = preferences.getInt("max_output_tokens", defaults.maxOutputTokens).coerceIn(64, 1_024),
            temperature = preferences.getString("temperature", defaults.temperature.toString())?.toDoubleOrNull()?.coerceIn(0.0, 2.0) ?: defaults.temperature,
            topK = preferences.getInt("top_k", defaults.topK).coerceIn(1, 128),
            topP = preferences.getString("top_p", defaults.topP.toString())?.toDoubleOrNull()?.coerceIn(0.01, 1.0) ?: defaults.topP,
            seed = preferences.getInt("seed", defaults.seed),
            enableMtp = preferences.getBoolean("enable_mtp", defaults.enableMtp),
            enableResponseFormat = preferences.getBoolean("enable_response_format", defaults.enableResponseFormat),
            maxToolCalls = preferences.getInt("max_tool_calls", defaults.maxToolCalls).coerceIn(1, 10),
            showTechnicalDetails = preferences.getBoolean("show_technical_details", defaults.showTechnicalDetails)
        )
    }

    fun save(value: FinanceAssistantSettings) {
        preferences.edit()
            .putString("system_prompt", value.systemPrompt.take(32_000))
            .putString("response_style", value.responseStyle.name)
            .putString("inference_location", value.inferenceLocation.name)
            .putInt("context_tokens", value.contextTokens.coerceIn(512, 16_384))
            .putInt("max_output_tokens", value.maxOutputTokens.coerceIn(64, 1_024))
            .putString("temperature", value.temperature.coerceIn(0.0, 2.0).toString())
            .putInt("top_k", value.topK.coerceIn(1, 128))
            .putString("top_p", value.topP.coerceIn(0.01, 1.0).toString())
            .putInt("seed", value.seed)
            .putBoolean("enable_mtp", value.enableMtp)
            .putBoolean("enable_response_format", value.enableResponseFormat)
            .putInt("max_tool_calls", value.maxToolCalls.coerceIn(1, 10))
            .putBoolean("show_technical_details", value.showTechnicalDetails)
            .putInt("prompt_contract_version", PROMPT_CONTRACT_VERSION)
            .putInt("context_default_version", CONTEXT_DEFAULT_VERSION)
            .apply()
    }

    fun restoreDefaults(): FinanceAssistantSettings = FinanceAssistantSettings().also(::save)

    private companion object {
        const val PROMPT_CONTRACT_VERSION = 5
        const val CONTEXT_DEFAULT_VERSION = 2
        /** Earlier defaults; a phone still on one of them moves to the current default once. */
        private val OLD_CONTEXT_DEFAULTS = setOf(16_384, 4_096)
    }
}

data class AssistantLifetimeTelemetry(
    val requestCount: Long = 0,
    val localRequestCount: Long = 0,
    val remoteRequestCount: Long = 0,
    val inputTokens: Long = 0,
    val cachedInputTokens: Long = 0,
    val outputTokens: Long = 0,
    val totalTokens: Long = 0,
    val generationMilliseconds: Long = 0
)

class AssistantTelemetryStore(context: Context) {
    private val preferences = context.getSharedPreferences("finance_assistant_telemetry_v1", Context.MODE_PRIVATE)
    private val cipher = LocalCipher()

    fun load(): AssistantLifetimeTelemetry {
        val encrypted = preferences.getString("telemetry_ciphertext", null)
        if (!encrypted.isNullOrBlank()) return runCatching {
            JSONObject(cipher.decrypt(encrypted)).let { value ->
                AssistantLifetimeTelemetry(
                    requestCount = value.optLong("requestCount"),
                    localRequestCount = value.optLong("localRequestCount"),
                    remoteRequestCount = value.optLong("remoteRequestCount"),
                    inputTokens = value.optLong("inputTokens"),
                    cachedInputTokens = value.optLong("cachedInputTokens"),
                    outputTokens = value.optLong("outputTokens"),
                    totalTokens = value.optLong("totalTokens"),
                    generationMilliseconds = value.optLong("generationMilliseconds")
                )
            }
        }.getOrDefault(AssistantLifetimeTelemetry())
        return AssistantLifetimeTelemetry()
    }

    @Synchronized
    fun record(usage: AiInferenceUsage): AssistantLifetimeTelemetry {
        val current = load()
        val remote = usage.backend.contains("Private server", ignoreCase = true)
        val updated = current.copy(
            requestCount = current.requestCount + 1,
            localRequestCount = current.localRequestCount + if (remote) 0 else 1,
            remoteRequestCount = current.remoteRequestCount + if (remote) 1 else 0,
            inputTokens = current.inputTokens + usage.promptTokens,
            cachedInputTokens = current.cachedInputTokens + usage.cachedPromptTokens,
            outputTokens = current.outputTokens + usage.outputTokens,
            totalTokens = current.totalTokens + usage.totalTokens,
            generationMilliseconds = current.generationMilliseconds + usage.generationMilliseconds
        )
        val plain = JSONObject()
            .put("requestCount", updated.requestCount)
            .put("localRequestCount", updated.localRequestCount)
            .put("remoteRequestCount", updated.remoteRequestCount)
            .put("inputTokens", updated.inputTokens)
            .put("cachedInputTokens", updated.cachedInputTokens)
            .put("outputTokens", updated.outputTokens)
            .put("totalTokens", updated.totalTokens)
            .put("generationMilliseconds", updated.generationMilliseconds)
            .toString()
        preferences.edit()
            .putString("telemetry_ciphertext", cipher.encrypt(plain))
            .apply()
        return updated
    }

    fun reset(): AssistantLifetimeTelemetry {
        preferences.edit().clear().apply()
        return AssistantLifetimeTelemetry()
    }
}
