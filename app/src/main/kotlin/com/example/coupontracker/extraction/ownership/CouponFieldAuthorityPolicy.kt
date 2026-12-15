package com.example.coupontracker.extraction.ownership

import com.example.coupontracker.data.model.Coupon

/**
 * Decides whether OCR from the saved full image may mutate coupon fields.
 *
 * Multi-coupon review records contain candidate text from more than one card.
 * They must first acquire positive crop ownership before any candidate becomes
 * persisted field truth.
 */
class CouponFieldAuthorityPolicy {
    fun canMutateFromFullImageOcr(coupon: Coupon): Boolean {
        return !requiresOwnedCrop(coupon)
    }

    fun requiresOwnedCrop(coupon: Coupon): Boolean {
        val source = coupon.extractionSource.orEmpty()
        val stage = coupon.extractionStage.orEmpty()
        val evidence = coupon.debugVisionEvidence.orEmpty()
        return source == MULTI_COUPON_IMPORT_REVIEW ||
            stage == MULTI_COUPON_IMPORT_REVIEW ||
            coupon.layoutState == Coupon.LayoutState.MULTI_CARD ||
            evidence.contains("multi_coupon_import_review", ignoreCase = true) ||
            coupon.cleanupError.orEmpty().contains(
                "Multi-coupon image needs crop selection",
                ignoreCase = true
            )
    }

    private companion object {
        const val MULTI_COUPON_IMPORT_REVIEW = "MULTI_COUPON_IMPORT_REVIEW"
    }
}
