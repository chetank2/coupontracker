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

        assertTrue(prompt.contains("exactly numeric keys x,y,w,h"))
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
        assertTrue(prompt.contains("never return visible text, store, offer, code, or expiry"))
        assertTrue(prompt.contains("never use an array"))
        assertTrue(prompt.contains("never use 0..1000"))
        assertTrue(prompt.contains("never repeat or duplicate a box"))
        assertTrue(prompt.contains("Do not return the whole screenshot"))
        assertTrue(prompt.contains("more than 12 surfaces"))
        assertTrue(prompt.length < 900)
    }

    @Test
    fun `field label prompt keeps exact text authority with OCR`() {
        val prompt = GemmaVisionPrompts.FIELD_LABELS

        assertTrue(prompt.contains("OCR owns exact text"))
        assertTrue(prompt.contains("Do not return final store, offer, code, or expiry text"))
        assertTrue(prompt.contains("sv,dv,cv,ev"))
        assertTrue(prompt.contains("Do not invent text"))
    }

    @Test
    fun `adjudication prompt enumerates exact proposal ids without placeholder ids`() {
        val prompt = GemmaVisionPrompts.layoutAdjudication(listOf("R1234", "R5678"))

        assertTrue(prompt.contains("Required IDs: R1234,R5678"))
        assertFalse(prompt.contains("\"id\":\"ID\""))
        assertTrue(prompt.contains("Never create IDs or return coordinates"))
        assertFalse(prompt.contains("\"role\":\"UNKNOWN\""))
        assertTrue(prompt.contains("nested control is NON_COUPON"))
        assertTrue(prompt.contains("Prefer the enclosing complete region"))
    }
}
