package com.example.coupontracker.ui.review

import org.junit.Assert.assertEquals
import org.junit.Test

class UserCropScreenPresentationTest {
    @Test
    fun `crop boundary percentage is rounded and bounded for display`() {
        assertEquals(0, cropBoundaryPercentage(-0.2f))
        assertEquals(13, cropBoundaryPercentage(0.126f))
        assertEquals(100, cropBoundaryPercentage(1.2f))
    }
}
