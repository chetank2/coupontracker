package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateMeasuredRetryPolicyTest {
    @Test
    fun `downscaled measurement gap without another eligible surface requests one retry`() {
        assertTrue(
            CandidateMeasuredRetryPolicy.shouldRunOriginalResolution(
                fastVisualResult = result(
                    scale = 0.5,
                    reason = SurfaceProposalRejectionReason.INSUFFICIENT_DIRECT_SIDE_SUPPORT,
                    sides = setOf(SurfaceSide.LEFT, SurfaceSide.TOP),
                    proposals = listOf(rawFragmentProposal())
                ),
                regions = emptyList(),
                sourceWidth = 1000,
                sourceHeight = 2000
            )
        )
    }

    @Test
    fun `original resolution borderless and no-seed inputs skip retry`() {
        val borderless = result(
            scale = 1.0,
            reason = SurfaceProposalRejectionReason.INSUFFICIENT_DIRECT_SIDE_SUPPORT,
            sides = setOf(SurfaceSide.TOP)
        )
        val noSeed = result(
            scale = 1.0,
            reason = SurfaceProposalRejectionReason.NO_BOUNDED_SEEDS
        )

        assertFalse(CandidateMeasuredRetryPolicy.shouldRunOriginalResolution(borderless, emptyList(), 480, 320))
        assertFalse(CandidateMeasuredRetryPolicy.shouldRunOriginalResolution(noSeed, emptyList(), 480, 320))
    }

    @Test
    fun `downscaled rejection with zero supported sides skips retry`() {
        val result = result(
            scale = 0.5,
            reason = SurfaceProposalRejectionReason.INSUFFICIENT_DIRECT_SIDE_SUPPORT
        )

        assertFalse(CandidateMeasuredRetryPolicy.shouldRunOriginalResolution(result, emptyList(), 1000, 2000))
    }

    @Test
    fun `another measured Gemma eligible surface skips retry`() {
        val result = result(
            scale = 0.5,
            reason = SurfaceProposalRejectionReason.INSUFFICIENT_DIRECT_SIDE_SUPPORT,
            sides = setOf(SurfaceSide.LEFT)
        )

        assertFalse(
            CandidateMeasuredRetryPolicy.shouldRunOriginalResolution(
                result,
                listOf(measuredRegion()),
                1000,
                2000
            )
        )
    }

    @Test
    fun `composite evidence requests bounded retry despite a Gemma eligible parent`() {
        val result = result(
            scale = 0.5,
            reason = SurfaceProposalRejectionReason.COMPOSITE_INTERIOR_SPLIT,
            sides = SurfaceSide.entries.toSet()
        )

        assertTrue(
            CandidateMeasuredRetryPolicy.shouldRunOriginalResolution(
                result,
                listOf(measuredRegion()),
                1000,
                2000
            )
        )
    }

    @Test
    fun `full image sentinel never makes retry eligible by itself`() {
        val result = result(
            scale = 0.5,
            reason = SurfaceProposalRejectionReason.NEAR_FULL_IMAGE,
            sides = SurfaceSide.entries.toSet()
        )

        assertFalse(
            CandidateMeasuredRetryPolicy.shouldRunOriginalResolution(
                result,
                listOf(fullImageSentinel()),
                1000,
                2000
            )
        )
    }

    private fun result(
        scale: Double,
        reason: SurfaceProposalRejectionReason,
        sides: Set<SurfaceSide> = emptySet(),
        proposals: List<RegionProposal> = emptyList()
    ) = VisualSurfaceProposalResult(
        proposals = proposals,
        rejections = listOf(SurfaceProposalRejection("seed", reason, sides)),
        analysisScale = scale
    )

    private fun rawFragmentProposal() = RegionProposal(
        proposalId = "raw-fragment",
        source = RegionProposalSource.VISUAL_SURFACE,
        bounds = PixelBounds(100, 100, 300, 250),
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        confidence = 0.8,
        boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
        boundarySupported = true
    )

    private fun measuredRegion() = FusedCandidateRegion(
        candidateId = "candidate",
        bounds = PixelBounds(100, 100, 900, 900),
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        sources = setOf(RegionProposalSource.VISUAL_SURFACE),
        boundaryOrigins = setOf(RegionProposalSource.VISUAL_SURFACE),
        ocrSpanIds = emptySet(),
        foregroundRank = 0,
        boundaryConfidence = 0.9,
        boundaryValidated = true,
        ownershipAmbiguous = false,
        surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE
    )

    private fun fullImageSentinel() = FusedCandidateRegion(
        candidateId = "full-image-sentinel",
        bounds = PixelBounds(0, 0, 1000, 2000),
        regionType = CandidateRegionType.FULL_IMAGE_SENTINEL,
        completeness = CandidateCompleteness.OCCLUDED,
        sources = setOf(RegionProposalSource.FULL_IMAGE_FALLBACK),
        boundaryOrigins = emptySet(),
        ocrSpanIds = emptySet(),
        foregroundRank = 0,
        boundaryConfidence = 0.0,
        boundaryValidated = false,
        ownershipAmbiguous = true
    )
}
