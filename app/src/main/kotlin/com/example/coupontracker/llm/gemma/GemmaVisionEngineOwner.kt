package com.example.coupontracker.llm.gemma

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeoutException

enum class GemmaVisionRecoveryIncident {
    TIMEOUT,
    CANCELLED,
    SERVICE_DIED,
    STREAMING_UNAVAILABLE,
    UNKNOWN_ENGINE_STATE
}

/** Owns the single shared MediaPipe engine and every lifecycle transition. */
internal class GemmaVisionEngineOwner(
    private val create: (Int) -> Any,
    private val close: (Any) -> Unit
) {
    private val mutex = Mutex()
    @Volatile private var engine: Any? = null
    @Volatile private var engineContextCapacityTokens: Int? = null

    val isReady: Boolean get() = engine != null

    suspend fun <T> use(
        contextCapacityTokens: Int,
        onRecoveryRequired: (GemmaVisionRecoveryIncident) -> Unit,
        block: (Any) -> T
    ): T = mutex.withLock {
        if (engine != null && engineContextCapacityTokens != contextCapacityTokens) disposeLocked()
        val current = engine ?: create(contextCapacityTokens).also {
            engine = it
            engineContextCapacityTokens = contextCapacityTokens
        }
        try {
            block(current)
        } catch (error: Throwable) {
            error.recoveryIncidentOrNull()?.let { incident ->
                disposeLocked()
                onRecoveryRequired(incident)
            }
            throw error
        }
    }

    /** Concurrent callers coalesce because the required-state check is inside the engine mutex. */
    suspend fun recoverOnce(
        contextCapacityTokens: Int,
        recoveryRequired: () -> Boolean,
        onSuccess: () -> Unit,
        onFailure: (Throwable) -> Unit,
        healthCheck: (Any) -> Unit
    ) = mutex.withLock {
        if (!recoveryRequired()) return@withLock
        disposeLocked()
        try {
            val fresh = create(contextCapacityTokens).also {
                engine = it
                engineContextCapacityTokens = contextCapacityTokens
            }
            healthCheck(fresh)
            onSuccess()
        } catch (error: Throwable) {
            disposeLocked()
            onFailure(error)
        }
    }

    suspend fun release() = mutex.withLock { disposeLocked() }

    private fun disposeLocked() {
        val current = engine ?: return
        engine = null
        engineContextCapacityTokens = null
        runCatching { close(current) }
    }
}

internal fun Throwable.recoveryIncidentOrNull(): GemmaVisionRecoveryIncident? = when (this) {
    is TimeoutException -> GemmaVisionRecoveryIncident.TIMEOUT
    is CancellationException -> GemmaVisionRecoveryIncident.CANCELLED
    is GemmaVisionServiceDiedException -> GemmaVisionRecoveryIncident.SERVICE_DIED
    else -> cause?.takeUnless { it === this }?.recoveryIncidentOrNull()
}
