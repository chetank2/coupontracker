package com.example.coupontracker.ui.viewmodel

import android.util.Log
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.data.util.CouponDedupUtils

internal class ScannerPreviewCoordinator(
    private val couponRepository: CouponRepository,
    private val postExtractionOrchestrator: ScannerPostExtractionOrchestrator,
    private val sink: Sink
) {
    internal interface Sink {
        var pendingPreview: PendingPreview?
        var pendingMultiCouponPreview: List<CouponProcessingSummary>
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

    suspend fun confirmMultiCouponPreviewSave() {
        val previews = sink.pendingMultiCouponPreview
        if (previews.isEmpty()) return

        val processedResults = mutableListOf<CouponProcessingSummary>()
        try {
            for (preview in previews) {
                val savedId = postExtractionOrchestrator.persistCoupon(
                    coupon = preview.coupon,
                    normalizedDescription = CouponDedupUtils.normalizeDescription(preview.coupon.description),
                    llmStatus = preview.llmStatus,
                    debugSnapshot = null
                )
                val savedCoupon = couponRepository.getCouponById(savedId) ?: preview.coupon.copy(id = savedId)
                processedResults.add(
                    CouponProcessingSummary(
                        coupon = savedCoupon,
                        llmStatus = preview.llmStatus
                    )
                )
            }
            sink.setUiState(ScannerUiState.AllCouponsSaved(processedResults))
        } catch (e: Exception) {
            Log.e(TAG, "Error saving multi-coupon preview", e)
            sink.setUiState(ScannerUiState.Error("Error saving coupons: ${e.message}"))
        } finally {
            sink.pendingMultiCouponPreview = emptyList()
        }
    }

    fun clearPendingPreview() {
        sink.pendingPreview = null
        sink.pendingMultiCouponPreview = emptyList()
    }

    private companion object {
        private const val TAG = "ScannerPreviewCoordinator"
    }
}
