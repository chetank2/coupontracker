package com.example.coupontracker.universal

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class UniversalCouponFactoryTest {
    private val factory = UniversalCouponFactory()

    @Test
    fun `full text fields are preserved but saved as unowned candidates`() {
        val fields = mapOf(
            FieldType.STORE_NAME to candidate("AJIO", 0.95f, ExtractionSource.CONTEXT_CLUES),
            FieldType.DESCRIPTION to candidate("Flat 50% off", 0.92f, ExtractionSource.PATTERN_MATCHING),
            FieldType.COUPON_CODE to candidate("SAVE50", 0.91f, ExtractionSource.PATTERN_MATCHING),
            FieldType.EXPIRY_DATE to candidate("31 Dec 2026", 0.88f, ExtractionSource.CONTEXT_CLUES)
        )

        val coupon = factory.buildCouponFromFields(
            extractedFields = fields,
            imageUri = "content://coupon/full-text",
            cleanedOcr = "AJIO\nFlat 50% off\nCode SAVE50\nExpires 31 Dec 2026",
            context = ExtractionContext(captureTimestamp = Date(0))
        )

        assertEquals("AJIO", coupon.storeName)
        assertEquals("Flat 50% off", coupon.description)
        assertEquals("SAVE50", coupon.redeemCode)
        assertNotNull(coupon.expiryDate)
        assertTrue(coupon.needsAttention)
        assertEquals("unowned_candidate", coupon.extractionStage)
        assertEquals(Coupon.ExtractionSource.OCR_FAST, coupon.extractionSource)
        assertEquals(Coupon.LayoutState.LOW_CONFIDENCE, coupon.layoutState)
        assertEquals(Coupon.CodeState.PRESENT, coupon.codeState)
        assertEquals(Coupon.ExpiryState.PRESENT, coupon.expiryState)
        assertEquals("{}", coupon.fieldTrustJson)

        val runPath = JSONObject(coupon.extractionRunPath.orEmpty())
        assertEquals("universal_full_text_candidate_review", runPath.getString("stage"))
        assertEquals("full_text_candidates_without_owned_surface", runPath.getString("reason"))
        assertEquals(4, runPath.getInt("candidateCount"))

        val evidence = JSONObject(coupon.debugVisionEvidence.orEmpty())
        assertEquals("unproven", evidence.getString("ownership"))
        assertEquals("universal_extraction", evidence.getString("source"))
        assertTrue(evidence.getJSONObject("fields").has("coupon_code"))
    }

    @Test
    fun `no code needed phrase becomes state not redeem code in unowned candidate`() {
        val fields = mapOf(
            FieldType.STORE_NAME to candidate("BE 10X", 0.9f, ExtractionSource.CONTEXT_CLUES),
            FieldType.DESCRIPTION to candidate("Free AI Webinar", 0.9f, ExtractionSource.PATTERN_MATCHING),
            FieldType.COUPON_CODE to candidate("NO_CODE_NEEDED", 0.9f, ExtractionSource.PATTERN_MATCHING)
        )

        val coupon = factory.buildCouponFromFields(
            extractedFields = fields,
            imageUri = "content://coupon/no-code",
            cleanedOcr = "BE 10X\nFree AI Webinar\nNO CODE NEEDED",
            context = ExtractionContext()
        )

        assertNull(coupon.redeemCode)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, coupon.codeState)
        assertTrue(coupon.needsAttention)
        assertEquals(Coupon.LayoutState.LOW_CONFIDENCE, coupon.layoutState)
    }

    @Test
    fun `review only fallback uses captured text metadata without generic visible description`() {
        val coupon = factory.createReviewOnlyCoupon("")

        assertEquals(Coupon.Defaults.UNKNOWN_STORE, coupon.storeName)
        assertEquals("Captured coupon text", coupon.description)
        assertNull(coupon.redeemCode)
        assertTrue(coupon.needsAttention)
        assertEquals(Coupon.LayoutState.LOW_CONFIDENCE, coupon.layoutState)
        assertEquals(Coupon.CodeState.UNKNOWN, coupon.codeState)
        assertEquals(Coupon.ExpiryState.UNKNOWN, coupon.expiryState)
        assertFalse(coupon.description.contains("review", ignoreCase = true))

        val runPath = JSONObject(coupon.extractionRunPath.orEmpty())
        assertEquals("universal_full_text_candidate_review", runPath.getString("stage"))
    }

    private fun candidate(
        text: String,
        confidence: Float,
        source: ExtractionSource
    ): ExtractionCandidate {
        return ExtractionCandidate(
            text = text,
            confidence = confidence,
            source = source,
            context = mapOf("source" to "test")
        )
    }
}
