package com.example.coupontracker.extraction

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.example.coupontracker.ml.ScreenshotClassifier
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.util.CouponFixContext
import com.example.coupontracker.util.CouponPostProcessor
import java.util.Date

internal class MultiCouponProgressiveFallbackExtractor(
    private val context: Context,
    private val ocrEngine: OcrEngine,
    private val progressiveExtractionService: ProgressiveExtractionService,
    private val extractionValidator: ExtractionValidator,
    private val screenshotClassifier: ScreenshotClassifier,
    private val minConfidenceThreshold: Float
) {
    suspend fun fallbackToProgressiveExtraction(
        bitmap: Bitmap,
        imageUri: String?,
        failureReason: String,
        captureTimestamp: Date?
    ): MultiCouponExtractionService.MultiCouponResult {
        Log.w(TAG, "Falling back to progressive extraction due to $failureReason")

        val fallbackText = runCatching { ocrEngine.recognize(bitmap) }
            .onFailure { Log.e(TAG, "Fallback OCR recognize failed", it) }
            .getOrElse { "" }

        if (!screenshotClassifier.isLikelySingleCoupon(fallbackText)) {
            Log.w(TAG, "Blocking full-OCR fallback because multiple coupons are visible")
            return MultiCouponExtractionService.MultiCouponResult(
                coupons = emptyList(),
                screenshotType = ScreenshotClassifier.ScreenshotType.MULTI_COUPON_APP,
                totalDetected = 0,
                totalExtracted = 0,
                totalFiltered = 1
            )
        }

        val progressive = timeStageSuspend("Progressive fallback") {
            progressiveExtractionService.extractCoupon(
                androidContext = context,
                image = bitmap,
                ocrText = fallbackText,
                ocrBlocks = emptyList(),
                imageUri = imageUri ?: "multi_coupon_fallback",
                captureTimestamp = captureTimestamp
            )
        }

        val refined = CouponPostProcessor.refine(
            coupon = progressive.coupon,
            context = CouponFixContext(
                ocrText = fallbackText,
                captureTimestamp = captureTimestamp
            )
        )

        val validation = extractionValidator.validate(refined)
        val couponWithConfidence = MultiCouponExtractionService.CouponWithConfidence(
            coupon = refined,
            confidence = maxOf(progressive.confidence, validation.validationResult.overallConfidence),
            extractionQuality = validation.extractionQuality,
            warnings = validation.actionableRecommendations
        )

        val acceptedCoupons = if (couponWithConfidence.confidence >= minConfidenceThreshold) {
            listOf(couponWithConfidence)
        } else {
            Log.w(TAG, "Progressive fallback coupon below threshold (${couponWithConfidence.confidence})")
            emptyList()
        }

        return MultiCouponExtractionService.MultiCouponResult(
            coupons = acceptedCoupons,
            screenshotType = ScreenshotClassifier.ScreenshotType.CAMERA_CAPTURE,
            totalDetected = if (acceptedCoupons.isEmpty()) 0 else 1,
            totalExtracted = acceptedCoupons.size,
            totalFiltered = if (acceptedCoupons.isEmpty()) 1 else 0
        )
    }

    private suspend fun <T> timeStageSuspend(stageName: String, block: suspend () -> T): T {
        val start = SystemClock.elapsedRealtime()
        val result = block()
        Log.d(TAG, "$stageName finished in ${SystemClock.elapsedRealtime() - start}ms")
        return result
    }

    private companion object {
        private const val TAG = "MultiCouponFallback"
    }
}
