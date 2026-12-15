package com.example.coupontracker.worker

import com.example.coupontracker.extraction.model.SelectedCouponVision
import com.example.coupontracker.model.CouponVisionModel
import com.example.coupontracker.model.VisionCapability
import com.example.coupontracker.model.VisionSelection
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageScope
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateGemmaPreflightWorkerTest {
    private lateinit var context: Context
    private lateinit var database: CouponDatabase
    private lateinit var coordinator: CandidateStageLeaseCoordinator

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        coordinator = CandidateStageLeaseCoordinator(
            database,
            database.couponProcessingSessionDao(),
            database.couponProcessingStageLeaseDao(),
            database.couponProcessingStageEventDao()
        )
    }

    @After
    fun tearDown() = database.close()

    private suspend fun seed() {
        database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                sessionId = SESSION,
                sourceType = "GALLERY",
                status = "EXTRACTING",
                pipelineVersion = "candidate-v2",
                layoutRevision = 2,
                lastCompletedStage = "CROPS_PERSISTED"
            )
        )
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                CouponProcessingCandidate(
                    sessionId = SESSION,
                    candidateId = "candidate",
                    status = "SELECTED",
                    layoutRevision = 2,
                    cropArtifactUri = "file:///crop.jpg"
                )
            )
        )
    }

    @Test fun customPreflightSharesClaimsAndNeverPreparesDefaultGemma() = runTest {
        seed()
        val control = mockk<GemmaVisionControl>()
        val selected = mockk<SelectedCouponVision>()
        val choice = VisionSelection(CouponVisionModel("a".repeat(64) + ".litertlm", 12, VisionCapability.FIELDS, true))
        every { selected.selection } returns choice
        coEvery { selected.gate(choice, VisionCapability.FIELDS) } returns GemmaVisionGateDecision(true, true)
        val preflight = CandidateFieldPreflight(control, coordinator, selected)
        repeat(2) {
            assertEquals(null, preflight.prepare(SESSION, 2, "owner$it", allowRecovery = true))
        }
        coVerify(exactly = 1) { selected.gate(choice, VisionCapability.FIELDS) }
        coVerify(exactly = 0) { control.prepareSessionInference() }
        coVerify(exactly = 0) { control.gateForInference() }
    }

    @Test
    fun `durable terminal replay calls session preflight exactly once`() = runTest {
        seed()
        val control = mockk<GemmaVisionControl>()
        coEvery { control.prepareSessionInference() } returns GemmaVisionGateDecision(true, true)

        val first = worker(control, UUID.randomUUID()).doWork()
        val replay = worker(control, UUID.randomUUID()).doWork()

        assertTrue(first is ListenableWorker.Result.Success)
        assertTrue(replay is ListenableWorker.Result.Success)
        coVerify(exactly = 1) { control.prepareSessionInference() }
        val lease = database.couponProcessingStageLeaseDao()
            .get(SESSION, 2, CandidateGemmaPreflightWorker.STAGE)
        assertEquals("SUCCEEDED", lease?.state)
        assertEquals("GEMMA_ALLOWED", lease?.lastOutcome)
        val events = database.couponProcessingStageEventDao()
            .getForStage(SESSION, 2, CandidateGemmaPreflightWorker.STAGE)
        assertEquals(listOf("GEMMA_ALLOWED"), events.map { it.outcome })
        every { control.gate() } returns GemmaVisionGateDecision(
            true, false, GemmaVisionBlockReason.RECOVERY_REQUIRED
        )
        coEvery { control.gateForInference() } returns GemmaVisionGateDecision(true, true)
        worker(control, UUID.randomUUID(), recovery = true).doWork()
        worker(control, UUID.randomUUID(), recovery = true).doWork()
        coVerify(exactly = 1) { control.gateForInference() }
        assertEquals("GEMMA_ALLOWED", database.couponProcessingStageLeaseDao()
            .get(SESSION, 2, CandidateGemmaPreflightWorker.RECOVERY_STAGE)?.lastOutcome)

    }

    @Test
    fun `typed blocked and failure outcomes settle as safe terminal states`() {
        val blocked = CandidateGemmaPreflightOutcome.fromDecision(
            GemmaVisionGateDecision(
                requested = true,
                allowed = false,
                blockReason = GemmaVisionBlockReason.RECOVERY_REQUIRED
            )
        )
        val failed = CandidateGemmaPreflightOutcome.fromFailure(IllegalStateException("private"))

        assertEquals(CandidateStageTerminalOutcome.PREFLIGHT_BLOCKED, blocked.terminalOutcome)
        assertEquals("GEMMA_PREFLIGHT_RECOVERY_REQUIRED", blocked.failureCode)
        assertEquals(CandidateStageTerminalOutcome.PREFLIGHT_FAILED_SAFE, failed.terminalOutcome)
        assertEquals("GEMMA_PREFLIGHT_EXCEPTION_IllegalStateException", failed.failureCode)
    }

    @Test fun onlyAnEligibleLaterSiblingCanRecoverOnce() = runTest {
        seed()
        val control = mockk<GemmaVisionControl>()
        val preparation = CandidateFieldPreflight(control, coordinator)
        coEvery { control.prepareSessionInference() } returns GemmaVisionGateDecision(true, true)
        every { control.gate() } returns GemmaVisionGateDecision(
            true, false, GemmaVisionBlockReason.RECOVERY_REQUIRED
        )
        coEvery { control.gateForInference() } returns GemmaVisionGateDecision(true, true)
        preparation.prepare(SESSION, 2, "first", allowRecovery = true)
        preparation.prepare(SESSION, 2, "first", allowRecovery = false)
        coVerify(exactly = 0) { control.gateForInference() }
        preparation.prepare(SESSION, 2, "later", allowRecovery = true)
        preparation.prepare(SESSION, 2, "last", allowRecovery = true)
        coVerify(exactly = 1) { control.prepareSessionInference() }
        coVerify(exactly = 1) { control.gateForInference() }
    }

    @Test fun busyAndExpiredClaimsNeverStartOrBypassPreparation() = runTest {
        seed()
        val control = mockk<GemmaVisionControl>()
        val preparation = CandidateFieldPreflight(control, coordinator)
        val stage = CandidateStageScope(SESSION, layoutRevision = 2, stage = CandidateGemmaPreflightWorker.STAGE)
        assertTrue(coordinator.claim(stage, "other").acquired)
        assertTrue(worker(control, UUID.randomUUID()).doWork() is ListenableWorker.Result.Retry)
        assertTrue(preparation.prepare(SESSION, 2, "busy", false) != null)
        coordinator.renewOwned(stage, "other", 1, now = 0)
        assertTrue(preparation.prepare(SESSION, 2, "stale", false) != null)
        assertTrue(preparation.prepare(SESSION, 3, "wrong-revision", false) != null)
        coVerify(exactly = 0) { control.prepareSessionInference() }
    }

    @Test fun failedProbeSettlesOnceAndWithholdsInference() = runTest {
        seed()
        val control = mockk<GemmaVisionControl>()
        coEvery { control.prepareSessionInference() } throws IllegalStateException("private")
        val preparation = CandidateFieldPreflight(control, coordinator)
        val blocked = preparation.prepare(SESSION, 2, "owner", false)
        assertEquals(GemmaVisionBlockReason.RUNTIME_NOT_READY, blocked?.blockReason)
        val event = database.couponProcessingStageEventDao()
            .getForStage(SESSION, 2, CandidateGemmaPreflightWorker.STAGE).single()
        assertEquals("GEMMA_FAILED_SAFE", event.outcome)
        assertEquals("GEMMA_PREFLIGHT_EXCEPTION_IllegalStateException", event.failureCode)
    }

    @Test fun blockedInitialGatePreservesItsReasonAndCancellationEscapes() = runTest {
        seed()
        val control = mockk<GemmaVisionControl>()
        val preparation = CandidateFieldPreflight(control, coordinator)
        coEvery { control.prepareSessionInference() } returns
            GemmaVisionGateDecision(true, false, GemmaVisionBlockReason.USER_DISABLED)
        val blocked = preparation.prepare(SESSION, 2, "owner", false)
        assertEquals(GemmaVisionBlockReason.USER_DISABLED, blocked?.blockReason)
        every { control.gate() } returns GemmaVisionGateDecision(
            true, false, GemmaVisionBlockReason.RECOVERY_REQUIRED
        )
        coEvery { control.gateForInference() } throws CancellationException("stop")
        val error = runCatching { preparation.prepare(SESSION, 2, "later", true) }.exceptionOrNull()
        assertTrue(error is CancellationException)
    }

    private fun worker(control: GemmaVisionControl, workerId: UUID, recovery: Boolean = false): CandidateGemmaPreflightWorker {
        val parameters = mockk<WorkerParameters>(relaxed = true)
        every { parameters.id } returns workerId
        every { parameters.inputData } returns workDataOf(
            CandidateGemmaPreflightWorker.KEY_SESSION_ID to SESSION,
            CandidateGemmaPreflightWorker.KEY_LAYOUT_REVISION to 2,
            CandidateGemmaPreflightWorker.KEY_RECOVERY to recovery
        )
        return CandidateGemmaPreflightWorker(context, parameters, CandidateFieldPreflight(control, coordinator))
    }

    private companion object {
        const val SESSION = "preflight-session"
    }
}
