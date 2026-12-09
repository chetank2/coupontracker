package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CouponSurfaceCompositionPolicyTest {
    @Test
    fun `measured outer coupon encloses nested detail panel without merging bounds`() {
        val outer = proposal("outer", PixelBounds(40, 100, 960, 1800))
        val nested = proposal("details", PixelBounds(60, 760, 940, 1500))
        val spans = listOf(
            span("EXPIRES IN 01 HOUR", 600, 160, 900, 220),
            span("you won 750 off on streaming", 120, 820, 780, 900),
            span("Redeem Now", 600, 1380, 820, 1430)
        )

        val result = CouponSurfaceCompositionPolicy.compose(
            listOf(outer, nested),
            spans,
            sourceWidth = 1000,
            sourceHeight = 2000
        )

        val composedOuter = result.single { it.proposalId == "outer" }
        val composedNested = result.single { it.proposalId == "details" }
        assertEquals(outer.bounds, composedOuter.bounds)
        assertEquals(CouponSurfaceComposition.OUTER_SURFACE, composedOuter.surfaceComposition)
        assertEquals(CandidateCompleteness.COMPLETE, composedOuter.completeness)
        assertEquals(nested.bounds, composedNested.bounds)
        assertEquals(CouponSurfaceComposition.NESTED_PANEL, composedNested.surfaceComposition)
        assertFalse(composedNested.boundarySupported)
    }

    @Test
    fun `viewport clipped surface is partial and cannot reach Gemma`() {
        val clipped = proposal("clipped", PixelBounds(40, 0, 960, 700))
        val result = CouponSurfaceCompositionPolicy.compose(
            listOf(clipped),
            listOf(
                span("Get 20% off", 100, 100, 500, 160),
                span("Code: SAVE20", 100, 300, 500, 360)
            ),
            sourceWidth = 1000,
            sourceHeight = 2000
        ).single()

        assertEquals(CandidateCompleteness.PARTIAL_TOP, result.completeness)
        assertEquals(CouponSurfaceComposition.FRAGMENT, result.surfaceComposition)
        assertFalse(result.boundarySupported)
        assertFalse(fused(result).isGemmaOuterAdjudicationEligible())
    }

    @Test
    fun `full closure touching inset content top remains complete`() {
        val bounds = PixelBounds(40, 120, 960, 700)
        val result = CouponSurfaceCompositionPolicy.compose(
            proposals = listOf(proposal("inset-top", bounds)),
            spans = listOf(
                span("Get 20% off", 100, 200, 500, 250),
                span("Code SAVE20", 100, 300, 500, 350)
            ),
            sourceWidth = 1000,
            sourceHeight = 2000,
            contentViewport = PixelBounds(0, 120, 1000, 1900)
        ).single()

        assertEquals(CandidateCompleteness.COMPLETE, result.completeness)
        assertTrue(result.boundarySupported)
    }

    @Test
    fun `adjacent complete measurements retain geometry while role support stays local`() {
        val header = proposal("header", PixelBounds(40, 100, 960, 500))
        val details = proposal("details", PixelBounds(40, 520, 960, 1200))
        val result = CouponSurfaceCompositionPolicy.compose(
            listOf(header, details),
            listOf(
                span("EXPIRES IN 01 HOUR", 600, 160, 900, 220),
                span("you won 750 off", 120, 620, 780, 700),
                span("Redeem Now", 600, 1000, 820, 1060)
            ),
            sourceWidth = 1000,
            sourceHeight = 2000
        )

        assertTrue(result.all { it.surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE })
        assertTrue(result.any { !it.visualRoleSupported })
        assertTrue(result.all { it.boundarySupported })
    }

    @Test
    fun `weak OCR keeps complete direct geometry ambiguous for Gemma`() {
        val measured = proposal("measured", PixelBounds(40, 100, 960, 900))
        val composed = CouponSurfaceCompositionPolicy.compose(
            listOf(measured),
            spans = emptyList(),
            sourceWidth = 1000,
            sourceHeight = 2000
        ).single()

        assertEquals(CouponSurfaceComposition.OUTER_SURFACE, composed.surfaceComposition)
        assertFalse(composed.visualRoleSupported)
        assertTrue(composed.boundarySupported)
        val candidate = CandidateSceneGraphFuser().fuse(listOf(composed)).single()
        assertEquals(measured.bounds, candidate.bounds)
        assertEquals(CouponSurfaceComposition.OUTER_SURFACE, candidate.surfaceComposition)
        assertFalse(candidate.boundaryValidated)
        assertTrue(candidate.ownershipAmbiguous)
        assertTrue(candidate.isGemmaOuterAdjudicationEligible())
    }

    @Test
    fun `directly measured foreground surface remains complete without OCR`() {
        val bounds = PixelBounds(120, 180, 880, 1200)
        val foreground = proposal("foreground", bounds).copy(
            source = RegionProposalSource.MODAL_FOREGROUND,
            regionType = CandidateRegionType.MODAL,
            boundaryProvenance = setOf(RegionProposalSource.MODAL_FOREGROUND.name),
            directMeasurement = DirectGeometryMeasurement(
                RegionProposalSource.MODAL_FOREGROUND,
                bounds,
                "TEST_FOREGROUND_CONTRAST",
                FullSurfaceClosure.FULL_SURFACE
            )
        )

        val composed = CouponSurfaceCompositionPolicy.compose(
            listOf(foreground),
            spans = emptyList(),
            sourceWidth = 1000,
            sourceHeight = 2000
        ).single()

        assertEquals(CandidateCompleteness.COMPLETE, composed.completeness)
        assertTrue(composed.boundarySupported)
        assertEquals(CouponSurfaceComposition.OUTER_SURFACE, composed.surfaceComposition)
        assertFalse(composed.visualRoleSupported)
    }

    private fun proposal(id: String, bounds: PixelBounds) = RegionProposal(
        proposalId = id,
        source = RegionProposalSource.VISUAL_SURFACE,
        bounds = bounds,
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        confidence = 0.9,
        boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
        boundarySupported = true,
        directMeasurement = DirectGeometryMeasurement(
            RegionProposalSource.VISUAL_SURFACE,
            bounds,
            "TEST_PIXEL_EDGE_SCAN",
            FullSurfaceClosure.FULL_SURFACE
        )
    )

    private fun span(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrTextSpan(
            text,
            Rect().apply {
                this.left = left
                this.top = top
                this.right = right
                this.bottom = bottom
            },
            0.9f
        )

    private fun fused(proposal: RegionProposal) = FusedCandidateRegion(
        candidateId = proposal.proposalId,
        bounds = proposal.bounds,
        regionType = proposal.regionType,
        completeness = proposal.completeness,
        sources = setOf(proposal.source),
        boundaryOrigins = setOf(RegionProposalSource.VISUAL_SURFACE),
        ocrSpanIds = emptySet(),
        foregroundRank = 0,
        boundaryConfidence = proposal.confidence,
        boundaryValidated = proposal.boundarySupported,
        ownershipAmbiguous = !proposal.boundarySupported,
        visualRoleSupported = proposal.visualRoleSupported,
        surfaceComposition = proposal.surfaceComposition
    )
}
