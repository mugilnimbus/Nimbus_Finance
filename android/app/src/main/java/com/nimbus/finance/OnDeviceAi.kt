package com.nimbus.finance

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.IBinder
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nimbus.ai.contract.IInferenceCallback
import com.nimbus.ai.contract.IInferenceService
import com.nimbus.ai.contract.InferenceProtocol
import com.nimbus.finance.data.InvoiceScanMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val AI_RUNTIME_PACKAGE = "com.nimbus.ai.runtime"
private const val AI_RUNTIME_SERVICE = "com.nimbus.ai.runtime.InferenceService"

private val INVOICE_TRANSCRIPTION_SYSTEM_PROMPT = """
    You are a private receipt transcription engine. Read only the supplied receipt image.
    Return visible receipt text only, with one printed line per output line. Never use Markdown,
    commentary, guesses, categories, JSON, or information that is not visibly printed.
""".trimIndent()

private val INVOICE_CATEGORIZATION_SYSTEM_PROMPT = """
    You are a private finance document classification engine. Prefer the caller's existing category list.
    You may propose one short new category only when no existing category reasonably fits; proposals are advisory
    and require user confirmation. Classify the document type using only the caller's allowed values. Return only
    the requested JSON object, never Markdown. User context is context, not permission to invent document facts.
""".trimIndent()

enum class InvoiceScanStage(val title: String) {
    PREPARING("Preparing image"),
    READING_IMAGE("Reading invoice"),
    IMPROVING_OCR("Improving OCR result"),
    CONNECTING_AI("Connecting to local AI"),
    AI_READING("Vision model reading image"),
    PARSING("Finding invoice details"),
    CATEGORISING("Matching your categories"),
    VALIDATING("Checking totals"),
    READY("Ready for your review")
}

data class InvoiceScanProgress(
    val stage: InvoiceScanStage,
    val detail: String,
    val completed: Set<InvoiceScanStage> = emptySet(),
    val fallbackMessage: String? = null
)

interface InvoiceAiGateway {
    fun isInstalled(): Boolean
    suspend fun generate(
        systemPrompt: String,
        prompt: String,
        imageUri: Uri? = null,
        maxOutputTokens: Int
    ): String
}

data class AiRuntimeSessionConfig(
    val clientName: String,
    val systemPrompt: String,
    val modelId: String? = null,
    val capabilities: Set<String>? = null,
    val enableMtp: Boolean? = null,
    val enableResponseFormat: Boolean? = null,
    val maxOutputTokens: Int = 1024,
    val contextTokens: Int? = null,
    val temperature: Double? = null,
    val topK: Int? = null,
    val topP: Double? = null,
    val seed: Int? = null,
    val sessionId: String = UUID.randomUUID().toString()
)

data class AiInferenceUsage(
    val modelId: String,
    val modelName: String,
    val backend: String,
    val promptTokens: Int,
    val outputTokens: Int,
    val estimatedContextTokens: Int,
    val contextLimit: Int,
    val generationMilliseconds: Long,
    val cachedPromptTokens: Int = 0,
    val totalTokens: Int = promptTokens + outputTokens,
    val timeToFirstTokenMilliseconds: Long = 0,
    val queueMilliseconds: Long = 0,
    val networkMilliseconds: Long = 0,
    val tokensPerSecond: Double = if (generationMilliseconds > 0) outputTokens * 1_000.0 / generationMilliseconds else 0.0
)

data class AiInferenceResponse(val text: String, val usage: AiInferenceUsage)

interface AiInferenceSession {
    val sessionId: String
    suspend fun sendUserMessageDetailed(prompt: String, attachmentUri: Uri? = null, onDelta: (String) -> Unit = {}): AiInferenceResponse
    suspend fun sendToolResultDetailed(toolCallId: String, resultJson: String, onDelta: (String) -> Unit = {}): AiInferenceResponse
    suspend fun close()
}

class AiRuntimeClient(private val context: Context) : InvoiceAiGateway {
    override fun isInstalled(): Boolean = runCatching { context.packageManager.getApplicationInfo(AI_RUNTIME_PACKAGE, 0) }.isSuccess

