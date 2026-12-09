package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatedRowBoundaryAgreementPolicyTest {
    @Test
    fun `row peer creates bounded window but never supplies corrected bounds`() {
        val left = proposal("left", PixelBounds(40, 160, 470, 620), PixelBounds(90, 180, 420, 560))
        val right = proposal("right", PixelBounds(530, 100, 960, 660), PixelBounds(580, 180, 910, 560))

        val window = RepeatedRowBoundaryAgreementPolicy.windowFor(
            left, listOf(left, right), 1000, 2000
        )

        assertNotNull(window)
        assertTrue(requireNotNull(window).contains(left.requiredEnvelope!!))
        assertFalse(window == right.bounds)
    }

    @Test
    fun `fresh full closure is required and next row partial stays unmeasured`() {
        val left = proposal("left", PixelBounds(40, 160, 470, 620), PixelBounds(90, 180, 420, 560))
        val right = proposal("right", PixelBounds(530, 100, 960, 660), PixelBounds(580, 180, 910, 560))
        val partial = proposal(
            "next",
            PixelBounds(40, 1700, 470, 2000),
            PixelBounds(90, 1760, 420, 1980)
        ).copy(completeness = CandidateCompleteness.PARTIAL_BOTTOM)
        val window = requireNotNull(
            RepeatedRowBoundaryAgreementPolicy.windowFor(left, listOf(partial, right, left), 1000, 2000)
        )
        val corrected = MeasuredSurfaceBoundary(
            PixelBounds(35, 95, 475, 675),
            0.9,
            FullSurfaceClosure.FULL_SURFACE
        )
        val rectangleOnly = corrected.copy(closure = FullSurfaceClosure.RECTANGLE_ONLY)

        assertTrue(
            RepeatedRowBoundaryAgreementPolicy.accepts(
                left, listOf(left, right, partial), window, corrected
            )
        )
        assertFalse(
            RepeatedRowBoundaryAgreementPolicy.accepts(
                left, listOf(left, right, partial), window, rectangleOnly
            )
        )
        assertNull(
            RepeatedRowBoundaryAgreementPolicy.windowFor(
                partial,
                listOf(left, right, partial),
                1000,
                2000
            )
        )
        assertEquals(
            window,
            RepeatedRowBoundaryAgreementPolicy.windowFor(left, listOf(right, left, partial), 1000, 2000)
        )
    }

    @Test
    fun `missing candidate evidence cannot use peer geometry`() {
        val target = proposal("target", PixelBounds(40, 100, 470, 650), PixelBounds(90, 180, 420, 560))
            .copy(ocrSpanIds = emptySet())
        val peer = proposal("peer", PixelBounds(530, 100, 960, 650), PixelBounds(580, 180, 910, 560))

        assertNull(RepeatedRowBoundaryAgreementPolicy.windowFor(target, listOf(target, peer), 1000, 2000))
    }

    @Test
    fun `aligned measured peers do not trigger another measurement`() {
        val left = proposal("left", PixelBounds(40, 100, 470, 650), PixelBounds(90, 180, 420, 560))
        val right = proposal("right", PixelBounds(530, 102, 960, 652), PixelBounds(580, 180, 910, 560))

        assertNull(
            RepeatedRowBoundaryAgreementPolicy.windowFor(
                left,
                listOf(left, right),
                1000,
                2000
            )
        )
    }

    @Test
    fun `fresh full closure still inset from peer is rejected and invalidated`() {
        val target = proposal(
            "target",
            PixelBounds(46, 366, 496, 786),
            PixelBounds(90, 390, 420, 750)
        )
        val peer = proposal(
            "peer",
            PixelBounds(566, 276, 1016, 833),
            PixelBounds(600, 390, 950, 750)
        )
        val proposals = listOf(target, peer)
        val window = requireNotNull(
            RepeatedRowBoundaryAgreementPolicy.windowFor(target, proposals, 1080, 2400)
        )
        val stillInset = MeasuredSurfaceBoundary(
            PixelBounds(56, 371, 504, 791),
            0.92,
            FullSurfaceClosure.FULL_SURFACE
        )
        val correctedOuter = MeasuredSurfaceBoundary(
            PixelBounds(46, 276, 504, 833),
            0.92,
            FullSurfaceClosure.FULL_SURFACE
        )

        assertFalse(
            RepeatedRowBoundaryAgreementPolicy.accepts(
                target, proposals, window, stillInset
            )
        )
        val invalidated = RepeatedRowBoundaryAgreementPolicy.invalidate(target)
        assertFalse(invalidated.boundarySupported)
        assertEquals(CandidateCompleteness.OCCLUDED, invalidated.completeness)
        assertEquals(CouponSurfaceComposition.UNRESOLVED, invalidated.surfaceComposition)
        assertTrue(
            RepeatedRowBoundaryAgreementPolicy.accepts(
                target, proposals, window, correctedOuter
            )
        )
    }

    private fun proposal(id: String, bounds: PixelBounds, envelope: PixelBounds) = RegionProposal(
        proposalId = id,
        source = RegionProposalSource.VISUAL_SURFACE,
        bounds = bounds,
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        confidence = 0.8,
        ocrSpanIds = setOf("ocr-$id"),
        boundarySupported = true,
        directMeasurement = DirectGeometryMeasurement(
            RegionProposalSource.VISUAL_SURFACE,
            bounds,
            "TEST",
            FullSurfaceClosure.FULL_SURFACE
        ),
        requiredEnvelope = envelope
    )
}
