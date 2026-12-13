package com.example.coupontracker.ui.details

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CouponCleanupPresentationTest {
    @Test
    fun `legacy or missing provenance has no model attribution`() {
        listOf(null, "", "Qwen offer cleaner", "Qwen2.5", "unknown").forEach {
            assertNull(cleanupAttribution(it))
        }
    }

    @Test
    fun `known verification sources keep their attribution`() {
        assertEquals("Gemma Vision", cleanupAttribution("Gemma Vision"))
        assertEquals("OCR rules", cleanupAttribution("OCR rules"))
    }

    @Test
    fun `old cleaner errors no longer offer setup`() {
        assertEquals(
            "Some fields could not be checked.",
            "QWEN model is not installed. Set it up in Settings.".asCustomerMessage()
        )
        assertEquals("Image unavailable", "Image unavailable".asCustomerMessage())
    }
}
