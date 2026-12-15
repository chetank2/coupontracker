package com.example.coupontracker.ui.viewmodel

import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.feedback.ValidatorFeedbackRecorder
import com.example.coupontracker.universal.ExtractionContext
import com.example.coupontracker.universal.UniversalExtractionResult
import com.example.coupontracker.universal.UniversalExtractionService
import com.example.coupontracker.util.DateParser
import com.example.coupontracker.util.ExtractionMethod
import com.example.coupontracker.util.ExtractionPerformanceMonitor
import com.example.coupontracker.util.FeedbackType
import com.example.coupontracker.util.GenericFieldHeuristics

internal class ScannerFeedbackCoordinator(
    private val performanceMonitor: ExtractionPerformanceMonitor,
    private val universalExtractionService: UniversalExtractionService,
    private val validatorFeedbackRecorder: ValidatorFeedbackRecorder,
    private val fieldHeuristics: GenericFieldHeuristics = GenericFieldHeuristics,
    private val sink: Sink
) {
    internal interface Sink {
        var lastExtractionResult: Pair<UniversalExtractionResult, String>?
        var pendingPreview: PendingPreview?
        fun setUiState(state: ScannerUiState)
    }

    suspend fun confirmExtractionCorrect() {
        sink.lastExtractionResult?.let { (extractionResult, ocrText) ->
            try {
                Log.d(TAG, "User confirmed extraction is correct - learning from success")
                performanceMonitor.recordUserFeedback(
                    method = ExtractionMethod.UNIVERSAL_EXTRACTION,
                    feedbackType = FeedbackType.CONFIRMED_CORRECT,
                    correctedFields = emptySet()
                )

                universalExtractionService.learnFromSuccess(
                    extractionResult = extractionResult,
                    originalText = ocrText,
                    context = buildFeedbackContext()
                )

                sink.lastExtractionResult = null
            } catch (e: Exception) {
                Log.e(TAG, "Error learning from positive feedback", e)
            }
        }
    }

    suspend fun submitExtractionCorrection(
        correctedStoreName: String?,
        correctedCode: String?,
        correctedDetail: String?,
        correctedExpiry: String?
    ) {
        sink.lastExtractionResult?.let { (extractionResult, ocrText) ->
            try {
                Log.d(TAG, "User submitted corrections - learning from feedback")
                val correctedFields = buildSet {
                    if (!correctedStoreName.isNullOrBlank()) add("storeName")
                    if (!correctedCode.isNullOrBlank()) add("redeemCode")
                    if (!correctedDetail.isNullOrBlank()) add("cashback")
                    if (!correctedExpiry.isNullOrBlank()) add("expiryDate")
                }

                performanceMonitor.recordUserFeedback(
                    method = ExtractionMethod.UNIVERSAL_EXTRACTION,
                    feedbackType = FeedbackType.SUBMITTED_CORRECTIONS,
                    correctedFields = correctedFields
                )

                val parsedExpiry = correctedExpiry?.let(DateParser::parseDate)
                val correctedCoupon = applyCorrections(
                    coupon = extractionResult.coupon,
                    correctedStoreName = correctedStoreName,
                    correctedCode = correctedCode,
                    correctedDetail = correctedDetail,
                    parsedExpiry = parsedExpiry
                )

                universalExtractionService.learnFromCorrection(
                    extractionResult = extractionResult,
                    correctedCoupon = correctedCoupon,
                    originalText = ocrText,
                    context = buildFeedbackContext()
                )

                validatorFeedbackRecorder.recordUserCorrection(
                    rawOcrText = ocrText,
                    extractionResult = extractionResult,
                    correctedCoupon = correctedCoupon,
                    metadata = mapOf(
                        "source" to TAG,
                        "strategy" to ExtractionMethod.UNIVERSAL_EXTRACTION.name
                    )
                )

                sink.pendingPreview?.let { preview ->
                    val updatedCoupon = applyCorrections(
                        coupon = preview.coupon,
                        correctedStoreName = correctedStoreName,
                        correctedCode = correctedCode,
                        correctedDetail = correctedDetail,
                        parsedExpiry = parsedExpiry
                    )
                    sink.pendingPreview = preview.copy(coupon = updatedCoupon)
                    sink.setUiState(ScannerUiState.Success(updatedCoupon, preview.llmStatus))
                }

                sink.lastExtractionResult = null
            } catch (e: Exception) {
                Log.e(TAG, "Error learning from correction feedback", e)
            }
        }
    }

    fun canCollectFeedback(): Boolean = sink.lastExtractionResult != null

    private fun applyCorrections(
        coupon: Coupon,
        correctedStoreName: String?,
        correctedCode: String?,
        correctedDetail: String?,
        parsedExpiry: java.util.Date?
    ): Coupon {
        var corrected = coupon.copy(
            storeName = correctedStoreName ?: coupon.storeName,
            redeemCode = correctedCode
        )
        if (!correctedDetail.isNullOrBlank()) {
            corrected = corrected.withAdditionalDetails(correctedDetail)
        }
        if (parsedExpiry != null) {
            corrected = corrected.copy(expiryDate = parsedExpiry)
        }
        return corrected
    }

    private fun buildFeedbackContext(): ExtractionContext {
        val priorStore = sink.lastExtractionResult
            ?.first
            ?.coupon
            ?.storeName
            ?.takeIf { it.isNotBlank() && !fieldHeuristics.isGenericOrMissing(it) }

        return ExtractionContext(
            brandHint = priorStore,
            previousSuccesses = priorStore?.let { listOf(it) } ?: emptyList()
        )
    }

    private companion object {
        private const val TAG = "ScannerFeedback"
    }
}
