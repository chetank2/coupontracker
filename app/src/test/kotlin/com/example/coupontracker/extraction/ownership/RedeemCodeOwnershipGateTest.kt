package com.example.coupontracker.extraction.ownership

import com.example.coupontracker.data.model.Coupon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RedeemCodeOwnershipGateTest {
    private val gate = RedeemCodeOwnershipGate()

    @Test
    fun `clears redeem code from mixed full-screen OCR without ownership proof`() {
        val unsafe = coupon(
            redeemCode = "CREDBASS",
            rawOcrText = """
                code: CREDBASS
                Zepto Cafe
                code: CAFE50
                EXPIRES IN 13 DAYS
            """.trimIndent()
        )

        val sanitized = gate.sanitizeForPersistence(unsafe)

        assertNull(sanitized.redeemCode)
        assertNull(sanitized.primaryRedeemCode)
        assertNull(sanitized.redeemCodes)
        assertEquals(Coupon.CodeState.UNKNOWN, sanitized.codeState)
        assertEquals(true, sanitized.needsAttention)
    }

    @Test
    fun `keeps single OCR code when there is no competing code candidate`() {
        val safe = coupon(
            redeemCode = "CAFE50",
            rawOcrText = """
                Zepto Cafe
                code: CAFE50
                EXPIRES IN 13 DAYS
            """.trimIndent()
        )

        val sanitized = gate.sanitizeForPersistence(safe)

        assertEquals("CAFE50", sanitized.redeemCode)
        assertEquals(Coupon.CodeState.PRESENT, sanitized.codeState)
    }

    @Test
    fun `keeps mixed OCR code when ownership proof is trusted`() {
        val safe = coupon(
            redeemCode = "CAFE50",
            rawOcrText = """
                code: CREDBASS
                Zepto Cafe
                code: CAFE50
            """.trimIndent(),
            extractionRunPath = CouponSaveEligibilityPolicy.PRE_SAVE_GEMMA_LAYOUT_RUN_PATH
        )

        val sanitized = gate.sanitizeForPersistence(safe)

        assertEquals("CAFE50", sanitized.redeemCode)
        assertEquals(Coupon.CodeState.PRESENT, sanitized.codeState)
    }

    @Test
    fun `clears mixed OCR code when evidence contains only a detector crop region`() {
        val unsafe = coupon(
            redeemCode = "CAFE50",
            rawOcrText = """
                code: CREDBASS
                Zepto Cafe
                code: CAFE50
            """.trimIndent(),
            debugVisionEvidence = """
                {
                  "stage": "detected_crop_region",
                  "detectedRegion": {
                    "source": "DETECTOR_REGION",
                    "groupType": "CARD",
                    "confidence": 0.91,
                    "detectionStatus": "COMPLETE"
                  }
                }
            """.trimIndent()
        )

        val sanitized = gate.sanitizeForPersistence(unsafe)

        assertNull(sanitized.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, sanitized.codeState)
    }

    @Test
    fun `review-only multi coupon incoming clears existing code during merge`() {
        val review = coupon(
            redeemCode = null,
            extractionStage = "MULTI_COUPON_IMPORT_REVIEW",
            extractionSource = "MULTI_COUPON_IMPORT_REVIEW"
        )

        assertEquals(true, gate.shouldClearExistingRedeemCode(review))
    }

    private fun coupon(
        redeemCode: String?,
        rawOcrText: String? = null,
        extractionRunPath: String? = null,
        extractionStage: String? = null,
        extractionSource: String? = null,
        debugVisionEvidence: String? = null
    ): Coupon {
        return Coupon(
            storeName = "Zepto",
            description = "you won flat 50 off",
            redeemCode = redeemCode,
            imageUri = null,
            rawOcrText = rawOcrText,
            extractionRunPath = extractionRunPath,
            extractionStage = extractionStage,
            extractionSource = extractionSource,
            debugVisionEvidence = debugVisionEvidence,
            codeState = if (redeemCode == null) Coupon.CodeState.UNKNOWN else Coupon.CodeState.PRESENT
        )
    }
}
