package com.example.coupontracker.llm.gemma

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaVisionRequestAdmissionTest {
    @Test
    fun `concurrent prepare and infer are admitted serially`() = runTest {
        val admission = admission()
        val prepareEntered = CompletableDeferred<Unit>()
        val releasePrepare = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()

        val prepare = launch {
            admission.execute(1L, "prepare") {
                events += "prepare-start"
                prepareEntered.complete(Unit)
                releasePrepare.await()
                events += "prepare-end"
            }
        }
        prepareEntered.await()
        val infer = launch {
            admission.execute(2L, "infer") {
                events += "infer-start"
            }
        }
        yield()

        assertEquals(listOf("prepare-start"), events)
        releasePrepare.complete(Unit)
        prepare.join()
        infer.join()
        assertEquals(listOf("prepare-start", "prepare-end", "infer-start"), events)
    }

    @Test
    fun `concurrent inference requests never overlap`() = runTest {
        val admission = admission()
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        var activeRequests = 0
        var maximumActiveRequests = 0

        val first = launch {
            admission.execute(1L, "infer-one") {
                activeRequests++
                maximumActiveRequests = maxOf(maximumActiveRequests, activeRequests)
                firstEntered.complete(Unit)
                releaseFirst.await()
                activeRequests--
            }
        }
        firstEntered.await()
        val second = launch {
            admission.execute(2L, "infer-two") {
                activeRequests++
                maximumActiveRequests = maxOf(maximumActiveRequests, activeRequests)
                activeRequests--
            }
        }
        yield()

        assertEquals(1, maximumActiveRequests)
        releaseFirst.complete(Unit)
        first.join()
        second.join()
        assertEquals(1, maximumActiveRequests)
    }

    @Test
    fun `cancelling queued request does not clear active request ownership`() = runTest {
        val admission = admission()
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        var activeFailureOwner: String? = null
        var queuedEntered = false
        var endpoint = "active-endpoint"

        val first = launch {
            admission.execute(1L, "infer-active") {
                activeFailureOwner = "infer-active"
                firstEntered.complete(Unit)
                releaseFirst.await()
                assertEquals("infer-active", activeFailureOwner)
                activeFailureOwner = null
            }
        }
        firstEntered.await()
        val queued = launch {
            admission.execute(2L, "recovery-prepare") {
                queuedEntered = true
                endpoint = "reset-endpoint"
            }
        }
        yield()
        queued.cancelAndJoin()

        assertFalse(queuedEntered)
        assertEquals("infer-active", activeFailureOwner)
        assertEquals("active-endpoint", endpoint)
        releaseFirst.complete(Unit)
        first.join()
        assertEquals(null, activeFailureOwner)
    }

    @Test
    fun `admission callback belongs only to admitted request and reports queue wait`() = runTest {
        val clock = AtomicLong(0L)
        val admission = GemmaVisionRequestAdmission { clock.getAndAdd(2_000_000L) }
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val admittedIds = mutableListOf<Long>()
        val queueWaits = mutableListOf<Long>()

        val first = launch {
            admission.execute(11L, "prepare", { telemetry ->
                admittedIds += telemetry.requestId
                queueWaits += telemetry.queueWaitMs
            }) {
                firstEntered.complete(Unit)
                releaseFirst.await()
            }
        }
        firstEntered.await()
        val second = launch {
            admission.execute(12L, "infer", { telemetry ->
                admittedIds += telemetry.requestId
                queueWaits += telemetry.queueWaitMs
            }) { }
        }
        yield()

        assertEquals(listOf(11L), admittedIds)
        releaseFirst.complete(Unit)
        first.join()
        second.join()
        assertEquals(listOf(11L, 12L), admittedIds)
        assertTrue(queueWaits.all { it >= 0L })
    }

    @Test
    fun `recovery reset waits for admitted inference before replacing endpoint`() = runTest {
        val admission = admission()
        val inferenceEntered = CompletableDeferred<Unit>()
        val releaseInference = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        var endpoint = "old-endpoint"
        var activeFailureOwner: String? = null

        val inference = launch {
            admission.execute(21L, "field-inference") {
                activeFailureOwner = "field-inference"
                events += "inference-start:$endpoint"
                inferenceEntered.complete(Unit)
                releaseInference.await()
                events += "inference-complete:$endpoint"
                activeFailureOwner = null
            }
        }
        inferenceEntered.await()
        val recovery = launch {
            admission.execute(22L, "recovery-prepare") {
                check(activeFailureOwner == null)
                events += "reset:$endpoint"
                endpoint = "new-endpoint"
                events += "prepare:$endpoint"
            }
        }
        yield()

        assertEquals(listOf("inference-start:old-endpoint"), events)
        assertEquals("old-endpoint", endpoint)
        assertEquals("field-inference", activeFailureOwner)
        releaseInference.complete(Unit)
        inference.join()
        recovery.join()

        assertEquals(
            listOf(
                "inference-start:old-endpoint",
                "inference-complete:old-endpoint",
                "reset:old-endpoint",
                "prepare:new-endpoint"
            ),
            events
        )
        assertEquals("new-endpoint", endpoint)
        assertEquals(null, activeFailureOwner)
    }

    @Test
    fun `failure settlement fences queued sibling before its admission callback`() = runTest {
        val admission = admission()
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFailure = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        var recoveryRequired = false

        val first = launch {
            runCatching {
                admission.execute(
                    requestId = 31L,
                    stage = "failing-inference",
                    onFailureSettled = {
                        recoveryRequired = true
                        events += "failure-settled"
                    }
                ) {
                    events += "first-start"
                    firstEntered.complete(Unit)
                    releaseFailure.await()
                    throw IllegalStateException("engine state unknown")
                }
            }
        }
        firstEntered.await()
        val sibling = launch {
            runCatching {
                admission.execute(
                    requestId = 32L,
                    stage = "queued-sibling",
                    onAdmitted = {
                        events += "sibling-admission-check"
                        check(!recoveryRequired) { "recovery pending" }
                    },
                    onFailureSettled = { events += "sibling-fenced" }
                ) {
                    events += "sibling-started"
                }
            }
        }
        yield()

        assertEquals(listOf("first-start"), events)
        releaseFailure.complete(Unit)
        first.join()
        sibling.join()

        assertEquals(
            listOf(
                "first-start",
                "failure-settled",
                "sibling-admission-check",
                "sibling-fenced"
            ),
            events
        )
        assertFalse(events.contains("sibling-started"))
    }

    @Test
    fun `successful recovery settlement is visible before queued admission`() = runTest {
        val admission = admission()
        val probeEntered = CompletableDeferred<Unit>()
        val releaseProbe = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        var health = "RECOVERY_REQUIRED"

        val probe = launch {
            admission.execute(
                requestId = 41L,
                stage = "recovery-probe",
                onSuccessSettled = {
                    health = "READY"
                    events += "probe-settled-ready"
                }
            ) {
                events += "probe-start"
                probeEntered.complete(Unit)
                releaseProbe.await()
            }
        }
        probeEntered.await()
        val sibling = launch {
            admission.execute(
                requestId = 42L,
                stage = "queued-inference",
                onAdmitted = {
                    events += "sibling-sees-$health"
                    check(health == "READY")
                }
            ) {
                events += "sibling-start"
            }
        }
        yield()

        assertEquals(listOf("probe-start"), events)
        releaseProbe.complete(Unit)
        probe.join()
        sibling.join()

        assertEquals(
            listOf(
                "probe-start",
                "probe-settled-ready",
                "sibling-sees-READY",
                "sibling-start"
            ),
            events
        )
    }

    private fun admission(): GemmaVisionRequestAdmission {
        val clock = AtomicLong(0L)
        return GemmaVisionRequestAdmission { clock.getAndIncrement() }
    }
}