    fun openRuntime(): Boolean = context.packageManager.getLaunchIntentForPackage(AI_RUNTIME_PACKAGE)?.let { intent ->
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } ?: false

    override suspend fun generate(
        systemPrompt: String,
        prompt: String,
        imageUri: Uri?,
        maxOutputTokens: Int
    ): String {
        val session = openSession(
            AiRuntimeSessionConfig(
                clientName = "Nimbus Finance invoice",
                systemPrompt = systemPrompt,
                modelId = "gemma-4-e2b-it",
                capabilities = if (imageUri == null) setOf("TEXT") else setOf("TEXT", "VISION"),
                enableMtp = false,
                maxOutputTokens = maxOutputTokens
            )
        )
        return try {
            session.sendUserMessage(prompt, imageUri)
        } finally {
            session.close()
        }
    }

    suspend fun openSession(config: AiRuntimeSessionConfig): AiRuntimeSession = withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation ->
            val finished = AtomicBoolean(false)
            lateinit var connection: ServiceConnection
            var openedSession: AiRuntimeSession? = null
            fun finish(result: Result<AiRuntimeSession>) {
                if (!finished.compareAndSet(false, true)) return
                if (result.isFailure) runCatching { context.unbindService(connection) }
                if (!continuation.isActive) return
                result.onSuccess(continuation::resume).onFailure(continuation::resumeWithException)
            }
            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val service = IInferenceService.Stub.asInterface(binder)
                    val status = runCatching { JSONObject(service.statusJson) }.getOrElse {
                        finish(Result.failure(IllegalStateException("AI Runtime did not provide readable connection status")))
                        return
                    }
                    if (status.optInt(InferenceProtocol.FIELD_PROTOCOL_VERSION) != InferenceProtocol.VERSION) {
                        finish(Result.failure(IllegalStateException("Update Nimbus AI Runtime to the matching version")))
                        return
                    }
                    val request = JSONObject()
                        .put(InferenceProtocol.FIELD_PROTOCOL_VERSION, InferenceProtocol.VERSION)
                        .put(InferenceProtocol.FIELD_SESSION_ID, config.sessionId)
                        .put(InferenceProtocol.FIELD_CLIENT_NAME, config.clientName)
                        .put(InferenceProtocol.FIELD_SYSTEM_PROMPT, config.systemPrompt)
                        .put(InferenceProtocol.FIELD_MAX_OUTPUT_TOKENS, config.maxOutputTokens)
                        .apply {
                            config.modelId?.let { put(InferenceProtocol.FIELD_MODEL_ID, it) }
                            config.capabilities?.let { put(InferenceProtocol.FIELD_CAPABILITIES, org.json.JSONArray(it)) }
                            config.enableMtp?.let { put(InferenceProtocol.FIELD_ENABLE_MTP, it) }
                            config.enableResponseFormat?.let { put(InferenceProtocol.FIELD_ENABLE_RESPONSE_FORMAT, it) }
                            config.contextTokens?.let { put(InferenceProtocol.FIELD_CONTEXT_TOKENS, it) }
                            config.temperature?.let { put(InferenceProtocol.FIELD_TEMPERATURE, it) }
                            config.topK?.let { put(InferenceProtocol.FIELD_TOP_K, it) }
                            config.topP?.let { put(InferenceProtocol.FIELD_TOP_P, it) }
                            config.seed?.let { put(InferenceProtocol.FIELD_SEED, it) }
                        }
                        .toString()
                    runCatching {
                        val response = JSONObject(service.openSession(request))
                        require(response.optInt(InferenceProtocol.FIELD_PROTOCOL_VERSION) == InferenceProtocol.VERSION) {
                            "AI Runtime uses an incompatible connection format"
                        }
                        response.optString(InferenceProtocol.FIELD_ERROR_CODE).takeIf { it.isNotBlank() }?.let { code ->
                            error("$code: ${response.optString(InferenceProtocol.FIELD_ERROR_MESSAGE)}")
                        }
                        require(response.optString(InferenceProtocol.FIELD_SESSION_ID) == config.sessionId) {
                            "AI Runtime opened a different session"
                        }
                        AiRuntimeSession(context, service, connection, config.sessionId).also {
                            openedSession = it
                            finish(Result.success(it))
                        }
                    }.onFailure { finish(Result.failure(it)) }
                }
                override fun onServiceDisconnected(name: ComponentName?) {
                    openedSession?.runtimeDisconnected() ?: finish(Result.failure(IllegalStateException("The AI runtime disconnected")))
                }
                override fun onBindingDied(name: ComponentName?) {
                    openedSession?.runtimeDisconnected() ?: finish(Result.failure(IllegalStateException("The AI runtime stopped")))
                }
                override fun onNullBinding(name: ComponentName?) = finish(Result.failure(IllegalStateException("The AI runtime endpoint is unavailable")))
            }
            val intent = Intent("com.nimbus.ai.action.INFERENCE").setClassName(AI_RUNTIME_PACKAGE, AI_RUNTIME_SERVICE)
            val bound = runCatching {
                context.bindService(intent, connection, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
            }.getOrElse { finish(Result.failure(it)); false }
            if (!bound) finish(Result.failure(IllegalStateException("Nimbus AI Runtime is not installed or not authorized")))
            continuation.invokeOnCancellation {
                if (finished.compareAndSet(false, true)) {
                    runCatching { context.unbindService(connection) }
                }
            }
        }
    }
}

