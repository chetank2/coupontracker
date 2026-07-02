package com.example.coupontracker.ui.viewmodel

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.domain.usecase.BatchScanReadinessUseCase
import com.example.coupontracker.util.ExtractionTelemetryService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BatchProcessingReadinessHandlerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val handler = BatchProcessingReadinessHandler(
        batchScanReadinessUseCase = BatchScanReadinessUseCase(),
        telemetryService = ExtractionTelemetryService(context)
    )

    @Test
    fun `ready when two stage detector is available`() {
        val effect = handler.evaluate(
            twoStageDetectorAvailable = true,
            fallbackDetectorAvailable = false,
            detectorInitErrorMessage = "ignored"
        )

        assertEquals(BatchProcessingReadinessEffect.Ready, effect)
    }

    @Test
    fun `fallback effect carries existing notice`() {
        val effect = handler.evaluate(
            twoStageDetectorAvailable = false,
            fallbackDetectorAvailable = true,
            detectorInitErrorMessage = "model missing"
        )

        assertTrue(effect is BatchProcessingReadinessEffect.UseOcrAnchorFallback)
        effect as BatchProcessingReadinessEffect.UseOcrAnchorFallback
        assertEquals("Multi-coupon detection disabled – using OCR anchor fallback", effect.notice)
    }

    @Test
    fun `abort effect carries existing error message`() {
        val effect = handler.evaluate(
            twoStageDetectorAvailable = false,
            fallbackDetectorAvailable = false,
            detectorInitErrorMessage = "detector init failed"
        )

        assertTrue(effect is BatchProcessingReadinessEffect.Abort)
        effect as BatchProcessingReadinessEffect.Abort
        assertEquals("detector init failed", effect.message)
    }
}
