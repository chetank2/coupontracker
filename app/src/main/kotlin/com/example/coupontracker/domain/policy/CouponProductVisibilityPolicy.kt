package com.example.coupontracker.domain.policy

import com.example.coupontracker.data.model.Coupon

/** Keeps internal extraction failures out of the user's coupon collection. */
object CouponProductVisibilityPolicy {
    fun isUserCoupon(coupon: Coupon): Boolean = !isProcessingArtifact(coupon)

    fun isProcessingArtifact(coupon: Coupon): Boolean {
        val markers = listOf(
            coupon.extractionSource,
            coupon.extractionStage,
            coupon.storeNameSource
        ).filterNotNull().map { it.uppercase() }

        return markers.any { marker -> marker in INTERNAL_MARKERS } ||
            coupon.debugVisionEvidence.orEmpty().contains(
                "multi_coupon_import_review",
                ignoreCase = true
            ) ||
            coupon.cleanupError.orEmpty().contains(
                "crop selection before full-image OCR",
                ignoreCase = true
            )
    }

    private val INTERNAL_MARKERS = setOf(
        "MULTI_COUPON_IMPORT_REVIEW",
        "BATCH_CROP_ISOLATION_FAILED",
        "UNOWNED_CANDIDATE"
    )
}
