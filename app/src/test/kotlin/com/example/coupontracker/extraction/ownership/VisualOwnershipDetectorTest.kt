package com.example.coupontracker.extraction.ownership

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VisualOwnershipDetectorTest {
    private val detector = VisualOwnershipDetector()

    @Test
    fun `proves centered bright foreground surface with owned text`() {
        val bitmap = modalBitmap()

        val proof = detector.detectForegroundSurface(
            source = bitmap,
            spans = listOf(
                span("BE 10X", 340, 640, 520, 690),
                span("Free AI Webinar", 340, 720, 720, 770),
                span("NO CODE NEEDED", 340, 800, 760, 850)
            )
        )

        assertNotNull(proof)
        requireNotNull(proof)
        assertTrue(proof.proven)
        assertEquals(CouponOwnershipSignal.DETECTOR_REGION, proof.source)
        assertEquals(CouponGroupType.MODAL, proof.groupType)
        assertEquals(3, proof.containedSpanCount)
        assertTrue(proof.bounds.left in 300..340)
        assertTrue(proof.bounds.top in 580..640)
        assertTrue(proof.bounds.right in 760..820)
        assertTrue(proof.bounds.bottom in 980..1040)
    }

    @Test
    fun `rejects bright foreground surface without enough owned text`() {
        val bitmap = modalBitmap()

        val proof = detector.detectForegroundSurface(
            source = bitmap,
            spans = listOf(span("BE 10X", 340, 640, 520, 690))
        )

        assertNull(proof)
    }

    private fun modalBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, 1600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(54, 54, 54))
        canvas.drawRect(
            Rect(320, 600, 800, 1020),
            Paint().apply { color = Color.rgb(248, 248, 248) }
        )
        return bitmap
    }

    private fun span(text: String, left: Int, top: Int, right: Int, bottom: Int): OcrTextSpan {
        return OcrTextSpan(
            text = text,
            boundingBox = Rect(left, top, right, bottom),
            confidence = 0.95f
        )
    }
}
