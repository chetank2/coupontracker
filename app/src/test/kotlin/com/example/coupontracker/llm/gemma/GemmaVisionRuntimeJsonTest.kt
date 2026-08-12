package com.example.coupontracker.llm.gemma

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaVisionRuntimeJsonTest {
    @Test
    fun `completion diagnostic recognizes complete object through quoted braces`() {
        assertTrue(
            GemmaVisionRuntime.hasCompleteJsonObject(
                "prefix {\"cards\":[],\"note\":\"ignore } here\"} suffix"
            )
        )
    }

    @Test
    fun `completion diagnostic identifies truncated layout response`() {
        assertFalse(
            GemmaVisionRuntime.hasCompleteJsonObject(
                "{\"layoutState\":\"MULTI_CARD\",\"cards\":[{\"bounds\":{\"x\":0.1"
            )
        )
    }
}
