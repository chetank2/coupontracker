package com.example.coupontracker.ui.viewmodel

import android.graphics.Bitmap
import android.graphics.RectF
import com.example.coupontracker.domain.usecase.SaveScannedCouponUseCase
import com.example.coupontracker.extraction.capture.DetectedCropCouponBuilder
import com.example.coupontracker.extraction.capture.DetectedCropFieldExtractor
import com.example.coupontracker.ml.CouponInstance
import com.example.coupontracker.ml.CouponStatus
import com.example.coupontracker.util.AnalyticsTracker
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ScannerMultiCouponBatchCoordinatorTest {
    private val coordinator = ScannerMultiCouponBatchCoordinator(
        detectedCropFieldExtractor = mockk<DetectedCropFieldExtractor>(),
        detectedCropCouponBuilder = DetectedCropCouponBuilder(),
        saveScannedCouponUseCase = mockk<SaveScannedCouponUseCase>(),
        analyticsTracker = mockk<AnalyticsTracker>(relaxed = true),
        persistCouponCrop = { null },
        releaseCouponInstance = {},
        setUiState = {}
    )

    @Test
    fun `manual override replaces matching selected coupon`() {
        val original = couponInstance("selected", confidence = 0.4f)
        val override = couponInstance("selected", confidence = 0.95f)
        val untouched = couponInstance("other", confidence = 0.7f)

        coordinator.setManualOverrideForTest(override)

        val adjusted = coordinator.getManualAdjustedInstances(
            instances = listOf(original, untouched),
            includeManualExtras = false
        )

        assertEquals(2, adjusted.size)
        assertSame(override, adjusted[0])
        assertSame(untouched, adjusted[1])
    }

    @Test
    fun `process all includes manual extra coupons`() {
        val selected = couponInstance("selected")
        val extra = couponInstance("manual_extra")

        coordinator.setManualOverrideForTest(extra)

        val adjusted = coordinator.getManualAdjustedInstances(
            instances = listOf(selected),
            includeManualExtras = true
        )

        assertEquals(listOf("selected", "manual_extra"), adjusted.map { it.id })
    }

    @Test
    fun `process selected excludes manual extras not in selection`() {
        val selected = couponInstance("selected")
        val extra = couponInstance("manual_extra")

        coordinator.setManualOverrideForTest(extra)

        val adjusted = coordinator.getManualAdjustedInstances(
            instances = listOf(selected),
            includeManualExtras = false
        )

        assertEquals(listOf("selected"), adjusted.map { it.id })
    }

    private fun couponInstance(id: String, confidence: Float = 0.8f): CouponInstance {
        return CouponInstance(
            id = id,
            boundingBox = RectF(0f, 0f, 100f, 100f),
            status = CouponStatus.COMPLETE,
            confidence = confidence,
            fields = emptyList(),
            cropBitmap = mockk<Bitmap>(relaxed = true)
        )
    }
}
