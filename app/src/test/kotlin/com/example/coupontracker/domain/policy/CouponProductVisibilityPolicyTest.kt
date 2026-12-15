package com.example.coupontracker.domain.policy

import com.example.coupontracker.data.model.Coupon
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CouponProductVisibilityPolicyTest {
    @Test
    fun `crop isolation failure is internal state not a coupon`() {
        val artifact = coupon().copy(extractionSource = "BATCH_CROP_ISOLATION_FAILED")

        assertFalse(CouponProductVisibilityPolicy.isUserCoupon(artifact))
    }

    @Test
    fun `legacy multi coupon review row is hidden`() {
        val artifact = coupon().copy(
            extractionStage = "MULTI_COUPON_IMPORT_REVIEW",
            cleanupError = "Multi-coupon image needs crop selection before full-image OCR"
        )

        assertFalse(CouponProductVisibilityPolicy.isUserCoupon(artifact))
    }

    @Test
    fun `real incomplete coupon remains user data`() {
        val coupon = coupon().copy(needsAttention = true)

        assertTrue(CouponProductVisibilityPolicy.isUserCoupon(coupon))
    }

    private fun coupon() = Coupon(
        storeName = "Example Store",
        description = "20% off",
        redeemCode = "SAVE20",
        imageUri = null
    )
}
