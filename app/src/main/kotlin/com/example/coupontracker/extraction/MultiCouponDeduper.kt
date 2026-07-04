package com.example.coupontracker.extraction

import android.util.Log
import com.example.coupontracker.data.util.CouponDedupUtils

internal class MultiCouponDeduper {
    fun dedupe(
        coupons: List<MultiCouponExtractionService.CouponWithConfidence>
    ): List<MultiCouponExtractionService.CouponWithConfidence> {
        val seen = mutableSetOf<String>()
        val deduped = mutableListOf<MultiCouponExtractionService.CouponWithConfidence>()
        for (coupon in coupons) {
            val codeKey = coupon.coupon.redeemCode?.uppercase()?.takeIf { it.isNotBlank() }
            val storeKey = coupon.coupon.storeName.trim().lowercase()
            val key = if (codeKey != null) {
                "$storeKey|code|$codeKey"
            } else {
                buildString {
                    append(storeKey)
                    append("|no_code|")
                    append(CouponDedupUtils.normalizeDescription(coupon.coupon.description))
                    append('|')
                    append(coupon.coupon.expiryDate?.time ?: "no_expiry")
                    append('|')
                    append(coupon.coupon.codeState)
                    append('|')
                    append(coupon.coupon.expiryState)
                }
            }
            if (seen.add(key)) {
                deduped.add(coupon)
            } else {
                Log.d(TAG, "Skipping duplicate coupon candidate for key=$key")
            }
        }
        return deduped
    }

    private companion object {
        private const val TAG = "MultiCouponDeduper"
    }
}
