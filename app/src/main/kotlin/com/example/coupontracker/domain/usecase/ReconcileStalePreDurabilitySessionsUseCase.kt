package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSessionDao
import javax.inject.Inject

class ReconcileStalePreDurabilitySessionsUseCase @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao
) {
    suspend operator fun invoke(now: Long = System.currentTimeMillis()): Int =
        sessionDao.reconcileStalePreDurabilitySessions(
            staleBefore = now - STALE_AFTER_MS,
            now = now
        )

    companion object {
        const val STALE_AFTER_MS = 30 * 60 * 1_000L
    }
}
