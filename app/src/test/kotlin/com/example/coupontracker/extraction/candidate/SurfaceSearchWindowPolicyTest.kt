package com.example.coupontracker.extraction.candidate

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
        assertEquals(0, window.top)
    }

    @Test
    fun `last observed grid row leaves the viewport available for direct edge measurement`() {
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
        assertEquals(2400, window.bottom)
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
    fun `structural cores keep the complete peer gap searchable without crossing a neighbor core`() {
        val topLeft = structuralSeed(
            padded = PixelBounds(8, 322, 272, 586),
            core = PixelBounds(40, 354, 240, 554)
        )
        val topRight = structuralSeed(
            padded = PixelBounds(268, 322, 532, 586),
            core = PixelBounds(300, 354, 500, 554)
        )
        val bottomLeft = structuralSeed(
            padded = PixelBounds(8, 654, 272, 918),
            core = PixelBounds(40, 686, 240, 886)
        )
        val bottomRight = structuralSeed(
            padded = PixelBounds(268, 654, 532, 918),
            core = PixelBounds(300, 686, 500, 886)
        )
        val peers = listOf(topLeft, topRight, bottomLeft, bottomRight)

        assertEquals(
            PixelBounds(0, 0, 300, 686),
            SurfaceSearchWindowPolicy.window(topLeft, peers, 540, 1200)
        )
        assertEquals(
            PixelBounds(0, 554, 300, 1200),
            SurfaceSearchWindowPolicy.window(bottomLeft, peers, 540, 1200)
        )
    }

    @Test
    fun `structural topology is invariant to OCR seed padding`() {
        val cores = listOf(
            PixelBounds(40, 354, 240, 554),
            PixelBounds(300, 354, 500, 554),
            PixelBounds(40, 686, 240, 886),
            PixelBounds(300, 686, 500, 886)
        )
        val narrow = cores.map { core ->
            structuralSeed(
                padded = PixelBounds(core.left - 8, core.top - 8, core.right + 8, core.bottom + 8),
                core = core
            )
        }
        val wide = cores.map { core ->
            structuralSeed(
                padded = PixelBounds(core.left - 32, core.top - 32, core.right + 32, core.bottom + 32),
                core = core
            )
        }

        assertEquals(
            SurfaceSearchWindowPolicy.window(narrow[2], narrow, 540, 1200),
            SurfaceSearchWindowPolicy.window(wide[2], wide, 540, 1200)
        )
    }

    private fun seed(left: Int, top: Int, right: Int, bottom: Int) =
        SurfaceSearchSeed(PixelBounds(left, top, right, bottom), emptySet())

    private fun structuralSeed(padded: PixelBounds, core: PixelBounds) =
        SurfaceSearchSeed(padded, emptySet(), requiredEnvelope = core)

}