class AiRuntimeSession internal constructor(
    private val context: Context,
    private val service: IInferenceService,
    private val connection: ServiceConnection,
    override val sessionId: String
) : AiInferenceSession {
    private val closed = AtomicBoolean(false)
    private val pending = ConcurrentHashMap<String, (Result<AiInferenceResponse>) -> Unit>()

    suspend fun sendUserMessage(prompt: String, attachmentUri: Uri? = null, onDelta: (String) -> Unit = {}): String =
        sendUserMessageDetailed(prompt, attachmentUri, onDelta).text

    override suspend fun sendUserMessageDetailed(prompt: String, attachmentUri: Uri?, onDelta: (String) -> Unit): AiInferenceResponse =
        send(InferenceProtocol.ROLE_USER, prompt, null, attachmentUri, onDelta)

    suspend fun sendToolResult(toolCallId: String, resultJson: String, onDelta: (String) -> Unit = {}): String =
        sendToolResultDetailed(toolCallId, resultJson, onDelta).text

    override suspend fun sendToolResultDetailed(toolCallId: String, resultJson: String, onDelta: (String) -> Unit): AiInferenceResponse =
        send(InferenceProtocol.ROLE_TOOL, resultJson, toolCallId, null, onDelta)

    private suspend fun send(
        role: String,
        content: String,
        toolCallId: String?,
        attachmentUri: Uri?,
        onDelta: (String) -> Unit
    ): AiInferenceResponse = suspendCancellableCoroutine { continuation ->
        check(!closed.get()) { "The inference session is closed" }
        val requestId = UUID.randomUUID().toString()
        val finished = AtomicBoolean(false)
        fun finish(result: Result<AiInferenceResponse>) {
            if (!finished.compareAndSet(false, true)) return
            pending.remove(requestId)
            attachmentUri?.let { runCatching { context.revokeUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
            if (!continuation.isActive) return
            result.onSuccess(continuation::resume).onFailure(continuation::resumeWithException)
        }
        pending[requestId] = ::finish
        attachmentUri?.let { context.grantUriPermission(AI_RUNTIME_PACKAGE, it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val request = JSONObject()
            .put(InferenceProtocol.FIELD_PROTOCOL_VERSION, InferenceProtocol.VERSION)
            .put(InferenceProtocol.FIELD_REQUEST_ID, requestId)
            .put(InferenceProtocol.FIELD_ROLE, role)
            .put(InferenceProtocol.FIELD_CONTENT, content)
            .apply {
                toolCallId?.let { put(InferenceProtocol.FIELD_TOOL_CALL_ID, it) }
                attachmentUri?.let { uri ->
                    put(
                        InferenceProtocol.FIELD_ATTACHMENTS,
                        JSONArray().put(
                            JSONObject()
                                .put(InferenceProtocol.FIELD_ATTACHMENT_URI, uri.toString())
                                .put(InferenceProtocol.FIELD_ATTACHMENT_NAME, "Invoice")
                                .put(InferenceProtocol.FIELD_ATTACHMENT_CAPABILITY, "VISION")
                        )
                    )
                }
            }
            .toString()
        var expectedSequence = 0
        runCatching {
            service.sendMessage(sessionId, request, object : IInferenceCallback.Stub() {
                override fun onEvent(eventJson: String) {
                    runCatching {
                        val event = JSONObject(eventJson)
                        require(event.optInt(InferenceProtocol.FIELD_PROTOCOL_VERSION) == InferenceProtocol.VERSION)
                        require(event.optString(InferenceProtocol.FIELD_SESSION_ID) == sessionId)
                        require(event.optString(InferenceProtocol.FIELD_REQUEST_ID) == requestId)
                        require(event.optInt(InferenceProtocol.FIELD_SEQUENCE) == expectedSequence++) { "Out-of-order inference stream" }
                        when (event.getString(InferenceProtocol.FIELD_EVENT)) {
                            InferenceProtocol.EVENT_STARTED -> Unit
                            InferenceProtocol.EVENT_DELTA -> onDelta(event.optString(InferenceProtocol.FIELD_DELTA))
                            InferenceProtocol.EVENT_COMPLETED -> {
                                val text = event.getString(InferenceProtocol.FIELD_TEXT)
                                    .ifBlank { error("The AI runtime returned an empty response") }
                                finish(Result.success(AiInferenceResponse(
                                    text = text,
                                    usage = AiInferenceUsage(
                                        modelId = event.optString(InferenceProtocol.FIELD_MODEL_ID),
                                        modelName = event.optString(InferenceProtocol.FIELD_MODEL_NAME),
                                        backend = event.optString(InferenceProtocol.FIELD_BACKEND),
                                        promptTokens = event.optInt(InferenceProtocol.FIELD_PROMPT_TOKENS),
                                        outputTokens = event.optInt(InferenceProtocol.FIELD_OUTPUT_TOKENS),
                                        totalTokens = event.optInt(InferenceProtocol.FIELD_TOTAL_TOKENS).takeIf { it > 0 }
                                            ?: event.optInt(InferenceProtocol.FIELD_PROMPT_TOKENS) + event.optInt(InferenceProtocol.FIELD_OUTPUT_TOKENS),
                                        estimatedContextTokens = event.optInt(InferenceProtocol.FIELD_ESTIMATED_CONTEXT_TOKENS),
                                        contextLimit = event.optInt(InferenceProtocol.FIELD_CONTEXT_LIMIT),
                                        generationMilliseconds = event.optLong(InferenceProtocol.FIELD_GENERATION_MILLISECONDS)
                                    )
                                )))
                            }
                            InferenceProtocol.EVENT_CANCELLED -> finish(Result.failure(IllegalStateException("Inference was cancelled")))
                            InferenceProtocol.EVENT_ERROR -> finish(
                                Result.failure(
                                    IllegalStateException(
                                        "${event.optString(InferenceProtocol.FIELD_ERROR_CODE)}: ${event.optString(InferenceProtocol.FIELD_ERROR_MESSAGE)}"
                                    )
                                )
                            )
                        }
                    }.onFailure { finish(Result.failure(it)) }
                }
            })
        }.onFailure { finish(Result.failure(it)) }
        continuation.invokeOnCancellation {
            runCatching { service.cancelSessionRequest(sessionId, requestId) }
            finish(Result.failure(IllegalStateException("Inference was cancelled")))
        }
    }

    override suspend fun close() {
        if (!closed.compareAndSet(false, true)) return
        pending.values.toList().forEach { it(Result.failure(IllegalStateException("The inference session was closed"))) }
        pending.clear()
        withContext(Dispatchers.IO) { runCatching { service.closeSession(sessionId) } }
        withContext(Dispatchers.Main.immediate) { runCatching { context.unbindService(connection) } }
    }

    internal fun runtimeDisconnected() {
        if (!closed.compareAndSet(false, true)) return
        pending.values.toList().forEach { it(Result.failure(IllegalStateException("The AI runtime disconnected"))) }
        pending.clear()
    }
}

class OnDeviceInvoiceScanner(
    private val context: Context,
    private val runtime: InvoiceAiGateway = AiRuntimeClient(context)
) {

    suspend fun scan(
        uri: Uri,
        categories: List<String>,
        history: List<CategoryHistoryExample>,
        mode: InvoiceScanMode = InvoiceScanMode.ENHANCED_OCR,
        userGuidance: String = "",
        crossCheck: Boolean = false,
        currencyCode: String? = null,
        onProgress: (InvoiceScanProgress) -> Unit = {}
    ): Result<InvoiceAnalysis> = runCatching {
        val completed = linkedSetOf<InvoiceScanStage>()
        var fallback: String? = null
        var ocrText: String? = null
        fun progress(stage: InvoiceScanStage, detail: String) = onProgress(InvoiceScanProgress(stage, detail, completed.toSet(), fallback))
        progress(InvoiceScanStage.PREPARING, "Checking orientation, size, and local access")
        val rawText = if (mode == InvoiceScanMode.LOCAL_VISION_AI) {
            require(runtime.isInstalled()) { "Install Nimbus AI Runtime and activate a vision model, or select Enhanced OCR in Settings." }
            val shared = prepareRuntimeImage(uri)
            completed += InvoiceScanStage.PREPARING
            progress(InvoiceScanStage.CONNECTING_AI, "Opening the private app-to-app Runtime connection")
            completed += InvoiceScanStage.CONNECTING_AI
            progress(InvoiceScanStage.AI_READING, "The active vision model is transcribing the receipt")
            try {
                runtime.generate(
                    systemPrompt = INVOICE_TRANSCRIPTION_SYSTEM_PROMPT,
                    prompt = "Read this receipt image. Transcribe every visible line exactly, preserving one receipt line per output line. Do not explain, summarise, categorise, use Markdown, or add text that is not visible.",
                    imageUri = shared.second,
                    maxOutputTokens = 2048
                ).also {
                    completed += InvoiceScanStage.AI_READING
                    // A second, independent read catches a digit the vision model misread.
                    if (crossCheck) ocrText = runCatching { enhancedOcr(uri, completed, onProgress, null) }.getOrNull()
                }
            } catch (error: Throwable) {
                fallback = "Vision AI was unavailable (${friendlyRuntimeError(error)}). Enhanced OCR completed the scan instead."
                enhancedOcr(uri, completed, onProgress, fallback)
            } finally { shared.first.delete() }
        } else {
            completed += InvoiceScanStage.PREPARING
            enhancedOcr(uri, completed, onProgress, null)
        }
        require(rawText.isNotBlank()) { "No readable text was found. Use a sharper photo with the receipt filling the frame." }
        progress(InvoiceScanStage.PARSING, "Separating line items from totals, tax, date, and merchant")
        var local = InvoiceIntelligence.parse(rawText, categories, history, currencyCode = currencyCode)
        ocrText?.takeIf { it.isNotBlank() }?.let { text ->
            local = InvoiceIntelligence.crossCheck(local, InvoiceIntelligence.parse(text, categories, history, currencyCode = currencyCode))
        }
        completed += InvoiceScanStage.PARSING
        progress(InvoiceScanStage.CATEGORISING, if (runtime.isInstalled()) "The local model is matching existing categories and classifying the document" else "Safe rules are matching your existing categories")
        if (runtime.isInstalled()) {
            local = runCatching {
                InvoiceIntelligence.applyLlmResponse(
                    local,
                    runtime.generate(
                        systemPrompt = INVOICE_CATEGORIZATION_SYSTEM_PROMPT,
                        prompt = InvoiceIntelligence.categoryPrompt(local.merchant, local.lines, categories, history, userGuidance, local.rawText),
                        maxOutputTokens = 1024
                    ),
                    categories
                )
            }.getOrElse { error ->
                local.copy(warnings = local.warnings + "The separate AI runtime was unavailable (${friendlyRuntimeError(error)}). Safe existing-category matches were kept for review.")
            }
        }
        completed += InvoiceScanStage.CATEGORISING
        progress(InvoiceScanStage.VALIDATING, "Comparing recognised items with the printed invoice total")
        fallback?.let { message -> local = local.copy(warnings = local.warnings + message) }
        completed += InvoiceScanStage.VALIDATING
        progress(InvoiceScanStage.READY, "Nothing is saved until you confirm the reviewed entries")
        local
    }

    private suspend fun enhancedOcr(uri: Uri, completed: MutableSet<InvoiceScanStage>, onProgress: (InvoiceScanProgress) -> Unit, fallback: String?): String {
        onProgress(InvoiceScanProgress(InvoiceScanStage.READING_IMAGE, "First pass reads the original image and camera rotation", completed.toSet(), fallback))
        val pdfPages = if (isPdf(uri)) renderPdfPages(uri) else emptyList()
        val original = if (pdfPages.isEmpty()) recognise(InputImage.fromFilePath(context, uri))
        else pdfPages.map { bitmap -> recognise(InputImage.fromBitmap(bitmap, 0)) }.joinToString("\n")
        completed += InvoiceScanStage.READING_IMAGE
        onProgress(InvoiceScanProgress(InvoiceScanStage.IMPROVING_OCR, "Second pass increases contrast for faint receipt printing", completed.toSet(), fallback))
        val enhanced = runCatching {
            if (pdfPages.isEmpty()) enhancedBitmap(uri)?.let { bitmap ->
                try { recognise(InputImage.fromBitmap(bitmap, 0)) } finally { bitmap.recycle() }
            }.orEmpty()
            else pdfPages.map { source ->
                val bitmap = enhanceBitmap(source)
                try { recognise(InputImage.fromBitmap(bitmap, 0)) } finally { bitmap.recycle() }
            }.joinToString("\n")
        }.getOrDefault("")
        pdfPages.forEach(Bitmap::recycle)
        completed += InvoiceScanStage.IMPROVING_OCR
        return listOf(original, enhanced).maxByOrNull(::invoiceOcrQuality).orEmpty()
    }

    private suspend fun recognise(image: InputImage): String {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            suspendCancellableCoroutine { continuation ->
                recognizer.process(image).addOnSuccessListener { result ->
                    if (continuation.isActive) {
                        val positioned = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                            line.boundingBox?.let { box -> PositionedInvoiceText(line.text, box.left, box.top, box.right, box.bottom) }
                        }
                        continuation.resume(reconstructInvoiceRows(positioned).ifBlank { result.text })
                    }
                }
                    .addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
            }
        } finally { recognizer.close() }
    }

    private suspend fun enhancedBitmap(uri: Uri): Bitmap? = withContext(Dispatchers.Default) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 2200 || bounds.outHeight / sample > 3000) sample *= 2
        val source = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return@withContext null
        val output = enhanceBitmap(source)
        source.recycle(); output
    }

    private fun enhanceBitmap(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val matrix = ColorMatrix().apply { setSaturation(0f) }
        matrix.postConcat(ColorMatrix(floatArrayOf(1.42f,0f,0f,0f,-42f, 0f,1.42f,0f,0f,-42f, 0f,0f,1.42f,0f,-42f, 0f,0f,0f,1f,0f)))
        Canvas(output).drawBitmap(source, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(matrix) })
        return output
    }

    private suspend fun prepareRuntimeImage(uri: Uri): Pair<File, Uri> = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val directory = File(context.cacheDir, "invoice_ai").apply { mkdirs() }
        val file = if (isPdf(uri)) {
            val pages = renderPdfPages(uri)
            require(pages.isNotEmpty()) { "The PDF did not contain a readable page" }
            val width = pages.maxOf { it.width }
            val height = pages.sumOf { it.height }.coerceAtMost(5_400)
            val combined = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(combined).apply { drawColor(android.graphics.Color.WHITE) }
            var top = 0f
            pages.forEach { page ->
                if (top < height) canvas.drawBitmap(page, 0f, top, Paint(Paint.ANTI_ALIAS_FLAG))
                top += page.height
                page.recycle()
            }
            File.createTempFile("invoice-pdf-", ".jpg", directory).also { target ->
                target.outputStream().use { combined.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                combined.recycle()
            }
        } else {
            val suffix = when { mime.contains("png") -> ".png"; mime.contains("webp") -> ".webp"; else -> ".jpg" }
            File.createTempFile("invoice-", suffix, directory).also { target ->
                context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use(input::copyTo) }
                    ?: error("The invoice image could not be opened")
            }
        }
        file to FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    private fun isPdf(uri: Uri): Boolean = context.contentResolver.getType(uri) == "application/pdf" || uri.lastPathSegment?.endsWith(".pdf", true) == true

    private fun renderPdfPages(uri: Uri): List<Bitmap> {
        return context.contentResolver.openFileDescriptor(uri, "r")?.use { file ->
            PdfRenderer(file).use { renderer ->
                (0 until minOf(renderer.pageCount, 3)).map { index ->
                    renderer.openPage(index).use { page ->
                        // Small PDF pages must be upscaled before OCR or decimal points can vanish
                        // (for example, 0.80 being read as 80). Keep a firm bitmap-size ceiling.
                        val scale = minOf(2.5f, 1_200f / page.width, 1_800f / page.height)
                        val width = (page.width * scale).toInt().coerceAtLeast(1)
                        val height = (page.height * scale).toInt().coerceAtLeast(1)
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        }
                    }
                }
            }
        } ?: error("The PDF could not be opened")
    }

    private fun friendlyRuntimeError(error: Throwable): String = when (error) {
        is OutOfMemoryError -> "the phone did not have enough memory"
        else -> error.message?.substringAfter(": ")?.take(120)?.ifBlank { null } ?: "no active compatible model was ready"
    }
}

