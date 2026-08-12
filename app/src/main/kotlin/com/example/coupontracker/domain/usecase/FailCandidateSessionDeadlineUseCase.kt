package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSessionDao
import javax.inject.Inject

class FailCandidateSessionDeadlineUseCase @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao
) {
    suspend operator fun invoke(sessionId: String): Boolean =
        sessionDao.failReviewSessionAtDeadline(sessionId, System.currentTimeMillis()) == 1

    companion object {
        const val DEADLINE_MS = 180_000L
    }
}
