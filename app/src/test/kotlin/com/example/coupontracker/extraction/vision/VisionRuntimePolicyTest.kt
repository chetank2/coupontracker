package com.example.coupontracker.extraction.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionRuntimePolicyTest {
    @Test
    fun `layout request allows measured device variance and remains bounded`() {
        val policy = VisionRuntimePolicy.default()

        assertEquals(150_000L, policy.layoutResponseTimeoutMs)
        assertEquals(155_000L, policy.layoutDetectorTimeoutMs)
        assertTrue(policy.layoutDetectorTimeoutMs > policy.layoutResponseTimeoutMs)
    }
}
