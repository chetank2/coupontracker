package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateFieldOwnershipPolicyTest {
    @Test
    fun `expiry after prior coupon action row is not owned`() {
        val decision = CandidateFieldOwnershipPolicy.evaluate(
            spans = spans(
                "Flat 10% off" to 10,
                "Store" to 30,
                "code: 563X9XFYDUR604GD" to 50,
                "Details Redeem now" to 70,
                "EXPIRES IN 243 DAYS" to 90
            ),
            anchorValues = listOf("Store", "Flat 10% off"),
            code = "563X9XFYDUR604GD",
            expiryPresent = true
        )

        assertFalse(decision.expiryOwned)
        assertEquals("EXPIRY_CROSSES_ACTION_BOUNDARY", decision.reason)
    }

    @Test
    fun `expiry before action row remains owned`() {
        val decision = CandidateFieldOwnershipPolicy.evaluate(
            spans = spans(
                "Store" to 10,
                "Save 20 percent" to 30,
                "code: Case1Code" to 50,
                "Valid until 31-12-2026" to 70,
                "Redeem now" to 90
            ),
            anchorValues = listOf("Store", "Save 20 percent"),
            code = "Case1Code",
            expiryPresent = true
        )

        assertTrue(decision.expiryOwned)
        assertEquals(null, decision.reason)
    }

    @Test
    fun `copy control beside code does not end candidate ownership`() {
        val decision = CandidateFieldOwnershipPolicy.evaluate(
            spans = spans(
                "Kapiva" to 10,
                "Get up to 40 percent off" to 30,
                "Code: KAPW1M3LAfAhSe COPY" to 50,
                "BUY NOW" to 70,
                "Expires on 31 May 2025" to 90
            ),
            anchorValues = listOf("Kapiva", "Get up to 40 percent off"),
            code = "KAPW1M3LAfAhSe",
            expiryPresent = true
        )

        assertTrue(decision.codeOwned)
        assertTrue(decision.expiryOwned)
        assertEquals(null, decision.reason)
    }

    @Test
    fun `repeated store anchor after details does not hide valid earlier ownership`() {
        val decision = CandidateFieldOwnershipPolicy.evaluate(
            spans = spans(
                "Free Gold Membership" to 10,
                "on Lenskart Website" to 30,
                "Code: AFFLPHG-UFPJ-TDOAB COPY" to 50,
                "AVAIL NOW" to 70,
                "Expires on 31 May, 2025" to 90,
                "Offer Details" to 110,
                "About Lenskart" to 130
            ),
            anchorValues = listOf("Lenskart", "Free Gold Membership"),
            code = "AFFLPHG-UFPJ-TDOAB",
            expiryPresent = true
        )

        assertTrue(decision.codeOwned)
        assertTrue(decision.expiryOwned)
        assertEquals(null, decision.reason)
    }

    @Test
    fun `candidate without expiry does not require expiry ownership`() {
        val decision = CandidateFieldOwnershipPolicy.evaluate(
            spans = emptyList(),
            anchorValues = emptyList(),
            code = null,
            expiryPresent = false
        )

        assertTrue(decision.expiryOwned)
    }

    @Test
    fun `code after prior coupon action row is not owned`() {
        val decision = CandidateFieldOwnershipPolicy.evaluate(
            spans = spans(
                "Store" to 10,
                "Save 20 percent" to 30,
                "Redeem now" to 50,
                "code: NEXTCARD1" to 70
            ),
            anchorValues = listOf("Store", "Save 20 percent"),
            code = "NEXTCARD1",
            expiryPresent = false
        )

        assertFalse(decision.codeOwned)
        assertEquals("CODE_CROSSES_ACTION_BOUNDARY", decision.reason)
    }

    @Test
    fun `exact fields from different spatial coupon bundles are rejected`() {
        val decision = CandidateFieldOwnershipPolicy.evaluate(
            spans = listOf(
                OcrTextSpan("First Store", Rect(10, 20, 280, 40), 0.95f),
                OcrTextSpan("Save 20% today", Rect(10, 50, 280, 70), 0.95f),
                OcrTextSpan("No code needed", Rect(10, 80, 280, 100), 0.95f),
                OcrTextSpan("Second Store", Rect(10, 350, 280, 370), 0.95f),
                OcrTextSpan("Free delivery offer", Rect(10, 380, 280, 400), 0.95f),
                OcrTextSpan("Code: SECOND22", Rect(10, 410, 280, 430), 0.95f),
                OcrTextSpan("Valid until 31-12-2027", Rect(10, 440, 280, 460), 0.95f)
            ),
            anchorValues = listOf("First Store", "Save 20% today"),
            code = "SECOND22",
            expiryPresent = true
        )

        assertFalse(decision.codeOwned)
        assertFalse(decision.expiryOwned)
        assertEquals("CODE_DIFFERENT_COUPON_BUNDLE", decision.reason)
    }

    @Test
    fun `store and offer from different coupon bundles are rejected`() {
        val decision = CandidateFieldOwnershipPolicy.evaluate(
            spans = listOf(
                OcrTextSpan("First Store", Rect(10, 20, 280, 40), 0.95f),
                OcrTextSpan("Save 20% today", Rect(10, 50, 280, 70), 0.95f),
                OcrTextSpan("Code: FIRST20", Rect(10, 80, 280, 100), 0.95f),
                OcrTextSpan("Second Store", Rect(10, 350, 280, 370), 0.95f),
                OcrTextSpan("Free delivery offer", Rect(10, 380, 280, 400), 0.95f),
                OcrTextSpan("Code: SECOND22", Rect(10, 410, 280, 430), 0.95f)
            ),
            anchorValues = listOf("First Store", "Free delivery offer"),
            code = null,
            expiryPresent = false
        )

        assertFalse(decision.primaryFieldsOwned)
        assertEquals("PRIMARY_FIELDS_DIFFERENT_COUPON_BUNDLE", decision.reason)
    }

    @Test fun compactExpiryNeedsIsolatedGridAndSameSection() {
        fun owned(grid: Boolean, vararg rows: Pair<String, Int>) = CandidateFieldOwnershipPolicy.evaluate(
            spans(*rows), listOf("Store"), null, true, reviewDayBadge = grid
        ).expiryOwned
        assertTrue(owned(true, "8 4d" to 10, "Store" to 30))
        assertFalse(owned(false, "8 4d" to 10, "Store" to 30))
        assertFalse(owned(true, "Store" to 10, "4d" to 30))
        assertFalse(owned(true, "4d" to 10, "Redeem now" to 30, "Store" to 50))
        assertFalse(owned(true, "4d" to 10, "Store" to 30, "5d" to 50))
    }

    private fun spans(vararg rows: Pair<String, Int>): List<OcrTextSpan> = rows.map { (text, top) ->
        OcrTextSpan(text, Rect(10, top, 300, top + 12), 0.95f)
    }
}
