package com.example.coupontracker.ui.viewmodel

import android.util.Log
import com.example.coupontracker.data.util.CouponDedupUtils

internal class ScannerPreviewCoordinator(
    private val postExtractionOrchestrator: ScannerPostExtractionOrchestrator,
    private val sink: Sink
) {
    internal interface Sink {
        var pendingPreview: PendingPreview?
        fun setUiState(state: ScannerUiState)
    }

    suspend fun confirmPreviewSave(updatedCoupon: com.example.coupontracker.data.model.Coupon? = null) {
        val preview = sink.pendingPreview ?: return
        val couponToPersist = updatedCoupon ?: preview.coupon
        val normalizedDescription = CouponDedupUtils.normalizeDescription(couponToPersist.description)

        try {
            postExtractionOrchestrator.persistCoupon(
                coupon = couponToPersist,
                normalizedDescription = normalizedDescription,
                llmStatus = preview.llmStatus,
                debugSnapshot = preview.debugSnapshot
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error saving preview coupon", e)
            sink.setUiState(ScannerUiState.Error("Error saving coupon: ${e.message}"))
        } finally {
            sink.pendingPreview = null
        }
    }

    fun clearPendingPreview() {
        sink.pendingPreview = null
    }

    private companion object {
        private const val TAG = "ScannerPreviewCoordinator"
    }
}
