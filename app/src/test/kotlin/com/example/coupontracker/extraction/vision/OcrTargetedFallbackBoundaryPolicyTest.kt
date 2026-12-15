package com.example.coupontracker.extraction.vision

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.ownership.CouponGroupType
import com.example.coupontracker.extraction.ownership.CouponOwnershipGroup
import com.example.coupontracker.extraction.ownership.CouponOwnershipSignal
import com.example.coupontracker.ocr.OcrTextSpan
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTargetedFallbackBoundaryPolicyTest {

    private val policy = OcrTargetedFallbackBoundaryPolicy()

    @Test
    fun `proves foreground modal when one store offer code action cluster is present`() {
        val ambiguity = policy.evaluate(
            cropSpans = listOf(
                span("LENSKART", top = 20),
                span("Free Home Eye", top = 70),
                span("LENSKART", top = 120),
                span("Book Now", top = 170)
            ),
            anchorSpans = listOf(span("LENSKART", top = 20)),
            coupon = coupon(storeName = "LENSKART", redeemCode = "LENSKART")
        )

        assertFalse(ambiguity.ambiguous)
        assertTrue(ambiguity.boundaryProof?.proven == true)
        assertEquals("ocr_modal_cluster", ambiguity.boundaryProof?.source)
    }

    @Test
    fun `keeps mixed code crop review-only without boundary proof`() {
        val ambiguity = policy.evaluate(
            cropSpans = listOf(
                span("LENSKART", top = 20),
                span("SAVE10", top = 70),
                span("FLY200", top = 300)
            ),
            anchorSpans = listOf(span("LENSKART", top = 20), span("SAVE10", top = 70)),
            coupon = coupon(storeName = "LENSKART", redeemCode = "SAVE10")
        )

        assertTrue(ambiguity.ambiguous)
        assertTrue(ambiguity.reasons.contains("multiple_code_like_tokens"))
        assertTrue(ambiguity.reasons.contains("competing_code_like_token"))
        assertEquals(null, ambiguity.boundaryProof)
    }

    @Test
    fun `proves no-code ownership group only when ownership is confident`() {
        val trusted = policy.evaluateNoCodeOwnershipGroup(group())
        val lowConfidence = policy.evaluateNoCodeOwnershipGroup(group(ownershipConfidence = 0.49f))

        assertFalse(trusted.ambiguous)
        assertTrue(trusted.boundaryProof?.proven == true)
        assertEquals("ocr_no_code_ownership_group", trusted.boundaryProof?.source)

        assertTrue(lowConfidence.ambiguous)
        assertFalse(lowConfidence.boundaryProof?.proven == true)
        assertTrue(lowConfidence.reasons.contains("low_ownership_confidence"))
    }

    @Test
    fun `builds merge evidence with boundary proof fields`() {
        val evidence = policy.buildEvidence(
            layoutFailureEvidence = null,
            ambiguity = policy.evaluateNoCodeOwnershipGroup(group()),
            rect = Rect(10, 20, 110, 220)
        )
        val fallback = JSONObject(evidence).getJSONObject("ocrTargetedFallback")

        assertFalse(fallback.getBoolean("ambiguous"))
        assertTrue(fallback.getBoolean("singleCardBoundaryProven"))
        assertEquals("ocr_no_code_ownership_group", fallback.getString("boundaryProofSource"))
        assertNotNull(fallback.getJSONObject("pixelCrop"))
    }

    private fun coupon(storeName: String, redeemCode: String?): Coupon {
        return Coupon(
            storeName = storeName,
            description = "Free Home Eye",
            redeemCode = redeemCode,
            imageUri = null
        )
    }

    private fun group(ownershipConfidence: Float = 0.82f): CouponOwnershipGroup {
        return CouponOwnershipGroup(
            groupId = "group_1",
            bounds = Rect(10, 20, 110, 220),
            ocrSpans = listOf(
                span("LENSKART", top = 20),
                span("Free Home Eye", top = 70),
                span("NO CODE NEEDED", top = 120),
                span("Book Now", top = 170)
            ),
            groupType = CouponGroupType.MODAL,
            signal = CouponOwnershipSignal.OCR_NO_CODE_CLUSTER,
            couponLikeScore = 42,
            ownershipConfidence = ownershipConfidence,
            proofReason = "store_offer_no_code_action_group"
        )
    }

    private fun span(text: String, top: Int): OcrTextSpan {
        return OcrTextSpan(
            text = text,
            boundingBox = Rect(10, top, 200, top + 20),
            confidence = 0.95f
        )
    }
}
