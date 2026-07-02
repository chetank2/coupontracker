package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.worker.CouponVerificationScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanCouponUseCaseTest {

    @Test
    fun `explicit clean marks pending and enqueues user requested verification`() = runTest {
        val repository = mockk<CouponRepository>()
        val scheduler = mockk<CouponVerificationScheduler>()
        val coupon = Coupon(
            id = 42L,
            storeName = "LENSKART",
            description = "Free Home Eye",
            redeemCode = null,
            imageUri = null,
            cleanupStatus = Coupon.CleanupStatus.FAILED,
            cleanupError = "Check details"
        )
        coEvery { repository.getCouponById(42L) } returns coupon
        coEvery { repository.updateCoupon(any()) } returns Unit
        coEvery { scheduler.enqueueUserRequested(42L) } returns Unit

        val result = CleanCouponUseCase(repository, scheduler).invoke(42L)

        assertTrue(result)
        coVerify {
            repository.updateCoupon(
                match {
                    it.id == 42L &&
                        it.cleanupStatus == Coupon.CleanupStatus.PENDING &&
                        it.cleanupError == null &&
                        it.cleanupStartedAt == null &&
                        it.cleanupFinishedAt == null
                }
            )
            scheduler.enqueueUserRequested(42L)
        }
        coVerify(exactly = 0) { scheduler.enqueueAutomatic(any()) }
    }

    @Test
    fun `missing coupon does not enqueue verification`() = runTest {
        val repository = mockk<CouponRepository>()
        val scheduler = mockk<CouponVerificationScheduler>(relaxed = true)
        coEvery { repository.getCouponById(99L) } returns null

        val result = CleanCouponUseCase(repository, scheduler).invoke(99L)

        assertEquals(false, result)
        coVerify(exactly = 0) { scheduler.enqueueUserRequested(any()) }
        coVerify(exactly = 0) { scheduler.enqueueAutomatic(any()) }
    }
}
