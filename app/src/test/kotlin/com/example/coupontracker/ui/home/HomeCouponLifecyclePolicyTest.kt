package com.example.coupontracker.ui.home

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.model.CouponStatusFilter
import com.example.coupontracker.ui.model.ExpiryRange
import com.example.coupontracker.ui.model.FilterState
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCouponLifecyclePolicyTest {
    private val now = 1_800_000_000_000L

    @Test
    fun `used takes history precedence regardless of future or missing expiry`() {
        val result = HomeCouponLifecyclePolicy.partition(
            listOf(coupon(1, Coupon.Status.USED, now + 10_000), coupon(2, Coupon.Status.USED, null)), now
        )
        assertTrue(result.active.isEmpty())
        assertEquals(listOf(1L, 2L), result.expired.map { it.id })
    }

    @Test
    fun `active and history partition boundary expiry without overlap`() {
        val result = HomeCouponLifecyclePolicy.partition(
            listOf(
                coupon(1, Coupon.Status.ACTIVE, null), coupon(2, null, now + 1),
                coupon(3, Coupon.Status.ACTIVE, now), coupon(4, Coupon.Status.ACTIVE, now - 1)
            ), now
        )
        assertEquals(setOf(1L, 2L), result.active.mapTo(mutableSetOf()) { it.id })
        assertEquals(setOf(3L, 4L), result.expired.mapTo(mutableSetOf()) { it.id })
        assertTrue(result.active.map { it.id }.toSet().intersect(result.expired.map { it.id }.toSet()).isEmpty())
    }

    @Test
    fun `tab selection and raw counts keep queue separate from coupons`() {
        assertEquals(
            listOf(HomeLifecycleTab.IN_QUEUE, HomeLifecycleTab.ACTIVE, HomeLifecycleTab.EXPIRED),
            HomeLifecycleTab.entries
        )
        val result = HomeCouponLifecyclePolicy.partition(
            listOf(coupon(1, Coupon.Status.ACTIVE, null), coupon(2, Coupon.Status.USED, null)), now
        )
        assertTrue(HomeCouponLifecyclePolicy.couponsFor(result, HomeLifecycleTab.IN_QUEUE).isEmpty())
        assertEquals(listOf(1L), HomeCouponLifecyclePolicy.couponsFor(result, HomeLifecycleTab.ACTIVE).map { it.id })
        assertEquals(listOf(2L), HomeCouponLifecyclePolicy.couponsFor(result, HomeLifecycleTab.EXPIRED).map { it.id })
        assertEquals(HomeTabCounts(3, 1, 1), HomeCouponLifecyclePolicy.counts(result, 3))
    }

    @Test
    fun `per-item action eligibility hides ineffective restore for used expired coupon`() {
        assertEquals(
            CouponLifecycleActionEligibility(canMarkUsed = false, canRestore = true),
            HomeCouponLifecyclePolicy.actionEligibility(
                coupon(1, Coupon.Status.USED, now + 1),
                now
            )
        )
        assertEquals(
            CouponLifecycleActionEligibility(canMarkUsed = false, canRestore = false),
            HomeCouponLifecyclePolicy.actionEligibility(
                coupon(2, Coupon.Status.USED, now),
                now
            )
        )
        assertEquals(
            CouponLifecycleActionEligibility(canMarkUsed = true, canRestore = false),
            HomeCouponLifecyclePolicy.actionEligibility(
                coupon(3, Coupon.Status.ACTIVE, null),
                now
            )
        )
    }

    @Test
    fun `leaving active normalizes incompatible future filters`() {
        val activeFilters = FilterState(
            status = CouponStatusFilter.EXPIRING_SOON,
            expiryRange = ExpiryRange.SEVEN_DAYS,
            selectedStores = setOf("Store")
        )

        assertEquals(
            activeFilters,
            HomeCouponLifecyclePolicy.normalizeFiltersForTab(activeFilters, HomeLifecycleTab.ACTIVE)
        )
        val historyFilters = HomeCouponLifecyclePolicy.normalizeFiltersForTab(
            activeFilters,
            HomeLifecycleTab.EXPIRED
        )
        assertEquals(CouponStatusFilter.ALL, historyFilters.status)
        assertEquals(ExpiryRange.ALL, historyFilters.expiryRange)
        assertEquals(setOf("Store"), historyFilters.selectedStores)
    }

    private fun coupon(id: Long, status: String?, expiry: Long?) = Coupon(
        id = id, storeName = "Store $id", description = "Offer",
        expiryDate = expiry?.let(::Date), redeemCode = null, imageUri = null, status = status
    )
}
