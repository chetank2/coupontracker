package com.example.coupontracker.llm.gemma

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.example.couponprototype.CouponFieldHarness
import com.example.couponprototype.CouponFieldRequest
import com.example.couponprototype.FieldReply
import com.example.coupontracker.model.CouponModelStore
import com.example.coupontracker.model.ModelPaths
import kotlinx.coroutines.runBlocking
import java.io.File
import java.lang.reflect.Proxy

internal fun resolveStagedGemmaModel(filesDir: File, path: String): File {
    val model = File(path).canonicalFile
    val root = filesDir.canonicalFile
    require(model.isFile && generateSequence(model.parentFile) { it.parentFile }.any { it == root }) {
        "Gemma staging model is unavailable"
    }
    return model
}

/** Owns all MediaPipe/native Gemma objects inside the dedicated Gemma process. */
internal class GemmaVisionNativeEngine(private val context: Context) {
    private val owner = GemmaVisionEngineOwner(
        create = ::createInference,
        close = { engine -> runCatching { (engine as? AutoCloseable)?.close() } }
    )

    init {
        AppContextHolder.context = context.applicationContext
    }

    fun prepare(requestKind: String, contextCapacityTokens: Int) = runBlocking {
        requireContext(requestKind, contextCapacityTokens)
        owner.use(contextCapacityTokens, onRecoveryRequired = {}) { Unit }
    }

    fun infer(
        bitmap: Bitmap,
        prompt: String,
        stage: String,
        requestKind: String,
        contextCapacityTokens: Int,
        maxOutputTokens: Int
    ): String = runBlocking {
        val kind = requireContext(requestKind, contextCapacityTokens)
        require(maxOutputTokens > 0) { "Gemma maxOutputTokens must be positive" }
        owner.use(contextCapacityTokens, onRecoveryRequired = {}) { engine ->
            generate(
                engine,
                bitmap,
                prompt,
                stage,
                kind,
                contextCapacityTokens,
                maxOutputTokens
            )
        }
    }

    fun release() = runBlocking { owner.release() }

    /** Called on the same single-thread executor as image requests. */
    fun inferText(filename: String, request: CouponFieldRequest): String {
        require(request.format == FieldReply.NUMBER)
        val prompt = request.prompt
        val file = CouponModelStore.modelFile(context.noBackupFilesDir, filename)
        require(file.isFile && prompt.isNotBlank() && prompt.toByteArray().size <= CouponFieldHarness.PROMPT_BYTES)
        release()
        val options = GemmaRuntime.buildInferenceOptions(
            modelPath = file.absolutePath,
            maxTokens = 1024,
            maxImages = 0,
            visionOptions = null,
            preferredBackendName = "CPU"
        )
        val engine = GemmaRuntime.createInference(options)
        return (engine as AutoCloseable).use {
            val sessionClass = Class.forName(GemmaRuntime.LLM_SESSION_CLASS)
            val session = sessionClass.getMethod(
                "createFromOptions", Class.forName(GemmaRuntime.LLM_INFERENCE_CLASS),
                Class.forName(GemmaRuntime.LLM_SESSION_OPTIONS_CLASS)
            ).invoke(null, engine, GemmaRuntime.buildSessionOptions(enableVision = false))
            (session as AutoCloseable).use {
                val kind = GemmaVisionRequestKind.FIELD_SPAN_LABELING
                val outputLimit = request.format.maxChars
                val input = sizeInTokens(sessionClass, session, prompt, kind, outputLimit)
                require(input in 1..(1024 - outputLimit))
                sessionClass.getMethod("addQueryChunk", String::class.java).invoke(session, prompt)
                generateStreaming(sessionClass, session, kind, input, 1024, outputLimit, request.format).response
            }
        }
    }

    fun validateModel(path: String, contextCapacityTokens: Int) {
        val model = resolveStagedGemmaModel(context.filesDir, path)
        release()
        val probe = createInference(contextCapacityTokens, model)
        (probe as AutoCloseable).close()
    }

    private fun createInference(contextCapacityTokens: Int): Any {
        val status = ModelPaths.getGemmaVisionInstallStatus(context)
        val model = status.modelFile ?: throw IllegalStateException(status.message)
        return createInference(contextCapacityTokens, model)
    }

