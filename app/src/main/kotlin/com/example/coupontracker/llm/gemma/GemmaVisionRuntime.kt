package com.example.coupontracker.llm.gemma

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.util.Log
import com.example.coupontracker.model.ModelPaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.system.measureTimeMillis

/**
 * Reflection-backed Gemma vision verifier using MediaPipe GenAI sessions.
 *
 * This intentionally avoids static references to tasks-genai 0.10.27 classes,
 * because that artifact is Java 21 bytecode while the Android project still
 * builds with Java 17.
 */
@Singleton
class GemmaVisionRuntime @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val mutex = Mutex()
    @Volatile private var inference: Any? = null

    init {
        AppContextHolder.context = context.applicationContext
    }

    suspend fun runVisionInference(bitmap: Bitmap, prompt: String): String? =
        withContext(Dispatchers.IO) {
            val engine = try {
                acquireOrThrow()
            } catch (e: Exception) {
                Log.w(TAG, "Gemma vision runtime is not ready", e)
                return@withContext null
            }
            mutex.withLock {
                try {
                    generateVision(engine, bitmap, prompt, VisionRequestOptions())
                } catch (e: Exception) {
                    Log.w(TAG, "Gemma vision inference failed", e)
                    null
                }
            }
        }

    suspend fun runVisionInferenceOrThrow(bitmap: Bitmap, prompt: String): String =
        runVisionInferenceOrThrow(bitmap, prompt, RESPONSE_TIMEOUT_MS)

    suspend fun runVisionInferenceOrThrow(
        bitmap: Bitmap,
        prompt: String,
        responseTimeoutMs: Long
    ): String = runVisionInferenceOrThrow(
        bitmap = bitmap,
        prompt = prompt,
        options = VisionRequestOptions(responseTimeoutMs = responseTimeoutMs)
    )

    suspend fun runVisionInferenceOrThrow(
        bitmap: Bitmap,
        prompt: String,
        options: VisionRequestOptions
    ): String = withContext(Dispatchers.IO) {
        try {
            val engine = acquireOrThrow()
            val lockStartMs = System.currentTimeMillis()
            val response = mutex.withLock {
                val lockWaitMs = System.currentTimeMillis() - lockStartMs
                Log.i(
                    TAG,
                    "GEMMA_VISION_STAGE_STARTED stage=${options.stage} image=${bitmap.width}x${bitmap.height} " +
                        "promptChars=${prompt.length} maxImageEdge=${options.maxImageEdge} " +
                        "contextTokens=$DEFAULT_MAX_TOKENS responseTimeoutMs=${options.responseTimeoutMs} " +
                        "lockWaitMs=$lockWaitMs"
                )
                generateVision(engine, bitmap, prompt, options, lockWaitMs)
            }
            recordHealth(GemmaVisionRuntimeState.READY, "Vision inference completed")
            response
        } catch (error: Throwable) {
            val message = error.fullMessage()
            val state = classifyFailure(message)
            recordHealth(
                state,
                when (state) {
                    GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME ->
                        "Gemma Vision requires a GPU/OpenCL runtime that is unavailable on this device."
                    else -> message.lineSequence().firstOrNull().orEmpty().take(240)
                }
            )
            throw error
        }
    }

    fun currentHealth(): GemmaVisionRuntimeHealth {
        val status = ModelPaths.getGemmaVisionInstallStatus(context)
        val model = status.modelFile
        if (!status.installed || model == null) {
            return GemmaVisionRuntimeHealth(
                state = GemmaVisionRuntimeState.NOT_INSTALLED,
                message = status.message
            )
        }
        val preferences = healthPreferences()
        if (preferences.getString(KEY_MODEL_SIGNATURE, null) != model.signature()) {
            return GemmaVisionRuntimeHealth(
                state = GemmaVisionRuntimeState.NOT_TESTED,
                message = "Model installed; runtime has not been verified"
            )
        }
        val state = preferences.getString(KEY_RUNTIME_STATE, null)
            ?.let { stored -> GemmaVisionRuntimeState.entries.firstOrNull { it.name == stored } }
            ?: GemmaVisionRuntimeState.NOT_TESTED
        return GemmaVisionRuntimeHealth(
            state = state,
            message = preferences.getString(KEY_RUNTIME_MESSAGE, null)
                ?: "Model installed; runtime has not been verified",
            checkedAt = preferences.getLong(KEY_CHECKED_AT, 0L).takeIf { it > 0L }
        )
    }

    suspend fun runHealthCheck(): GemmaVisionRuntimeHealth {
        if (!modelBundleExists()) return currentHealth()
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
        return try {
            runVisionInferenceOrThrow(
                bitmap = bitmap,
                prompt = "Reply with exactly READY.",
                options = VisionRequestOptions(
                    stage = "health_check",
                    maxImageEdge = 32,
                    responseTimeoutMs = HEALTH_CHECK_TIMEOUT_MS
                )
            )
            currentHealth()
        } catch (_: Throwable) {
            currentHealth()
        } finally {
            bitmap.recycle()
        }
    }

    fun invalidateHealth() {
        healthPreferences().edit().clear().apply()
        release()
    }

    suspend fun prepare(stage: String = "vision") = withContext(Dispatchers.IO) {
        if (inference != null) return@withContext
        val elapsedMs = measureTimeMillis {
            acquireOrThrow()
        }
        Log.i(TAG, "GEMMA_VISION_RUNTIME_READY stage=$stage elapsedMs=$elapsedMs")
    }

    fun isReady(): Boolean = inference != null

    fun release() {
        synchronized(this) {
            runCatching { (inference as? AutoCloseable)?.close() }
            inference = null
        }
    }

    fun modelBundleExists(): Boolean = ModelPaths.getGemmaVisionInstallStatus(context).installed

    private fun acquireOrThrow(): Any {
        val cached = inference
        if (cached != null) return cached
        synchronized(this) {
            inference?.let { return it }
            val status = ModelPaths.getGemmaVisionInstallStatus(context)
            val model = status.modelFile ?: throw IllegalStateException(status.message)
            val visionOptions = buildVisionOptionsIfPresent()
            val options = GemmaRuntime.buildInferenceOptions(
                modelPath = model.absolutePath,
                maxTokens = DEFAULT_MAX_TOKENS,
                maxImages = 1,
                visionOptions = visionOptions,
                preferredBackendName = preferredBackendName()
            )
            inference = runCatching { GemmaRuntime.createInference(options) }
                .getOrElse { error ->
                    throw IllegalStateException(
                        "Gemma Vision runtime could not initialize ${model.name}: ${error.message}",
                        error
                    )
                }
            return requireNotNull(inference) { "Gemma Vision runtime initialized to null." }
        }
    }

    private fun generateVision(
        engine: Any,
        bitmap: Bitmap,
        prompt: String,
        requestOptions: VisionRequestOptions,
        lockWaitMs: Long = 0L
    ): String {
        val startedAt = System.currentTimeMillis()
        val sessionClass = Class.forName(GemmaRuntime.LLM_SESSION_CLASS)
        val sessionOptions = GemmaRuntime.buildSessionOptions(enableVision = true)
        val sessionStartMs = System.currentTimeMillis()
        val session = invokeUnwrapped {
            sessionClass
                .getMethod(
                    "createFromOptions",
                    Class.forName(GemmaRuntime.LLM_INFERENCE_CLASS),
                    Class.forName(GemmaRuntime.LLM_SESSION_OPTIONS_CLASS)
                )
                .invoke(null, engine, sessionOptions)
        }
        val sessionMs = System.currentTimeMillis() - sessionStartMs
        val scaleStartMs = System.currentTimeMillis()
        val scaledBitmap = bitmap.scaleForVision(requestOptions.maxImageEdge)
        val scaleMs = System.currentTimeMillis() - scaleStartMs
        val bridgeStartMs = System.currentTimeMillis()
        val mpImage = runCatching { buildMpImage(scaledBitmap) }
            .getOrElse { error ->
                throw IllegalStateException(
                    "MediaPipe image bridge is unavailable: ${error.message}",
                    error
                )
            }
        val bridgeMs = System.currentTimeMillis() - bridgeStartMs

        try {
            val enqueueStartMs = System.currentTimeMillis()
            invokeUnwrapped {
                sessionClass.getMethod("addImage", Class.forName(MP_IMAGE_CLASS)).invoke(session, mpImage)
            }
            invokeUnwrapped {
                sessionClass.getMethod("addQueryChunk", String::class.java).invoke(session, prompt)
            }
            val future = invokeUnwrapped {
                sessionClass.getMethod("generateResponseAsync").invoke(session)
            }
            val enqueueMs = System.currentTimeMillis() - enqueueStartMs
            return try {
                val waitStartMs = System.currentTimeMillis()
                val response = future.javaClass
                    .getMethod("get", Long::class.javaPrimitiveType, TimeUnit::class.java)
                    .invoke(future, requestOptions.responseTimeoutMs, TimeUnit.MILLISECONDS) as String
                val waitMs = System.currentTimeMillis() - waitStartMs
                val elapsedMs = System.currentTimeMillis() - startedAt
                Log.i(
                    TAG,
                    "GEMMA_VISION_STAGE_COMPLETED stage=${requestOptions.stage} chars=${response.length} " +
                        "jsonComplete=${hasCompleteJsonObject(response)} " +
                        "elapsedMs=$elapsedMs lockWaitMs=$lockWaitMs sessionMs=$sessionMs scaleMs=$scaleMs " +
                        "bridgeMs=$bridgeMs enqueueMs=$enqueueMs waitMs=$waitMs"
                )
                Log.d(
                    TAG,
                    "Gemma vision response chars=${response.length} elapsedMs=$elapsedMs " +
                        "timeoutMs=${requestOptions.responseTimeoutMs}"
                )
                response
            } catch (error: Throwable) {
                val cause = error.cause ?: error
                if (cause is TimeoutException) {
                    runCatching { sessionClass.getMethod("cancelGenerateResponseAsync").invoke(session) }
                    val elapsedMs = System.currentTimeMillis() - startedAt
                    Log.w(
                        TAG,
                        "GEMMA_VISION_STAGE_TIMEOUT stage=${requestOptions.stage} elapsedMs=$elapsedMs " +
                            "lockWaitMs=$lockWaitMs sessionMs=$sessionMs scaleMs=$scaleMs " +
                            "bridgeMs=$bridgeMs enqueueMs=$enqueueMs responseTimeoutMs=${requestOptions.responseTimeoutMs}"
                    )
                    throw TimeoutException("Gemma Vision ${requestOptions.stage} timed out after ${requestOptions.responseTimeoutMs}ms")
                }
                throw cause
            }
        } finally {
            runCatching { (mpImage as? AutoCloseable)?.close() }
            if (scaledBitmap !== bitmap) {
                scaledBitmap.recycle()
            }
            runCatching { (session as? AutoCloseable)?.close() }
        }
    }

    private fun Bitmap.scaleForVision(maxImageEdge: Int): Bitmap {
        val longest = maxOf(width, height)
        if (longest <= maxImageEdge) return this
        val scale = maxImageEdge.toFloat() / longest.toFloat()
        val targetWidth = (width * scale).toInt().coerceAtLeast(1)
        val targetHeight = (height * scale).toInt().coerceAtLeast(1)
        Log.d(TAG, "Scaling Gemma vision bitmap ${width}x$height -> ${targetWidth}x$targetHeight")
        return Bitmap.createScaledBitmap(this, targetWidth, targetHeight, true)
    }

    private fun buildMpImage(bitmap: Bitmap): Any {
        val builderClass = BITMAP_IMAGE_BUILDER_CLASS_CANDIDATES
            .firstNotNullOfOrNull { className -> runCatching { Class.forName(className) }.getOrNull() }
            ?: throw ClassNotFoundException(
                "None of ${BITMAP_IMAGE_BUILDER_CLASS_CANDIDATES.joinToString()} are available"
            )
        val builder = builderClass.getConstructor(Bitmap::class.java).newInstance(bitmap)
        return builderClass.getMethod("build").invoke(builder)
            ?: throw IllegalStateException("BitmapImageBuilder.build returned null")
    }

    private fun buildVisionOptionsIfPresent(): Any? {
        val encoder = File(context.filesDir, VISION_ENCODER_RELATIVE_PATH)
        val adapter = File(context.filesDir, VISION_ADAPTER_RELATIVE_PATH)
        if (!encoder.exists() || !adapter.exists()) {
            return null
        }
        return GemmaRuntime.buildVisionOptions(
            encoderPath = encoder.absolutePath,
            adapterPath = adapter.absolutePath
        )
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

    private fun recordHealth(state: GemmaVisionRuntimeState, message: String) {
        val model = ModelPaths.getGemmaVisionInstallStatus(context).modelFile ?: return
        healthPreferences().edit()
            .putString(KEY_MODEL_SIGNATURE, model.signature())
            .putString(KEY_RUNTIME_STATE, state.name)
            .putString(KEY_RUNTIME_MESSAGE, message)
            .putLong(KEY_CHECKED_AT, System.currentTimeMillis())
            .apply()
    }

    private fun healthPreferences() = context.getSharedPreferences(
        HEALTH_PREFERENCES,
        Context.MODE_PRIVATE
    )

    private fun File.signature(): String = "${length()}:${lastModified()}"

    private fun Throwable.fullMessage(): String = generateSequence(this) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" | ")
        .ifBlank { javaClass.simpleName }

    private inline fun <T> invokeUnwrapped(block: () -> T): T {
        return try {
            block()
        } catch (error: java.lang.reflect.InvocationTargetException) {
            throw error.targetException ?: error.cause ?: error
        }
    }

    companion object {
        private const val TAG = "GemmaVisionRuntime"
        private const val MP_IMAGE_CLASS = "com.google.mediapipe.framework.image.MPImage"
        private const val BITMAP_IMAGE_BUILDER_CLASS = "com.google.mediapipe.framework.image.BitmapImageBuilder"

        const val MODEL_RELATIVE_PATH = "gemma/gemma-3-vision.task"
        const val VISION_ENCODER_RELATIVE_PATH = "gemma/gemma-3-vision-encoder.task"
        const val VISION_ADAPTER_RELATIVE_PATH = "gemma/gemma-3-vision-adapter.task"
        // MediaPipe's limit covers the image, prompt and generated response together.
        // 768 left roughly 500 response characters on real coupon screenshots and
        // repeatedly cut layout JSON mid-object.
        const val DEFAULT_MAX_TOKENS = 1536
        private const val RESPONSE_TIMEOUT_MS = 130_000L
        private const val HEALTH_CHECK_TIMEOUT_MS = 30_000L
        private const val HEALTH_PREFERENCES = "gemma_vision_runtime_health"
        private const val KEY_MODEL_SIGNATURE = "model_signature"
        private const val KEY_RUNTIME_STATE = "runtime_state"
        private const val KEY_RUNTIME_MESSAGE = "runtime_message"
        private const val KEY_CHECKED_AT = "checked_at"
        private const val MAX_VISION_IMAGE_EDGE = 512
        private val BITMAP_IMAGE_BUILDER_CLASS_CANDIDATES = listOf(
            "com.google.mediapipe.framework.image.BitmapImageBuilder"
        )

        internal fun classifyFailure(message: String): GemmaVisionRuntimeState = when {
            message.contains("OpenCL", ignoreCase = true) ||
                message.contains("libvndksupport", ignoreCase = true) ||
                message.contains("vision_inference_runner_cl", ignoreCase = true) ||
                message.contains("ModifyGraphWithDelegate", ignoreCase = true) ||
                message.contains("unsupported", ignoreCase = true) ->
                GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME
            else -> GemmaVisionRuntimeState.FAILED
        }

        internal fun hasCompleteJsonObject(raw: String): Boolean {
            val start = raw.indexOf('{')
            if (start < 0) return false
            var depth = 0
            var inString = false
            var escaped = false
            for (index in start until raw.length) {
                val char = raw[index]
                when {
                    escaped -> escaped = false
                    char == '\\' && inString -> escaped = true
                    char == '"' -> inString = !inString
                    inString -> Unit
                    char == '{' -> depth++
                    char == '}' -> {
                        depth--
                        if (depth == 0) return true
                    }
                }
            }
            return false
        }
    }

    data class VisionRequestOptions(
        val stage: String = "vision",
        val maxImageEdge: Int = 512,
        val responseTimeoutMs: Long = 130_000L
    )
}

enum class GemmaVisionRuntimeState {
    NOT_INSTALLED,
    NOT_TESTED,
    READY,
    INCOMPATIBLE_RUNTIME,
    FAILED
}

data class GemmaVisionRuntimeHealth(
    val state: GemmaVisionRuntimeState,
    val message: String,
    val checkedAt: Long? = null
)
