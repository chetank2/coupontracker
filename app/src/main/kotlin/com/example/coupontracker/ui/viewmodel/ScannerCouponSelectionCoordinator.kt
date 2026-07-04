package com.example.coupontracker.ui.viewmodel

import android.util.Log
import com.example.coupontracker.ml.CouponInstance
import java.util.Date

internal class ScannerCouponSelectionCoordinator(
    private val postExtractionOrchestrator: ScannerPostExtractionOrchestrator,
    private val multiCouponBatchCoordinator: ScannerMultiCouponBatchCoordinator,
    private val captureTimestampProvider: (String?) -> Date?,
    private val setUiState: (ScannerUiState) -> Unit
) {
    suspend fun selectCoupon(selectedInstance: CouponInstance, originalImageUri: String?) {
        try {
            setUiState(ScannerUiState.Scanning())
            Log.d(TAG, "Processing selected coupon: ${selectedInstance.id}")

            postExtractionOrchestrator.processSingleCoupon(
                couponInstance = selectedInstance,
                imageUri = originalImageUri,
                persistImmediately = true,
                captureTimestamp = captureTimestampProvider(originalImageUri)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error processing selected coupon", e)
            setUiState(ScannerUiState.Error("Error processing selected coupon: ${e.message}"))
        }
    }

    suspend fun processAllCoupons(couponInstances: List<CouponInstance>, originalImageUri: String?) {
        processBatch(
            couponInstances = couponInstances,
            originalImageUri = originalImageUri,
            includeManualExtras = true,
            actionLabel = "all"
        )
    }

    suspend fun processSelectedCoupons(couponInstances: List<CouponInstance>, originalImageUri: String?) {
        processBatch(
            couponInstances = couponInstances,
            originalImageUri = originalImageUri,
            includeManualExtras = false,
            actionLabel = "selected"
        )
    }

    private suspend fun processBatch(
        couponInstances: List<CouponInstance>,
        originalImageUri: String?,
        includeManualExtras: Boolean,
        actionLabel: String
    ) {
        try {
            setUiState(ScannerUiState.Scanning())
            val adjustedCount = multiCouponBatchCoordinator.adjustedInstanceCount(
                couponInstances,
                includeManualExtras = includeManualExtras
            )
            Log.d(
                TAG,
                "Processing $adjustedCount $actionLabel coupon(s) (requested ${couponInstances.size})"
            )

            multiCouponBatchCoordinator.processBatch(
                couponInstances = couponInstances,
                originalImageUri = originalImageUri,
                captureTimestamp = captureTimestampProvider(originalImageUri),
                includeManualExtras = includeManualExtras
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error processing $actionLabel coupons", e)
            setUiState(ScannerUiState.Error("Error processing coupons: ${e.message}"))
        }
    }

    private companion object {
        private const val TAG = "ScannerCouponSelection"
    }
}