    private fun createInference(contextCapacityTokens: Int, model: File): Any {
        Log.i(
            TAG,
            "GEMMA_REMOTE_NATIVE_PHASE phase=ENGINE_CREATE_STARTED " +
                "contextCapacityTokens=$contextCapacityTokens"
        )
        val options = GemmaRuntime.buildInferenceOptions(
            modelPath = model.absolutePath,
            maxTokens = contextCapacityTokens,
            maxImages = 1,
            visionOptions = buildVisionOptionsIfPresent(),
            preferredBackendName = preferredBackendName()
        )
        return runCatching { GemmaRuntime.createInference(options) }
            .onSuccess { Log.i(TAG, "GEMMA_REMOTE_NATIVE_PHASE phase=ENGINE_CREATE_COMPLETED") }
            .getOrElse { error ->
                throw IllegalStateException(
                    "Gemma Vision runtime could not initialize ${model.name}: ${error.message}",
                    error
                )
            }
    }

    private fun generate(
        engine: Any,
        bitmap: Bitmap,
        prompt: String,
        stage: String,
        requestKind: GemmaVisionRequestKind,
        contextCapacityTokens: Int,
        maxOutputTokens: Int
    ): String {
        val startedAt = System.currentTimeMillis()
        val sessionClass = Class.forName(GemmaRuntime.LLM_SESSION_CLASS)
        val sessionOptions = GemmaRuntime.buildSessionOptions(enableVision = true)
        Log.i(TAG, "GEMMA_REMOTE_NATIVE_PHASE stage=$stage phase=SESSION_CREATE_STARTED")
        val session = invokeUnwrapped {
            sessionClass.getMethod(
                "createFromOptions",
                Class.forName(GemmaRuntime.LLM_INFERENCE_CLASS),
                Class.forName(GemmaRuntime.LLM_SESSION_OPTIONS_CLASS)
            ).invoke(null, engine, sessionOptions)
        } ?: throw IllegalStateException("MediaPipe session creation returned null")
        val promptTokens = sizeInTokens(
            sessionClass,
            session,
            prompt,
            requestKind,
            maxOutputTokens
        )
        val requiredContextTokens = GemmaVisionContextPolicy.requiredTokens(
            promptTokens,
            maxOutputTokens
        )
        if (requiredContextTokens > contextCapacityTokens) {
            runCatching { (session as? AutoCloseable)?.close() }
            throw GemmaVisionGenerationException(
                code = GemmaVisionGenerationFailureCode.CONTEXT_OVERFLOW,
                requestKind = requestKind,
                promptTokens = promptTokens,
                maxOutputTokens = maxOutputTokens,
                contextCapacityTokens = contextCapacityTokens
            )
        }
        val mpImage = runCatching { buildMpImage(bitmap) }
            .getOrElse { error ->
                runCatching { (session as? AutoCloseable)?.close() }
                throw IllegalStateException("MediaPipe image bridge is unavailable: ${error.message}", error)
            }
        try {
            Log.i(TAG, "GEMMA_REMOTE_NATIVE_PHASE stage=$stage phase=INPUT_ENQUEUE_STARTED")
            invokeUnwrapped {
                sessionClass.getMethod("addImage", Class.forName(MP_IMAGE_CLASS))
                    .invoke(session, mpImage)
            }
            invokeUnwrapped {
                sessionClass.getMethod("addQueryChunk", String::class.java)
                    .invoke(session, prompt)
            }
            Log.i(
                TAG,
                "GEMMA_REMOTE_NATIVE_PHASE stage=$stage phase=RESPONSE_WAIT_STARTED " +
                    "promptTokens=$promptTokens visualAllowanceTokens=" +
                    "${GemmaVisionContextPolicy.VISUAL_CONTEXT_ALLOWANCE_TOKENS} " +
                    "maxOutputTokens=$maxOutputTokens contextCapacityTokens=$contextCapacityTokens"
            )
            val result = generateStreaming(
                sessionClass,
                session,
                requestKind,
                promptTokens,
                contextCapacityTokens,
                maxOutputTokens
            )
            Log.i(
                TAG,
                "GEMMA_REMOTE_STAGE_COMPLETED stage=$stage chars=${result.response.length} " +
                    "requestKind=${requestKind.name} promptTokens=$promptTokens " +
                    "outputTokens=${result.outputTokens} maxOutputTokens=$maxOutputTokens " +
                    "contextCapacityTokens=$contextCapacityTokens finish=${result.finish} " +
                    "framing=${result.framing?.name ?: "NONE"} " +
                    "elapsedMs=${System.currentTimeMillis() - startedAt}"
            )
            return result.response
        } finally {
            runCatching { (mpImage as? AutoCloseable)?.close() }
            runCatching { (session as? AutoCloseable)?.close() }
        }
    }

