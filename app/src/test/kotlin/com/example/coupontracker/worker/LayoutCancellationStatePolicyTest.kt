package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LayoutCancellationStatePolicyTest {
    @Test
    fun `cancelled layout becomes visible review work without completing coupon processing`() {
        val result = LayoutCancellationStatePolicy.apply(
            CouponProcessingSession(
                sessionId = "session",
                sourceType = "GALLERY",
                status = "AWAITING_LAYOUT",
                pipelineVersion = "candidate-v2",
                configuredMode = "AUTHORITATIVE_REVIEW_ONLY",
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
                rolloutMode = "AUTHORITATIVE_REVIEW_ONLY",
                totalItems = 1
            ),
            now = 42L
        )

        assertEquals("REVIEW_REQUIRED", result.status)
        assertEquals("LAYOUT_CANCELLED", result.failureCode)
        assertEquals("LAYOUT_CANCELLED", result.lastCompletedStage)
        assertEquals(1, result.processedItems)
        assertNull(result.completedAt)
    }
}
