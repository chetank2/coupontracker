package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingSession

/** Pure safe-failure state used only after an owned layout worker is cancelled. */
internal object LayoutCancellationStatePolicy {
    const val FAILURE_CODE = "LAYOUT_CANCELLED"

    fun apply(session: CouponProcessingSession, now: Long): CouponProcessingSession = session.copy(
        status = "REVIEW_REQUIRED",
        failureCode = FAILURE_CODE,
        failureReason = "Layout processing was cancelled before ownership was resolved",
        lastCompletedStage = FAILURE_CODE,
        processedItems = session.totalItems,
        updatedAt = now,
        completedAt = null
    )
}