    private fun generateStreaming(
        sessionClass: Class<*>,
        session: Any,
        requestKind: GemmaVisionRequestKind,
        promptTokens: Int,
        contextCapacityTokens: Int,
        maxOutputTokens: Int,
        textReply: FieldReply? = null
    ): StreamResult {
        val listenerClass = runCatching { Class.forName(PROGRESS_LISTENER_CLASS) }.getOrElse {
            throw unavailable(requestKind, promptTokens, maxOutputTokens, contextCapacityTokens)
        }
        val progress = GemmaVisionProgressState(requestKind, textReply)
        val listener = Proxy.newProxyInstance(
            listenerClass.classLoader,
            arrayOf(listenerClass)
        ) { proxy, method, arguments ->
            when (method.name) {
                "run" -> {
                    progress.onProgress(arguments?.getOrNull(0), arguments?.getOrNull(1))
                    null
                }
                "toString" -> "GemmaVisionProgressListener"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === arguments?.getOrNull(0)
                else -> null
            }
        }
        val future = runCatching {
            sessionClass.getMethod("generateResponseAsync", listenerClass)
                .invoke(session, listener)
        }.getOrElse {
            throw unavailable(requestKind, promptTokens, maxOutputTokens, contextCapacityTokens)
        }
        val nativeFuture = future as java.util.concurrent.Future<*>
        val generationStarted = android.os.SystemClock.elapsedRealtime()
        var nextProgressLog = generationStarted + 15_000L
        var snapshot = progress.snapshot()
        while (snapshot.decision == null && !nativeFuture.isDone) {
            progress.awaitSignal(PROGRESS_POLL_MS)
            snapshot = progress.snapshot()
            val now = android.os.SystemClock.elapsedRealtime()
            if (now >= nextProgressLog) {
                Log.i(TAG, "GEMMA_NATIVE_PROGRESS kind=$requestKind elapsedMs=${now - generationStarted} " +
                    "chars=${snapshot.response.length} futureDone=${nativeFuture.isDone}")
                nextProgressLog = now + 15_000L
            }
        }
        Log.i(TAG, "GEMMA_NATIVE_SETTLEMENT kind=$requestKind elapsedMs=" +
            "${android.os.SystemClock.elapsedRealtime() - generationStarted} " +
            "chars=${snapshot.response.length} futureDone=${nativeFuture.isDone} " +
            "decision=${snapshot.decision?.javaClass?.simpleName}")
        val preSettlementDecision = snapshot.decision
        val shouldCancel = preSettlementDecision is GemmaVisionStreamingCompletion.Decision.Fail ||
            preSettlementDecision is GemmaVisionStreamingCompletion.Decision.Complete &&
            preSettlementDecision.early
        if (shouldCancel && !nativeFuture.isDone) {
            runCatching {
                sessionClass.getMethod("cancelGenerateResponseAsync").invoke(session)
            }.getOrElse {
                throw unavailable(requestKind, promptTokens, maxOutputTokens, contextCapacityTokens)
            }
        }
        // MediaPipe settles the Future with the whole response before invoking
        // its final progress callback. Validate that response without waiting
        // for a second completion signal or appending it to streamed chunks.
        val settled = runCatching { nativeFuture.get() as String }
        val response = settled.getOrElse { error ->
            if (preSettlementDecision !is GemmaVisionStreamingCompletion.Decision.Fail) {
                throw unwrapInvocation(error)
            }
            snapshot.response
        }
        if (textReply != null && preSettlementDecision is GemmaVisionStreamingCompletion.Decision.Fail) {
            // Cancellation may settle with a shorter, valid-looking prefix. Never reinterpret it.
            throw GemmaVisionGenerationException(preSettlementDecision.code, requestKind, promptTokens,
                maxOutputTokens = maxOutputTokens, contextCapacityTokens = contextCapacityTokens)
        }
        val decision = if (settled.isSuccess) {
            GemmaVisionStreamingCompletion(requestKind, textReply).accept(response, done = true)
        } else {
            preSettlementDecision
        }
        val outputTokens = sizeInTokens(
            sessionClass,
            session,
            response,
            requestKind,
            maxOutputTokens
        )
        GemmaVisionPostSettlementOutputPolicy.enforce(
            requestKind = requestKind,
            promptTokens = promptTokens,
            outputTokens = outputTokens,
            maxOutputTokens = maxOutputTokens,
            contextCapacityTokens = contextCapacityTokens
        )
        return when (decision) {
            is GemmaVisionStreamingCompletion.Decision.Complete -> StreamResult(
                response = decision.response,
                outputTokens = outputTokens,
                finish = if (decision.early) "JSON_COMPLETE" else "NATIVE_COMPLETE",
                framing = decision.framing
            )
            is GemmaVisionStreamingCompletion.Decision.Fail -> throw GemmaVisionGenerationException(
                code = decision.code,
                requestKind = requestKind,
                promptTokens = promptTokens,
                outputTokens = outputTokens,
                maxOutputTokens = maxOutputTokens,
                contextCapacityTokens = contextCapacityTokens
            )
            GemmaVisionStreamingCompletion.Decision.Continue,
            null -> throw GemmaVisionGenerationException(
                    code = GemmaVisionGenerationFailureCode.TRUNCATED,
                    requestKind = requestKind,
                    promptTokens = promptTokens,
                    maxOutputTokens = maxOutputTokens,
                    contextCapacityTokens = contextCapacityTokens
                )
        }
    }

