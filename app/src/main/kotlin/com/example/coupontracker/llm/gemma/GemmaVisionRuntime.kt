package com.example.coupontracker.llm.gemma

import com.example.couponprototype.CouponFieldRequest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.example.coupontracker.model.ModelPaths
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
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
class GemmaVisionRuntime internal constructor(
    @ApplicationContext private val context: Context,
    private val gateway: GemmaVisionRemoteGateway,
    private val runtimePolicy: VisionRuntimePolicy = VisionRuntimePolicy.default()
) {
    @Inject constructor(@ApplicationContext context: Context) : this(
        context,
        GemmaVisionRemoteGateway(context),
        VisionRuntimePolicy.default()
    )

    private val readinessMutex = Mutex()
    @Volatile private var currentProcessVerified = false

    suspend fun runVisionInference(bitmap: Bitmap, prompt: String): String? =
        try {
            runVisionInferenceOrThrow(bitmap, prompt)
        } catch (error: Throwable) {
            Log.w(TAG, "Gemma vision inference failed", error)
            null
        }

    suspend fun runVisionInferenceOrThrow(bitmap: Bitmap, prompt: String): String =
        runVisionInferenceOrThrow(bitmap, prompt, runtimePolicy.fieldLabelResponseTimeoutMs)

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
        val settled = AtomicBoolean(false)
        try {
            inferWithoutHealthRecording(
                bitmap = bitmap,
                prompt = prompt,
                options = options,
                enforceReadyAtAdmission = true,
                onSuccessSettled = {
                    settled.set(true)
                    recordHealth(GemmaVisionRuntimeState.READY, "Vision inference completed")
                    currentProcessVerified = true
                },
                onFailureSettled = { error ->
                    settled.set(true)
                    recordInferenceFailure(error)
                }
            )
        } catch (error: Throwable) {
            if (settled.compareAndSet(false, true)) recordInferenceFailure(error)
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
        var state = preferences.getString(KEY_RUNTIME_STATE, null)
            ?.let { stored -> GemmaVisionRuntimeState.entries.firstOrNull { it.name == stored } }
            ?: GemmaVisionRuntimeState.NOT_TESTED
        val message = preferences.getString(KEY_RUNTIME_MESSAGE, null)
            ?: "Model installed; runtime has not been verified"
        var incident = preferences.getString(KEY_RECOVERY_INCIDENT, null)
            ?.let { stored -> GemmaVisionRecoveryIncident.entries.firstOrNull { it.name == stored } }
        if (state == GemmaVisionRuntimeState.FAILED && incident == null) {
            incident = legacyRecoveryIncident(message)
            if (incident != null) {
                state = GemmaVisionRuntimeState.RECOVERY_REQUIRED
                preferences.edit()
                    .putString(KEY_RUNTIME_STATE, state.name)
                    .putString(KEY_RECOVERY_INCIDENT, incident.name)
                    .putInt(KEY_RECOVERY_ATTEMPT, 0)
                    .apply()
            }
        }
        return GemmaVisionRuntimeHealth(
            state = state,
            message = message,
            checkedAt = preferences.getLong(KEY_CHECKED_AT, 0L).takeIf { it > 0L },
            recoveryIncident = incident,
            recoveryAttempt = preferences.getInt(KEY_RECOVERY_ATTEMPT, -1).takeIf { it >= 0 }
        )
    }

    /** The next inference request performs one fresh, serialized health check and never retries itself. */
    suspend fun recoverIfRequired(): GemmaVisionRuntimeHealth = withContext(Dispatchers.IO) {
        if (!modelBundleExists()) return@withContext currentHealth()
        readinessMutex.withLock {
            if (currentHealth().state != GemmaVisionRuntimeState.RECOVERY_REQUIRED) {
                return@withLock currentHealth()
            }
            runHealthProbe(recovery = true)
        }
    }

    /**
     * Proves the persisted runtime state in this process before a session queues field work.
     * Concurrent callers share one prepare/probe lifecycle; ordinary inference gates stay passive.
     */
    suspend fun ensureCurrentProcessReady(): GemmaVisionRuntimeHealth =
        withContext(Dispatchers.IO) {
            if (!modelBundleExists()) return@withContext currentHealth()
            readinessMutex.withLock {
                val before = currentHealth()
                when (before.state) {
                    GemmaVisionRuntimeState.NOT_TESTED,
                    GemmaVisionRuntimeState.READY,
                    GemmaVisionRuntimeState.RECOVERY_REQUIRED -> Unit
                    else -> return@withLock before
                }
                if (currentProcessVerified && gateway.isReady &&
                    before.state == GemmaVisionRuntimeState.READY
                ) {
                    return@withLock before
                }
                runHealthProbe(
                    recovery = before.state == GemmaVisionRuntimeState.RECOVERY_REQUIRED
                )
            }
        }

    /** Only for an already leased real field request. Preparing an endpoint proves no inference. */
    internal suspend fun prepareOwnedField() = readinessMutex.withLock {
        if (currentHealth().state == GemmaVisionRuntimeState.READY && !gateway.isReady) {
            currentProcessVerified = false
            prepare("field_labels_prepare")
        }
    }

    suspend fun runHealthCheck(): GemmaVisionRuntimeHealth = withContext(Dispatchers.IO) {
        if (!modelBundleExists()) return@withContext currentHealth()
        readinessMutex.withLock {
            runHealthProbe(
                recovery = currentHealth().state == GemmaVisionRuntimeState.RECOVERY_REQUIRED
            )
        }
    }

    private suspend fun runHealthProbe(recovery: Boolean): GemmaVisionRuntimeHealth {
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
        val settled = AtomicBoolean(false)
        return try {
            val prepareStage = if (recovery) {
                "recovery_health_check_prepare"
            } else {
                "health_check_prepare"
            }
            if (recovery || !gateway.isReady) {
                prepareGateway(
                    prepareStage,
                    resetEndpoint = recovery,
                    budget = GemmaVisionGenerationBudgetPolicy.health()
                )
            }
            inferWithoutHealthRecording(
                bitmap = bitmap,
                prompt = "Reply with exactly READY.",
                options = VisionRequestOptions(
                    stage = if (recovery) "recovery_health_check" else "health_check",
                    maxImageEdge = 32,
                    responseTimeoutMs = runtimePolicy.fieldLabelResponseTimeoutMs,
                    generationBudget = GemmaVisionGenerationBudgetPolicy.health()
                ),
                onSuccessSettled = {
                    settled.set(true)
                    recordHealth(
                        GemmaVisionRuntimeState.READY,
                        if (recovery) {
                            "Vision runtime recovered"
                        } else {
                            "Vision health check completed"
                        }
                    )
                    currentProcessVerified = true
                },
                onFailureSettled = { error ->
                    settled.set(true)
                    recordHealthProbeFailure(error, recovery)
                }
            )
            currentHealth()
        } catch (error: Throwable) {
            if (settled.compareAndSet(false, true)) recordHealthProbeFailure(error, recovery)
            currentHealth()
        } finally {
            bitmap.recycle()
        }
    }

    private fun recordHealthProbeFailure(error: Throwable, recovery: Boolean) {
        currentProcessVerified = false
        val message = error.fullMessage()
        if (recovery) {
            // A recovery probe is the bounded proof step. If it fails, do not
            // schedule another implicit recovery loop.
            recordFailureHealth(error, message)
        } else {
            error.recoveryIncidentOrNull()?.let(::recordRecoveryRequired)
                ?: recordFailureHealth(error, message)
        }
    }

    internal suspend fun labelText(
        filename: String,
        request: CouponFieldRequest,
        onAdmitted: suspend () -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        readinessMutex.withLock {
            gateway.inferText(filename, request, runtimePolicy.fieldLabelResponseTimeoutMs) {
                onAdmitted()
                currentProcessVerified = false
            }
        }
    }

    internal suspend fun releaseLiteRt(filename: String): Boolean =
        kotlinx.coroutines.withTimeoutOrNull(6_000L) {
            readinessMutex.withLock {
                gateway.releaseLiteRt(filename)
                true
            }
        } ?: false

    internal suspend fun inferLiteRt(
        bitmap: Bitmap,
        request: LiteRtVisionRequest,
        timeoutMs: Long = runtimePolicy.fieldLabelResponseTimeoutMs,
        onAdmitted: suspend () -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        require(timeoutMs in 1..maxOf(runtimePolicy.layoutResponseTimeoutMs, runtimePolicy.fieldLabelResponseTimeoutMs))
        readinessMutex.withLock {
            gateway.inferLiteRt(bitmap, request, timeoutMs) {
                onAdmitted()
                currentProcessVerified = false
            }
        }
    }

    internal suspend fun validateStagedModel(model: File) = readinessMutex.withLock {
        currentProcessVerified = false
        gateway.validateModel(model.absolutePath, ENGINE_PREPARE_TIMEOUT_MS)
    }

    suspend fun invalidateHealth() {
        currentProcessVerified = false
        healthPreferences().edit().clear().apply()
        gateway.shutdown()
    }

    suspend fun prepare(
        stage: String = "vision",
        budget: GemmaVisionGenerationBudget =
            GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(0)
    ) = withContext(Dispatchers.IO) {
        if (gateway.isReady) return@withContext
        try {
            prepareGateway(stage, budget = budget)
        } catch (error: Throwable) {
            val message = error.fullMessage()
            error.recoveryIncidentOrNull()?.let(::recordRecoveryRequired)
                ?: recordFailureHealth(error, message)
            throw error
        }
    }

    private suspend fun prepareGateway(
        stage: String,
        resetEndpoint: Boolean = false,
        budget: GemmaVisionGenerationBudget = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(0)
    ) {
        val elapsedMs = measureTimeMillis {
            gateway.prepare(stage, ENGINE_PREPARE_TIMEOUT_MS, budget, resetEndpoint)
        }
        Log.i(TAG, "GEMMA_VISION_RUNTIME_READY stage=$stage elapsedMs=$elapsedMs")
    }

    private suspend fun inferWithoutHealthRecording(
        bitmap: Bitmap,
        prompt: String,
        options: VisionRequestOptions,
        enforceReadyAtAdmission: Boolean = false,
        onSuccessSettled: () -> Unit = {},
        onFailureSettled: (Throwable) -> Unit = {}
    ): String {
        Log.i(
            TAG,
            "GEMMA_VISION_STAGE_QUEUED stage=${options.stage} image=${bitmap.width}x${bitmap.height} " +
                "promptChars=${prompt.length} maxImageEdge=${options.maxImageEdge} " +
                "requestKind=${options.generationBudget.requestKind.name} " +
                "maxOutputTokens=${options.generationBudget.maxOutputTokens} " +
                "responseTimeoutMs=${options.responseTimeoutMs}"
        )
        val startedAt = System.currentTimeMillis()
        return gateway.infer(
            bitmap = bitmap,
            prompt = prompt,
            options = options,
            onAdmitted = { admitted ->
                if (enforceReadyAtAdmission &&
                    currentHealth().state != GemmaVisionRuntimeState.READY
                ) {
                    throw GemmaVisionRuntimeRecoveryPendingException()
                }
                options.onAdmitted()
                Log.i(
                    TAG,
                    "GEMMA_VISION_STAGE_ADMITTED request=${admitted.requestId} " +
                        "stage=${admitted.stage} queueWaitMs=${admitted.queueWaitMs}"
                )
            },
            onSuccessSettled = onSuccessSettled,
            onFailureSettled = onFailureSettled
        ).also { response ->
            Log.i(
                TAG,
                "GEMMA_VISION_STAGE_COMPLETED stage=${options.stage} chars=${response.length} " +
                    "requestKind=${options.generationBudget.requestKind.name} " +
                    "maxOutputTokens=${options.generationBudget.maxOutputTokens} finish=COMPLETED " +
                    "jsonComplete=${hasCompleteJsonObject(response)} " +
                    "totalElapsedMs=${System.currentTimeMillis() - startedAt}"
            )
        }
    }

    fun isReady(): Boolean = gateway.isReady

    fun modelBundleExists(): Boolean = ModelPaths.getGemmaVisionInstallStatus(context).installed

    private fun recordHealth(state: GemmaVisionRuntimeState, message: String) {
        val model = ModelPaths.getGemmaVisionInstallStatus(context).modelFile ?: return
        healthPreferences().edit()
            .putString(KEY_MODEL_SIGNATURE, model.signature())
            .putString(KEY_RUNTIME_STATE, state.name)
            .putString(KEY_RUNTIME_MESSAGE, message)
            .putLong(KEY_CHECKED_AT, System.currentTimeMillis())
            .remove(KEY_RECOVERY_INCIDENT)
            .remove(KEY_RECOVERY_ATTEMPT)
            .apply()
    }

    private fun recordRecoveryRequired(incident: GemmaVisionRecoveryIncident) {
        val model = ModelPaths.getGemmaVisionInstallStatus(context).modelFile ?: return
        healthPreferences().edit()
            .putString(KEY_MODEL_SIGNATURE, model.signature())
            .putString(KEY_RUNTIME_STATE, GemmaVisionRuntimeState.RECOVERY_REQUIRED.name)
            .putString(KEY_RUNTIME_MESSAGE, "Vision runtime recovery required after ${incident.name.lowercase()}")
            .putString(KEY_RECOVERY_INCIDENT, incident.name)
            .putInt(KEY_RECOVERY_ATTEMPT, 0)
            .putLong(KEY_CHECKED_AT, System.currentTimeMillis())
            .apply()
        Log.w(TAG, "GEMMA_VISION_RECOVERY_REQUIRED incident=${incident.name} attempt=0")
    }

    /**
     * Separates a bad response from evidence that the shared engine is unhealthy.
     * Request-local output failures are still thrown to the caller, but they must
     * not poison persisted health or discard a healthy endpoint.
     */
    private fun recordInferenceFailure(error: Throwable) {
        val message = error.fullMessage()
        when (error.inferenceFailureDisposition(message)) {
            GemmaVisionInferenceFailureDisposition.REQUEST_LOCAL -> Log.w(
                TAG,
                "GEMMA_VISION_REQUEST_FAILED scope=REQUEST_LOCAL " +
                    "error=${error.javaClass.simpleName}"
            )
            GemmaVisionInferenceFailureDisposition.RECOVERY_REQUIRED -> {
                currentProcessVerified = false
                recordRecoveryRequired(
                    error.recoveryIncidentOrNull()
                        ?: error.generationRecoveryIncidentOrNull()
                        ?: GemmaVisionRecoveryIncident.UNKNOWN_ENGINE_STATE
                )
            }
            GemmaVisionInferenceFailureDisposition.PERMANENT_RUNTIME -> {
                currentProcessVerified = false
                recordFailureHealth(error, message)
            }
        }
    }

    private fun recordFailureHealth(error: Throwable, message: String) {
        val state = classifyFailure(message)
        recordHealth(
            state,
            when (state) {
                GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME ->
                    "Gemma Vision requires a GPU/OpenCL runtime that is unavailable on this device."
                else -> message.lineSequence().firstOrNull().orEmpty().take(240)
            }
        )
        Log.w(
            TAG,
            "GEMMA_VISION_RUNTIME_FAILED state=${state.name} " +
                "error=${error.javaClass.simpleName}"
        )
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

    companion object {
        private const val TAG = "GemmaVisionRuntime"

        const val MODEL_RELATIVE_PATH = "gemma/gemma-3-vision.task"
        const val VISION_ENCODER_RELATIVE_PATH = "gemma/gemma-3-vision-encoder.task"
        const val VISION_ADAPTER_RELATIVE_PATH = "gemma/gemma-3-vision-adapter.task"
        internal const val ENGINE_PREPARE_TIMEOUT_MS = 130_000L
        private const val HEALTH_PREFERENCES = "gemma_vision_runtime_health"
        private const val KEY_MODEL_SIGNATURE = "model_signature"
        private const val KEY_RUNTIME_STATE = "runtime_state"
        private const val KEY_RUNTIME_MESSAGE = "runtime_message"
        private const val KEY_CHECKED_AT = "checked_at"
        private const val KEY_RECOVERY_INCIDENT = "recovery_incident"
        private const val KEY_RECOVERY_ATTEMPT = "recovery_attempt"
        private const val MAX_VISION_IMAGE_EDGE = 512

        internal fun classifyFailure(message: String): GemmaVisionRuntimeState = when {
            message.contains("OpenCL", ignoreCase = true) ||
                message.contains("libvndksupport", ignoreCase = true) ||
                message.contains("vision_inference_runner_cl", ignoreCase = true) ||
                message.contains("ModifyGraphWithDelegate", ignoreCase = true) ->
                GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME
            else -> GemmaVisionRuntimeState.FAILED
        }

        internal fun legacyRecoveryIncident(message: String): GemmaVisionRecoveryIncident? = when {
            Regex("^Gemma Vision [a-z_]+ timed out after [0-9]+ms$").matches(message) ->
                GemmaVisionRecoveryIncident.TIMEOUT
            message == "Gemma Vision inference cancelled" -> GemmaVisionRecoveryIncident.CANCELLED
            else -> null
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
        val responseTimeoutMs: Long = VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs,
        val generationBudget: GemmaVisionGenerationBudget =
            GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(0),
        val onAdmitted: suspend () -> Unit = {}
    )
}

internal enum class GemmaVisionInferenceFailureDisposition {
    REQUEST_LOCAL,
    RECOVERY_REQUIRED,
    PERMANENT_RUNTIME
}

internal class GemmaVisionRuntimeRecoveryPendingException :
    IllegalStateException("Gemma runtime recovery is pending")

internal fun Throwable.inferenceFailureDisposition(
    message: String = generateSequence(this) { it.cause }
        .mapNotNull { it.message }
        .joinToString(" | ")
): GemmaVisionInferenceFailureDisposition {
    if (generateSequence(this) { it.cause }
            .any { it is GemmaVisionRuntimeRecoveryPendingException }
    ) {
        return GemmaVisionInferenceFailureDisposition.REQUEST_LOCAL
    }
    val generationFailure = generateSequence(this) { it.cause }
        .filterIsInstance<GemmaVisionGenerationException>()
        .firstOrNull()
    if (generationFailure != null) {
        return when (generationFailure.code) {
            GemmaVisionGenerationFailureCode.CONTEXT_OVERFLOW,
            GemmaVisionGenerationFailureCode.OUTPUT_LIMIT,
            GemmaVisionGenerationFailureCode.TRUNCATED,
            GemmaVisionGenerationFailureCode.FRAMING_INVALID,
            GemmaVisionGenerationFailureCode.JSON_SYNTAX_INVALID ->
                GemmaVisionInferenceFailureDisposition.REQUEST_LOCAL
            GemmaVisionGenerationFailureCode.STREAMING_UNAVAILABLE ->
                GemmaVisionInferenceFailureDisposition.RECOVERY_REQUIRED
        }
    }
    if (recoveryIncidentOrNull() != null) {
        return GemmaVisionInferenceFailureDisposition.RECOVERY_REQUIRED
    }
    return if (GemmaVisionRuntime.classifyFailure(message) ==
        GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME
    ) {
        GemmaVisionInferenceFailureDisposition.PERMANENT_RUNTIME
    } else {
        // Unknown inference failures require one serialized health probe before
        // they can become a persistent runtime failure.
        GemmaVisionInferenceFailureDisposition.RECOVERY_REQUIRED
    }
}

private fun Throwable.generationRecoveryIncidentOrNull(): GemmaVisionRecoveryIncident? =
    generateSequence(this) { it.cause }
        .filterIsInstance<GemmaVisionGenerationException>()
        .firstOrNull()
        ?.takeIf { it.code == GemmaVisionGenerationFailureCode.STREAMING_UNAVAILABLE }
        ?.let { GemmaVisionRecoveryIncident.STREAMING_UNAVAILABLE }

enum class GemmaVisionRuntimeState {
    NOT_INSTALLED,
    NOT_TESTED,
    READY,
    RECOVERY_REQUIRED,
    INCOMPATIBLE_RUNTIME,
    FAILED
}

data class GemmaVisionRuntimeHealth(
    val state: GemmaVisionRuntimeState,
    val message: String,
    val checkedAt: Long? = null,
    val recoveryIncident: GemmaVisionRecoveryIncident? = null,
    val recoveryAttempt: Int? = null
)
