package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MeasuredReviewGridProposerTest {
    @Test fun onlyClosedTilesWithContainedCaptionsReachAdjudication() {
        val bitmap = Bitmap.createBitmap(520, 680, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(-1)
        val spans = mutableListOf<OcrTextSpan>()
        fun measure() = MeasuredReviewGridProposer.measure(ProposalContext(
            "s", 0, bitmap, spans, emptyList(), null, contentViewport = PixelBounds(0, 0, 520, 680)))
        try {
            for (x in listOf(20, 212, 404)) for (y in listOf(70, 378)) {
                bitmap.paintBox(x, y, minOf(162, 520 - x), 224, 0xff272727.toInt())
                spans += OcrTextSpan("Store", Rect(x + 6, y + 128, x + 93, y + 153), 1f)
                spans += OcrTextSpan("Save 10%", Rect(x + 6, y + 163, x + 100, y + 188), 1f)
            }
            val tiles = measure()
            assertEquals(4, tiles.size)
            assertTrue(tiles.all { it.ownershipAmbiguous && it.bounds.right < 404 })
            spans += OcrTextSpan("crossing", Rect(151, 179, 242, 195), 1f)
            assertEquals(2, measure().size)
            spans.clear()
            assertTrue(measure().isEmpty())
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun redemptionPanelNeedsIndependentDateAndUnbrokenClosure() {
        val image = Bitmap.createBitmap(400, 720, Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(0xff161616.toInt())
            image.paintBox(20, 90, 360, 300, -1)
            image.paintBox(45, 210, 310, 60, 0xff666666.toInt())
            image.paintBox(45, 294, 310, 60, 0xff555555.toInt())
            image.paintBox(20, 410, 360, 180, -1)
            val spans = listOf(
                OcrTextSpan("Save 20% today", Rect(40, 115, 300, 143), 1f),
                OcrTextSpan("Code: ABC123 Copy", Rect(60, 221, 335, 248), 1f),
                OcrTextSpan("Buy now", Rect(152, 309, 241, 334), 1f),
                OcrTextSpan("Expires 12 May 2028", Rect(66, 431, 321, 467), 1f)
            )
            fun measure(lines: List<OcrTextSpan>) = MeasuredReviewGridProposer.measure(
                ProposalContext("s", 0, image, lines, emptyList(), null, contentViewport = PixelBounds(0, 0, 400, 720)))
            assertEquals(PixelBounds(20, 90, 380, 590), measure(spans).single().bounds)
            assertTrue(measure(spans.dropLast(1)).isEmpty())
            assertTrue(measure(spans + OcrTextSpan("Redeem now", Rect(40, 640, 300, 660), 1f)).isEmpty())
            assertTrue(measure(spans + OcrTextSpan("Next offer", Rect(60, 392, 240, 405), 1f)).isEmpty())
            image.paintBox(20, 90, 360, 320, -1)
            assertTrue(measure(spans).isEmpty())
        } finally {
            image.recycle()
        }
    }

}
