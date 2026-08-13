package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import javax.inject.Inject

class CouponLifecycleActions @Inject constructor(
    private val repository: CouponRepository
) {
    suspend fun markUsed(couponId: Long) {
        repository.updateCouponStatus(couponId, Coupon.Status.USED)
    }

    suspend fun restore(couponId: Long) {
        repository.updateCouponStatus(couponId, Coupon.Status.ACTIVE)
    }

    suspend fun delete(coupon: Coupon) {
        repository.deleteCoupon(coupon)
    }
}
