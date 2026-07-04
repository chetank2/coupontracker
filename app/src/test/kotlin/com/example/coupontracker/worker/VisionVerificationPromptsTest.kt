package com.example.coupontracker.worker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionVerificationPromptsTest {
    @Test
    fun `layout prompt does not include fake normalized example bounds`() {
        val prompt = VisionVerificationPrompts.layout()

        assertTrue(prompt.contains("measured x,y,w,h"))
        assertTrue(prompt.contains("not copied examples"))
        assertFalse(prompt.contains("\"x\":0.08"))
        assertFalse(prompt.contains("\"y\":0.32"))
        assertFalse(prompt.contains("\"w\":0.84"))
        assertFalse(prompt.contains("\"h\":0.40"))
    }
}
