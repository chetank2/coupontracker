package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateMeasuredRetryPolicyTest {
    @Test
    fun `clean fast owner skips refined pass`() {
        assertFalse(CandidateMeasuredRetryPolicy.shouldRunRefined(listOf(region(clean = true))))
    }

    @Test
    fun `unresolved fast geometry requests one refined pass`() {
        assertTrue(CandidateMeasuredRetryPolicy.shouldRunRefined(listOf(region(clean = false))))
    }

    private fun region(clean: Boolean) = FusedCandidateRegion(
        candidateId = "candidate",
        bounds = PixelBounds(10, 10, 90, 90),
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        sources = setOf(RegionProposalSource.VISUAL_SURFACE),
        boundaryOrigins = setOf(RegionProposalSource.VISUAL_SURFACE),
        ocrSpanIds = emptySet(),
        foregroundRank = 0,
        boundaryConfidence = 0.9,
        boundaryValidated = clean,
        ownershipAmbiguous = !clean,
        surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE
    )
}
