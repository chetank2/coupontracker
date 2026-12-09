package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasuredRefinementContainmentPolicyTest {
    private val parent = PixelBounds(100, 200, 500, 700)

    @Test
    fun `contained tightening is accepted`() {
        assertTrue(
            MeasuredRefinementContainmentPolicy.accepts(
                parent, PixelBounds(110, 210, 490, 690)
            )
        )
    }

    @Test
    fun `any expansion outside parent is rejected by default`() {
        assertFalse(
            MeasuredRefinementContainmentPolicy.accepts(
                parent, PixelBounds(99, 200, 500, 700)
            )
        )
        assertFalse(
            MeasuredRefinementContainmentPolicy.accepts(
                parent, PixelBounds(100, 200, 501, 700)
            )
        )
    }

    @Test
    fun `explicit bounded halo is the only permitted expansion`() {
        val refined = PixelBounds(98, 198, 502, 702)
        assertTrue(MeasuredRefinementContainmentPolicy.accepts(parent, refined, allowedHaloPx = 2))
        assertFalse(MeasuredRefinementContainmentPolicy.accepts(parent, refined, allowedHaloPx = 1))
    }
}
