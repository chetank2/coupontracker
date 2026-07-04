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

    @Test
    fun `proves centered dark foreground surface with owned text`() {
        val bitmap = modalBitmap(
            background = Color.rgb(238, 238, 238),
            surface = Color.rgb(42, 42, 48)
        )

        val proof = detector.detectForegroundSurface(
            source = bitmap,
            spans = modalSpans()
        )

        assertNotNull(proof)
        requireNotNull(proof)
        assertTrue(proof.proven)
        assertTrue(proof.reason.contains("dark_foreground_surface"))
    }

    @Test
    fun `proves centered colored foreground surface with owned text`() {
        val bitmap = modalBitmap(
            background = Color.rgb(244, 244, 244),
            surface = Color.rgb(52, 122, 210)
        )

        val proof = detector.detectForegroundSurface(
            source = bitmap,
            spans = modalSpans()
        )

        assertNotNull(proof)
        requireNotNull(proof)
        assertTrue(proof.proven)
        assertTrue(proof.reason.contains("colored_foreground_surface"))
    }

    @Test
    fun `proves lower bottom sheet foreground surface with owned text`() {
        val bitmap = bottomSheetBitmap()

        val proof = detector.detectForegroundSurface(
            source = bitmap,
            spans = listOf(
                span("IXIGO", 180, 1040, 360, 1090),
                span("Up to 30% Off", 180, 1130, 560, 1180),
                span("SWGG224CYNU9SPA", 180, 1220, 720, 1270)
            )
        )

        assertNotNull(proof)
        requireNotNull(proof)
        assertTrue(proof.proven)
        assertTrue(proof.reason.contains("bottom_sheet"))
    }

    private fun modalBitmap(
        background: Int = Color.rgb(54, 54, 54),
        surface: Int = Color.rgb(248, 248, 248)
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, 1600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(background)
        canvas.drawRect(
            Rect(320, 600, 800, 1020),
            Paint().apply { color = surface }
        )
        return bitmap
    }

    private fun modalSpans(): List<OcrTextSpan> {
        return listOf(
            span("BE 10X", 340, 640, 520, 690),
            span("Free AI Webinar", 340, 720, 720, 770),
            span("NO CODE NEEDED", 340, 800, 760, 850)
        )
    }

    private fun bottomSheetBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, 1600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(40, 40, 40))
        canvas.drawRect(
            Rect(120, 900, 960, 1580),
            Paint().apply { color = Color.rgb(250, 250, 250) }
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
