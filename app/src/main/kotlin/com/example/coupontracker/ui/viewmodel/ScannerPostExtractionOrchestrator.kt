package com.example.coupontracker.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.data.util.CouponDedupUtils
import com.example.coupontracker.debug.ExtractionDebugSnapshot
import com.example.coupontracker.domain.usecase.GuardedFullImageFallbackResult
import com.example.coupontracker.domain.usecase.GuardedFullImageFallbackUseCase
import com.example.coupontracker.domain.usecase.SaveScannedCouponResult
import com.example.coupontracker.domain.usecase.SaveScannedCouponUseCase
import com.example.coupontracker.domain.usecase.SingleScanExtractionOutcome
import com.example.coupontracker.extraction.MultiCouponExtractionService
import com.example.coupontracker.extraction.capture.DetectedCropCouponBuilder
import com.example.coupontracker.extraction.capture.DetectedCropFieldExtractor
import com.example.coupontracker.extraction.capture.FullImageFallbackProbeResult
import com.example.coupontracker.extraction.capture.LlmProgress
import com.example.coupontracker.extraction.capture.OcrFirstExtractionResult
import com.example.coupontracker.extraction.capture.toDetectedCropFieldExtraction
import com.example.coupontracker.ml.CouponInstance
import com.example.coupontracker.util.AnalyticsTracker
import com.example.coupontracker.util.ExtractionMethod
import com.example.coupontracker.util.ExtractionPerformanceMonitor
import com.example.coupontracker.util.ImageMetadataExtractor
import com.example.coupontracker.util.UriPersistenceManager
import java.util.Date
import java.util.Locale

