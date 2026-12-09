package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CouponBundleSeedGeneratorTest {
    @Test
    fun `bounded OCR partitions two coupon bundles and is stable under input reorder`() {
        val spans = listOf(
            span("First Store", 40),
            span("Save 20% today", 80),
            span("Code: FIRST20", 120),
            span("Second Store", 440),
            span("Free delivery offer", 480),
            span("Code: SECOND22", 520)
        )

        val forward = CouponBundleSeedGenerator.generate(spans, 600, 800)
        val reversed = CouponBundleSeedGenerator.generate(spans.reversed(), 600, 800)

        assertEquals(2, forward.size)
        assertEquals(forward.map { it.bounds }, reversed.map { it.bounds })
        assertTrue(forward[0].bounds.bottom < forward[1].bounds.top)
    }

    @Test
    fun `measured parent containing two bundles is mixed and never Gemma eligible`() {
        val spans = listOf(
            span("Save 20% today", 100),
            span("Code: FIRST20", 140),
            span("Free delivery offer", 500),
            span("Code: SECOND22", 540)
        )
        val proposal = RegionProposal(
            proposalId = "measured",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = PixelBounds(20, 20, 580, 700),
            regionType = CandidateRegionType.CARD,
            completeness = CandidateCompleteness.COMPLETE,
            confidence = 0.9,
            boundarySupported = true,
            boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name)
        )

        val mixed = CouponSurfaceCompositionPolicy.compose(
            proposals = listOf(proposal),
            spans = spans,
            sourceWidth = 600,
            sourceHeight = 800
        ).single()

        assertEquals(CouponSurfaceComposition.MIXED, mixed.surfaceComposition)
        assertFalse(mixed.boundarySupported)
        val fused = CandidateSceneGraphFuser().fuse(listOf(mixed)).single()
        assertTrue(fused.ownershipAmbiguous)
        assertFalse(fused.isGemmaOuterAdjudicationEligible())
    }

    @Test
    fun `crop boundary validator rejects multiple bundles`() {
        val decision = CandidateCropBoundaryValidator.validate(
            spans = listOf(
                span("Save 20% today", 80),
                span("Code: FIRST20", 120),
                span("Free delivery offer", 480),
                span("Code: SECOND22", 520)
            ),
            cropWidth = 600,
            cropHeight = 700
        ) as CandidateCropBoundaryDecision.ReviewRequired

        assertEquals(CandidateCropBoundaryValidator.MIXED_CANDIDATE_CROP, decision.reason)
        assertEquals(2, decision.bundleCount)
    }

    @Test
    fun `Gemma classification cannot bless mixed measured parent`() {
        val mixed = FusedCandidateRegion(
            candidateId = "mixed",
            bounds = PixelBounds(20, 20, 580, 700),
            regionType = CandidateRegionType.CARD,
            completeness = CandidateCompleteness.COMPLETE,
            sources = setOf(RegionProposalSource.VISUAL_SURFACE),
            boundaryOrigins = setOf(RegionProposalSource.VISUAL_SURFACE),
            ocrSpanIds = emptySet(),
            foregroundRank = 0,
            boundaryConfidence = 0.95,
            boundaryValidated = false,
            ownershipAmbiguous = true,
            surfaceComposition = CouponSurfaceComposition.MIXED
        )
        val request = AdjudicationProposal(
            proposalId = "R1",
            candidateId = "mixed",
            normalizedBounds = mixed.bounds.normalized(600, 800),
            directSources = mixed.boundaryOrigins,
            edgeCompleteness = CandidateCompleteness.COMPLETE
        )

        val result = ProposalAdjudicationPolicy.apply(
            regions = listOf(mixed),
            requestProposals = listOf(request),
            adjudication = LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposalId = "R1",
                        visualRole = VisualRole.COUPON,
                        completeness = CandidateCompleteness.COMPLETE,
                        foreground = true,
                        modal = true,
                        confidence = 1.0
                    )
                )
            )
        ).single()

        assertEquals(CouponSurfaceComposition.MIXED, result.surfaceComposition)
        assertFalse(result.boundaryValidated)
        assertTrue(result.ownershipAmbiguous)
    }

    @Test
    fun `unresolved measured windows route to geometry recovery not Gemma classification`() {
        val regions = listOf(
            measuredFragment("first", PixelBounds(20, 40, 280, 300)),
            measuredFragment("second", PixelBounds(320, 40, 580, 300))
        )

        val proposals = regions.toGemmaAdjudicationProposals(600, 800)

        assertTrue(proposals.isEmpty())
    }

    @Test
    fun `unconfirmed crop blocked by mixed geometry selects rough recovery`() {
        val mixed = measuredFragment("mixed", PixelBounds(20, 20, 580, 700)).copy(
            surfaceComposition = CouponSurfaceComposition.MIXED
        )
        val safe = measuredFragment("safe", PixelBounds(40, 80, 280, 300)).copy(
            surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE
        )

        assertTrue(listOf(mixed, safe).toGemmaAdjudicationProposals(600, 800).isEmpty())
        assertTrue(CandidateLayoutResolutionPolicy.isUnresolved(
            listOf(mixed, safe.copy(boundaryValidated = true, ownershipAmbiguous = false))
        ))
        assertEquals(
            listOf("safe"),
            listOf(mixed, safe.copy(visualRoleSupported = true))
                .toGemmaAdjudicationProposals(600, 800).map { it.candidateId }
        )
    }

    @Test
    fun `partial measured fragment is never included in Gemma input`() {
        val partial = measuredFragment("partial", PixelBounds(20, 0, 280, 300)).copy(
            completeness = CandidateCompleteness.PARTIAL_TOP
        )

        assertTrue(listOf(partial).toGemmaAdjudicationProposals(600, 800).isEmpty())
    }

    private fun measuredFragment(candidateId: String, bounds: PixelBounds) = FusedCandidateRegion(
        candidateId = candidateId,
        bounds = bounds,
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        sources = setOf(RegionProposalSource.VISUAL_SURFACE),
        boundaryOrigins = setOf(RegionProposalSource.VISUAL_SURFACE),
        ocrSpanIds = emptySet(),
        foregroundRank = 0,
        boundaryConfidence = 0.8,
        boundaryValidated = false,
        ownershipAmbiguous = true,
        surfaceComposition = CouponSurfaceComposition.FRAGMENT
    )

    private fun span(text: String, top: Int) =
        OcrTextSpan(text, Rect(40, top, 500, top + 28), 0.95f)
}
