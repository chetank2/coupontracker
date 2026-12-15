package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateLayoutSentinelPolicyTest {
    @Test
    fun `near full Gemma geometry is classified as non owning sentinel area`() {
        val engineBounds = PixelBounds(0, 0, 990, 1_980)

        assertTrue(engineBounds.isNearFullImage(1_000, 2_000))
        assertFalse(PixelBounds(100, 200, 900, 1_200).isNearFullImage(1_000, 2_000))
    }
}
