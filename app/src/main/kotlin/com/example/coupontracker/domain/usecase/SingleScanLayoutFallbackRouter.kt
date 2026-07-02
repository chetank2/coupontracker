package com.example.coupontracker.domain.usecase

import android.util.Log
import com.example.coupontracker.extraction.MultiCouponExtractionService
import com.example.coupontracker.extraction.capture.FullImageFallbackProbe
import com.example.coupontracker.extraction.capture.OcrFirstCouponExtractor
import com.example.coupontracker.extraction.capture.shouldBlockFullImageFallback
import javax.inject.Inject

class SingleScanLayoutFallbackRouter @Inject constructor(
    private val extractor: OcrFirstCouponExtractor,
    private val multiCouponExtractionService: MultiCouponExtractionService,
    private val fullImageFallbackProbe: FullImageFallbackProbe
) {
    suspend fun route(
        request: SingleScanExtractionRequest,
        initialAction: SingleScanRouteAction.TryLayoutThenGuardedFallback
    ): SingleScanExtractionOutcome {
        val events = mutableListOf(initialAction.toEvent())
        val multiResult = runCatching {
            multiCouponExtractionService.extractMultipleCoupons(
                bitmap = request.bitmap,
                imageUri = request.imageUri,
                captureTimestamp = request.captureTimestamp,
                allowProgressiveFallback = false
            )
        }.getOrElse { error ->
            Log.e(TAG, "Layout multi-coupon probe failed", error)
            null
        }

        val extractedCoupons = multiResult?.coupons.orEmpty()
        if (extractedCoupons.isNotEmpty()) {
            events += SingleScanRouteEvent(
                executedStrategy = if (extractedCoupons.size > 1) {
                    "layout_multi_coupon_extraction"
                } else {
                    "layout_single_coupon_extraction"
                },
                reason = "${initialAction.reason}_layout_detected_${extractedCoupons.size}"
            )
            return SingleScanExtractionOutcome.LayoutCoupons(
                multiResult = requireNotNull(multiResult),
                events = events
            )
        }

        events += SingleScanRouteEvent(
            executedStrategy = "ocr_first_manual_clean",
            reason = "${initialAction.reason}_layout_no_candidates"
        )

        if (shouldBlockFullImageFallback(multiResult)) {
            return SingleScanExtractionOutcome.FullImageReviewFallback(
                rawOcrText = "",
                reason = "${initialAction.reason}_layout_${multiResult?.screenshotType}_detected_${multiResult?.totalDetected ?: 0}",
                events = events
            )
        }

        val probeResult = fullImageFallbackProbe.evaluate(request.bitmap, request.processFullImageOcr)
        val fallbackReason = "${initialAction.reason}_${probeResult.decision.reason}"
        events += SingleScanRouteEvent(
            executedStrategy = if (probeResult.decision.allowDirectOcr) {
                "ocr_first_full_image_guarded"
            } else {
                "full_image_review_only"
            },
            reason = fallbackReason
        )

        return if (probeResult.decision.allowDirectOcr) {
            SingleScanExtractionOutcome.FullImageOcr(
                extraction = extractor.extract(
                    bitmap = request.bitmap,
                    imageUri = request.imageUri,
                    captureTimestamp = request.captureTimestamp
                ),
                probeResult = probeResult,
                events = events
            )
        } else {
            SingleScanExtractionOutcome.FullImageReviewFallback(
                rawOcrText = probeResult.rawOcrText,
                reason = fallbackReason,
                ocrErrorMessage = probeResult.ocrErrorMessage,
                events = events
            )
        }
    }

    private companion object {
        private const val TAG = "SingleScanLayoutFallbackRouter"
    }
}
