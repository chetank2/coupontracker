package com.example.coupontracker.ui.home

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.model.CouponStatusFilter
import com.example.coupontracker.ui.model.ExpiryRange
import com.example.coupontracker.ui.model.FilterState

enum class HomeLifecycleTab {
    IN_QUEUE,
    ACTIVE,
    EXPIRED
}

data class HomeTabCounts(
    val inQueue: Int = 0,
    val active: Int = 0,
    val expired: Int = 0
)

data class CouponLifecyclePartition(
    val active: List<Coupon>,
    val expired: List<Coupon>
) {
    init {
        require(active.map { it.id }.toSet().intersect(expired.map { it.id }.toSet()).isEmpty())
    }
}

data class CouponLifecycleActionEligibility(
    val canMarkUsed: Boolean,
    val canRestore: Boolean,
    val canDelete: Boolean = true
)

/** Pure lifecycle ownership for Home. USED takes precedence over expiry. */
object HomeCouponLifecyclePolicy {
    fun partition(coupons: List<Coupon>, nowMillis: Long): CouponLifecyclePartition {
        val (expired, active) = coupons.partition { coupon ->
            coupon.status.equals(Coupon.Status.USED, ignoreCase = true) ||
                coupon.expiryDate?.time?.let { it <= nowMillis } == true
        }
        return CouponLifecyclePartition(active = active, expired = expired)
    }

    fun couponsFor(
        partition: CouponLifecyclePartition,
        tab: HomeLifecycleTab
    ): List<Coupon> = when (tab) {
        HomeLifecycleTab.IN_QUEUE -> emptyList()
        HomeLifecycleTab.ACTIVE -> partition.active
        HomeLifecycleTab.EXPIRED -> partition.expired
    }

    fun counts(
        partition: CouponLifecyclePartition,
        queueCount: Int
    ): HomeTabCounts = HomeTabCounts(
        inQueue = queueCount,
        active = partition.active.size,
        expired = partition.expired.size
    )

    fun actionEligibility(
        coupon: Coupon,
        nowMillis: Long
    ): CouponLifecycleActionEligibility {
        val used = coupon.status.equals(Coupon.Status.USED, ignoreCase = true)
        val dateExpired = coupon.expiryDate?.time?.let { it <= nowMillis } == true
        return CouponLifecycleActionEligibility(
            canMarkUsed = !used && !dateExpired,
            canRestore = used && !dateExpired
        )
    }

    fun normalizeFiltersForTab(
        filters: FilterState,
        tab: HomeLifecycleTab
    ): FilterState = if (tab == HomeLifecycleTab.ACTIVE) {
        filters
    } else {
        filters.copy(
            status = CouponStatusFilter.ALL,
            expiryRange = ExpiryRange.ALL
        )
    }
}
