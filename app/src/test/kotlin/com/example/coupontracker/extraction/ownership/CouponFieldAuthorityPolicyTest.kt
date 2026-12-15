package com.example.coupontracker.extraction.ownership

import com.example.coupontracker.data.model.Coupon
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CouponFieldAuthorityPolicyTest {
    private val policy = CouponFieldAuthorityPolicy()

    @Test
    fun `multi coupon review cannot mutate fields from full image OCR`() {
        val coupon = coupon(
            extractionSource = "MULTI_COUPON_IMPORT_REVIEW",
            extractionStage = "MULTI_COUPON_IMPORT_REVIEW",
            layoutState = Coupon.LayoutState.LOW_CONFIDENCE
        )

        assertFalse(policy.canMutateFromFullImageOcr(coupon))
    }

    @Test
    fun `multi card layout requires owned crop before field mutation`() {
        val coupon = coupon(layoutState = Coupon.LayoutState.MULTI_CARD)

        assertFalse(policy.canMutateFromFullImageOcr(coupon))
    }

    @Test
    fun `prior ownership proof does not authorize later full image OCR mutation`() {
        val coupon = coupon(
            extractionSource = "MULTI_COUPON_IMPORT_REVIEW",
            extractionStage = "MULTI_COUPON_IMPORT_REVIEW",
            evidence = """
                {
                  "ownershipProof": {
                    "source": "VLM_LAYOUT",
                    "groupType": "CARD",
                    "confidence": 0.95,
                    "ambiguous": false
                  }
                }
            """.trimIndent()
        )

        assertFalse(policy.canMutateFromFullImageOcr(coupon))
    }

    @Test
    fun `ordinary single coupon OCR remains eligible`() {
        assertTrue(policy.canMutateFromFullImageOcr(coupon()))
    }

    private fun coupon(
        extractionSource: String? = Coupon.ExtractionSource.OCR_FAST,
        extractionStage: String? = null,
        layoutState: String = Coupon.LayoutState.LOW_CONFIDENCE,
        evidence: String? = null
    ): Coupon {
        return Coupon(
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Review pending",
            redeemCode = null,
            imageUri = null,
            extractionSource = extractionSource,
            extractionStage = extractionStage,
            layoutState = layoutState,
            debugVisionEvidence = evidence
        )
    }
}
