package com.example.coupontracker.ui.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.example.coupontracker.data.util.CouponDedupUtils
import com.example.coupontracker.domain.usecase.SaveScannedCouponUseCase
import com.example.coupontracker.extraction.capture.DetectedCropCouponBuilder
import com.example.coupontracker.extraction.capture.DetectedCropFieldExtractor
import com.example.coupontracker.extraction.capture.toDetectedCropFieldExtraction
import com.example.coupontracker.ml.CouponInstance
import com.example.coupontracker.util.AnalyticsTracker
import java.util.Date

internal class ScannerMultiCouponBatchCoordinator(
    private val detectedCropFieldExtractor: DetectedCropFieldExtractor,
    private val detectedCropCouponBuilder: DetectedCropCouponBuilder,
    private val saveScannedCouponUseCase: SaveScannedCouponUseCase,
    private val analyticsTracker: AnalyticsTracker,
    private val persistCouponCrop: suspend (Bitmap) -> String?,
    private val releaseCouponInstance: (CouponInstance) -> Unit,
    private val setUiState: (ScannerUiState) -> Unit
) {
    private val manualOverrides = mutableMapOf<String, CouponInstance>()

    suspend fun processBatch(
        couponInstances: List<CouponInstance>,
        originalImageUri: String?,
        captureTimestamp: Date?,
        includeManualExtras: Boolean
    ) {
        val adjustedInstances = getManualAdjustedInstances(couponInstances, includeManualExtras)
        val processedResults = mutableListOf<CouponProcessingSummary>()

        for ((index, instance) in adjustedInstances.withIndex()) {
            try {
                val extractionResult = detectedCropFieldExtractor.extractTextFromFields(instance, captureTimestamp)
                val scopedImageUri = persistCouponCrop(instance.cropBitmap) ?: originalImageUri
                val coupon = detectedCropCouponBuilder.buildCoupon(
                    couponInstance = instance,
                    extraction = extractionResult.toDetectedCropFieldExtraction(),
                    imageUri = scopedImageUri,
                    captureTimestamp = captureTimestamp
                )
                val normalizedDescription = CouponDedupUtils.normalizeDescription(coupon.description)

                val saveResult = saveScannedCouponUseCase(
                    coupon = coupon,
                    normalizedDescription = normalizedDescription,
                    llmStatusName = extractionResult.llmStatus.name,
                    debugSnapshot = null
                )
                val savedCoupon = saveResult.couponForUi
                processedResults.add(CouponProcessingSummary(savedCoupon, extractionResult.llmStatus))

                Log.d(
                    TAG,
                    "Saved coupon ${processedResults.size}/${adjustedInstances.size}: ${coupon.redeemCode}"
                )

                analyticsTracker.trackEvent(
                    AnalyticsTracker.EVENT_COUPON_DETECTED,
                    mapOf(
                        "source" to "multi_coupon_batch",
                        "llm_status" to extractionResult.llmStatus.name,
                        "fields" to extractionResult.fields.size
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon $index", e)
                analyticsTracker.trackEvent(
                    AnalyticsTracker.EVENT_CAPTURE_FAILED,
                    mapOf(
                        "reason" to (e.message ?: "batch_error"),
                        "stage" to "multi_coupon"
                    )
                )
            } finally {
                releaseCouponInstance(instance)
            }
        }

        if (processedResults.isNotEmpty()) {
            setUiState(ScannerUiState.AllCouponsSaved(processedResults))
        } else {
            setUiState(ScannerUiState.Error("Failed to save any coupons"))
            analyticsTracker.trackEvent(
                AnalyticsTracker.EVENT_CAPTURE_FAILED,
                mapOf(
                    "reason" to "batch_no_results",
                    "stage" to "multi_coupon"
                )
            )
        }
    }

    @VisibleForTesting
    internal fun getManualAdjustedInstances(
        instances: List<CouponInstance>,
        includeManualExtras: Boolean
    ): List<CouponInstance> {
        if (manualOverrides.isEmpty()) {
            return instances
        }

        if (instances.isEmpty()) {
            return if (includeManualExtras) {
                manualOverrides.values.toList()
            } else {
                emptyList()
            }
        }

        val selectedIds = instances.mapTo(mutableSetOf()) { it.id }
        val adjusted = instances.map { instance ->
            manualOverrides[instance.id] ?: instance
        }.toMutableList()

        if (includeManualExtras) {
            manualOverrides.forEach { (id, override) ->
                if (selectedIds.add(id)) {
                    adjusted.add(override)
                }
            }
        }

        return adjusted
    }

    fun adjustedInstanceCount(instances: List<CouponInstance>, includeManualExtras: Boolean): Int {
        return getManualAdjustedInstances(instances, includeManualExtras).size
    }

    @VisibleForTesting
    internal fun setManualOverrideForTest(instance: CouponInstance) {
        manualOverrides[instance.id] = instance
    }

    private companion object {
        const val TAG = "ScannerMultiCouponBatch"
    }
}
