package com.example.coupontracker.data.repository

import com.example.coupontracker.data.model.Coupon

/** One DAO emission split into user-visible coupons and retained unsafe artifacts. */
data class CouponCollectionSnapshot(
    val visible: List<Coupon>,
    val hiddenUnsafe: List<Coupon>
)