internal class ScannerPostExtractionOrchestrator(
    private val context: Context,
    private val couponRepository: CouponRepository,
    private val performanceMonitor: ExtractionPerformanceMonitor,
    private val analyticsTracker: AnalyticsTracker,
    private val uriPersistenceManager: UriPersistenceManager,
    private val saveScannedCouponUseCase: SaveScannedCouponUseCase,
    private val guardedFullImageFallbackUseCase: GuardedFullImageFallbackUseCase,
    private val detectedCropFieldExtractor: DetectedCropFieldExtractor,
    private val detectedCropCouponBuilder: DetectedCropCouponBuilder,
    private val finalizeCoupon: (Coupon, String?, Date?) -> Coupon,
    private val persistCouponCrop: suspend (Bitmap) -> String?,
    private val releaseCouponInstance: (CouponInstance) -> Unit,
    private val sink: Sink
) {
    internal interface Sink {
        var pendingPreview: PendingPreview?
        var pendingMultiCouponPreview: List<CouponProcessingSummary>
        var lastExtractionResult: Pair<com.example.coupontracker.universal.UniversalExtractionResult, String>?

        fun setUiState(state: ScannerUiState)
    }

    suspend fun handleOutcome(
        outcome: SingleScanExtractionOutcome,
        originalBitmap: Bitmap,
        imageUri: Uri,
        persistImmediately: Boolean,
        captureTimestamp: Date?,
        routeStartTime: Long
    ): Boolean {
        return when (outcome) {
            is SingleScanExtractionOutcome.ProcessSingleCrop -> {
                processSingleCoupon(
                    couponInstance = outcome.couponInstance,
                    imageUri = imageUri.toString(),
                    persistImmediately = persistImmediately,
                    captureTimestamp = captureTimestamp
                )
                false
            }
            is SingleScanExtractionOutcome.ShowMultiCouponSelection -> {
                sink.setUiState(
                    ScannerUiState.MultiCouponDetected(
                        couponInstances = outcome.couponInstances,
                        originalBitmap = originalBitmap,
                        imageUri = imageUri.toString()
                    )
                )
                true
            }
            is SingleScanExtractionOutcome.LayoutCoupons -> {
                handleLayoutCoupons(
                    multiResult = outcome.multiResult,
                    captureTimestamp = captureTimestamp,
                    persistImmediately = persistImmediately
                )
                false
            }
            is SingleScanExtractionOutcome.FullImageOcr -> {
                outcome.probeResult.ocrErrorMessage?.let { message ->
                    Log.w(TAG, "Full-image fallback OCR guard returned error: $message")
                }
                handleOcrFirstExtraction(
                    extraction = outcome.extraction,
                    probeResult = outcome.probeResult,
                    imageUri = imageUri,
                    persistImmediately = persistImmediately,
                    startTime = routeStartTime
                )
                false
            }
            is SingleScanExtractionOutcome.FullImageReviewFallback -> {
                outcome.ocrErrorMessage?.let { message ->
                    Log.w(TAG, "Full-image fallback OCR guard returned error: $message")
                }
                saveFullImageFallbackReviewCoupon(
                    imageUri = imageUri,
                    rawOcrText = outcome.rawOcrText,
                    persistImmediately = persistImmediately,
                    reason = outcome.reason
                )
                false
            }
        }
    }

    private suspend fun handleLayoutCoupons(
        multiResult: MultiCouponExtractionService.MultiCouponResult,
        captureTimestamp: Date?,
        persistImmediately: Boolean,
    ) {
        val extractedCoupons = multiResult.coupons
        if (!persistImmediately) {
            val previews = extractedCoupons.map { result ->
                CouponProcessingSummary(
                    coupon = result.coupon.copy(
                        createdAt = captureTimestamp ?: result.coupon.createdAt,
                        updatedAt = Date()
                    ),
                    llmStatus = if (result.warnings.isEmpty()) LlmProgress.SUCCESS else LlmProgress.NEEDS_REVIEW
                )
            }
            if (previews.size == 1) {
                val preview = previews.first()
                sink.pendingMultiCouponPreview = emptyList()
                sink.pendingPreview = PendingPreview(
                    coupon = preview.coupon,
                    normalizedDescription = CouponDedupUtils.normalizeDescription(preview.coupon.description),
                    llmStatus = preview.llmStatus,
                    debugSnapshot = null
                )
                sink.setUiState(ScannerUiState.Success(preview.coupon, preview.llmStatus))
            } else {
                sink.pendingPreview = null
                sink.pendingMultiCouponPreview = previews
                sink.setUiState(ScannerUiState.MultiCouponPreview(previews))
            }
            return
        }

        val processedResults = mutableListOf<CouponProcessingSummary>()
        for (result in extractedCoupons) {
            val coupon = result.coupon.copy(
                createdAt = captureTimestamp ?: result.coupon.createdAt,
                updatedAt = Date()
            )
            val llmStatus = if (result.warnings.isEmpty()) LlmProgress.SUCCESS else LlmProgress.NEEDS_REVIEW
            val savedId = persistCoupon(
                coupon = coupon,
                normalizedDescription = CouponDedupUtils.normalizeDescription(coupon.description),
                llmStatus = llmStatus,
                debugSnapshot = null
            )
            val savedCoupon = couponRepository.getCouponById(savedId) ?: coupon.copy(id = savedId)
            processedResults.add(
                CouponProcessingSummary(
                    coupon = savedCoupon,
                    llmStatus = llmStatus
                )
            )
        }

        if (processedResults.size > 1) {
            sink.setUiState(ScannerUiState.AllCouponsSaved(processedResults))
        }
    }

    private suspend fun saveFullImageFallbackReviewCoupon(
        imageUri: Uri,
        rawOcrText: String,
        persistImmediately: Boolean,
        reason: String
    ) {
        when (val result = guardedFullImageFallbackUseCase(
            imageUri = imageUri,
            rawOcrText = rawOcrText,
            reason = reason,
            persistImmediately = persistImmediately
        )) {
            is GuardedFullImageFallbackResult.Persisted -> {
                applySaveResult(result.saveResult, LlmProgress.NEEDS_REVIEW)
            }
            is GuardedFullImageFallbackResult.Preview -> {
                sink.pendingPreview = PendingPreview(
                    coupon = result.coupon,
                    normalizedDescription = result.normalizedDescription,
                    llmStatus = LlmProgress.NEEDS_REVIEW,
                    debugSnapshot = null
                )
                sink.setUiState(ScannerUiState.Success(result.coupon, LlmProgress.NEEDS_REVIEW))
            }
        }
    }

    private suspend fun handleOcrFirstExtraction(
        extraction: OcrFirstExtractionResult,
        probeResult: FullImageFallbackProbeResult? = null,
        imageUri: Uri,
        persistImmediately: Boolean,
        startTime: Long
    ) {
        try {
            val finalCoupon = extraction.coupon
            val processingTime = System.currentTimeMillis() - startTime
            val fieldsExtracted = mutableSetOf<String>()
            if (finalCoupon.storeName != Coupon.Defaults.UNKNOWN_STORE) fieldsExtracted.add("storeName")
            if (!finalCoupon.redeemCode.isNullOrBlank()) fieldsExtracted.add("redeemCode")
            if (finalCoupon.getCashbackNumericValue() > 0) fieldsExtracted.add("cashback")
            if (finalCoupon.expiryDate != null) fieldsExtracted.add("expiryDate")

            performanceMonitor.recordExtractionAttempt(
                method = ExtractionMethod.OCR_PATTERN_MATCH,
                success = extraction.success,
                confidence = extraction.confidence,
                processingTimeMs = processingTime,
                fieldsExtracted = fieldsExtracted
            )

            sink.lastExtractionResult = com.example.coupontracker.universal.UniversalExtractionResult(
                coupon = finalCoupon,
                confidence = extraction.confidence,
                extractedFields = emptyMap(),
                allCandidates = emptyMap(),
                success = extraction.success
            ) to extraction.rawOcrText

            if (!extraction.success || finalCoupon.needsAttention) {
                saveFullImageFallbackReviewCoupon(
                    imageUri = imageUri,
                    rawOcrText = extraction.rawOcrText,
                    persistImmediately = persistImmediately,
                    reason = extraction.failureReason ?: "Scanned text incomplete"
                )
                Log.d(TAG, "OCR_FIRST: Routed unsafe extraction to review-only fallback in ${processingTime}ms")
                return
            }

            if (probeResult != null && !finalCoupon.hasCaptureOwnershipProof()) {
                saveFullImageFallbackReviewCoupon(
                    imageUri = imageUri,
                    rawOcrText = extraction.rawOcrText.ifBlank { probeResult.rawOcrText },
                    persistImmediately = persistImmediately,
                    reason = "${probeResult.decision.reason}_ownership_not_proven"
                )
                Log.d(TAG, "OCR_FIRST: Blocked provisional full-image save without ownership proof in ${processingTime}ms")
                return
            }

            if (persistImmediately) {
                persistCoupon(
                    coupon = finalCoupon,
                    normalizedDescription = CouponDedupUtils.normalizeDescription(finalCoupon.description),
                    llmStatus = LlmProgress.FALLBACK,
                    debugSnapshot = null
                )
            } else {
                sink.pendingPreview = PendingPreview(
                    coupon = finalCoupon,
                    normalizedDescription = CouponDedupUtils.normalizeDescription(finalCoupon.description),
                    llmStatus = LlmProgress.FALLBACK,
                    debugSnapshot = null
                )
                sink.setUiState(ScannerUiState.Success(finalCoupon, LlmProgress.FALLBACK))
            }
            Log.d(TAG, "OCR_FIRST: Completed with shared extractor in ${processingTime}ms")
        } catch (e: Exception) {
            Log.e(TAG, "OCR_FIRST: Exception during OCR extraction", e)
            val processingTime = System.currentTimeMillis() - startTime

            performanceMonitor.recordExtractionAttempt(
                method = ExtractionMethod.OCR_PATTERN_MATCH,
                success = false,
                confidence = 0f,
                processingTimeMs = processingTime,
                fieldsExtracted = emptySet()
            )

            saveOcrOnlyCoupon(
                imageUri = imageUri,
                ocrText = "",
                confidence = 0f,
                persistImmediately = persistImmediately,
                failureReason = e.message ?: "OCR failed"
            )
        }
    }

    private fun Coupon.hasCaptureOwnershipProof(): Boolean {
        val runPath = extractionRunPath.orEmpty()
        val evidence = debugVisionEvidence.orEmpty()
        return runPath.startsWith("owned_ocr_") ||
            evidence.contains("owned_ocr_candidate_field_extraction") ||
            evidence.contains("owned_ocr_field_extraction")
    }

    private suspend fun saveOcrOnlyCoupon(
        imageUri: Uri,
        ocrText: String,
        confidence: Float,
        persistImmediately: Boolean,
        failureReason: String
    ) {
        val persistedUri = uriPersistenceManager.persistUri(imageUri)
        val finalImageUri = resolveImageUri(persistedUri, imageUri)
        val description = ocrText
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .take(500)
            .ifBlank { failureReason }
        val coupon = finalizeCoupon(
            Coupon(
                storeName = Coupon.Defaults.UNKNOWN_STORE,
                description = description,
                redeemCode = null,
                imageUri = finalImageUri,
                status = Coupon.Status.ACTIVE,
                needsAttention = true,
                cleanupStatus = Coupon.CleanupStatus.NONE,
                rawOcrText = ocrText,
                ocrConfidence = confidence,
                extractionSource = Coupon.ExtractionSource.OCR_FAST
            ),
            ocrText,
            ImageMetadataExtractor.extractCaptureTimestamp(context, imageUri)
        )
        val normalizedDescription = CouponDedupUtils.normalizeDescription(coupon.description)

        if (persistImmediately) {
            persistCoupon(
                coupon = coupon,
                normalizedDescription = normalizedDescription,
                llmStatus = LlmProgress.FALLBACK,
                debugSnapshot = null
            )
        } else {
            sink.pendingPreview = PendingPreview(
                coupon = coupon,
                normalizedDescription = normalizedDescription,
                llmStatus = LlmProgress.FALLBACK,
                debugSnapshot = null
            )
            sink.setUiState(ScannerUiState.Success(coupon, LlmProgress.FALLBACK))
        }
    }

    suspend fun processSingleCoupon(
        couponInstance: CouponInstance,
        imageUri: String?,
        persistImmediately: Boolean,
        captureTimestamp: Date?
    ) {
        try {
            Log.d(TAG, "Processing single coupon with ${couponInstance.fields.size} detected fields")

            val extractionResult = detectedCropFieldExtractor.extractTextFromFields(couponInstance, captureTimestamp)
            val debugSnapshot = extractionResult.debugSnapshot
            val scopedImageUri = persistCouponCrop(couponInstance.cropBitmap) ?: imageUri

            val coupon = detectedCropCouponBuilder.buildProvisionalCoupon(
                couponInstance = couponInstance,
                extraction = extractionResult.toDetectedCropFieldExtraction(),
                imageUri = scopedImageUri,
                captureTimestamp = captureTimestamp
            )

            analyticsTracker.trackEvent(
                AnalyticsTracker.EVENT_COUPON_DETECTED,
                mapOf(
                    "source" to "two_stage",
                    "confidence" to String.format(Locale.US, "%.2f", couponInstance.confidence),
                    "llm_status" to extractionResult.llmStatus.name,
                    "fields" to extractionResult.fields.size
                )
            )

            val normalizedDescription = CouponDedupUtils.normalizeDescription(coupon.description)
            sink.pendingPreview = null

            if (persistImmediately) {
                persistCoupon(
                    coupon = coupon,
                    normalizedDescription = normalizedDescription,
                    llmStatus = extractionResult.llmStatus,
                    debugSnapshot = debugSnapshot
                )
            } else {
                sink.pendingPreview = PendingPreview(
                    coupon = coupon,
                    normalizedDescription = normalizedDescription,
                    llmStatus = extractionResult.llmStatus,
                    debugSnapshot = debugSnapshot
                )
                sink.setUiState(ScannerUiState.Success(coupon, extractionResult.llmStatus))
                Log.d(TAG, "Preview ready for review without immediate persistence")

                analyticsTracker.trackEvent(
                    AnalyticsTracker.EVENT_CAPTURE_COMPLETED,
                    mapOf(
                        "persisted" to false,
                        "result" to "pending_review",
                        "llm_status" to extractionResult.llmStatus.name
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error processing single coupon", e)
            sink.setUiState(ScannerUiState.Error("Error processing coupon: ${e.message}"))
        } finally {
            releaseCouponInstance(couponInstance)
        }
    }

    suspend fun persistCoupon(
        coupon: Coupon,
        normalizedDescription: String,
        llmStatus: LlmProgress,
        debugSnapshot: ExtractionDebugSnapshot?
    ): Long {
        val result = saveScannedCouponUseCase(
            coupon = coupon,
            normalizedDescription = normalizedDescription,
            llmStatusName = llmStatus.name,
            debugSnapshot = debugSnapshot
        )

        applySaveResult(result, llmStatus)
        return result.savedCouponId
    }

    fun applySaveResult(result: SaveScannedCouponResult, llmStatus: LlmProgress) {
        when (result.kind) {
            SaveScannedCouponResult.Kind.ALREADY_SAVED -> {
                sink.setUiState(ScannerUiState.AlreadySaved(result.couponForUi, llmStatus))
                Log.d(
                    TAG,
                    "Duplicate coupon detected, existing ID: ${result.couponForUi.id}, store: ${result.couponForUi.storeName}"
                )
            }
            SaveScannedCouponResult.Kind.SAVED -> {
                sink.setUiState(ScannerUiState.Saved(result.couponForUi))
                Log.d(TAG, "Coupon saved with ID: ${result.savedCouponId}, store: ${result.couponForUi.storeName}")
            }
        }
    }

    private fun resolveImageUri(persisted: Uri?, original: Uri): String {
        return (persisted ?: original).toString()
    }

    private companion object {
        const val TAG = "ScannerPostExtraction"
    }
}

internal data class PendingPreview(
    val coupon: Coupon,
    val normalizedDescription: String,
    val llmStatus: LlmProgress,
    val debugSnapshot: ExtractionDebugSnapshot?
)
