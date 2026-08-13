package com.example.coupontracker.util

import android.content.Context
import android.net.Uri
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.processing.CouponProcessingResult
import com.example.coupontracker.domain.processing.SessionStatus
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.domain.usecase.PreSaveVisualOwnershipUseCase
import com.example.coupontracker.extraction.capture.OcrFirstCouponExtractor
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CouponInputManagerCandidateIntakeTest {
    @Test
    fun `authoritative image intake returns durable session without legacy session write`() =
        runBlocking {
            val modeProvider = mockk<CandidatePipelineModeProvider>()
            every { modeProvider.current() } returns CandidatePipelineMode.AUTHORITATIVE_MULTI
            every { modeProvider.effectiveCurrent() } returns CandidatePipelineMode.AUTHORITATIVE_MULTI
            val coordinator = mockk<CouponProcessingCoordinator>()
            coEvery { coordinator.start(any()) } returns CouponProcessingResult(
                sessionId = "session-1",
                status = SessionStatus.ACCEPTED,
                effectiveMode = CandidatePipelineMode.AUTHORITATIVE_MULTI,
                detectedCandidateCount = 0,
                committedCouponIds = emptyList(),
                reviewCandidateCount = 0
            )
            val legacySessionDao = mockk<CouponProcessingSessionDao>(relaxed = true)
            val mediaIntake = mockk<com.example.coupontracker.data.processing.CouponMediaIntakeOrchestrator>()
            coEvery { mediaIntake.prepare(any()) } returns com.example.coupontracker.data.processing.CouponIntakeSubmission("batch", 1, 1, 0)
            coEvery { mediaIntake.processClaimed("batch") } returns listOf(
                CouponProcessingResult("session-1", SessionStatus.ACCEPTED, CandidatePipelineMode.AUTHORITATIVE_MULTI, 0, emptyList(), 0)
            )
            val manager = CouponInputManager(
                context = mockk<Context>(relaxed = true),
                imageProcessor = mockk(relaxed = true),
                multiCouponExtractionService = null,
                ocrFirstCouponExtractor = mockk<OcrFirstCouponExtractor>(relaxed = true),
                preSaveVisualOwnershipUseCase = mockk<PreSaveVisualOwnershipUseCase>(
                    relaxed = true
                ),
                processingSessionDao = legacySessionDao,
                couponProcessingCoordinator = coordinator,
                candidatePipelineModeProvider = modeProvider,
                mediaIntakeOrchestrator = mediaIntake
            )

            val result = manager.processImageIntake(
                imageUri = mockk<Uri>(relaxed = true),
                sourceType = SourceType.GALLERY
            )

            assertTrue(result is CouponImageIntakeResult.CandidateSession)
            assertEquals(
                "session-1",
                (result as CouponImageIntakeResult.CandidateSession).processing.sessionId
            )
            coVerify(exactly = 0) { legacySessionDao.insert(any()) }
        }

    @Test
    fun `authoritative intake accepts every typed image source`() = runBlocking {
        val modeProvider = mockk<CandidatePipelineModeProvider>()
        every { modeProvider.current() } returns CandidatePipelineMode.AUTHORITATIVE_MULTI
        every { modeProvider.effectiveCurrent() } returns CandidatePipelineMode.AUTHORITATIVE_MULTI
        val coordinator = mockk<CouponProcessingCoordinator>()
        coEvery { coordinator.start(any()) } returns CouponProcessingResult(
            sessionId = "session",
            status = SessionStatus.ACCEPTED,
            effectiveMode = CandidatePipelineMode.AUTHORITATIVE_MULTI,
            detectedCandidateCount = 0,
            committedCouponIds = emptyList(),
            reviewCandidateCount = 0
        )
        val mediaIntake = mockk<com.example.coupontracker.data.processing.CouponMediaIntakeOrchestrator>()
        val mediaInputs = slot<List<com.example.coupontracker.data.processing.CouponMediaInput>>()
        coEvery { mediaIntake.prepare(capture(mediaInputs)) } returns com.example.coupontracker.data.processing.CouponIntakeSubmission("batch", 1, 1, 0)
        coEvery { mediaIntake.processClaimed("batch") } returns listOf(
            CouponProcessingResult("session", SessionStatus.ACCEPTED, CandidatePipelineMode.AUTHORITATIVE_MULTI, 0, emptyList(), 0)
        )
        val manager = CouponInputManager(
            context = mockk<Context>(relaxed = true),
            imageProcessor = mockk(relaxed = true),
            multiCouponExtractionService = null,
            ocrFirstCouponExtractor = mockk<OcrFirstCouponExtractor>(relaxed = true),
            preSaveVisualOwnershipUseCase = mockk<PreSaveVisualOwnershipUseCase>(relaxed = true),
            processingSessionDao = mockk(relaxed = true),
            couponProcessingCoordinator = coordinator,
            candidatePipelineModeProvider = modeProvider,
            mediaIntakeOrchestrator = mediaIntake
        )
        val uri = mockk<Uri>(relaxed = true)

        SourceType.entries.forEach { sourceType ->
            val result = manager.processImageIntake(uri, sourceType)
            assertTrue(result is CouponImageIntakeResult.CandidateSession)
            assertEquals(sourceType, mediaInputs.captured.single().sourceType)
        }

        coVerify(exactly = SourceType.entries.size) { mediaIntake.processClaimed("batch") }
    }

    @Test
    fun `shadow diagnostics run after the foreground legacy writer`() {
        val route = candidateIntakeRoute(
            configuredMode = CandidatePipelineMode.SHADOW,
            effectiveMode = CandidatePipelineMode.SHADOW
        )
        assertEquals(
            CandidateIntakeRoute.LEGACY_THEN_SHADOW,
            route
        )
        assertEquals(false, route.allowsForegroundModelAssistance())
    }

    @Test
    fun `closed authoritative gate uses legacy before downgraded shadow`() {
        val route = candidateIntakeRoute(
            configuredMode = CandidatePipelineMode.AUTHORITATIVE_MULTI,
            effectiveMode = CandidatePipelineMode.SHADOW
        )
        assertEquals(
            CandidateIntakeRoute.LEGACY_THEN_SHADOW,
            route
        )
        assertEquals(false, route.allowsForegroundModelAssistance())
    }

    @Test
    fun `authoritative intake is candidate only and off is legacy only`() {
        val authoritativeRoute = candidateIntakeRoute(
                configuredMode = CandidatePipelineMode.AUTHORITATIVE_SINGLE,
                effectiveMode = CandidatePipelineMode.AUTHORITATIVE_SINGLE
        )
        assertEquals(CandidateIntakeRoute.CANDIDATE_ONLY, authoritativeRoute)
        assertTrue(authoritativeRoute.allowsForegroundModelAssistance())
        assertEquals(
            CandidateIntakeRoute.LEGACY_ONLY,
            candidateIntakeRoute(
                configuredMode = CandidatePipelineMode.OFF,
                effectiveMode = CandidatePipelineMode.OFF
            )
        )
    }
}
