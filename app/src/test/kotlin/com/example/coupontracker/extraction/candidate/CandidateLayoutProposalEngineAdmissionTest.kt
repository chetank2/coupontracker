package com.example.coupontracker.extraction.candidate

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CandidateStatus
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import com.example.coupontracker.ocr.BoxedOcrResult
import com.example.coupontracker.ocr.OcrEngine
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import java.io.File
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateLayoutProposalEngineAdmissionTest {
    private lateinit var context: Context
    private lateinit var source: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        source = File(context.cacheDir, "layout-admission.png")
        Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888).also { bitmap ->
            source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    @After
    fun tearDown() {
        source.delete()
    }

    @Test
    fun `not tested layout session continues after exactly one successful preflight`() = runTest {
        val adjudicator = mockk<GemmaLayoutAdjudicator>()
        coEvery { adjudicator.prepareLayoutSessionInference() } returns
            GemmaVisionGateDecision(requested = true, allowed = true)

        val result = engine(adjudicator).resolve("session", source.toURI().toString())

        assertTrue(result.gemmaRequested)
        assertFalse(result.gemmaAttempted)
        assertEquals(VisualDiagnosticOutcome.POLICY_SKIPPED, result.gemmaDiagnostic.outcome)
        coVerify(exactly = 1) { adjudicator.prepareLayoutSessionInference() }
    }

    @Test
    fun `typed preflight denial returns safe layout fallback without inference`() = runTest {
        val adjudicator = mockk<GemmaLayoutAdjudicator>()
        coEvery { adjudicator.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(
            requested = true,
            allowed = false,
            blockReason = GemmaVisionBlockReason.RUNTIME_NOT_READY
        )

        val result = engine(adjudicator).resolve("session", source.toURI().toString())

        assertTrue(result.gemmaRequested)
        assertFalse(result.gemmaAttempted)
        assertEquals(VisualDiagnosticOutcome.UNAVAILABLE, result.gemmaDiagnostic.outcome)
        assertEquals("GEMMA_GATE_RUNTIME_NOT_READY", result.gemmaDiagnostic.failureCode)
        assertTrue(result.regions.all { it.regionType == com.example.coupontracker.domain.processing.CandidateRegionType.FULL_IMAGE_SENTINEL })
        coVerify(exactly = 1) { adjudicator.prepareLayoutSessionInference() }
        coVerify(exactly = 0) { adjudicator.adjudicateAfterGate(any(), any()) }
        coVerify(exactly = 0) { adjudicator.generateRoughSeedsAfterGate(any(), any()) }
    }

    @Test
    fun `measured crops reach layout verification and survive timeout as unowned review`() = runTest {
        val complete = FusedCandidateRegion(
            candidateId = "measured",
            bounds = PixelBounds(30, 180, 280, 470),
            regionType = CandidateRegionType.CARD,
            completeness = CandidateCompleteness.COMPLETE,
            sources = setOf(RegionProposalSource.VISUAL_SURFACE),
            boundaryOrigins = setOf(RegionProposalSource.VISUAL_SURFACE),
            ocrSpanIds = emptySet(),
            foregroundRank = 0,
            boundaryConfidence = 0.9,
            boundaryValidated = false,
            ownershipAmbiguous = true,
            surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE
        )
        val clipped = complete.copy(
            candidateId = "clipped",
            bounds = PixelBounds(30, 490, 280, 639),
            regionType = CandidateRegionType.PARTIAL_CARD,
            completeness = CandidateCompleteness.PARTIAL_BOTTOM
        )
        val unrelated = complete.copy(
            candidateId = "unrelated",
            bounds = PixelBounds(30, 30, 280, 150),
            regionType = CandidateRegionType.NON_COUPON
        )
        val regions = listOf(complete, clipped, unrelated)
        val adjudicator = mockk<GemmaLayoutAdjudicator>()
        coEvery { adjudicator.prepareLayoutSessionInference() } returns
            GemmaVisionGateDecision(requested = true, allowed = true)
        coEvery { adjudicator.adjudicateAfterGate(any(), any()) } coAnswers {
            val request = firstArg<LayoutAdjudicationRequest>()
            assertEquals(listOf(complete.candidateId), request.proposals.map { it.candidateId })
            assertEquals(512, request.verificationImage.width)
            secondArg<suspend () -> Unit>().invoke()
            throw TimeoutException("injected Gemma deadline")
        }
        val reservation = mockk<LayoutGemmaOneShot>(relaxed = true)
        coEvery { reservation.reserve(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION) } returns true
        mockkConstructor(CandidateSceneGraphFuser::class)
        try {
            every { anyConstructed<CandidateSceneGraphFuser>().fuse(any()) } returns regions
            val result = engine(adjudicator).resolve("session", source.toURI().toString(), gemmaOneShot = reservation)

            assertEquals(VisualDiagnosticOutcome.TIMEOUT, result.gemmaDiagnostic.outcome)
            assertTrue(result.gemmaInferenceStarted)
            assertTrue("vlm_crop_verification_inputs=1" in result.diagnostics)
            assertEquals(regions, result.regions)
            assertEquals(
                listOf(CandidateStatus.REVIEW_REQUIRED, CandidateStatus.PARTIAL_ONLY, CandidateStatus.REJECTED),
                CandidateSelectionPolicy.decide(result.regions).map { it.status }
            )
            assertTrue(CandidateSelectionPolicy.decide(result.regions).none { it.selected })
            coVerify(exactly = 1) {
                reservation.settle(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION, LayoutGemmaRequestOutcome.FAILED_SAFE, any())
            }
            result.bitmap.recycle()
        } finally {
            unmockkConstructor(CandidateSceneGraphFuser::class)
        }
    }

    private fun engine(adjudicator: GemmaLayoutAdjudicator): CandidateLayoutProposalEngine {
        val ocr = mockk<OcrEngine>()
        coEvery { ocr.recognizeBoxed(any()) } returns BoxedOcrResult(
            text = "",
            spans = emptyList(),
            engineIdentity = "test"
        )
        return CandidateLayoutProposalEngine(
            context,
            ocr,
            adjudicator,
            MeasuredCropVerificationRenderer()
        )
    }
}
