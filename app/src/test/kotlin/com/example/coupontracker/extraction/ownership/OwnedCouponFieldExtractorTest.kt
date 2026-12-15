package com.example.coupontracker.extraction.ownership

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OwnedCouponFieldExtractorTest {

    private val extractor = OwnedCouponFieldExtractor()

    @Test
    fun `extracts active no-code fields from owned group`() {
        val result = extractor.extract(
            group = group(
                spans = listOf(
                    span("LENSKART", 315, 880, 765, 930),
                    span("Free Home Eye", 330, 975, 750, 1025),
                    span("NO CODE NEEDED", 325, 1085, 760, 1135),
                    span("Book Now", 430, 1210, 650, 1260)
                )
            ),
            fallbackText = null
        )

        assertEquals("LENSKART", result?.activeCard?.storeName)
        assertEquals("Free Home Eye", result?.activeCard?.description)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, result?.activeCard?.codeState)
        assertNull(result?.activeCard?.redeemCode)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, result?.activeCard?.expiryState)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, result?.activeCard?.layoutState)
        assertTrue(result?.rawEvidence.orEmpty().contains("owned_ocr_field_extraction"))
    }

    @Test
    fun `extracts exact code and owned expiry through shared field candidates`() {
        val result = extractor.extract(
            group = group(
                spans = listOf(
                    span("IXIGO", 315, 880, 765, 930),
                    span("Up to 30% Off", 330, 975, 750, 1025),
                    span("Code SWGG224CYNU9SPA", 325, 1085, 820, 1135),
                    span("Expires in 2 days", 330, 1170, 760, 1220),
                    span("Book Now", 430, 1280, 650, 1330)
                )
            ),
            fallbackText = null
        )

        assertEquals("IXIGO", result?.activeCard?.storeName)
        assertEquals("Up to 30% Off", result?.activeCard?.description)
        assertEquals("SWGG224CYNU9SPA", result?.activeCard?.redeemCode)
        assertEquals(Coupon.CodeState.PRESENT, result?.activeCard?.codeState)
        assertEquals("Expires in 2 days", result?.activeCard?.expiryText)
        assertEquals(Coupon.ExpiryState.PRESENT, result?.activeCard?.expiryState)
    }

    @Test
    fun `rejects ambiguous ownership group`() {
        val result = extractor.extract(
            group = group(
                ambiguous = true,
                ownershipConfidence = 0.49f,
                spans = listOf(
                    span("LENSKART", 315, 880, 765, 930),
                    span("Free Home Eye", 330, 975, 750, 1025),
                    span("NO CODE NEEDED", 325, 1085, 760, 1135),
                    span("Book Now", 430, 1210, 650, 1260)
                )
            ),
            fallbackText = null
        )

        assertNull(result)
    }

    private fun group(
        spans: List<OcrTextSpan>,
        ambiguous: Boolean = false,
        ownershipConfidence: Float = 0.82f
    ): CouponOwnershipGroup {
        return CouponOwnershipGroup(
            groupId = "group_1",
            bounds = Rect(250, 820, 830, 1320),
            ocrSpans = spans,
            groupType = CouponGroupType.MODAL,
            signal = CouponOwnershipSignal.OCR_NO_CODE_CLUSTER,
            couponLikeScore = 42,
            ownershipConfidence = ownershipConfidence,
            proofReason = "store_offer_no_code_action_group",
            ambiguous = ambiguous
        )
    }

    private fun span(text: String, left: Int, top: Int, right: Int, bottom: Int): OcrTextSpan {
        return OcrTextSpan(
            text = text,
            boundingBox = Rect(left, top, right, bottom),
            confidence = 0.95f
        )
    }
}
