package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GridMerchantCaptionPolicyTest {
    private val left = PixelBounds(20, 40, 220, 240)
    private val right = PixelBounds(240, 40, 440, 240)
    private val nextLeft = PixelBounds(20, 290, 220, 490)
    private val viewport = PixelBounds(0, 0, 460, 520)

    @Test
    fun `aligned captions stay with their own tile and retain exact OCR spans`() {
        val spans = listOf(
            span("OAK", 28, 250), span("STUDIO", 70, 250), span("Cedar", 248, 251),
            span("Artwork", 28, 176), span("Next", 28, 302)
        )
        val captions = GridMerchantCaptionPolicy.locate(setOf(left, right, nextLeft), spans, viewport)

        assertEquals(setOf(left, right), captions.keys)
        assertEquals("OAK STUDIO", GridMerchantCaptionPolicy.merchantLine(
            spans, captions.getValue(left)
        )?.text)
        assertEquals(listOf(0, 1), GridMerchantCaptionPolicy.merchantLine(
            spans, captions.getValue(left)
        )?.spanIndexes)
        assertTrue(captions.getValue(left).bottom < nextLeft.top)
    }

    @Test
    fun `unpaired captions and gutters with multiple lines abstain`() {
        val caption = span("Cedar", 248, 251)
        val tiles = setOf(left, right, nextLeft)
        assertTrue(GridMerchantCaptionPolicy.locate(tiles, listOf(caption), viewport).isEmpty())
        assertTrue(GridMerchantCaptionPolicy.locate(
            tiles, listOf(caption, span("Oak", 28, 244), span("Studio", 28, 266)), viewport
        ).isEmpty())
    }

    private fun span(text: String, left: Int, top: Int) =
        OcrTextSpan(text, Rect(left, top, left + 36, top + 10), 0.95f)
}
