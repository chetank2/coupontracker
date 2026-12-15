package com.example.coupontracker.llm.gemma

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicBoolean

/** Settles one remote request exactly once and rejects callbacks from an expired process generation. */
internal class GemmaVisionRequestLease<T>(
    val requestId: Long,
    val generation: Long,
    private val cleanup: () -> Unit = {}
) {
    private val settled = AtomicBoolean(false)
    private val result = CompletableDeferred<T>()

    suspend fun await(): T = result.await()

    fun complete(requestId: Long, generation: Long, value: T): Boolean =
        settle(requestId, generation) { result.complete(value) }

    fun fail(requestId: Long, generation: Long, error: Throwable): Boolean =
        settle(requestId, generation) { result.completeExceptionally(error) }

    private inline fun settle(
        callbackRequestId: Long,
        callbackGeneration: Long,
        completion: () -> Unit
    ): Boolean {
        if (callbackRequestId != requestId || callbackGeneration != generation) return false
        if (!settled.compareAndSet(false, true)) return false
        try {
            completion()
        } finally {
            cleanup()
        }
        return true
    }
}
