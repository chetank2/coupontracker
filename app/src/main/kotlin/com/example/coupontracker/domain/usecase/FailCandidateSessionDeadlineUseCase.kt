package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSessionDao
import javax.inject.Inject

class FailCandidateSessionDeadlineUseCase @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao
) {
    suspend operator fun invoke(sessionId: String): Boolean {
        val session = sessionDao.getById(sessionId) ?: return false
        return session.completedAt == null && session.status in ACTIVE_STATUSES
    }

    companion object {
        const val DEADLINE_MS = 180_000L
        private val ACTIVE_STATUSES = setOf("ACCEPTED", "PROPOSING", "AWAITING_LAYOUT", "EXTRACTING")
    }
}
