package com.example.coupontracker.llm.gemma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaVisionRemoteExceptionTest {
    @Test
    fun `typed generation failure survives remote transport without response content`() {
        val local = GemmaVisionGenerationException(
            code = GemmaVisionGenerationFailureCode.OUTPUT_LIMIT,
            requestKind = GemmaVisionRequestKind.ROUGH_LAYOUT,
            promptTokens = 210,
            outputTokens = 433,
            maxOutputTokens = 432
        )

        val remote = gemmaRemoteFailure(local.javaClass.name, local.message.orEmpty())

        assertTrue(remote is GemmaVisionGenerationException)
        val typed = remote as GemmaVisionGenerationException
        assertEquals(GemmaVisionGenerationFailureCode.OUTPUT_LIMIT, typed.code)
        assertEquals(GemmaVisionGenerationFailureOutcome.MALFORMED, typed.outcome)
        assertEquals(210, typed.promptTokens)
        assertEquals(433, typed.outputTokens)
        assertEquals(432, typed.maxOutputTokens)
        assertTrue(!typed.message.orEmpty().contains("coupon", ignoreCase = true))
    }
}
