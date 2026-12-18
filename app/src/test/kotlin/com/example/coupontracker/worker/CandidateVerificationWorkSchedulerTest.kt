package com.example.coupontracker.worker

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkContinuation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.SettableFuture
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateVerificationWorkSchedulerTest {
    @Test
    fun `layout inference admission replaces the preparation deadline`() {
        val workManager = mockk<WorkManager>()
        val coordinator = mockk<CandidateStageLeaseCoordinator>()
        val request = slot<OneTimeWorkRequest>()
        every {
            workManager.enqueueUniqueWork(
                ProcessingWorkIdentity.candidateStageDeadline(
                    SESSION,
                    VERSION,
                    2,
                    CandidateSessionDeadlineWorker.STAGE_LAYOUT,
                    null
                ),
                ExistingWorkPolicy.REPLACE,
                capture(request)
            )
        } returns successfulOperation()

        CandidateVerificationWorkScheduler(workManager, coordinator)
            .refreshLayoutInferenceDeadline(SESSION, VERSION, 2, attempt = 4)

        assertEquals(
            CandidateStageDeadlinePolicy.layoutInferenceBudgetMs(),
            request.captured.workSpec.initialDelay
        )
        assertEquals(
            4,
            request.captured.workSpec.input.getInt(
                CandidateSessionDeadlineWorker.KEY_GENERATION,
                -1
            )
        )
    }

    @Test fun fieldPreparationReplacesTheCurrentCandidateDeadline() {
        val manager = mockk<WorkManager>()
        val request = slot<OneTimeWorkRequest>()
        every {
            manager.enqueueUniqueWork(
                ProcessingWorkIdentity.candidateStageDeadline(
                    SESSION, VERSION, 2, CandidateSessionDeadlineWorker.STAGE_CANDIDATE_VERIFICATION, "crop"
                ),
                ExistingWorkPolicy.REPLACE, capture(request)
            )
        } returns successfulOperation()
        CandidateVerificationWorkScheduler(manager, mockk())
            .refreshCandidatePreflightDeadline(SESSION, "crop", VERSION, 2, attempt = 3)
        val spec = request.captured.workSpec
        assertEquals(CandidateStageDeadlinePolicy.gemmaPreflightBudgetMs(), spec.initialDelay)
        assertEquals(3, spec.input.getInt(CandidateSessionDeadlineWorker.KEY_GENERATION, -1))
    }

    @Test
    fun `preflight budget contains exact prepare probe and existing grace`() {
        val policy = VisionRuntimePolicy.default()
        assertEquals(
            GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS +
                policy.fieldLabelResponseTimeoutMs + 30_000L,
            CandidateStageDeadlinePolicy.gemmaPreflightBudgetMs(policy)
        )
    }

    @Test
    fun `preflight lease follows an ordinary response budget above thirty seconds`() {
        val policy = VisionRuntimePolicy.default().copy(fieldLabelResponseTimeoutMs = 45_000L)

        assertEquals(
            GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS + 45_000L + 30_000L,
            CandidateStageDeadlinePolicy.gemmaPreflightBudgetMs(policy)
        )
    }

    @Test
    fun `serial chain starts with candidates and never schedules speculative preflight`() = runTest {
        val workManager = mockk<WorkManager>()
        val coordinator = mockk<CandidateStageLeaseCoordinator>()
        val continuation = mockk<WorkContinuation>()
        val operation = successfulOperation()
        val first = slot<OneTimeWorkRequest>()
        val chained = mutableListOf<OneTimeWorkRequest>()
        val finished = mockk<WorkInfo> { every { state } returns WorkInfo.State.SUCCEEDED }
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(listOf(finished))
        every {
            workManager.beginUniqueWork(
                ProcessingWorkIdentity.candidateVerificationLane(SESSION, VERSION, 2),
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                capture(first)
            )
        } returns continuation
        every { continuation.then(capture(chained)) } returns continuation
        every { continuation.enqueue() } returns operation
        coEvery {
            coordinator.nextVerificationSequenceGeneration(
                SESSION, 2, listOf("candidate", "hybrid", "later"), any()
            )
        } returns null

        val count = CandidateVerificationWorkScheduler(workManager, coordinator).enqueueChain(
            candidates = listOf(
                candidate("candidate"),
                candidate("hybrid").copy(ownershipSource = HybridCandidateAdapter.SOURCE),
                candidate("later")
            ),
            pipelineVersion = VERSION
        )

        assertEquals(3, count)
        assertEquals(2, chained.size)
        val requests = listOf(first.captured) + chained
        requests.zip(listOf("candidate", "hybrid", "later")).forEach { (request, id) ->
            assertEquals(CandidateVerificationWorker::class.java.name, request.workSpec.workerClassName)
            assertEquals(
                id != "candidate",
                request.workSpec.input.getBoolean(CandidateVerificationWorker.KEY_ALLOW_RECOVERY, false)
            )
            assertTrue(ProcessingWorkIdentity.candidateVerification(SESSION, id, VERSION, 2) in request.tags)
        }
    }

    @Test
    fun `concurrent repeated enqueue waits for operation then skips active candidate`() = runTest {
        val workManager = mockk<WorkManager>()
        val coordinator = mockk<CandidateStageLeaseCoordinator>()
        val continuation = mockk<WorkContinuation>()
        val operation = mockk<Operation>()
        val operationResult = SettableFuture.create<Operation.State.SUCCESS>()
        val enqueueEntered = CompletableDeferred<Unit>()
        val candidateActive = AtomicBoolean(false)
        val activeInfo = mockk<WorkInfo> {
            every { state } returns WorkInfo.State.ENQUEUED
        }
        every { operation.result } returns operationResult
        every { workManager.getWorkInfosByTagFlow(any()) } answers {
            flowOf(if (candidateActive.get()) listOf(activeInfo) else emptyList())
        }
        every { workManager.beginUniqueWork(any(), ExistingWorkPolicy.APPEND_OR_REPLACE, any<OneTimeWorkRequest>()) } returns continuation
        every { continuation.then(any<OneTimeWorkRequest>()) } returns continuation
        every { continuation.enqueue() } answers {
            enqueueEntered.complete(Unit)
            operation
        }
        coEvery { coordinator.nextVerificationSequenceGeneration(any(), any(), any(), any()) } returns null
        val scheduler = CandidateVerificationWorkScheduler(workManager, coordinator)

        val first = async { scheduler.enqueueChain(listOf(candidate("candidate")), VERSION) }
        enqueueEntered.await()
        val repeated = async { scheduler.enqueueChain(listOf(candidate("candidate")), VERSION) }
        yield()
        verify(exactly = 1) { workManager.getWorkInfosByTagFlow(any()) }
        candidateActive.set(true)
        operationResult.set(Operation.SUCCESS)

        assertEquals(1, first.await())
        assertEquals(0, repeated.await())
        verify(exactly = 1) { continuation.enqueue() }
        verify(exactly = 2) { workManager.getWorkInfosByTagFlow(any()) }
    }

    @Test
    fun `existing lane appends only candidates without active tagged work`() = runTest {
        val workManager = mockk<WorkManager>()
        val coordinator = mockk<CandidateStageLeaseCoordinator>()
        val continuation = mockk<WorkContinuation>()
        val active = mockk<WorkInfo> { every { state } returns WorkInfo.State.RUNNING }
        every { workManager.getWorkInfosByTagFlow(match { it.endsWith("-active") }) } returns
            flowOf(listOf(active))
        every { workManager.getWorkInfosByTagFlow(match { it.endsWith("-missing") }) } returns
            flowOf(emptyList())
        val appendRoot = slot<OneTimeWorkRequest>()
        val appended = slot<OneTimeWorkRequest>()
        every {
            workManager.beginUniqueWork(any(), ExistingWorkPolicy.APPEND_OR_REPLACE, capture(appendRoot))
        } returns continuation
        every { continuation.then(capture(appended)) } returns continuation
        every { continuation.enqueue() } returns successfulOperation()
        coEvery { coordinator.nextVerificationSequenceGeneration(any(), any(), any(), any()) } returns null

        val count = CandidateVerificationWorkScheduler(workManager, coordinator).enqueueChain(
            listOf(candidate("active"), candidate("missing")),
            VERSION
        )

        assertEquals(1, count)
        assertTrue(
            ProcessingWorkIdentity.candidateVerification(SESSION, "missing", VERSION, 2) in
                appendRoot.captured.tags
        )
        verify(exactly = 0) { continuation.then(any<OneTimeWorkRequest>()) }
    }

    private fun candidate(id: String) = CouponProcessingCandidate(
        sessionId = SESSION,
        candidateId = id,
        status = "SELECTED",
        layoutRevision = 2,
        cropArtifactUri = "file:///$id.jpg"
    )

    private fun successfulOperation(): Operation = mockk {
        every { result } returns Futures.immediateFuture(Operation.SUCCESS)
    }

    private companion object {
        const val SESSION = "session"
        const val VERSION = "candidate-v2"
    }
}
