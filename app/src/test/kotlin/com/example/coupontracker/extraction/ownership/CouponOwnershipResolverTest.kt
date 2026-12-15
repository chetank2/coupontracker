package com.example.coupontracker.extraction.ownership

import android.graphics.Rect
import com.example.coupontracker.extraction.layout.CardCompleteness
import com.example.coupontracker.extraction.layout.CouponCardRegion
import com.example.coupontracker.extraction.layout.CouponLayoutDetection
import com.example.coupontracker.extraction.layout.LayoutDetectionSource
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CouponOwnershipResolverTest {

    private val resolver = CouponOwnershipResolver()

    @Test
    fun `assigns OCR spans to detected coupon groups and leaves outside text unowned`() {
        val result = resolver.resolve(
            detection = CouponLayoutDetection(
                cards = listOf(
                    card(Rect(0, 100, 500, 500), confidence = 0.9f, sourceIndex = 0),
                    card(Rect(0, 600, 500, 1000), confidence = 0.8f, sourceIndex = 1)
                ),
                source = LayoutDetectionSource.VLM,
                confidence = 0.9f
            ),
            ocrSpans = listOf(
                span("LENSKART", 100, 180, 260, 220),
                span("Free Home Eye", 100, 250, 320, 290),
                span("BE 10X", 100, 680, 260, 720),
                span("NO CODE NEEDED", 100, 760, 360, 800),
                span("Wallet header", 700, 20, 920, 60)
            ),
            imageWidth = 1080,
            imageHeight = 2400
        )

        assertEquals(2, result.groups.size)
        assertEquals("layout_0_0", result.activeGroupId)
        assertEquals(listOf("LENSKART", "Free Home Eye"), result.groups[0].ocrSpans.map { it.text })
        assertEquals(listOf("BE 10X", "NO CODE NEEDED"), result.groups[1].ocrSpans.map { it.text })
        assertEquals(
            listOf("LENSKART", "BE 10X"),
            result.fieldCandidates.filter { it.field == CouponFieldType.STORE }.map { it.text }
        )
        assertEquals(
            listOf("NO CODE NEEDED"),
            result.fieldCandidates.filter { it.field == CouponFieldType.CODE }.map { it.text }
        )
        assertTrue(result.diagnostics.none { it == "no_layout_regions" })
    }

    @Test
    fun `no layout regions returns review-only ownership result`() {
        val result = resolver.resolve(
            detection = CouponLayoutDetection(
                cards = emptyList(),
                source = LayoutDetectionSource.FALLBACK,
                confidence = 0f
            ),
            ocrSpans = listOf(span("LENSKART", 100, 180, 260, 220)),
            imageWidth = 1080,
            imageHeight = 2400
        )

        assertTrue(result.groups.isEmpty())
        assertEquals(null, result.activeGroupId)
        assertEquals(listOf("LENSKART"), result.unownedSpans.map { it.text })
        assertTrue(result.diagnostics.contains("no_layout_regions"))
    }

    private fun card(bounds: Rect, confidence: Float, sourceIndex: Int): CouponCardRegion {
        return CouponCardRegion(
            bounds = bounds,
            completeness = CardCompleteness.COMPLETE,
            confidence = confidence,
            sourceIndex = sourceIndex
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
