package com.example.coupontracker.worker

import com.example.coupontracker.extraction.candidate.LayoutAdjudicationJsonParser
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

        assertTrue(prompt.contains("\"id\":\"R1234\""))
        assertTrue(prompt.contains("\"id\":\"R5678\""))
        assertFalse(prompt.contains("\"id\":\"ID\""))
        assertFalse(prompt.contains("\"r\":\"COUPON\""))
        assertTrue(prompt.contains("Never create IDs or return coordinates"))
        assertFalse(prompt.contains("\"role\":\"UNKNOWN\""))
        assertTrue(prompt.contains("r is a JSON boolean"))
        assertTrue(prompt.contains("An offer card can lead to details or redemption elsewhere"))
    }

    @Test
    fun singleMeasuredIdKeepsTheStrictContractInAShorterRequest() {
        val ids = listOf("R1234")
        for (hints in listOf(emptySet(), ids.toSet())) {
            val prompt = GemmaVisionPrompts.layoutAdjudication(ids, hints)
            assertTrue(prompt.length < if (hints.isEmpty()) 520 else 570)
            assertEquals(1, Regex("R1234").findAll(prompt).count())
            assertEquals(hints.isNotEmpty(), "Local OCR confirmed an offer" in prompt)
            assertTrue("""{"v":3,"p":[{"id":"R1234","r":ROLE,"c":"EDGES","f":FG,"m":MODAL}]}""" in prompt)
            for (term in listOf("Replace uppercase placeholders", "Require id,r,c,f,m", "Keep ID unchanged once",
                "r JSON boolean", "c independent edges, quote", "booleans even if false", "used elsewhere",
                "menus", "listings", "unrelated dialogs", "artwork/controls alone")) {
                assertTrue(term, term in prompt)
            }
            for (term in listOf("crop", "SCREEN", "true", "false", "null if unclear", "COMPLETE",
                "PARTIAL_TOP", "PARTIAL_BOTTOM", "OCCLUDED", "foreground", "modal", "No coordinates, text or prose")) {
                assertTrue(term, term in prompt)
            }
        }
        val parser = LayoutAdjudicationJsonParser()
        val valid = """{"v":3,"p":[{"id":"R1234","r":true,"c":"COMPLETE","f":false,"m":false}]}"""
        assertEquals("R1234", parser.parse(valid, ids.toSet()).proposals.single().proposalId)
        val invalid = listOf(
            valid.replace("R1234", "R2"),
            valid.replace("true", "1"),
            valid.replace("COMPLETE", "FULL"),
            valid.replace("\"id\"", "\"x\":0,\"id\"")
        )
        for (bad in invalid) {
            assertTrue(runCatching { parser.parse(bad, ids.toSet()) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
