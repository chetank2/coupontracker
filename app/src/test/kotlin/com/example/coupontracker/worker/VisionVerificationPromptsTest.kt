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
        val prompt = GemmaVisionPrompts.CROP_FIELD_LABELS

        assertTrue(prompt.contains("Copy only IDs from ALIASES"))
        assertTrue(prompt.contains("Never output field text or prose"))
    }

    @Test
    fun `adjudication prompt enumerates exact proposal ids without placeholder ids`() {
        val prompt = GemmaVisionPrompts.layoutAdjudication(listOf("R1234", "R5678"))

        assertTrue(prompt.contains("2 rows"))
        assertTrue(prompt.contains("\"R1234\",\"R5678\""))
        assertTrue(prompt.contains("""{"v":4,"p":[[ID,ROLE,EDGES,FOREGROUND,MODAL]]}"""))
        assertFalse(prompt.contains("\"R1234\",true"))
        assertTrue(prompt.contains("SCREEN"))
        assertTrue(prompt.contains("No other IDs, text or coordinates"))
        assertTrue(prompt.contains("redeemed elsewhere"))
        assertTrue(GemmaVisionPrompts.layoutAdjudication(listOf("R1", "R2"), setOf("R2"))
            .contains("Local OCR found offers in R2."))
    }

    @Test
    fun `measured prompts stay smaller than v3 with and without local evidence`() {
        // UTF-8 lengths measured on the previous prompt with the same IDs.
        for ((count, plain, confirmed) in listOf(Triple(1, 800, 893), Triple(4, 953, 1055), Triple(12, 1364, 1493))) {
            val ids = (1..count).map { "R$it" }
            val prompt = GemmaVisionPrompts.layoutAdjudication(ids)
            val offers = GemmaVisionPrompts.layoutAdjudication(ids, ids.toSet())
            assertFalse(prompt.contains("Local OCR"))
            assertTrue(offers.contains("Local OCR found offers in all crops"))
            assertTrue(prompt.toByteArray().size < plain)
            assertTrue(offers.toByteArray().size < confirmed)
        }
    }
}
