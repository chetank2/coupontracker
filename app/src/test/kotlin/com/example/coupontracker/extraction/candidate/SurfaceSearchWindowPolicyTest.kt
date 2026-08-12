package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceSearchWindowPolicyTest {
    @Test
    fun `small same-column fragments merge only when a peer column proves a grid`() {
        val seeds = listOf(
            seed(40, 460, 460, 820),
            seed(570, 560, 990, 910),
            seed(45, 1010, 465, 1460),
            seed(640, 1110, 960, 1290),
            seed(675, 1340, 925, 1460)
        )

        val consolidated = SurfaceSearchWindowPolicy.consolidate(seeds, sourceHeight = 2400)

        assertEquals(4, consolidated.size)
        assertTrue(consolidated.any { it.bounds == PixelBounds(640, 1110, 960, 1460) })
    }

    @Test
    fun `peer gaps bound a card search to its own grid cell`() {
        val topLeft = seed(47, 468, 457, 827)
        val topRight = seed(568, 561, 991, 907)
        val bottomLeft = seed(48, 1013, 462, 1461)
        val window = SurfaceSearchWindowPolicy.window(
            seed = topLeft,
            peers = listOf(topLeft, topRight, bottomLeft),
            sourceWidth = 1080,
            sourceHeight = 2400
        )

        assertTrue(window.right in 500..550)
        assertTrue(window.bottom in 900..980)
        assertEquals(0, window.left)
        assertTrue(window.top in 400..430)
    }

    @Test
    fun `last observed grid row uses preceding row pitch instead of the remaining viewport`() {
        val topLeft = seed(47, 468, 457, 827)
        val topRight = seed(568, 561, 991, 907)
        val bottomLeft = seed(48, 1013, 462, 1461)
        val bottomRight = seed(640, 1110, 960, 1460)

        val window = SurfaceSearchWindowPolicy.window(
            seed = bottomLeft,
            peers = listOf(topLeft, topRight, bottomLeft, bottomRight),
            sourceWidth = 1080,
            sourceHeight = 2400
        )

        assertTrue(window.top in 940..980)
        assertTrue(window.bottom in 1480..1530)
    }

    @Test
    fun `stacked single-detail sections do not impersonate grid rows`() {
        val title = seed(30, 500, 1030, 900)
        val details = seed(40, 1000, 1020, 1450)

        val window = SurfaceSearchWindowPolicy.window(
            seed = details,
            peers = listOf(title, details),
            sourceWidth = 1080,
            sourceHeight = 2400
        )

        assertEquals(2400, window.bottom)
    }

    @Test
    fun `single isolated seed retains the full search window`() {
        val only = seed(100, 300, 900, 1200)

        assertEquals(
            PixelBounds(0, 0, 1000, 2000),
            SurfaceSearchWindowPolicy.window(only, listOf(only), 1000, 2000)
        )
    }

    @Test
    fun `repeated measured grid infers only non-owning viewport partials`() {
        val proposals = listOf(
            surface("top-left", 46, 420, 510, 960),
            surface("top-right", 566, 420, 1030, 960),
            surface("bottom-left", 46, 960, 510, 1500),
            surface("bottom-right", 566, 960, 1030, 1500)
        )

        val partials = PartialSurfaceContinuityPolicy.infer(proposals, 2400)

        assertEquals(4, partials.size)
        assertEquals(2, partials.count { it.completeness == CandidateCompleteness.PARTIAL_TOP })
        assertEquals(2, partials.count { it.completeness == CandidateCompleteness.PARTIAL_BOTTOM })
        assertTrue(partials.none { it.boundarySupported })
        assertTrue(partials.all { it.source == RegionProposalSource.LIST_GRID })
        assertTrue(partials.any { it.bounds == PixelBounds(46, 0, 510, 420) })
        assertTrue(partials.any { it.bounds == PixelBounds(566, 2040, 1030, 2400) })
    }

    @Test
    fun `single measured row cannot manufacture partial zones`() {
        val proposals = listOf(
            surface("left", 46, 420, 510, 960),
            surface("right", 566, 420, 1030, 960)
        )

        assertTrue(PartialSurfaceContinuityPolicy.infer(proposals, 2400).isEmpty())
    }

    private fun seed(left: Int, top: Int, right: Int, bottom: Int) =
        SurfaceSearchSeed(PixelBounds(left, top, right, bottom), emptySet())

    private fun surface(id: String, left: Int, top: Int, right: Int, bottom: Int) =
        RegionProposal(
            proposalId = id,
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = PixelBounds(left, top, right, bottom),
            regionType = CandidateRegionType.CARD,
            completeness = CandidateCompleteness.COMPLETE,
            confidence = 0.8,
            boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
            boundarySupported = true
        )
}
