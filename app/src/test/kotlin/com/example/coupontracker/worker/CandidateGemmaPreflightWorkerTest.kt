package com.example.coupontracker.worker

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
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.util.UUID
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

    @Test
    fun `durable terminal replay calls session preflight exactly once`() = runTest {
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

    private fun worker(control: GemmaVisionControl, workerId: UUID, recovery: Boolean = false): CandidateGemmaPreflightWorker {
        val parameters = mockk<WorkerParameters>(relaxed = true)
        every { parameters.id } returns workerId
        every { parameters.inputData } returns workDataOf(
            CandidateGemmaPreflightWorker.KEY_SESSION_ID to SESSION,
            CandidateGemmaPreflightWorker.KEY_LAYOUT_REVISION to 2,
            CandidateGemmaPreflightWorker.KEY_RECOVERY to recovery
        )
        return CandidateGemmaPreflightWorker(context, parameters, control, coordinator)
    }

    private companion object {
        const val SESSION = "preflight-session"
    }
}