    private fun sizeInTokens(
        sessionClass: Class<*>,
        session: Any,
        text: String,
        requestKind: GemmaVisionRequestKind,
        maxOutputTokens: Int
    ): Int = runCatching {
        invokeUnwrapped {
            sessionClass.getMethod("sizeInTokens", String::class.java)
                .invoke(session, text) as Int
        }
    }.getOrElse {
        throw unavailable(
            requestKind = requestKind,
            promptTokens = null,
            maxOutputTokens = maxOutputTokens,
            contextCapacityTokens = GemmaVisionContextPolicy.ENGINE_CONTEXT_CAPACITY_TOKENS
        )
    }

    private fun unavailable(
        requestKind: GemmaVisionRequestKind,
        promptTokens: Int?,
        maxOutputTokens: Int,
        contextCapacityTokens: Int
    ) = GemmaVisionGenerationException(
        code = GemmaVisionGenerationFailureCode.STREAMING_UNAVAILABLE,
        requestKind = requestKind,
        promptTokens = promptTokens,
        maxOutputTokens = maxOutputTokens,
        contextCapacityTokens = contextCapacityTokens
    )

    private fun requireContext(
        requestKind: String,
        contextCapacityTokens: Int
    ): GemmaVisionRequestKind {
        val kind = GemmaVisionRequestKind.entries.firstOrNull { it.name == requestKind }
            ?: throw IllegalArgumentException("Unknown Gemma request kind")
        require(contextCapacityTokens == GemmaVisionContextPolicy.ENGINE_CONTEXT_CAPACITY_TOKENS) {
            "Unexpected Gemma context capacity"
        }
        return kind
    }

    private fun unwrapInvocation(error: Throwable): Throwable =
        (error as? java.lang.reflect.InvocationTargetException)?.targetException
            ?: error.cause
            ?: error

    private data class StreamResult(
        val response: String,
        val outputTokens: Int,
        val finish: String,
        val framing: StrictJsonEnvelopeFraming?
    )

    private fun buildMpImage(bitmap: Bitmap): Any {
        val builderClass = Class.forName(BITMAP_IMAGE_BUILDER_CLASS)
        val builder = builderClass.getConstructor(Bitmap::class.java).newInstance(bitmap)
        return builderClass.getMethod("build").invoke(builder)
            ?: throw IllegalStateException("BitmapImageBuilder.build returned null")
    }

    private fun buildVisionOptionsIfPresent(): Any? {
        val encoder = File(context.filesDir, GemmaVisionRuntime.VISION_ENCODER_RELATIVE_PATH)
        val adapter = File(context.filesDir, GemmaVisionRuntime.VISION_ADAPTER_RELATIVE_PATH)
        if (!encoder.exists() || !adapter.exists()) return null
        return GemmaRuntime.buildVisionOptions(encoder.absolutePath, adapter.absolutePath)
    }

    private fun preferredBackendName(): String? {
        val emulator = Build.FINGERPRINT.startsWith("generic") ||
            Build.FINGERPRINT.contains("emulator", ignoreCase = true) ||
            Build.MODEL.contains("Emulator", ignoreCase = true) ||
            Build.MODEL.contains("Android SDK built for", ignoreCase = true) ||
            Build.MANUFACTURER.contains("Genymotion", ignoreCase = true) ||
            Build.PRODUCT.contains("sdk", ignoreCase = true)
        return if (emulator) "CPU" else null
    }

    private inline fun <T> invokeUnwrapped(block: () -> T): T = try {
        block()
    } catch (error: java.lang.reflect.InvocationTargetException) {
        throw error.targetException ?: error.cause ?: error
    }

    companion object {
        private const val TAG = "GemmaNativeEngine"
        private const val MP_IMAGE_CLASS = "com.google.mediapipe.framework.image.MPImage"
        private const val PROGRESS_LISTENER_CLASS =
            "com.google.mediapipe.tasks.genai.llminference.ProgressListener"
        private const val PROGRESS_POLL_MS = 25L
        private const val BITMAP_IMAGE_BUILDER_CLASS =
            "com.google.mediapipe.framework.image.BitmapImageBuilder"
    }
}
