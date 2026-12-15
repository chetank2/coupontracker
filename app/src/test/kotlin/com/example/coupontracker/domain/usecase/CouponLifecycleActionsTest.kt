package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

class CouponLifecycleActionsTest {
    private val repository = mockk<CouponRepository>(relaxed = true)

    @Test
    fun `actions delegate to repository lifecycle contracts`() = runBlocking {
        val coupon = Coupon(id = 7, storeName = "Store", description = "Offer", redeemCode = null, imageUri = null)
        val actions = CouponLifecycleActions(repository)
        actions.markUsed(coupon.id)
        actions.restore(coupon.id)
        actions.delete(coupon)
        coVerify(exactly = 1) { repository.updateCouponStatus(7, Coupon.Status.USED) }
        coVerify(exactly = 1) { repository.updateCouponStatus(7, Coupon.Status.ACTIVE) }
        coVerify(exactly = 1) { repository.deleteCoupon(coupon) }
    }
}