internal fun invoiceOcrQuality(text: String): Int {
    if (text.isBlank()) return 0
    val lines = text.lineSequence().map(String::trim).filter(String::isNotBlank).toList()
    val numericLines = lines.count { Regex("\\d[\\d., ]{1,}").containsMatchIn(it) }
    val receiptWords = lines.count { Regex("(?i)\\b(total|subtotal|tax|vat|amount|date|card|cash)\\b").containsMatchIn(it) }
    return text.count(Char::isLetterOrDigit) + lines.size * 5 + numericLines * 15 + receiptWords * 25
}

data class PositionedInvoiceText(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerY: Int get() = top + height / 2
}

/** ML Kit may return a receipt's description column and price column as separate
 * blocks. Geometry restores the printed rows before deterministic parsing. */
fun reconstructInvoiceRows(lines: List<PositionedInvoiceText>): String {
    data class Row(val parts: MutableList<PositionedInvoiceText>, var top: Int, var bottom: Int) {
        val height: Int get() = (bottom - top).coerceAtLeast(1)
        val centerY: Int get() = top + height / 2
    }

    val rows = mutableListOf<Row>()
    lines.asSequence().filter { it.text.isNotBlank() }.sortedWith(compareBy<PositionedInvoiceText> { it.centerY }.thenBy { it.left }).forEach { line ->
        val row = rows.minByOrNull { kotlin.math.abs(it.centerY - line.centerY) }
            ?.takeIf { candidate ->
                val overlap = (minOf(candidate.bottom, line.bottom) - maxOf(candidate.top, line.top)).coerceAtLeast(0)
                val overlapRatio = overlap.toFloat() / minOf(candidate.height, line.height)
                overlapRatio >= .42f || kotlin.math.abs(candidate.centerY - line.centerY) <= minOf(candidate.height, line.height) / 3
            }
        if (row == null) rows += Row(mutableListOf(line), line.top, line.bottom)
        else {
            row.parts += line
            row.top = minOf(row.top, line.top)
            row.bottom = maxOf(row.bottom, line.bottom)
        }
    }
    return rows.sortedBy { it.centerY }.joinToString("\n") { row ->
        row.parts.sortedBy { it.left }.joinToString(" ") { it.text.trim() }
    }
}
