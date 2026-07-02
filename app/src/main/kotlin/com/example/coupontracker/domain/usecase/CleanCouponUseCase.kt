package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.worker.CouponVerificationScheduler
import java.util.Date
import javax.inject.Inject

class CleanCouponUseCase @Inject constructor(
    private val repository: CouponRepository,
    private val verificationScheduler: CouponVerificationScheduler
) {
    suspend operator fun invoke(couponId: Long): Boolean {
        val coupon = repository.getCouponById(couponId) ?: return false
        repository.updateCoupon(
            coupon.copy(
                cleanupStatus = Coupon.CleanupStatus.PENDING,
                cleanupError = null,
                cleanupStartedAt = null,
                cleanupFinishedAt = null,
                updatedAt = Date()
            )
        )
        verificationScheduler.enqueueUserRequested(couponId)
        return true
    }
}
