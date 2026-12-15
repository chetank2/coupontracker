package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.ocr.BoxedOcrResult
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateCropOcrQualityPolicyTest {
    @Test
    fun `confusable code disagreement remains review without character substitution`() {
        val primary = snapshot("Code: GIFTI5", 0.94f)
        val alternate = snapshot("Code: GIFT15", 0.96f)

        val decision = CandidateCropOcrQualityPolicy.reconcile(primary, alternate)

        assertNull(decision.exactCode)
        assertFalse(decision.codeSupported)
        assertEquals(CandidateCropOcrQualityPolicy.AMBIGUOUS_CODE, decision.reviewReason)
        assertEquals(setOf("GIFTI5", "GIFT15"), decision.proposals.mapNotNull { it.value }.toSet())
        assertTrue(decision.proposals.all { it.status == "REJECTED" })
    }

    @Test
    fun `same engine repeat cannot support an OCR owned confusable code`() {
        val primary = snapshot("Coupon code: WIN10", 0.78f)
        val alternate = snapshot("Coupon code: WIN10", 0.97f)

        val decision = CandidateCropOcrQualityPolicy.reconcile(primary, alternate)

        assertNull(decision.exactCode)
        assertFalse(decision.codeSupported)
        assertEquals(CandidateCropOcrQualityPolicy.NON_INDEPENDENT_CONSENSUS, decision.reviewReason)
    }

    @Test
    fun `independent exact consensus may support an OCR owned confusable code`() {
        val primary = snapshot("Coupon code: WIN10", 0.78f)
        val alternate = snapshot("Coupon code: WIN10", 0.97f)

        val decision = CandidateCropOcrQualityPolicy.reconcile(
            primary,
            alternate,
            independentEvidence = true
        )

        assertEquals("WIN10", decision.exactCode)
        assertTrue(decision.codeSupported)
        assertNull(decision.reviewReason)
        assertTrue(decision.proposals.all {
            it.reason == "EXACT_VALUE_SUPPORTED_BY_TWO_PASS_CONSENSUS"
        })
    }

    @Test
    fun `focused word corroborates a missing page read but cannot override a conflicting page read`() {
        val primary = snapshot("Use code- MISSEDYOU", 0.79f)
        val missing = snapshot("Flat 300 off", 0.92f)
        val conflicting = snapshot("Use code- MISSEDY0U", 0.92f)

        assertEquals("MISSEDYOU", CandidateCropOcrQualityPolicy.reconcile(
            primary, missing, independentEvidence = true, focusedCode = "MISSEDYOU"
        ).exactCode)
        assertFalse(CandidateCropOcrQualityPolicy.reconcile(
            primary, conflicting, independentEvidence = true, focusedCode = "MISSEDYOU"
        ).codeSupported)
        assertFalse(CandidateCropOcrQualityPolicy.reconcile(
            primary, missing, independentEvidence = true, focusedCode = "MISSEDYOU EXTRA"
        ).codeSupported)
    }

    @Test
    fun `isolated border bar is excluded but adjacent punctuation is preserved`() {
        val isolated = OcrTextSpan("|", Rect(0, 5, 4, 18), 0.51f)
        val store = OcrTextSpan("Example Store", Rect(40, 35, 190, 58), 0.96f)
        val punctuation = OcrTextSpan("Save | Share", Rect(40, 70, 180, 94), 0.94f)

        val snapshot = CandidateCropOcrQualityPolicy.snapshot(
            spans = listOf(isolated, store, punctuation),
            cropWidth = 300,
            cropHeight = 160
        )

        assertEquals(listOf(isolated), snapshot.excludedNoise)
        assertFalse(snapshot.text.lines().any { it.trim() == "|" })
        assertTrue(snapshot.text.contains("Save | Share"))
    }

    @Test
    fun `crop OCR retains neighboring offer words and deduplicates the shared word box`() {
        val flat = OcrTextSpan("Flat", Rect(12, 20, 42, 40), 0.75f)
        val amount = OcrTextSpan("Rs.550", Rect(45, 20, 112, 40), 0.81f)
        val off = OcrTextSpan("Off", Rect(115, 20, 140, 40), 0.9f)
        val secondaryAmount = amount.copy(boundingBox = Rect(45, 19, 112, 41), confidence = 0.97f)
        val merged = CandidateCropOcrQualityPolicy.cropSpans(
            BoxedOcrResult("", emptyList(), "MLKIT+TESSERACT").copy(
                sourceSpans = mapOf("MLKIT" to listOf(flat, amount), "TESSERACT" to listOf(secondaryAmount, off))
            )
        )
        assertEquals("Flat Rs.550 Off", CandidateCropOcrQualityPolicy.snapshot(merged, 200, 100).text)
    }

    @Test
    fun `focused exact code can resolve a spatially truncated page read`() {
        fun code(value: String, right: Int, top: Int = 30) = CandidateCropOcrQualityPolicy.snapshot(
            listOf(
                OcrTextSpan("Code:", Rect(5, top, 35, top + 25), 0.96f),
                OcrTextSpan(value, Rect(40, top, right, top + 25), 0.79f)
            ), 300, 180
        )
        val full = code("FREESHIP604", 190)
        val truncated = code("FREESHIP", 135)
        val result = CandidateCropOcrQualityPolicy.reconcile(
            full, truncated, independentEvidence = true, focusedCode = "FREESHIP604"
        )
        assertEquals("FREESHIP604", result.exactCode)
        assertTrue(result.proposals.any { it.value == "FREESHIP" && it.reason == "TRUNCATED_PAGE_READ" })
        val groupedPrefix = snapshot("Code: FREESHIP", 0.83f)
        assertEquals("FREESHIP604", CandidateCropOcrQualityPolicy.reconcile(
            full, groupedPrefix, independentEvidence = true, focusedCode = "FREESHIP604"
        ).exactCode)
        assertFalse(CandidateCropOcrQualityPolicy.reconcile(
            full, groupedPrefix, independentEvidence = true, focusedCode = "FREESHIP605"
        ).codeSupported)
        assertFalse(CandidateCropOcrQualityPolicy.reconcile(
            full, code("FREESHIP", 135, top = 110), independentEvidence = true, focusedCode = "FREESHIP604"
        ).codeSupported)
    }

    private fun snapshot(codeLine: String, confidence: Float): CandidateCropOcrSnapshot =
        CandidateCropOcrQualityPolicy.snapshot(
            spans = listOf(OcrTextSpan(codeLine, Rect(20, 30, 240, 60), confidence)),
            cropWidth = 300,
            cropHeight = 120
        )
}
