package com.example.coupontracker.llm.gemma

import com.example.couponprototype.CouponFieldRequest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.IBinder
import android.os.Process
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Main-process gateway that owns deadlines and the lifetime of the dedicated Gemma process. */
internal class GemmaVisionRemoteGateway(
    context: Context,
    private val artifacts: GemmaVisionArtifactStore = GemmaVisionArtifactStore(context),
    private val admission: GemmaVisionRequestAdmission = GemmaVisionRequestAdmission()
) {
    private val context = context.applicationContext
    private val nextRequestId = AtomicLong(1L)
    private val nextGeneration = AtomicLong(1L)

    @Volatile private var endpoint: Endpoint? = null
    @Volatile private var activeFailure: ((Throwable) -> Unit)? = null
    @Volatile private var ready = false

    val isReady: Boolean get() = ready && endpoint != null

    suspend fun prepare(
        stage: String,
        timeoutMs: Long,
        budget: GemmaVisionGenerationBudget,
        resetEndpoint: Boolean = false
    ) {
        execute(
            stage, timeoutMs, resetEndpoint = resetEndpoint, onSuccessSettled = { ready = true }
        ) { service, requestId, callback, _ ->
            service.prepare(
                requestId,
                stage,
                budget.requestKind.name,
                GemmaVisionContextPolicy.ENGINE_CONTEXT_CAPACITY_TOKENS,
                callback
            )
        }
    }

    suspend fun validateModel(stagedModelPath: String, timeoutMs: Long) {
        execute("validate_staged_model", timeoutMs, onAdmitted = { ready = false }) {
                service, requestId, callback, _ ->
            service.validateModel(
                requestId,
                stagedModelPath,
                GemmaVisionContextPolicy.ENGINE_CONTEXT_CAPACITY_TOKENS,
                callback
            )
        }
    }

    suspend fun inferText(
        filename: String,
        request: CouponFieldRequest,
        timeoutMs: Long,
        onAdmitted: suspend () -> Unit
    ): String = execute("text_labels", timeoutMs, onAdmitted = {
        onAdmitted()
        ready = false
    }) { service, id, callback, _ ->
        service.inferText(id, filename, request.format.name, request.prompt, callback)
    }

    suspend fun infer(
        bitmap: Bitmap,
        prompt: String,
        options: GemmaVisionRuntime.VisionRequestOptions,
        onAdmitted: suspend (GemmaVisionRequestAdmission.Telemetry) -> Unit = {},
        onSuccessSettled: () -> Unit = {},
        onFailureSettled: (Throwable) -> Unit = {}
    ): String {
        val requestId = nextRequestId.getAndIncrement()
        return execute(
            stage = options.stage,
            timeoutMs = options.responseTimeoutMs,
            fixedRequestId = requestId,
            artifactFactory = {
                artifacts.create(bitmap, options.maxImageEdge, requestId).also {
                    Log.i(
                        TAG,
                        "GEMMA_REMOTE_PHASE request=$requestId stage=${options.stage} " +
                            "phase=ARTIFACT_READY"
                    )
                }
            },
            onAdmitted = onAdmitted,
            onSuccessSettled = {
                onSuccessSettled()
                ready = true
            },
            onFailureSettled = onFailureSettled
        ) { service, id, callback, artifact ->
            val ownedArtifact = requireNotNull(artifact)
            service.infer(
                id, ownedArtifact.descriptor, prompt, options.stage,
                options.generationBudget.requestKind.name,
                GemmaVisionContextPolicy.ENGINE_CONTEXT_CAPACITY_TOKENS,
                options.generationBudget.maxOutputTokens,
                callback
            )
            ownedArtifact.closeDescriptor()
        }
    }

    suspend fun inferLiteRt(
        bitmap: Bitmap,
        request: LiteRtVisionRequest,
        timeoutMs: Long,
        onAdmitted: suspend () -> Unit
    ): String {
        val id = nextRequestId.getAndIncrement()
        return execute(
            stage = "litert_vision",
            timeoutMs = timeoutMs,
            fixedRequestId = id,
            artifactFactory = { artifacts.create(bitmap, request.maxImageEdge, id) },
            onAdmitted = {
                onAdmitted()
                ready = false
            }
        ) { service, requestId, callback, artifact ->
            val owned = requireNotNull(artifact)
            service.inferLiteRt(
                requestId, request.filename, owned.descriptor, request.prompt, request.reply.name,
                request.maxOutputTokens, callback
            )
            owned.closeDescriptor()
        }
    }

    suspend fun releaseLiteRt(filename: String) {
        val result = execute("litert_release", timeoutMs = 5_000L, existingOnly = true) {
            service, requestId, callback, _ -> service.releaseLiteRt(requestId, filename, callback)
        }
        check(result == "RELEASED")
    }

    fun shutdown() {
        val current = endpoint ?: return
        terminate(current)
    }

    private suspend fun execute(
        stage: String,
        timeoutMs: Long,
        fixedRequestId: Long = nextRequestId.getAndIncrement(),
        artifactFactory: () -> GemmaVisionArtifactStore.Artifact? = { null },
        onAdmitted: suspend (GemmaVisionRequestAdmission.Telemetry) -> Unit = {},
        onSuccessSettled: () -> Unit = {},
        onFailureSettled: (Throwable) -> Unit = {},
        resetEndpoint: Boolean = false,
        existingOnly: Boolean = false,
        start: (IGemmaVisionService, Long, IGemmaVisionCallback, GemmaVisionArtifactStore.Artifact?) -> Unit
    ): String {
        require(timeoutMs > 0L) { "responseTimeoutMs must be positive" }
        return admission.execute(
            requestId = fixedRequestId,
            stage = stage,
            onAdmitted = onAdmitted,
            onSuccessSettled = onSuccessSettled,
            onFailureSettled = onFailureSettled
        ) { admitted ->
            if (resetEndpoint) {
                endpoint?.let(::terminate)
                Log.i(
                    TAG,
                    "GEMMA_REMOTE_PHASE request=$fixedRequestId stage=$stage phase=ENDPOINT_RESET"
                )
            }
            val artifact = artifactFactory()
            val cleaned = AtomicBoolean(false)
            val cleanup: () -> Unit = {
                if (cleaned.compareAndSet(false, true)) {
                    artifact?.closeDescriptor()
                    artifact?.delete()
                }
                Unit
            }
            var current: Endpoint? = null
            var lease: GemmaVisionRequestLease<String>? = null
            var nativeStartedAtNanos: Long? = null
            try {
                withTimeout(timeoutMs) {
                    val connected = if (existingOnly) endpoint ?: return@withTimeout "RELEASED"
                        else bindEndpoint()
                    current = connected
                    Log.i(
                        TAG,
                        "GEMMA_REMOTE_PHASE request=$fixedRequestId stage=$stage phase=BOUND " +
                            "generation=${connected.generation} pid=${connected.processId}"
                    )
                    val activeLease = GemmaVisionRequestLease<String>(
                        requestId = fixedRequestId,
                        generation = connected.generation,
                        cleanup = cleanup
                    ).also { lease = it }
                    val callback = object : IGemmaVisionCallback.Stub() {
                        override fun onCompleted(requestId: Long, response: String?) {
                            if (!activeLease.complete(requestId, connected.generation, response.orEmpty())) {
                                Log.w(
                                    TAG,
                                    "Ignoring late Gemma completion request=$requestId " +
                                        "generation=${connected.generation}"
                                )
                            }
                        }

                        override fun onFailed(requestId: Long, errorType: String?, message: String?) {
                            val failure = gemmaRemoteFailure(errorType.orEmpty(), message.orEmpty())
                            if (!activeLease.fail(requestId, connected.generation, failure)) {
                                Log.w(
                                    TAG,
                                    "Ignoring late Gemma failure request=$requestId " +
                                        "generation=${connected.generation}"
                                )
                            }
                        }
                    }
                    activeFailure = { error ->
                        activeLease.fail(fixedRequestId, connected.generation, error)
                    }
                    start(connected.service, fixedRequestId, callback, artifact)
                    nativeStartedAtNanos = System.nanoTime()
                    Log.i(
                        TAG,
                        "GEMMA_REMOTE_PHASE request=$fixedRequestId stage=$stage phase=STARTED " +
                            "queueWaitMs=${admitted.queueWaitMs}"
                    )
                    activeLease.await()
                }.also {
                    val nativeElapsedMs = nativeStartedAtNanos?.let { started ->
                        (System.nanoTime() - started) / NANOS_PER_MILLISECOND
                    } ?: 0L
                    Log.i(
                        TAG,
                        "GEMMA_REMOTE_PHASE request=$fixedRequestId stage=$stage phase=COMPLETED " +
                            "queueWaitMs=${admitted.queueWaitMs} nativeResponseElapsedMs=$nativeElapsedMs " +
                            "finish=COMPLETED"
                    )
                }
            } catch (error: TimeoutCancellationException) {
                val timeout = TimeoutException("Gemma Vision $stage timed out after ${timeoutMs}ms")
                Log.w(
                    TAG,
                    "GEMMA_REMOTE_PHASE request=$fixedRequestId stage=$stage phase=DEADLINE " +
                        "generation=${current?.generation ?: -1L}"
                )
                current?.let { connected ->
                    lease?.fail(fixedRequestId, connected.generation, timeout)
                    if (!existingOnly) terminate(connected)
                }
                cleanup()
                throw timeout
            } catch (error: CancellationException) {
                val cancelled = CancellationException("Gemma Vision inference cancelled", error)
                Log.w(
                    TAG,
                    "GEMMA_REMOTE_PHASE request=$fixedRequestId stage=$stage phase=CANCELLED " +
                        "generation=${current?.generation ?: -1L}"
                )
                current?.let { connected ->
                    lease?.fail(fixedRequestId, connected.generation, cancelled)
                    if (!existingOnly) terminate(connected)
                }
                cleanup()
                throw cancelled
            } catch (error: Throwable) {
                current?.let { connected ->
                    lease?.fail(fixedRequestId, connected.generation, error)
                }
                if (error.recoveryIncidentOrNull() == GemmaVisionRecoveryIncident.SERVICE_DIED ||
                    error is android.os.DeadObjectException || error.cause is android.os.DeadObjectException
                ) {
                    current?.let(::terminate)
                }
                cleanup()
                throw error
            } finally {
                activeFailure = null
            }
        }
    }

    private suspend fun bindEndpoint(): Endpoint {
        endpoint?.let { return it }
        val generation = nextGeneration.getAndIncrement()
        return suspendCancellableCoroutine { continuation ->
            lateinit var connection: ServiceConnection
            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    if (binder == null) {
                        if (continuation.isActive) continuation.resumeWithException(
                            IllegalStateException("Gemma service returned no binder")
                        )
                        return
                    }
                    try {
                        val service = IGemmaVisionService.Stub.asInterface(binder)
                        val connected = Endpoint(service, connection, service.processId, generation)
                        if (!continuation.isActive) {
                            runCatching { context.unbindService(connection) }
                            if (connected.processId != Process.myPid()) {
                                Process.killProcess(connected.processId)
                            }
                            return
                        }
                        endpoint = connected
                        continuation.resume(connected)
                    } catch (error: Throwable) {
                        runCatching { context.unbindService(connection) }
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) = disconnected(generation)
                override fun onBindingDied(name: ComponentName?) = disconnected(generation)
                override fun onNullBinding(name: ComponentName?) {
                    disconnected(generation)
                    if (continuation.isActive) continuation.resumeWithException(
                        IllegalStateException("Gemma service rejected binding")
                    )
                }
            }
            val bound = context.bindService(
                Intent(context, GemmaVisionService::class.java),
                connection,
                Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
            )
            if (!bound) {
                continuation.resumeWithException(IllegalStateException("Could not bind Gemma service"))
                return@suspendCancellableCoroutine
            }
            continuation.invokeOnCancellation {
                runCatching { context.unbindService(connection) }
            }
        }
    }

    private fun disconnected(generation: Long) {
        val current = endpoint
        if (current?.generation != generation) return
        endpoint = null
        ready = false
        runCatching { context.unbindService(current.connection) }
        activeFailure?.invoke(GemmaVisionServiceDiedException())
    }

    private fun terminate(current: Endpoint) {
        if (endpoint?.generation == current.generation) endpoint = null
        ready = false
        runCatching { context.unbindService(current.connection) }
        if (current.processId > 0 && current.processId != Process.myPid()) {
            Process.killProcess(current.processId)
        }
    }

    private data class Endpoint(
        val service: IGemmaVisionService,
        val connection: ServiceConnection,
        val processId: Int,
        val generation: Long
    )

    companion object {
        private const val TAG = "GemmaRemoteGateway"
        private const val NANOS_PER_MILLISECOND = 1_000_000L
    }
}

