package com.example.coupontracker.ui.viewmodel

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.coupontracker.extraction.capture.isFallbackOrFullImageRegion
import com.example.coupontracker.ml.HybridCouponDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BatchScannerViewModelFallbackTest {

    @Test
    fun `fallback detector region is not safe for clean extraction`() {
        val bitmap = bitmap(width = 1000, height = 2000)
        val region = region(
            boundingBox = Rect(0, 0, 1000, 2000),
            source = HybridCouponDetector.DetectionSource.FALLBACK
        )

        assertTrue(isFallbackOrFullImageRegion(bitmap, region))
    }

    @Test
    fun `full image non fallback region is not safe for clean extraction`() {
        val bitmap = bitmap(width = 1000, height = 2000)
        val region = region(
            boundingBox = Rect(0, 0, 1000, 2000),
            source = HybridCouponDetector.DetectionSource.OCR_ANCHOR_ONLY
        )

        assertTrue(isFallbackOrFullImageRegion(bitmap, region))
    }

    @Test
    fun `near full image region is rejected even when detector source is not fallback`() {
        val bitmap = bitmap(width = 1000, height = 2000)
        val region = region(
            boundingBox = Rect(10, 20, 970, 1930),
            source = HybridCouponDetector.DetectionSource.OCR_ANCHOR_ONLY
        )

        assertTrue(isFallbackOrFullImageRegion(bitmap, region))

    }

    @Test
    fun `real cropped region remains safe for per region extraction`() {
        val bitmap = bitmap(width = 1000, height = 2000)
        val region = region(
            boundingBox = Rect(80, 120, 900, 900),
            source = HybridCouponDetector.DetectionSource.OCR_ANCHOR_ONLY
        )

        assertFalse(isFallbackOrFullImageRegion(bitmap, region))
    }

    @Test
    fun `blank ocr cropped region is not safe for clean extraction`() {
        val bitmap = bitmap(width = 1000, height = 2000)
        val region = region(
            boundingBox = Rect(80, 120, 900, 900),
            source = HybridCouponDetector.DetectionSource.OCR_ANCHOR_ONLY,
            ocrText = "   "
        )

        assertTrue(isFallbackOrFullImageRegion(bitmap, region))
    }

    private fun bitmap(width: Int, height: Int): Bitmap {
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    }

    private fun region(
        boundingBox: Rect,
        source: HybridCouponDetector.DetectionSource,
        ocrText: String = "coupon text"
    ): HybridCouponDetector.CouponRegion {
        return HybridCouponDetector.CouponRegion(
            boundingBox = boundingBox,
            ocrText = ocrText,
            confidence = 0.5f,
            source = source
        )
    }
}
