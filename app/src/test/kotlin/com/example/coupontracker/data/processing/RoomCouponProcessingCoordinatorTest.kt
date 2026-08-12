package com.example.coupontracker.data.processing

import android.net.Uri
import android.util.Log
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingRequest
import com.example.coupontracker.domain.processing.SessionStatus
import com.example.coupontracker.domain.processing.SourceType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

class RoomCouponProcessingCoordinatorTest {
    private val sessionDao = mockk<CouponProcessingSessionDao>()
    private val candidateDao = mockk<CouponProcessingCandidateDao>()
    private val evidenceDao = mockk<CouponCandidateFieldEvidenceDao>()
    private val modeProvider = mockk<CandidatePipelineModeProvider>()
    private val scheduler = mockk<CandidateProcessingScheduler>(relaxed = true)
    private val sourceUri = mockk<Uri>(relaxed = true)

    @Before
    fun setUpLog() {
        mockkStatic(Log::class)
        every { Log.i(any(), any()) } returns 0
    }

    @After
    fun tearDownLog() {
        unmockkStatic(Log::class)
    }

    @Test
    fun `off records disabled session and schedules no candidate work`() = runBlocking {
        every { modeProvider.current() } returns CandidatePipelineMode.OFF
        coEvery { sessionDao.insert(any()) } returns Unit
        val coordinator = coordinator()

        val result = coordinator.start(request(CandidatePipelineMode.AUTHORITATIVE_MULTI))

        assertEquals(SessionStatus.COMPLETED, result.status)
        coVerify {
            sessionDao.insert(
                match {
                    it.rolloutMode == CandidatePipelineMode.OFF.name &&
                        it.configuredMode == CandidatePipelineMode.OFF.name &&
                        it.effectiveMode == CandidatePipelineMode.OFF.name &&
                        it.lastCompletedStage == "DISABLED" &&
                        it.completedAt != null
                }
            )
        }
        verify(exactly = 0) { scheduler.enqueue(any(), any()) }
    }

    @Test
    fun `shadow returns accepted session immediately and schedules once`() = runBlocking {
        every { modeProvider.current() } returns CandidatePipelineMode.SHADOW
        val inserted = slot<CouponProcessingSession>()
        coEvery { sessionDao.insert(capture(inserted)) } returns Unit
        val coordinator = coordinator()

        val result = coordinator.start(request(CandidatePipelineMode.SHADOW))

        assertEquals(SessionStatus.ACCEPTED, result.status)
        assertEquals(CandidatePipelineMode.SHADOW.name, inserted.captured.rolloutMode)
        assertEquals(CandidatePipelineMode.SHADOW.name, inserted.captured.configuredMode)
        assertEquals(CandidatePipelineMode.SHADOW.name, inserted.captured.effectiveMode)
        assertEquals("ACCEPTED", inserted.captured.lastCompletedStage)
        verify(exactly = 1) {
            scheduler.enqueue(result.sessionId, CandidatePipelineMode.SHADOW)
        }
    }

    @Test
    fun `multi auto save is downgraded to review while release gate is closed`() =
        runBlocking {
            every { modeProvider.current() } returns CandidatePipelineMode.AUTHORITATIVE_MULTI
            val inserted = slot<CouponProcessingSession>()
            coEvery { sessionDao.insert(capture(inserted)) } returns Unit

            val result = coordinator().start(request(CandidatePipelineMode.AUTHORITATIVE_MULTI))

            assertEquals(SessionStatus.ACCEPTED, result.status)
            assertEquals(
                CandidatePipelineMode.AUTHORITATIVE_MULTI.name,
                inserted.captured.configuredMode
            )
            assertEquals(
                CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name,
                inserted.captured.effectiveMode
            )
            assertEquals(
                "MULTI_AUTO_SAVE_RELEASE_GATE_CLOSED",
                inserted.captured.modeDowngradeReason
            )
            verify(exactly = 1) {
                scheduler.enqueue(
                    result.sessionId,
                    CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
                )
            }
        }

    @Test
    fun `shadow diagnostics wait for idle battery safe execution`() {
        assertTrue(shouldDeferCandidateWorkUntilIdle(CandidatePipelineMode.SHADOW))
        assertEquals(
            false,
            shouldDeferCandidateWorkUntilIdle(CandidatePipelineMode.AUTHORITATIVE_MULTI)
        )
    }

    @Test
    fun `durable deadline belongs only to authoritative review sessions`() {
        assertTrue(
            shouldScheduleCandidateDeadline(
                CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
            )
        )
        assertEquals(false, shouldScheduleCandidateDeadline(CandidatePipelineMode.SHADOW))
        assertEquals(false, shouldScheduleCandidateDeadline(CandidatePipelineMode.OFF))
    }

    private fun coordinator() = RoomCouponProcessingCoordinator(
        sessionDao = sessionDao,
        candidateDao = candidateDao,
        evidenceDao = evidenceDao,
        modeProvider = modeProvider,
        scheduler = scheduler
    )

    private fun request(mode: CandidatePipelineMode) = CouponProcessingRequest(
        sourceUri = sourceUri,
        sourceType = SourceType.GALLERY,
        requestedMode = mode
    )
}