/** FIFO cancellation-safe admission for the single native Gemma engine. */
internal class GemmaVisionRequestAdmission(
    private val nanoTime: () -> Long = System::nanoTime
) {
    private val requestMutex = Mutex()

    data class Telemetry(
        val requestId: Long,
        val stage: String,
        val queueWaitMs: Long
    )

    suspend fun <T> execute(
        requestId: Long,
        stage: String,
        onAdmitted: suspend (Telemetry) -> Unit = {},
        onSuccessSettled: () -> Unit = {},
        onFailureSettled: (Throwable) -> Unit = {},
        block: suspend (Telemetry) -> T
    ): T {
        val queuedAt = nanoTime()
        Log.i(TAG, "GEMMA_REMOTE_PHASE request=$requestId stage=$stage phase=QUEUED")
        return requestMutex.withLock {
            val admitted = Telemetry(
                requestId = requestId,
                stage = stage,
                queueWaitMs = ((nanoTime() - queuedAt) / NANOS_PER_MILLISECOND).coerceAtLeast(0L)
            )
            Log.i(
                TAG,
                "GEMMA_REMOTE_PHASE request=$requestId stage=$stage phase=ADMITTED " +
                    "queueWaitMs=${admitted.queueWaitMs}"
            )
            try {
                onAdmitted(admitted)
                block(admitted).also { onSuccessSettled() }
            } catch (error: Throwable) {
                onFailureSettled(error)
                throw error
            }
        }
    }

    private companion object {
        const val TAG = "GemmaRemoteGateway"
        const val NANOS_PER_MILLISECOND = 1_000_000L
    }
}
