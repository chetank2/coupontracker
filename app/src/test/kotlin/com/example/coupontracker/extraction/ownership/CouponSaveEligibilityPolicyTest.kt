package com.example.coupontracker.extraction.ownership

import com.example.coupontracker.data.model.Coupon
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CouponSaveEligibilityPolicyTest {
    private val policy = CouponSaveEligibilityPolicy()

    @Test
    fun `accepts typed ownership proof evidence`() {
        val coupon = coupon(
            evidence = """
                {
                  "stage": "presave_gemma_layout_ownership",
                  "ownershipProof": {
                    "source": "DETECTOR_REGION",
                    "groupType": "MODAL",
                    "confidence": 0.75,
                    "ambiguous": false
                  }
                }
            """.trimIndent()
        )

        assertTrue(policy.hasCaptureOwnershipProof(coupon))
    }

    @Test
    fun `rejects ambiguous typed ownership proof evidence`() {
        val coupon = coupon(
            evidence = """
                {
                  "ownershipProof": {
                    "source": "DETECTOR_REGION",
                    "groupType": "MODAL",
                    "confidence": 0.95,
                    "ambiguous": true
                  }
                }
            """.trimIndent()
        )

        assertFalse(policy.hasCaptureOwnershipProof(coupon))
    }

    @Test
    fun `accepts legacy owned OCR run path during migration`() {
        val coupon = coupon(runPath = "owned_ocr_candidate_capture")

        assertTrue(policy.hasCaptureOwnershipProof(coupon))
    }

    @Test
    fun `rejects detected crop region evidence without ownership proof`() {
        val coupon = coupon(
            evidence = """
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

        assertFalse(policy.hasCaptureOwnershipProof(coupon))
    }

    @Test
    fun `rejects plain full image OCR without ownership evidence`() {
        val coupon = coupon(runPath = "ocr_first_full_image")

        assertFalse(policy.hasCaptureOwnershipProof(coupon))
    }

    private fun coupon(runPath: String? = null, evidence: String? = null): Coupon {
        return Coupon(
            storeName = "Store",
            description = "Offer",
            redeemCode = null,
            imageUri = null,
            extractionRunPath = runPath,
            debugVisionEvidence = evidence
        )
    }
}
