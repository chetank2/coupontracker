package com.example.coupontracker.extraction.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.MultiCouponExtractionService
import com.example.coupontracker.extraction.MultiCouponExtractionService.MultiCouponResult
import com.example.coupontracker.extraction.TextBlock
import com.example.coupontracker.domain.usecase.PreSaveVisualOwnershipUseCase
import com.example.coupontracker.ml.ScreenshotClassifier
import com.example.coupontracker.ocr.MlKitOcrEngine
import com.example.coupontracker.util.CouponFixContext
import com.example.coupontracker.util.CouponPostProcessor
import com.example.coupontracker.util.ExtractionLogBuffer
import com.example.coupontracker.util.createMultiCouponImportReviewCoupon
import java.util.Date

internal class CouponBitmapPreflightProcessor(
    context: Context,
    private val multiCouponExtractionService: MultiCouponExtractionService?,
    private val ocrFirstCouponExtractor: OcrFirstCouponExtractor,
    private val preSaveVisualOwnershipUseCase: PreSaveVisualOwnershipUseCase
) {
    private val screenshotClassifier by lazy { ScreenshotClassifier() }
    private val quickOcrEngine by lazy { MlKitOcrEngine(context) }
    private val captureOwnershipGate by lazy { CaptureOwnershipGate() }

    suspend fun process(
        bitmap: Bitmap,
        imageUri: String?,
        captureTimestamp: Date?
    ): CouponBitmapPreflightResult {
        val quickOcrText = recognizeQuickOcrText(bitmap)
        val quickOcrBlocks = recognizeQuickOcrBlocks(bitmap)
        val classification = screenshotClassifier.classify(bitmap, quickOcrText)

        Log.d(TAG, "Screenshot classification: type=${classification.type}, confidence=${classification.confidence}")
        ExtractionLogBuffer.appendInfo(
            TAG,
            "Screenshot classification: type=${classification.type}, confidence=${classification.confidence}"
        )

        routeMultiCouponBitmapIfNeeded(
            bitmap = bitmap,
            imageUri = imageUri,
            quickOcrText = quickOcrText,
            classification = classification,
            captureTimestamp = captureTimestamp
        )?.let { routedCoupon ->
            return CouponBitmapPreflightResult.CouponReady(routedCoupon)
        }

        return when (val gateDecision = captureOwnershipGate.evaluate(quickOcrText, classification)) {
            CaptureOwnershipGateDecision.Allow -> CouponBitmapPreflightResult.Continue
            is CaptureOwnershipGateDecision.BlockFullImageExtraction -> {
                tryGemmaOwnedForegroundExtraction(
                    bitmap = bitmap,
                    imageUri = imageUri,
                    quickOcrText = quickOcrText,
                    captureTimestamp = captureTimestamp
                )?.let { ownedCoupon ->
                    return CouponBitmapPreflightResult.CouponReady(ownedCoupon)
                }
                tryOwnedForegroundExtraction(
                    bitmap = bitmap,
                    imageUri = imageUri,
                    quickOcrText = quickOcrText,
                    quickOcrBlocks = quickOcrBlocks,
                    captureTimestamp = captureTimestamp
                )?.let { ownedCoupon ->
                    return CouponBitmapPreflightResult.CouponReady(ownedCoupon)
                }
                Log.d(TAG, "Blocking full-image OCR because capture ownership is not proven: ${gateDecision.reason}")
                ExtractionLogBuffer.appendInfo(
                    TAG,
                    "Capture ownership gate blocked full-image OCR: ${gateDecision.reason}"
                )
                CouponBitmapPreflightResult.CouponReady(
                    createMultiCouponImportReviewCoupon(
                        reason = gateDecision.reason,
                        rawOcrText = quickOcrText,
                        captureTimestamp = captureTimestamp
                    ).copy(imageUri = imageUri)
                )
            }
        }
    }

    private suspend fun recognizeQuickOcrText(bitmap: Bitmap): String {
        return try {
            quickOcrEngine.recognize(bitmap)
        } catch (e: Exception) {
            Log.w(TAG, "Quick OCR failed for multi-coupon detection: ${e.message}")
            ExtractionLogBuffer.appendWarning(TAG, "Quick OCR failed for multi-coupon detection: ${e.message}")
            ""
        }
    }

    private suspend fun recognizeQuickOcrBlocks(bitmap: Bitmap): List<TextBlock> {
        return runCatching {
            quickOcrEngine.recognizeWithBoxes(bitmap).map { span ->
                TextBlock(
                    text = span.text,
                    bounds = RectF(span.boundingBox),
                    confidence = span.confidence
                )
            }
        }.getOrElse { error ->
            Log.w(TAG, "Quick OCR boxes failed for ownership gate: ${error.message}")
            ExtractionLogBuffer.appendWarning(TAG, "Quick OCR boxes failed for ownership gate: ${error.message}")
            emptyList()
        }
    }

    private suspend fun routeMultiCouponBitmapIfNeeded(
        bitmap: Bitmap,
        imageUri: String?,
        quickOcrText: String,
        classification: ScreenshotClassifier.ClassificationResult,
        captureTimestamp: Date?
    ): Coupon? {
        val singleCouponOverride = screenshotClassifier.isLikelySingleCoupon(quickOcrText)
        if (singleCouponOverride && classification.type == ScreenshotClassifier.ScreenshotType.MULTI_COUPON_APP) {
            Log.d(TAG, "Single-coupon override triggered despite MULTI_COUPON_APP classification")
            ExtractionLogBuffer.appendInfo(TAG, "Single-coupon override: forcing single pipeline")
        }

        if (classification.type != ScreenshotClassifier.ScreenshotType.MULTI_COUPON_APP || singleCouponOverride) {
            return null
        }

        val indicatorCount = (classification.indicators["couponIndicatorCount"] as? Int) ?: 0
        val uniqueIndicatorCount = (classification.indicators["couponIndicatorUniqueCount"] as? Int) ?: 0
        val hasMetadata = classification.indicators["hasScreenshotMetadata"] as? Boolean ?: false
        val appName = (classification.indicators["appName"] as? String)?.lowercase()
            ?.takeIf { it.isNotBlank() && it != "unknown" }
        val codeCount = (classification.indicators["codeCount"] as? Int) ?: 0
        val sectionMarkerCount = (classification.indicators["sectionMarkerCount"] as? Int) ?: 0
        val ctaTokenCount = (classification.indicators["ctaTokenCount"] as? Int) ?: 0
        val uniqueCodeCount = (classification.indicators["uniqueCodeCount"] as? Int) ?: 0

        val strongSingleSignals = codeCount <= 1 &&
            uniqueCodeCount <= 1 &&
            sectionMarkerCount <= 2 &&
            ctaTokenCount >= 1
        val shouldAttemptMulti = !strongSingleSignals &&
            uniqueIndicatorCount >= 4 &&
            indicatorCount >= 7 &&
            classification.confidence >= 0.9f &&
            (hasMetadata || appName != null)

        if (!shouldAttemptMulti) {
            Log.d(
                TAG,
                "Blocking full-image OCR for suspected multi-coupon input: uniqueIndicators=$uniqueIndicatorCount, " +
                    "totalIndicators=$indicatorCount, codes=$codeCount, ctaTokens=$ctaTokenCount, " +
                    "confidence=${classification.confidence}"
            )
            ExtractionLogBuffer.appendInfo(
                TAG,
                "Multi-coupon suspected; blocked full-image OCR (unique=$uniqueIndicatorCount, " +
                    "total=$indicatorCount, codes=$codeCount, ctas=$ctaTokenCount, confidence=${classification.confidence})"
            )
            return createMultiCouponImportReviewCoupon(
                reason = "multi_suspected_below_extraction_threshold",
                rawOcrText = quickOcrText,
                captureTimestamp = captureTimestamp
            ).copy(imageUri = imageUri)
        }

        Log.d(TAG, "Multi-coupon screenshot detected (indicator hits=$indicatorCount, unique=$uniqueIndicatorCount)")
        ExtractionLogBuffer.appendInfo(
            TAG,
            "Multi-coupon screenshot detected (indicator hits=$indicatorCount, unique=$uniqueIndicatorCount)"
        )

        val multiResult = multiCouponExtractionService?.let { service ->
            runCatching {
                service.extractMultipleCoupons(
                    bitmap = bitmap,
                    imageUri = imageUri,
                    captureTimestamp = captureTimestamp,
                    allowProgressiveFallback = false
                )
            }.getOrElse { error ->
                Log.e(TAG, "Multi-coupon extraction failed; blocking full-image OCR", error)
                ExtractionLogBuffer.appendError(TAG, "Multi-coupon extraction failed", error)
                null
            }
        }

        if (multiResult == null || multiResult.coupons.isEmpty()) {
            Log.w(TAG, "Multi-coupon extraction returned no coupons; blocking full-image OCR")
            ExtractionLogBuffer.appendWarning(TAG, "Multi-coupon extraction returned no coupons")
            return createMultiCouponImportReviewCoupon(
                reason = if (multiResult == null) {
                    "multi_extraction_failed_or_unavailable"
                } else {
                    "multi_extraction_returned_no_coupons"
                },
                rawOcrText = quickOcrText,
                captureTimestamp = captureTimestamp
            ).copy(imageUri = imageUri)
        }

        val extractedCount = multiResult.coupons.size
        val detectedCount = multiResult.totalDetected
        Log.d(TAG, "Multi-coupon extraction succeeded: extracted $extractedCount coupon(s), detected=$detectedCount")
        ExtractionLogBuffer.appendInfo(
            TAG,
            "Multi-coupon extraction succeeded: extracted $extractedCount coupon(s), detected=$detectedCount"
        )

        return if (extractedCount >= 2 || detectedCount >= 2) {
            handleMultiCouponResult(
                multiResult = multiResult,
                captureTimestamp = captureTimestamp
            )
        } else {
            Log.d(TAG, "Multi-coupon pipeline produced a single coupon; reusing extracted result")
            ExtractionLogBuffer.appendInfo(TAG, "Multi-coupon pipeline produced a single coupon; reusing result")

            val singleResult = multiResult.coupons.first()
            CouponPostProcessor.refine(
                coupon = singleResult.coupon,
                context = CouponFixContext(
                    ocrText = quickOcrText.takeIf { it.isNotBlank() },
                    captureTimestamp = captureTimestamp
                )
            )
        }?.copy(imageUri = imageUri)
    }

    private fun handleMultiCouponResult(
        multiResult: MultiCouponResult,
        captureTimestamp: Date?
    ): Coupon? {
        if (multiResult.coupons.isEmpty()) {
            Log.w(TAG, "Multi-coupon result contained no coupons")
            return null
        }

        val bestCoupon = multiResult.coupons.maxByOrNull { it.confidence } ?: return null
        val coupon = bestCoupon.coupon
        return coupon.copy(
            createdAt = captureTimestamp ?: coupon.createdAt,
            updatedAt = Date()
        )
    }

    private suspend fun tryGemmaOwnedForegroundExtraction(
        bitmap: Bitmap,
        imageUri: String?,
        quickOcrText: String,
        captureTimestamp: Date?
    ): Coupon? {
        if (quickOcrText.isBlank()) return null
        val extraction = runCatching {
            preSaveVisualOwnershipUseCase(
                bitmap = bitmap,
                imageUri = imageUri,
                rawOcrText = quickOcrText,
                captureTimestamp = captureTimestamp
            )
        }.getOrElse { error ->
            Log.w(TAG, "Pre-save Gemma ownership extraction failed: ${error.message}", error)
            ExtractionLogBuffer.appendWarning(TAG, "Pre-save Gemma ownership extraction failed: ${error.message}")
            null
        } ?: return null

        Log.d(TAG, "Pre-save Gemma ownership extraction succeeded: ${extraction.coupon.extractionRunPath}")
        ExtractionLogBuffer.appendInfo(TAG, "Pre-save Gemma ownership extraction succeeded")
        return extraction.coupon
    }

    private suspend fun tryOwnedForegroundExtraction(
        bitmap: Bitmap,
        imageUri: String?,
        quickOcrText: String,
        quickOcrBlocks: List<TextBlock>,
        captureTimestamp: Date?
    ): Coupon? {
        if (quickOcrText.isBlank() || quickOcrBlocks.isEmpty()) return null
        val extraction = runCatching {
            ocrFirstCouponExtractor.extractFromOcr(
                bitmap = bitmap,
                ocrText = quickOcrText,
                ocrBlocks = quickOcrBlocks,
                imageUri = imageUri,
                captureTimestamp = captureTimestamp
            )
        }.getOrElse { error ->
            Log.w(TAG, "Owned foreground extraction failed before safe block: ${error.message}")
            ExtractionLogBuffer.appendWarning(TAG, "Owned foreground extraction failed before safe block: ${error.message}")
            return null
        }
        val runPath = extraction.coupon.extractionRunPath.orEmpty()
        if (!extraction.success || !runPath.startsWith("owned_ocr_")) {
            return null
        }
        Log.d(TAG, "Owned foreground extraction succeeded before full-image block: $runPath")
        ExtractionLogBuffer.appendInfo(TAG, "Owned foreground extraction succeeded before full-image block: $runPath")
        return extraction.coupon
    }

    private companion object {
        private const val TAG = "CouponBitmapPreflight"
    }
}

internal sealed interface CouponBitmapPreflightResult {
    data object Continue : CouponBitmapPreflightResult
    data class CouponReady(val coupon: Coupon) : CouponBitmapPreflightResult
}
