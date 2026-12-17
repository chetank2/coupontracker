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
    fun layoutRequestUsesValidNeutralJsonWithAndWithoutOfferHints() {
        val first = """{"id":"R1","r":null,"c":"OCCLUDED","f":false,"m":false}"""
        val second = """{"id":"R2","r":null,"c":"OCCLUDED","f":false,"m":false}"""
        val hint = "Local OCR confirmed an offer in R1. Use that text evidence when small print is hard to read. "
        fun original(rows: String, evidence: String = "") =
            """Return JSON only. Classify each ID. Update the values in {"v":3,"p":[$rows]}. """ +
                "Inspect each crop. Use SCREEN for clipping and foreground. " +
                "r is a JSON boolean: true for discounts, cashback, vouchers or special-price rewards. " +
                "Use false for menus, unrelated dialogs, ordinary listings or artwork/controls alone. " +
                "An offer card can lead to details or redemption elsewhere. " +
                "Use JSON null only for unclear roles. " + evidence +
                "Set c to a quoted string based only on visible edges: COMPLETE, PARTIAL_TOP, PARTIAL_BOTTOM or OCCLUDED. " +
                "f and m are booleans for foreground and modal. " +
                "Keep each ID once. Never create IDs or return coordinates, text, or prose."

        val one = listOf("R1")
        val both = listOf("R1", "R2")
        for (ids in listOf(emptySet(), setOf("R1"))) {
            val prompt = GemmaVisionPrompts.layoutAdjudication(one, ids)
            val shape = prompt.substringAfter("Update the values in ").substringBefore(". Inspect")
            assertEquals("""{"v":3,"p":[{"id":"R1","r":null,"c":"","f":false,"m":false}]}""", shape)
            assertTrue(prompt.contains("OCCLUDED only if another object covers the card"))
            assertTrue(prompt.contains("PARTIAL_TOP or PARTIAL_BOTTOM for clipping"))
            assertEquals(ids.isNotEmpty(), prompt.contains(hint))
            assertTrue(runCatching { LayoutAdjudicationJsonParser().parse(shape, one.toSet()) }.isFailure)
        }
        assertEquals(original("$first,$second"), GemmaVisionPrompts.layoutAdjudication(both))
        assertEquals(original("$first,$second", hint), GemmaVisionPrompts.layoutAdjudication(both, setOf("R1")))
    }

    @Test
    fun singleMeasuredIdStillRequiresAValidResponse() {
        val ids = listOf("R1234")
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
