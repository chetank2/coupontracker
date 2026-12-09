package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeedRelativeBoundarySelectorTest {
    @Test
    fun `nearest enclosing boundary wins over stronger distant viewport edge`() {
        val selected = SeedRelativeBoundarySelector.select(
            seed = PixelBounds(21, 881, 252, 1090),
            candidates = mapOf(
                SurfaceSide.LEFT to listOf(boundary(20, 30.0)),
                SurfaceSide.TOP to listOf(boundary(819, 28.0)),
                SurfaceSide.RIGHT to listOf(boundary(261, 31.0)),
                SurfaceSide.BOTTOM to listOf(
                    boundary(1092, 35.0),
                    boundary(1188, 255.0)
                )
            ),
            qualifies = { true }
        )

        assertEquals(PixelBounds(20, 819, 261, 1092), selected?.bounds)
    }

    @Test
    fun `selector works symmetrically in every outward direction`() {
        val selected = SeedRelativeBoundarySelector.select(
            seed = PixelBounds(100, 100, 200, 200),
            candidates = mapOf(
                SurfaceSide.LEFT to listOf(boundary(80, 20.0), boundary(40, 80.0)),
                SurfaceSide.TOP to listOf(boundary(70, 20.0), boundary(20, 80.0)),
                SurfaceSide.RIGHT to listOf(boundary(220, 20.0), boundary(280, 80.0)),
                SurfaceSide.BOTTOM to listOf(boundary(230, 20.0), boundary(290, 80.0))
            ),
            qualifies = { true }
        )

        assertEquals(PixelBounds(80, 70, 220, 230), selected?.bounds)
    }

    @Test
    fun `non qualifying near rectangle falls through to next enclosing rectangle`() {
        val selected = SeedRelativeBoundarySelector.select(
            seed = PixelBounds(100, 100, 200, 200),
            candidates = mapOf(
                SurfaceSide.LEFT to listOf(boundary(80, 30.0)),
                SurfaceSide.TOP to listOf(boundary(70, 30.0)),
                SurfaceSide.RIGHT to listOf(boundary(220, 30.0)),
                SurfaceSide.BOTTOM to listOf(boundary(230, 30.0), boundary(280, 70.0))
            ),
            qualifies = { it.bottom == 280 }
        )

        assertEquals(280, selected?.bounds?.bottom)
    }

    @Test
    fun `missing direct side cannot become complete geometry`() {
        val selected = SeedRelativeBoundarySelector.select(
            seed = PixelBounds(100, 100, 200, 200),
            candidates = mapOf(
                SurfaceSide.LEFT to listOf(boundary(80, 30.0)),
                SurfaceSide.TOP to listOf(boundary(70, 30.0)),
                SurfaceSide.RIGHT to listOf(boundary(220, 30.0))
            ),
            qualifies = { true }
        )

        assertNull(selected)
    }

    @Test
    fun `structural reference selects own left and right rails across a peer gutter`() {
        val reference = PixelBounds(40, 354, 240, 554)
        val selected = SeedRelativeBoundarySelector.select(
            seed = PixelBounds(8, 322, 272, 586),
            candidates = mapOf(
                SurfaceSide.LEFT to listOf(boundary(24, 65.0, inward = true)),
                SurfaceSide.TOP to listOf(boundary(274, 60.0)),
                SurfaceSide.RIGHT to listOf(
                    boundary(282, 66.0),
                    boundary(257, 64.0, inward = true)
                ),
                SurfaceSide.BOTTOM to listOf(boundary(582, 60.0, inward = true))
            ),
            qualifies = { it.contains(reference) },
            rankingReference = reference
        )

        assertEquals(PixelBounds(24, 274, 257, 582), selected?.bounds)
    }

    @Test
    fun `structural reference selects own top and bottom rails across a row gutter`() {
        val reference = PixelBounds(40, 686, 240, 886)
        val selected = SeedRelativeBoundarySelector.select(
            seed = PixelBounds(8, 654, 272, 918),
            candidates = mapOf(
                SurfaceSide.LEFT to listOf(boundary(24, 65.0, inward = true)),
                SurfaceSide.TOP to listOf(boundary(606, 55.0), boundary(650, 70.0)),
                SurfaceSide.RIGHT to listOf(boundary(257, 64.0, inward = true)),
                SurfaceSide.BOTTOM to listOf(
                    boundary(1180, 80.0),
                    boundary(915, 57.0, inward = true)
                )
            ),
            qualifies = { it.contains(reference) && it.top != 650 },
            rankingReference = reference
        )

        assertEquals(PixelBounds(24, 606, 257, 915), selected?.bounds)
    }

    @Test
    fun `structural ranking remains invariant to OCR padding`() {
        val reference = PixelBounds(40, 354, 240, 554)
        val candidates = mapOf(
            SurfaceSide.LEFT to listOf(boundary(24, 65.0, inward = true)),
            SurfaceSide.TOP to listOf(boundary(274, 60.0, inward = true)),
            SurfaceSide.RIGHT to listOf(
                boundary(257, 64.0, inward = true),
                boundary(282, 66.0)
            ),
            SurfaceSide.BOTTOM to listOf(boundary(582, 60.0, inward = true))
        )
        val narrow = SeedRelativeBoundarySelector.select(
            PixelBounds(24, 340, 256, 568), candidates,
            qualifies = { it.contains(reference) }, rankingReference = reference
        )
        val wide = SeedRelativeBoundarySelector.select(
            PixelBounds(8, 322, 272, 586), candidates,
            qualifies = { it.contains(reference) }, rankingReference = reference
        )

        assertEquals(narrow?.bounds, wide?.bounds)
        assertEquals(PixelBounds(24, 274, 257, 582), wide?.bounds)
    }

    @Test
    fun `default ranking keeps null envelope seed proximity behavior`() {
        val selected = SeedRelativeBoundarySelector.select(
            seed = PixelBounds(8, 322, 272, 586),
            candidates = mapOf(
                SurfaceSide.LEFT to listOf(boundary(24, 65.0, inward = true)),
                SurfaceSide.TOP to listOf(boundary(274, 60.0)),
                SurfaceSide.RIGHT to listOf(
                    boundary(282, 66.0),
                    boundary(257, 64.0, inward = true)
                ),
                SurfaceSide.BOTTOM to listOf(boundary(582, 60.0, inward = true))
            ),
            qualifies = { true }
        )

        assertEquals(PixelBounds(24, 274, 282, 582), selected?.bounds)
    }

    private fun boundary(position: Int, strength: Double, inward: Boolean = false) =
        BoundaryPositionCandidate(position, strength, inward)
}
