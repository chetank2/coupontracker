package com.example.coupontracker.runtime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppProcessPolicyTest {
    @Test
    fun `only dedicated Gemma process skips normal startup`() {
        assertTrue(AppProcessPolicy.isGemmaProcess("com.example.coupontracker:gemma"))
        assertFalse(AppProcessPolicy.isGemmaProcess("com.example.coupontracker"))
        assertFalse(AppProcessPolicy.isGemmaProcess(null))
    }
}
