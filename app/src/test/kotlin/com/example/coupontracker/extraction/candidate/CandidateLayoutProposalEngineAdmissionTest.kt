package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.extraction.model.SelectedCouponVision
import com.example.coupontracker.model.CouponVisionModel
import com.example.coupontracker.model.VisionCapability
import com.example.coupontracker.model.VisionSelection
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CandidateStatus
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import com.example.coupontracker.ocr.BoxedOcrResult
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.worker.CandidateCropExtractionService
import com.example.coupontracker.worker.CandidateCropReadyAnalysis
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import java.io.File
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.assertFailsWith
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

    @Test fun blankImageSkipsPreflightAndReturnsAnExcludedSentinel() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        val permit = mockk<LayoutGemmaOneShot>()
        val result = engine(vision).resolve("s", source.toURI().toString(), gemmaOneShot = permit)
        assertEquals(CandidateRegionType.FULL_IMAGE_SENTINEL, result.regions.single().regionType)
        assertNoCandidates(result, vision, permit)
    }

    private fun assertNoCandidates(
        result: CandidateLayoutResolution,
        vision: GemmaLayoutAdjudicator,
        permit: LayoutGemmaOneShot
    ) {
        try {
            assertEquals(VisualDiagnosticOutcome.POLICY_SKIPPED, result.gemmaDiagnostic.outcome)
            assertEquals("NO_MEASURED_CANDIDATES", result.gemmaDiagnostic.failureCode)
            assertTrue("vlm_measured=0" in result.diagnostics)
            assertFalse(result.gemmaAttempted || result.gemmaRequested || result.gemmaInferenceStarted)
            assertTrue(CandidateSelectionPolicy.decide(result.regions).none { it.selected })
            coVerify(exactly = 0) { vision.prepareLayoutSessionInference() }
            coVerify(exactly = 0) { vision.adjudicateAfterGate(any(), any()) }
            coVerify(exactly = 0) { vision.generateRoughSeedsAfterGate(any(), any()) }
            coVerify(exactly = 0) { permit.reserve(any()) }
            coVerify(exactly = 0) { permit.settle(any(), any(), any()) }
        } finally {
            result.bitmap.recycle()
        }
    }

    @Test fun measuredCandidatePreservesTypedPreflightDenialAndSpentLease() = runTest {
        for (allowed in listOf(false, true)) {
            val vision = mockk<GemmaLayoutAdjudicator>()
            coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(
                true, allowed, if (allowed) null else GemmaVisionBlockReason.RUNTIME_NOT_READY
            )
            val permit = mockk<LayoutGemmaOneShot>()
            coEvery { permit.reserve(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION) } returns false
            withHybrid {
                val result = engine(vision, offerAndRedemption).resolve("s", source.toURI().toString(),
                    hybridReview = true, allowUnownedRecovery = true, gemmaOneShot = permit)
                assertEquals(listOf(unowned), result.regions)
                assertTrue(result.gemmaRequested)
                assertFalse(result.gemmaAttempted || result.gemmaInferenceStarted)
                assertEquals(if (allowed) VisualDiagnosticOutcome.POLICY_SKIPPED else VisualDiagnosticOutcome.UNAVAILABLE,
                    result.gemmaDiagnostic.outcome)
                assertEquals(if (allowed) "vlm_blocked=one_shot_unavailable" else "GEMMA_GATE_RUNTIME_NOT_READY",
                    result.gemmaDiagnostic.failureCode)
                result.bitmap.recycle()
            }
            coVerify(exactly = 1) { vision.prepareLayoutSessionInference() }
            coVerify(exactly = if (allowed) 1 else 0) { permit.reserve(any()) }
            coVerify(exactly = 0) { vision.adjudicateAfterGate(any(), any()) }
            coVerify(exactly = 0) { permit.settle(any(), any(), any()) }
        }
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
            val result = engine(adjudicator, offerAndRedemption).resolve(
                "session", source.toURI().toString(), gemmaOneShot = reservation
            )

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

    private val complete = FusedCandidateRegion(
        "secondary", PixelBounds(30, 180, 280, 470), CandidateRegionType.CARD, CandidateCompleteness.COMPLETE,
        setOf(RegionProposalSource.VISUAL_SURFACE), setOf(RegionProposalSource.VISUAL_SURFACE),
        emptySet(), 0, 1.0, true, false, surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE
    )
    private val unowned = complete.copy(
        candidateId = "primary", completeness = CandidateCompleteness.OCCLUDED,
        boundaryValidated = false, ownershipAmbiguous = true, ownershipRejectionReason = "MEASURE_ONLY"
    )

    private val pendingCard = complete.copy(boundaryValidated = false, ownershipAmbiguous = true)
    private val secondCard = pendingCard.copy(candidateId = "other", bounds = PixelBounds(30, 30, 280, 150))
    private val offerAndRedemption = listOf(
        OcrTextSpan("50% off", Rect(50, 210, 140, 240), 1f),
        OcrTextSpan("Redeem Now", Rect(50, 300, 180, 330), 1f)
    )

    @Test fun offerWithOnlyExpiryDoesNotReserveMeasuredClassification() = runTest {
        val spans = listOf(
            offerAndRedemption.first(),
            OcrTextSpan("Expires 31 Dec 2027", Rect(50, 300, 250, 330), 1f)
        )
        assertNoMeasuredRequest(spans, recover = false)
    }

    @Test fun nonCouponFormRetainsMeasuredExclusionsWithoutPreparingVision() = runTest {
        assertNoMeasuredRequest(listOf(
            OcrTextSpan("Enter your email", Rect(50, 210, 220, 240), 1f)
        ), recover = false)
    }

    @Test fun skippedSecondaryClassificationRestoresPrimaryEvidence() = runTest {
        assertNoMeasuredRequest(emptyList(), recover = true)
    }

    private suspend fun assertNoMeasuredRequest(spans: List<OcrTextSpan>, recover: Boolean) {
        val vision = mockk<GemmaLayoutAdjudicator>()
        val permit = mockk<LayoutGemmaOneShot>()
        val measured = listOf(pendingCard, secondCard.copy(
            completeness = CandidateCompleteness.PARTIAL_TOP, regionType = CandidateRegionType.PARTIAL_CARD
        ))
        mockkConstructor(CandidateSceneGraphFuser::class)
        try {
            every { anyConstructed<CandidateSceneGraphFuser>().fuse(any()) } returns measured
            withHybrid {
                val result = engine(vision, spans).resolve("s", source.toURI().toString(),
                    hybridReview = recover, allowUnownedRecovery = recover, gemmaOneShot = permit)
                assertEquals(VisualDiagnosticOutcome.POLICY_SKIPPED, result.gemmaDiagnostic.outcome)
                assertEquals("NO_CORROBORATED_MEASURED_ROLE", result.gemmaDiagnostic.failureCode)
                assertFalse(result.gemmaAttempted || result.gemmaRequested || result.gemmaInferenceStarted)
                assertTrue("vlm_measured=1" in result.diagnostics)
                assertTrue("vlm_corroborated=0" in result.diagnostics)
                assertEquals(if (recover) listOf(unowned) else measured, result.regions)
                assertEquals(if (recover) "primary" else "test", result.ocrEngineIdentity)
                assertEquals(if (recover) emptyList() else spans, result.globalOcrSpans)
                assertTrue(CandidateSelectionPolicy.decide(result.regions).none { it.selected })
                result.bitmap.recycle()
            }
            coVerify(exactly = 0) { vision.prepareLayoutSessionInference() }
            coVerify(exactly = 0) { vision.generateRoughSeedsAfterGate(any(), any()) }
            coVerify(exactly = 0) { vision.adjudicateAfterGate(any(), any()) }
            coVerify(exactly = 0) { permit.reserve(any()) }
            coVerify(exactly = 0) { permit.settle(any(), any(), any()) }
        } finally {
            unmockkConstructor(CandidateSceneGraphFuser::class)
        }
    }

    @Test fun mixedMeasuredCandidatesKeepOnlyTheCorroboratedRequest() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(true, true)
        val permit = mockk<LayoutGemmaOneShot>(relaxed = true)
        coEvery { permit.reserve(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION) } returns true
        coEvery { vision.adjudicateAfterGate(any(), any()) } coAnswers {
            val request = firstArg<LayoutAdjudicationRequest>()
            assertEquals(listOf(pendingCard.candidateId), request.proposals.map { it.candidateId })
            secondArg<suspend () -> Unit>().invoke()
            LayoutAdjudication(emptyList())
        }
        mockkConstructor(CandidateSceneGraphFuser::class)
        try {
            every { anyConstructed<CandidateSceneGraphFuser>().fuse(any()) } returns listOf(pendingCard, secondCard)
            val result = engine(vision, offerAndRedemption).resolve("s", source.toURI().toString(), gemmaOneShot = permit)
            assertTrue("vlm_measured=2" in result.diagnostics)
            assertTrue("vlm_corroborated=1" in result.diagnostics)
            assertTrue(result.gemmaInferenceStarted)
            coVerify(exactly = 1) { permit.reserve(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION) }
            coVerify(exactly = 1) { vision.adjudicateAfterGate(any(), any()) }
            result.bitmap.recycle()
        } finally {
            unmockkConstructor(CandidateSceneGraphFuser::class)
        }
    }

    private suspend fun withHybrid(
        rows: List<FusedCandidateRegion> = listOf(unowned),
        surfaces: List<PixelBounds> = listOf(complete.bounds),
        primarySpans: List<OcrTextSpan> = emptyList(),
        block: suspend () -> Unit
    ) {
        mockkObject(HybridCandidateAdapter.Companion)
        try {
            coEvery { HybridCandidateAdapter.measure(any(), any(), any(), any()) } coAnswers {
                val bitmap = secondArg<Bitmap>()
                bitmap.eraseColor(android.graphics.Color.BLACK)
                for (b in surfaces) {
                    bitmap.setPixels(IntArray(b.width * b.height) { -1 }, 0, b.width, b.left, b.top, b.width, b.height)
                }
                CandidateLayoutResolution(
                    bitmap, "", primarySpans, "primary", BoxedOcrResult("", primarySpans, "primary").attempt,
                    rows, false, gemmaDiagnostic = VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED),
                    diagnostics = emptyList()
                )
            }
            block()
        } finally {
            unmockkObject(HybridCandidateAdapter.Companion)
        }
    }

    @Test fun customModelCannotClassifyOutsideReviewOnlyRouting() = runTest {
        val selected = mockk<SelectedCouponVision>()
        every { selected.selection } returns VisionSelection(
            CouponVisionModel("a".repeat(64) + ".litertlm", 12, VisionCapability.LAYOUT, true)
        )
        mockkConstructor(CandidateSceneGraphFuser::class)
        try {
            every { anyConstructed<CandidateSceneGraphFuser>().fuse(any()) } returns listOf(pendingCard)
            val result = engine(mockk(), offerAndRedemption, selected).resolve("s", source.toURI().toString())
            assertEquals("CUSTOM_VISION_REQUIRES_REVIEW", result.gemmaDiagnostic.failureCode)
            assertFalse(result.gemmaRequested)
            assertEquals(listOf(pendingCard), result.regions)
            result.bitmap.recycle()
        } finally {
            unmockkConstructor(CandidateSceneGraphFuser::class)
        }
    }

    @Test fun unsupportedVisionCapabilityLeavesPrimaryUnchangedAndNeverStartsGemma() = runTest {
        val adjudicator = mockk<GemmaLayoutAdjudicator>()
        val selected = mockk<SelectedCouponVision>()
        val choice = VisionSelection(CouponVisionModel("a".repeat(64) + ".litertlm", 12, VisionCapability.OFFER_ONLY, true))
        every { selected.selection } returns choice
        coEvery { selected.gate(choice, VisionCapability.LAYOUT) } returns
            GemmaVisionGateDecision(true, false, GemmaVisionBlockReason.INCOMPATIBLE_RUNTIME)
        val lease = mockk<LayoutGemmaOneShot>()
        withHybrid {
            val result = engine(adjudicator, offerAndRedemption, selected).resolve(
                "s", source.toURI().toString(), hybridReview = true, allowUnownedRecovery = true, gemmaOneShot = lease
            )
            assertEquals(listOf(unowned), result.regions)
            assertFalse(result.gemmaInferenceStarted)
            result.bitmap.recycle()
        }
        coVerify(exactly = 1) { selected.gate(choice, VisionCapability.LAYOUT) }
        coVerify(exactly = 0) { lease.reserve(any()) }
        coVerify(exactly = 0) { adjudicator.prepareLayoutSessionInference() }
    }

    @Test fun mixedLayoutsAndDefaultOffNeverRequestVision() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        for (rows in listOf(listOf(unowned), listOf(unowned, complete))) {
            withHybrid(rows) {
                val result = engine(vision).resolve("s", source.toURI().toString(),
                    hybridReview = true, allowUnownedRecovery = rows.size == 2)
                assertEquals(rows, result.regions)
                assertFalse(result.gemmaRequested)
                result.bitmap.recycle()
            }
        }
        coVerify(exactly = 0) { vision.prepareLayoutSessionInference() }
    }

    @Test fun deniedOrConsumedReservationKeepsUnownedMeasurements() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        withHybrid {
            for (allowed in listOf(false, true)) {
                coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(
                    true, allowed, if (allowed) null else GemmaVisionBlockReason.USER_DISABLED
                )
                val result = engine(vision, offerAndRedemption).resolve("s", source.toURI().toString(),
                    hybridReview = true, allowUnownedRecovery = true)
                assertEquals(listOf(unowned), result.regions)
                assertEquals("primary", result.ocrEngineIdentity)
                assertTrue(result.gemmaRequested)
                assertFalse(result.gemmaInferenceStarted)
                result.bitmap.recycle()
            }
        }
        coVerify(exactly = 0) { vision.generateRoughSeedsAfterGate(any(), any()) }
    }

    @Test fun zeroEligibleIdsKeepPartialExclusionsAndRestoreUnownedPrimary() = runTest {
        val exclusions = listOf(
            pendingCard.copy(regionType = CandidateRegionType.NON_COUPON),
            secondCard.copy(regionType = CandidateRegionType.PARTIAL_CARD, completeness = CandidateCompleteness.PARTIAL_TOP)
        )
        mockkConstructor(CandidateSceneGraphFuser::class)
        try {
            for (recover in listOf(false, true)) {
                val vision = mockk<GemmaLayoutAdjudicator>()
                val permit = mockk<LayoutGemmaOneShot>()
                every { anyConstructed<CandidateSceneGraphFuser>().fuse(any()) } returns exclusions
                withHybrid(surfaces = emptyList()) {
                    val result = engine(vision).resolve("s", source.toURI().toString(),
                        hybridReview = recover, gemmaOneShot = permit, allowUnownedRecovery = recover)
                    assertEquals(if (recover) listOf(unowned) else exclusions, result.regions)
                    assertEquals(if (recover) "primary" else "test", result.ocrEngineIdentity)
                    assertNoCandidates(result, vision, permit)
                }
            }
        } finally {
            unmockkConstructor(CandidateSceneGraphFuser::class)
        }
    }

    @Test fun measuredCancellationSettlesTheClassificationLeaseExactlyOnce() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(true, true)
        val permit = mockk<LayoutGemmaOneShot>(relaxed = true)
        val kind = LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION
        coEvery { permit.reserve(kind) } returns true
        coEvery { vision.adjudicateAfterGate(any(), any()) } coAnswers {
            secondArg<suspend () -> Unit>().invoke()
            throw CancellationException("cancelled")
        }
        withHybrid {
            val error = assertFailsWith<CandidateLayoutCancellationException> {
                engine(vision, offerAndRedemption).resolve("s", source.toURI().toString(),
                    hybridReview = true, gemmaOneShot = permit, allowUnownedRecovery = true)
            }
            assertTrue(error.gemmaRequested && error.gemmaInferenceStarted)
            assertEquals(VisualDiagnosticOutcome.CANCELLED, error.gemmaDiagnostic.outcome)
        }
        coVerify(exactly = 1) { permit.reserve(kind) }
        coVerify(exactly = 1) { permit.settle(kind, LayoutGemmaRequestOutcome.CANCELLED, "VLM_CANCELLED") }
        coVerify(exactly = 1) { permit.settle(any(), any(), any()) }
    }

    @Test fun secondaryOwnershipRequiresPositiveCompleteClassificationAndLocalOffer() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(true, true)
        val spans = listOf(
            OcrTextSpan("50% off", Rect(50, 210, 140, 240), 1f),
            OcrTextSpan("Redeem Now", Rect(50, 300, 180, 330), 1f)
        )
        mockkConstructor(CandidateSceneGraphFuser::class)
        try {
            every { anyConstructed<CandidateSceneGraphFuser>().fuse(any()) } returns listOf(complete)
            withHybrid {
                for ((role, state, local) in listOf(
                    Triple(VisualRole.COUPON, CandidateCompleteness.COMPLETE, true),
                    Triple(VisualRole.UNKNOWN, CandidateCompleteness.COMPLETE, true),
                    Triple(VisualRole.COUPON, CandidateCompleteness.PARTIAL_TOP, true),
                    Triple(VisualRole.COUPON, CandidateCompleteness.COMPLETE, false)
                )) {
                    val permit = mockk<LayoutGemmaOneShot>(relaxed = true)
                    coEvery { permit.reserve(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION) } returns true
                    coEvery { vision.adjudicateAfterGate(any(), any()) } coAnswers {
                        val id = firstArg<LayoutAdjudicationRequest>().proposals.single().proposalId
                        secondArg<suspend () -> Unit>().invoke()
                        LayoutAdjudication(listOf(ProposalAdjudication(id, role, state, true, false, null)))
                    }
                    val result = engine(vision, if (local) spans else emptyList()).resolve(
                        "s", source.toURI().toString(), hybridReview = true,
                        gemmaOneShot = permit, allowUnownedRecovery = true
                    )
                    coVerify(exactly = 1) { permit.reserve(any()) }
                    assertTrue(result.gemmaInferenceStarted)
                    if (!local) assertTrue("vlm_corroborated=0" in result.diagnostics)
                    val accepted = local && state == CandidateCompleteness.COMPLETE && role == VisualRole.COUPON
                    assertEquals(if (accepted) "secondary" else "primary", result.regions.single().candidateId)
                    assertEquals(accepted, CandidateSelectionPolicy.decide(result.regions).single().selected)
                    result.bitmap.recycle()
                }
            }
        } finally {
            unmockkConstructor(CandidateSceneGraphFuser::class)
        }
    }

    private val cells = listOf(170, 333).flatMap { top ->
        listOf(12, 170).map { left -> PixelBounds(left, top, left + 138, top + 140) }
    }
    private val primaryGrid = cells.mapIndexed { index, cell ->
        unowned.copy(candidateId = "prior-$index", bounds = cell.copy(bottom = cell.bottom - 3),
            surfaceComposition = CouponSurfaceComposition.UNRESOLVED)
    }
    private val offers = cells.map { b ->
        OcrTextSpan("50% off", Rect(b.left + 20, b.top + 30, b.right - 20, b.top + 52), 1f)
    }

    @Test fun measuredIdSelectsOneIsolatedCropAndConflictingCodeStaysInReview() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        val lease = mockk<LayoutGemmaOneShot>(relaxed = true)
        coEvery { lease.reserve(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION) } returns true
        coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(true, true)
        var chosenId = ""
        coEvery { vision.adjudicateAfterGate(any(), any()) } coAnswers {
            val proposals = firstArg<LayoutAdjudicationRequest>().proposals
            assertEquals(4, proposals.size)
            chosenId = proposals[1].candidateId
            secondArg<suspend () -> Unit>().invoke()
            val decisions = proposals.joinToString(",") {
                """{"id":"${it.proposalId}","r":${it.candidateId == chosenId},"c":"COMPLETE","f":true,"m":false}"""
            }
            LayoutAdjudicationJsonParser().parse("""{"v":3,"p":[$decisions]}""", proposals.map { it.proposalId }.toSet())
        }
        withHybrid(primaryGrid, cells) {
            val result = engine(vision, offers).resolve("s", source.toURI().toString(),
                hybridReview = true, allowUnownedRecovery = true, gemmaOneShot = lease)
            try {
                val selected = CandidateSelectionPolicy.decide(result.regions).single { it.selected }
                assertEquals(chosenId, selected.candidateId)
                val region = result.regions.single { it.candidateId == chosenId }
                val peers = region.cropExclusionBounds(result.regions)
                val image = result.bitmap
                val b = requireNotNull(CropPaddingPolicy.paddedOrNull(region.bounds, image.width, image.height, peers, 8))
                assertTrue(b.contains(region.bounds) && peers.none { it.intersection(b) != null })
                assertTrue(b.width < image.width && b.height < image.height)
                val crop = Bitmap.createBitmap(image, b.left, b.top, b.width, b.height)
                try {
                    assertAmbiguousCodeReview(crop, region)
                } finally {
                    crop.recycle()
                }
            } finally {
                result.bitmap.recycle()
            }
        }
        coVerify(exactly = 1) { lease.reserve(any()) }
        coVerify(exactly = 1) { lease.settle(any(), LayoutGemmaRequestOutcome.SUCCEEDED, null) }
        coVerify(exactly = 0) { vision.generateRoughSeedsAfterGate(any(), any()) }
    }

    private suspend fun assertAmbiguousCodeReview(crop: Bitmap, region: FusedCandidateRegion) {
        fun reading(code: String, engine: String): BoxedOcrResult {
            val spans = listOf(
                OcrTextSpan("Example Store", Rect(12, 12, 124, 32), 0.95f),
                OcrTextSpan("50% off", Rect(12, 45, 98, 65), 0.95f),
                OcrTextSpan("Code: $code", Rect(12, 80, 124, 102), 0.94f)
            )
            return BoxedOcrResult(spans.joinToString("\n") { it.text }, spans, engine)
        }
        val ocr = mockk<OcrEngine>()
        coEvery { ocr.recognizeBoxed(crop) } returns reading("GIFTI5", "MLKIT")
        coEvery { ocr.recognizeIndependentBoxed(crop, any()) } returns reading("GIFT15", "TESSERACT")
        val verifier = mockk<CandidateCropVisualStateVerifier>()
        coEvery { verifier.verify(crop, any(), any()) } returns CandidateVisualVerification.ReviewRequired("FIELD_ROLE_REVIEW")
        val analysis = CandidateCropExtractionService(ocr, verifier).analyze(
            crop, null, region.boundaryValidated, region.ownershipAmbiguous, spanIdPrefix = region.candidateId
        ) as CandidateCropReadyAnalysis
        assertFalse(analysis.codeSupported)
        assertEquals(null, analysis.code)
        assertTrue(CandidateCropOcrQualityPolicy.AMBIGUOUS_CODE in analysis.fieldConflictReasons)
        assertEquals(setOf("GIFTI5", "GIFT15"), analysis.fieldProposals.filter { it.fieldType == "CODE" }
            .mapNotNull { it.value }.toSet())
        coVerify(exactly = 1) { ocr.recognizeBoxed(crop) }
        coVerify(exactly = 1) { ocr.recognizeIndependentBoxed(crop, any()) }
    }

    @Test fun measuredReviewGridNeedsProofOnEveryCellBeforeSkippingVision() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        coEvery { vision.prepareLayoutSessionInference() } returns
            GemmaVisionGateDecision(true, false, GemmaVisionBlockReason.USER_DISABLED)
        val local = listOf("50% off", "XYZ2468", "Redeem Now").mapIndexed { i, text ->
            OcrTextSpan(text, Rect(10, 10 + i * 35, 110, 30 + i * 35), 1f)
        }
        withHybrid(primaryGrid, cells) {
            for ((optIn, weakLast) in listOf(true to false, false to false, true to true)) {
                var reads = 0
                val ocr = mockk<OcrEngine>()
                coEvery { ocr.recognizeBoxed(any()) } coAnswers {
                    val spans = when {
                        reads++ == 0 -> offers
                        weakLast && reads == cells.size + 1 -> local.dropLast(1)
                        else -> local
                    }
                    BoxedOcrResult("", spans, "test")
                }
                val engine = CandidateLayoutProposalEngine(context, ocr, vision, MeasuredCropVerificationRenderer())
                val result = engine.resolve("s", source.toURI().toString(), hybridReview = true,
                    allowUnownedRecovery = true, allowReviewGrid = optIn)
                assertEquals(if (optIn) 5 else 1, reads)
                assertEquals(optIn && !weakLast, result.corroboratedReviewGrid)
                if (result.corroboratedReviewGrid) {
                    assertFalse(result.gemmaRequested)
                    val measured = ClosedSurfaceComponentProposer.propose(
                        ProposalContext("s", 0, result.bitmap, offers, emptyList(), null,
                            contentViewport = PixelContentViewportPolicy.derive(result.bitmap))
                    )
                    assertEquals(cells.size, measured.size)
                    assertEquals(measured.map { it.bounds }.toSet(), result.regions.map { it.bounds }.toSet())
                    assertTrue(result.regions.all { it.compositeGridSupported && it.boundaryValidated })
                } else {
                    assertTrue(result.gemmaRequested)
                    assertEquals(primaryGrid, result.regions)
                }
                result.bitmap.recycle()
            }
        }
        coVerify(exactly = 2) { vision.prepareLayoutSessionInference() }
    }

    @Test fun mixedGridOnlyRecoversClosedActiveCellsWithFreshLocalEvidence() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        coEvery { vision.prepareLayoutSessionInference() } returns
            GemmaVisionGateDecision(true, false, GemmaVisionBlockReason.USER_DISABLED)
        val inactive = listOf(12, 170).map { x -> PixelBounds(x, 524, x + 138, 613) }
        val clipped = PixelBounds(12, 631, 150, 640)
        val priors = primaryGrid + inactive.mapIndexed { i, box ->
            primaryGrid.first().copy(candidateId = "expired-$i", bounds = box)
        } + primaryGrid.first().copy(candidateId = "clipped", bounds = clipped)
        val page = offers + OcrTextSpan("Expired offers", Rect(12, 485, 140, 504), 1f) +
            inactive.map { OcrTextSpan("Expired", Rect(it.left + 20, 559, it.right - 20, 578), 1f) }
        withHybrid(priors, cells + inactive + clipped, page) {
            for (missing in listOf(false, true)) {
                var reads = 0
                val ocr = mockk<OcrEngine>()
                coEvery { ocr.recognizeBoxed(any()) } coAnswers {
                    val local = listOf("Linen", "Buy 2 @420", "CLOUD-2", "Join Now").mapIndexed { i, text ->
                        OcrTextSpan(text, Rect(10, 8 + i * 30, 110, 26 + i * 30), 1f)
                    }
                    val spans = when (reads++) {
                        0 -> page
                        4 -> if (missing) local.dropLast(1) else local
                        else -> local
                    }
                    BoxedOcrResult("", spans, "test")
                }
                val engine = CandidateLayoutProposalEngine(context, ocr, vision, MeasuredCropVerificationRenderer())
                val result = engine.resolve("s", source.toURI().toString(), layoutRevision = 1, hybridReview = true,
                    allowUnownedRecovery = true, allowReviewGrid = true)
                try {
                    assertEquals("local OCR passes: $reads", !missing, result.mixedReviewGrid)
                    if (missing) assertEquals(priors, result.regions) else {
                        assertFalse(result.gemmaRequested)
                        assertEquals(4, result.regions.size)
                        assertTrue(result.regions.all { it.compositeGridSupported && it.boundaryValidated &&
                            inactive.none { excluded -> excluded.intersection(it.bounds) != null } })
                    }
                } finally {
                    result.bitmap.recycle()
                }
            }
        }
    }

    @Test fun independentClosedGridNeedsOnePositiveVisionDecisionPerSelectedTile() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(true, true)
        withHybrid(primaryGrid, cells) {
            for (role in listOf(VisualRole.COUPON, VisualRole.UNKNOWN)) {
                val permit = mockk<LayoutGemmaOneShot>(relaxed = true)
                coEvery { permit.reserve(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION) } returns true
                coEvery { vision.adjudicateAfterGate(any(), any()) } coAnswers {
                    val proposals = firstArg<LayoutAdjudicationRequest>().proposals
                    assertEquals(4, proposals.size)
                    assertTrue(proposals.none { proposal -> primaryGrid.any { it.candidateId == proposal.candidateId } })
                    secondArg<suspend () -> Unit>().invoke()
                    LayoutAdjudication(proposals.map {
                        ProposalAdjudication(it.proposalId, role, CandidateCompleteness.COMPLETE, true, false, null)
                    })
                }
                val result = engine(vision, offers).resolve("s", source.toURI().toString(),
                    hybridReview = true, gemmaOneShot = permit, allowUnownedRecovery = true)
                assertTrue("vlm_corroborated=4" in result.diagnostics)
                assertTrue(result.diagnostics.toString(), "recovery_grid_cells=4" in result.diagnostics)
                assertEquals(if (role == VisualRole.COUPON) 4 else 0,
                    CandidateSelectionPolicy.decide(result.regions).count { it.selected })
                if (role == VisualRole.UNKNOWN) assertEquals(primaryGrid, result.regions)
                coVerify(exactly = 1) { permit.reserve(any()) }
                coVerify(exactly = 1) { permit.settle(any(), any(), any()) }
                result.bitmap.recycle()
            }
        }
    }

    @Test fun incompleteAmbiguousOrUnrelatedGridsCannotTakeTheIndependentRoute() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        coEvery { vision.prepareLayoutSessionInference() } returns
            GemmaVisionGateDecision(true, false, GemmaVisionBlockReason.USER_DISABLED)
        val first = primaryGrid.first()
        val invalid = listOf(
            first.copy(regionType = CandidateRegionType.MODAL),
            first.copy(ownershipRejectionReason = "REJECTED"),
            first.copy(completeness = CandidateCompleteness.PARTIAL_BOTTOM),
            first.copy(surfaceComposition = CouponSurfaceComposition.NESTED_PANEL),
            first.copy(surfaceComposition = CouponSurfaceComposition.MIXED),
            first.copy(bounds = cells.last()),
            first.copy(bounds = first.bounds.copy(right = cells[1].left + 1)),
            first.copy(bounds = first.bounds.copy(bottom = first.bounds.bottom - 70))
        )
        val cases = invalid.map { (listOf(it) + primaryGrid.drop(1)) to offers } + listOf(
            primaryGrid to offers.drop(1),
            primaryGrid.drop(1) to offers,
            primaryGrid to (offers.drop(1) + OcrTextSpan("Welcome", offers.first().boundingBox, 1f))
        )
        for ((rows, spans) in cases) {
            withHybrid(rows, cells) {
                val result = engine(vision, spans).resolve("s", source.toURI().toString(),
                    hybridReview = true, allowUnownedRecovery = true, allowReviewGrid = true)
                assertTrue(result.diagnostics.none { it.startsWith("recovery_grid_cells=") })
                assertEquals(rows, result.regions)
                result.bitmap.recycle()
            }
        }
        coVerify(exactly = 0) { vision.adjudicateAfterGate(any(), any()) }
    }

    @Test fun zeroEligibleIdsCanReachContourClassificationAndIsolatedCropReview() = runTest {
        val vision = mockk<GemmaLayoutAdjudicator>()
        val lease = mockk<LayoutGemmaOneShot>(relaxed = true)
        coEvery { lease.reserve(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION) } returns true
        coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(true, true)
        var chosen = ""
        coEvery { vision.adjudicateAfterGate(any(), any()) } coAnswers {
            val request = firstArg<LayoutAdjudicationRequest>()
            val p = request.proposals.single()
            assertEquals(setOf(RegionProposalSource.VISUAL_SURFACE), p.directSources)
            assertEquals(setOf(p.proposalId), request.offerEvidenceIds)
            chosen = p.candidateId
            secondArg<suspend () -> Unit>().invoke()
            LayoutAdjudication(listOf(ProposalAdjudication(
                p.proposalId, VisualRole.COUPON, CandidateCompleteness.COMPLETE, true, false, null
            )))
        }
        withContour(emptyList()) {
            val result = engine(vision, contourSpans).resolve("s", source.toURI().toString(), gemmaOneShot = lease)
            try {
                val region = result.regions.single()
                assertTrue(chosen.isNotEmpty())
                assertEquals(chosen, region.candidateId)
                assertTrue(CandidateSelectionPolicy.decide(result.regions).single().selected)
                assertEquals(null, region.measuredClosure)
                val image = result.bitmap
                val b = requireNotNull(CropPaddingPolicy.paddedOrNull(region.bounds, image.width, image.height, emptyList(), 8))
                assertTrue(b.width < image.width && b.height < image.height)
                val crop = Bitmap.createBitmap(image, b.left, b.top, b.width, b.height)
                try {
                    assertAmbiguousCodeReview(crop, region)
                } finally {
                    crop.recycle()
                }
            } finally {
                result.bitmap.recycle()
            }
        }
        coVerify(exactly = 1) { vision.adjudicateAfterGate(any(), any()) }
        coVerify(exactly = 1) { lease.reserve(any()) }
        coVerify(exactly = 1) { lease.settle(any(), LayoutGemmaRequestOutcome.SUCCEEDED, null) }
    }

    private val contourSpans = listOf(
        OcrTextSpan("50% off", Rect(95, 250, 210, 278), 1f),
        OcrTextSpan("Use code: BONUS", Rect(93, 345, 225, 371), 1f)
    )

    // Supply the earlier detector output only. The contour scan, fusion of its one
    // direct proposal and the verification renderer all run on the source pixels.
    private suspend fun withContour(
        prior: List<FusedCandidateRegion>,
        draw: (Bitmap) -> Unit = { drawTicket(it, -0.1, 160, 310, 208, 190, doubleOutline = true) },
        block: suspend () -> Unit
    ) {
        val image = Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888)
        draw(image)
        source.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
        mockkConstructor(CandidateSceneGraphFuser::class)
        try {
            every { anyConstructed<CandidateSceneGraphFuser>().fuse(any()) } answers {
                val method = firstArg<List<RegionProposal>>().singleOrNull()?.directMeasurement?.method
                if (method in setOf("ALIGNED_CONTOUR", "OFFER_AND_ACTION", "ATTACHED_EXPIRY_BAND")) {
                    callOriginal()
                } else prior
            }
            block()
        } finally {
            unmockkConstructor(CandidateSceneGraphFuser::class)
        }
    }

    @Test fun contourQuarantinesOneWeakCardAndRestoresItUnlessSpecificallyConfirmed() = runTest {
        val prior = listOf(pendingCard.copy(ocrSpanIds = contourSpans.indices.mapTo(mutableSetOf()) {
            OcrEvidenceId.global("s", 0, it)
        }))
        checkContourClassification(prior, separate = false)
    }

    @Test fun onlyTheSeparateConfirmedTicketIsSelectedAndThePriorRemainsAnExclusion() = runTest {
        mockkObject(HybridCandidateAdapter.Companion)
        try {
            coEvery { HybridCandidateAdapter.measure(any(), any(), any(), any()) } returns null
            checkContourClassification(listOf(secondCard), separate = true)
        } finally {
            unmockkObject(HybridCandidateAdapter.Companion)
        }
    }

    private suspend fun checkContourClassification(prior: List<FusedCandidateRegion>, separate: Boolean) {
        withContour(prior) {
            for (case in listOf("denied", "spent", "cancel", "timeout", "schema", "unknown", "wrong", "negative", "partial", "changed", "positive")) {
                val vision = mockk<GemmaLayoutAdjudicator>()
                val lease = mockk<LayoutGemmaOneShot>(relaxed = true)
                val kind = LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION
                lateinit var image: Bitmap
                val ocr = mockk<OcrEngine>()
                coEvery { ocr.recognizeBoxed(any()) } coAnswers {
                    image = firstArg<Bitmap>()
                    BoxedOcrResult("", contourSpans, "test")
                }
                coEvery { lease.reserve(kind) } returns (case != "spent")
                coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(
                    true, case != "denied", if (case == "denied") GemmaVisionBlockReason.RUNTIME_NOT_READY else null
                )
                coEvery { vision.adjudicateAfterGate(any(), any()) } coAnswers {
                    val p = firstArg<LayoutAdjudicationRequest>().proposals.single()
                    assertTrue(p.candidateId != prior.single().candidateId)
                    secondArg<suspend () -> Unit>().invoke()
                    if (case == "schema") {
                        return@coAnswers LayoutAdjudicationJsonParser().parse(
                            """{"v":3,"p":[{"id":"secret","r":true,"c":"COMPLETE"}]}""", setOf(p.proposalId)
                        )
                    }
                    if (case == "changed") image.eraseColor(android.graphics.Color.BLACK)
                    if (case == "timeout") throw TimeoutException()
                    if (case == "cancel") throw CancellationException("cancelled")
                    val role = when (case) {
                        "unknown" -> VisualRole.UNKNOWN
                        "negative" -> VisualRole.NON_COUPON
                        else -> VisualRole.COUPON
                    }
                    LayoutAdjudication(listOf(ProposalAdjudication(
                        if (case == "wrong") "foreign" else p.proposalId, role,
                        if (case == "partial") CandidateCompleteness.PARTIAL_BOTTOM else CandidateCompleteness.COMPLETE,
                        true, false, null
                    )))
                }
                suspend fun resolve() = CandidateLayoutProposalEngine(context, ocr, vision, MeasuredCropVerificationRenderer())
                    .resolve("s", source.toURI().toString(), gemmaOneShot = lease, hybridReview = separate,
                        allowUnownedRecovery = separate, allowReviewGrid = separate)
                if (case == "cancel") {
                    assertFailsWith<CandidateLayoutCancellationException> { resolve() }
                    coVerify(exactly = 1) { lease.settle(kind, LayoutGemmaRequestOutcome.CANCELLED, any()) }
                    continue
                }
                val result = resolve()
                try {
                    assertTrue(case, result.gemmaRequested)
                    if (case == "positive" && separate) {
                        assertEquals(prior, result.regions.dropLast(1))
                        val ticket = result.regions.last()
                        assertEquals(listOf(prior.single().bounds), ticket.cropExclusionBounds(result.regions))
                        assertEquals(ticket.candidateId, CandidateSelectionPolicy.decide(result.regions).single { it.selected }.candidateId)
                        assertTrue("review_ticket=ISOLATED" in result.diagnostics)
                    } else if (case == "positive") {
                        assertTrue(CandidateSelectionPolicy.decide(result.regions).single().selected)
                        assertTrue(result.regions.single().bounds != pendingCard.bounds)
                    } else {
                        assertEquals(case, prior, result.regions)
                        if (case == "timeout") assertEquals(VisualDiagnosticOutcome.TIMEOUT, result.gemmaDiagnostic.outcome)
                        if (case == "schema") {
                            val failure = "VLM_SCHEMA_MISSING_KEYS"
                            assertEquals(VisualDiagnosticOutcome.FAILED, result.gemmaDiagnostic.outcome)
                            assertEquals(failure, result.gemmaDiagnostic.failureCode)
                            assertTrue("vlm_adjudication_failure=$failure" in result.diagnostics)
                            assertTrue(result.diagnostics.none { "secret" in it })
                            assertTrue(CandidateSelectionPolicy.decide(result.regions).none { it.selected })
                            coVerify(exactly = 1) { lease.settle(kind, LayoutGemmaRequestOutcome.FAILED_SAFE, failure) }
                        }
                    }
                } finally {
                    result.bitmap.recycle()
                }
                coVerify(exactly = if (case == "denied") 0 else 1) { lease.reserve(kind) }
                coVerify(exactly = if (case in listOf("spent", "denied")) 0 else 1) { vision.adjudicateAfterGate(any(), any()) }
            }
        }
    }

    @Test fun conflictingContourPeerOrRejectionNeverSpendsTheLease() = runTest {
        for (rows in listOf(listOf(pendingCard, secondCard), listOf(pendingCard.copy(ownershipRejectionReason = "CONFLICT")))) {
            withContour(rows) {
                val vision = mockk<GemmaLayoutAdjudicator>()
                val lease = mockk<LayoutGemmaOneShot>()
                val result = engine(vision, contourSpans).resolve("s", source.toURI().toString(), gemmaOneShot = lease)
                assertEquals(rows, result.regions)
                assertFalse(result.gemmaRequested)
                coVerify(exactly = 0) { vision.prepareLayoutSessionInference() }
                coVerify(exactly = 0) { lease.reserve(any()) }
                result.bitmap.recycle()
            }
        }
    }

    @Test fun separateRecoveryNeverOverridesOtherRoutingOrEligiblePeerRules() = runTest {
        mockkObject(HybridCandidateAdapter.Companion)
        try {
            for (case in listOf("owned", "primary", "validated", "modal", "grid", "rejected", "partial",
                "two", "retry", "ordinary", "disabled", "otherChannel", "action")) {
                val prior = listOf(when (case) {
                    "owned" -> secondCard.copy(boundaryValidated = true, ownershipAmbiguous = false)
                    "validated" -> secondCard.copy(boundaryValidated = true)
                    "modal" -> secondCard.copy(regionType = CandidateRegionType.MODAL)
                    "grid" -> secondCard.copy(compositeGridSupported = true)
                    "rejected" -> secondCard.copy(ownershipRejectionReason = "CLIPPED")
                    "partial" -> secondCard.copy(completeness = CandidateCompleteness.PARTIAL_TOP)
                    else -> secondCard
                }) + if (case == "two") listOf(secondCard.copy(candidateId = "another")) else emptyList()
                coEvery { HybridCandidateAdapter.measure(any(), any(), any(), any()) } coAnswers {
                    if (case != "primary") null else CandidateLayoutResolution(
                        secondArg(), "", emptyList(), "primary", BoxedOcrResult("", emptyList(), "primary").attempt,
                        prior, false, gemmaDiagnostic = VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED),
                        diagnostics = emptyList()
                    )
                }
                withContour(prior) {
                    val vision = mockk<GemmaLayoutAdjudicator>()
                    val lease = mockk<LayoutGemmaOneShot>()
                    val spans = if (case == "action") listOf(contourSpans.first(),
                        contourSpans.last().copy(text = "Claim now")) else contourSpans
                    val result = engine(vision, spans).resolve("s", source.toURI().toString(), gemmaOneShot = lease,
                        hybridReview = case != "ordinary", allowReviewGrid = case != "otherChannel",
                        allowUnownedRecovery = case != "disabled", layoutRevision = if (case == "retry") 1 else 0)
                    try {
                        assertFalse(case, result.gemmaRequested)
                        assertEquals(case, prior, result.regions)
                        coVerify(exactly = 0) { vision.prepareLayoutSessionInference() }
                        coVerify(exactly = 0) { lease.reserve(any()) }
                    } finally {
                        result.bitmap.recycle()
                    }
                }
            }
        } finally {
            unmockkObject(HybridCandidateAdapter.Companion)
        }
    }

    @Test fun newSurfacesRequireInitialGalleryReviewAndAnExactPositiveDecision() = runTest {
        mockkObject(HybridCandidateAdapter.Companion)
        try {
            coEvery { HybridCandidateAdapter.measure(any(), any(), any(), any()) } returns null
            for (strip in listOf(true, false)) {
                val prior = if (strip) listOf(pendingCard.copy(
                    bounds = PixelBounds(40, 160, 280, 320), regionType = CandidateRegionType.MODAL,
                    boundaryValidated = true
                )) else emptyList()
                withContour(prior, { drawReviewPanel(it, strip) }) {
                    for (case in listOf("notGallery", "ordinary", "noRecovery", "retry", "wrong", "partial", "negative", "yes")) {
                        val vision = mockk<GemmaLayoutAdjudicator>()
                        val lease = mockk<LayoutGemmaOneShot>(relaxed = true)
                        coEvery { lease.reserve(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION) } returns true
                        coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(true, true)
                        coEvery { vision.adjudicateAfterGate(any(), any()) } coAnswers {
                            val p = firstArg<LayoutAdjudicationRequest>().proposals.single()
                            secondArg<suspend () -> Unit>().invoke()
                            LayoutAdjudication(listOf(ProposalAdjudication(
                                if (case == "wrong") "different" else p.proposalId,
                                if (case == "negative") VisualRole.NON_COUPON else VisualRole.COUPON,
                                if (case == "partial") CandidateCompleteness.PARTIAL_BOTTOM else CandidateCompleteness.COMPLETE,
                                true, false, null
                            )))
                        }
                        val result = engine(vision, if (strip) reviewLabels.take(2) else reviewLabels)
                            .resolve("s", source.toURI().toString(), layoutRevision = if (case == "retry") 1 else 0,
                                hybridReview = case != "ordinary", allowUnownedRecovery = case != "noRecovery",
                                allowReviewGrid = case != "notGallery", gemmaOneShot = lease)
                        try {
                            val expected = if (case in setOf("wrong", "partial", "negative", "yes")) 1 else 0
                            assertEquals("strip=$strip case=$case", expected == 1, result.gemmaRequested)
                            coVerify(exactly = expected) { lease.reserve(any()) }
                            coVerify(exactly = expected) { vision.adjudicateAfterGate(any(), any()) }
                            val selected = CandidateSelectionPolicy.decide(result.regions).filter { it.selected }
                            if (case == "yes") {
                                assertEquals(1, selected.size)
                                assertTrue(result.regions.single().bounds.bottom >= if (strip) 372 else 414)
                                assertEquals(null, result.regions.single().measuredClosure)
                            } else {
                                assertTrue(selected.isEmpty())
                                if (strip) assertEquals(prior, result.regions)
                            }
                        } finally {
                            result.bitmap.recycle()
                        }
                    }
                }
            }
        } finally {
            unmockkObject(HybridCandidateAdapter.Companion)
        }
    }

    private fun engine(
        adjudicator: GemmaLayoutAdjudicator, spans: List<OcrTextSpan> = emptyList(), selected: SelectedCouponVision? = null
    ): CandidateLayoutProposalEngine {
        val ocr = mockk<OcrEngine>()
        coEvery { ocr.recognizeBoxed(any()) } returns BoxedOcrResult(
            text = "",
            spans = spans,
            engineIdentity = "test"
        )
        return CandidateLayoutProposalEngine(
            context,
            ocr,
            adjudicator,
            MeasuredCropVerificationRenderer(), selected
        )
    }
}
