package com.example.coupontracker.worker

import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import org.junit.Assert.assertEquals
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

    @Test
    fun `worker prompts delegate to canonical Gemma prompt source`() {
        assertEquals(GemmaVisionPrompts.LAYOUT, VisionVerificationPrompts.layout())
        assertEquals(GemmaVisionPrompts.FIELD_LABELS, VisionVerificationPrompts.fieldLabels())
        assertEquals(GemmaVisionPrompts.VERIFICATION, VisionVerificationPrompts.verification())
    }

    @Test
    fun `layout prompt keeps Gemma limited to ownership and bounds`() {
        val prompt = GemmaVisionPrompts.LAYOUT

        assertTrue(prompt.contains("Layout only"))
        assertTrue(prompt.contains("Do not return store, offer, code, or expiry"))
        assertTrue(prompt.contains("Never return zero-size bounds"))
        assertTrue(prompt.contains("LOW_CONFIDENCE with cards:[]"))
    }

    @Test
    fun `field label prompt keeps exact text authority with OCR`() {
        val prompt = GemmaVisionPrompts.FIELD_LABELS

        assertTrue(prompt.contains("OCR owns exact text"))
        assertTrue(prompt.contains("Do not return final store, offer, code, or expiry text"))
        assertTrue(prompt.contains("sv,dv,cv,ev"))
        assertTrue(prompt.contains("Do not invent text"))
    }
}
