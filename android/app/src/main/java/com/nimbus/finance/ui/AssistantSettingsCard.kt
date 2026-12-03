package com.nimbus.finance.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nimbus.finance.FinanceAssistantResponseStyle
import com.nimbus.finance.FinanceAssistantInferenceLocation
import com.nimbus.finance.FinanceAssistantSettings
import com.nimbus.finance.AssistantLifetimeTelemetry
import com.nimbus.finance.RemoteInferenceStatus

@Composable
internal fun AssistantSettingsCard(
    settings: FinanceAssistantSettings,
    runtimeInstalled: Boolean,
    remoteConfigured: Boolean,
    remoteStatus: RemoteInferenceStatus?,
    remoteStatusError: String?,
    lifetimeTelemetry: AssistantLifetimeTelemetry,
    onSave: (FinanceAssistantSettings) -> Unit,
    onRestore: () -> Unit,
    onOpenRuntime: () -> Unit,
    onTestRemote: () -> Unit,
    onResetTelemetry: () -> Unit
) {
    var prompt by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }
    AppCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Finance assistant", fontWeight = FontWeight.Bold)
                Text("Private assistant · read-only Finance tools", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AssistChip(onClick = {}, enabled = false, label = {
                Text(if (remoteStatus?.ready == true) "Server ready" else if (runtimeInstalled) "Runtime installed" else "Setup needed")
            })
        }
        Spacer(Modifier.height(12.dp))
        Text("Inference location", fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FinanceAssistantInferenceLocation.entries.forEach { location ->
                FilterChip(
                    selected = settings.inferenceLocation == location,
                    onClick = { onSave(settings.copy(inferenceLocation = location)) },
                    label = { Text(location.label) }
                )
            }
        }
        Text(settings.inferenceLocation.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        AssistantMetricRow("On device", if (runtimeInstalled) "Runtime installed" else "Runtime not installed")
        AssistantMetricRow(
            "Private server",
            when {
                remoteStatus?.ready == true -> "Ready"
                remoteStatus != null -> "Preparing"
                remoteStatusError != null -> remoteStatusError
                remoteConfigured -> "Signed in · not tested"
                else -> "Sign in under Sync & backup"
            }
        )
        OutlinedButton(onClick = onTestRemote, enabled = remoteConfigured, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.NetworkCheck, null); Spacer(Modifier.width(8.dp)); Text("Test private inference")
        }
        Spacer(Modifier.height(8.dp))
        Text("Response style", fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FinanceAssistantResponseStyle.entries.forEach { style ->
                FilterChip(selected = settings.responseStyle == style, onClick = { onSave(settings.copy(responseStyle = style)) }, label = { Text(style.label) })
            }
        }
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it.take(32_000) },
            label = { Text("Finance assistant system prompt") },
            supportingText = { Text("This prompt belongs only to new Finance assistant sessions. The read-only tool allowlist, integer money calculations, and Settings isolation remain enforced by app code.") },
            minLines = 7,
            modifier = Modifier.fillMaxWidth()
        )
        Button(onClick = { onSave(settings.copy(systemPrompt = prompt)) }, enabled = prompt.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Save system prompt and restart session") }
        Spacer(Modifier.height(6.dp))
        Text("Session inference", fontWeight = FontWeight.SemiBold)
        AssistantSettingSlider("Context", settings.contextTokens.toFloat(), 512f..16384f, "${settings.contextTokens} tokens") { onSave(settings.copy(contextTokens = it.toInt())) }
        AssistantSettingSlider("Directive output", settings.maxOutputTokens.toFloat(), 64f..1024f, "${settings.maxOutputTokens} tokens") { onSave(settings.copy(maxOutputTokens = it.toInt())) }
        AssistantSettingSlider("Temperature", settings.temperature.toFloat(), 0f..2f, "%.2f".format(settings.temperature)) { onSave(settings.copy(temperature = it.toDouble())) }
        AssistantSettingSlider("Top P", settings.topP.toFloat(), .01f..1f, "%.2f".format(settings.topP)) { onSave(settings.copy(topP = it.toDouble())) }
        AssistantSettingSlider("Top K", settings.topK.toFloat(), 1f..128f, settings.topK.toString()) { onSave(settings.copy(topK = it.toInt())) }
        AssistantSettingSlider("Tool-call limit", settings.maxToolCalls.toFloat(), 1f..10f, settings.maxToolCalls.toString()) { onSave(settings.copy(maxToolCalls = it.toInt())) }
        OutlinedTextField(
            value = settings.seed.toString(),
            onValueChange = { it.toIntOrNull()?.let { seed -> onSave(settings.copy(seed = seed)) } },
            label = { Text("Random seed") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        HomePanelSwitch("Multi-token prediction", "Disabled by default for lower Finance-session memory pressure", settings.enableMtp) { onSave(settings.copy(enableMtp = it)) }
        HomePanelSwitch("Structured response format", "Require one machine-readable directive per model turn", settings.enableResponseFormat) { onSave(settings.copy(enableResponseFormat = it)) }
        HomePanelSwitch("Session telemetry", "Show token totals and retained-context use in chat", settings.showTechnicalDetails, divider = false) { onSave(settings.copy(showTechnicalDetails = it)) }
        Spacer(Modifier.height(10.dp))
        Text("Lifetime usage on this phone", fontWeight = FontWeight.SemiBold)
        AssistantMetricRow("Total tokens", lifetimeTelemetry.totalTokens.toString())
        AssistantMetricRow("Input / cached", "${lifetimeTelemetry.inputTokens} / ${lifetimeTelemetry.cachedInputTokens}")
        AssistantMetricRow("Output", lifetimeTelemetry.outputTokens.toString())
        OutlinedButton(onClick = onResetTelemetry, enabled = lifetimeTelemetry.requestCount > 0, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text("Reset usage counters")
        }
        OutlinedButton(onClick = onOpenRuntime, modifier = Modifier.fillMaxWidth()) { Icon(Icons.AutoMirrored.Filled.Launch, null); Spacer(Modifier.width(8.dp)); Text("Open AI Runtime settings") }
        OutlinedButton(onClick = { prompt = FinanceAssistantSettings().systemPrompt; onRestore() }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Restore, null); Spacer(Modifier.width(8.dp)); Text("Restore Finance AI defaults") }
    }
}

@Composable
private fun AssistantMetricRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AssistantSettingSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, change: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth()) { Text(label, Modifier.weight(1f)); Text(shown, color = MaterialTheme.colorScheme.primary) }
    Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = change, valueRange = range)
}
