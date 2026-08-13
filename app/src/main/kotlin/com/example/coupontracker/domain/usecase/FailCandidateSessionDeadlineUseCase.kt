package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import javax.inject.Inject

class FailCandidateSessionDeadlineUseCase @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao,
    private val stageLeaseCoordinator: CandidateStageLeaseCoordinator
) {
    suspend operator fun invoke(sessionId: String): Boolean {
        val session = sessionDao.getById(sessionId) ?: return false
        val now = System.currentTimeMillis()
        if (stageLeaseCoordinator.hasLiveLease(sessionId, session.layoutRevision, now)) return false
        return sessionDao.settleTerminalIfNoLiveLease(
            sessionId = sessionId,
            layoutRevision = session.layoutRevision,
            terminalStatus = "FAILED",
            failureCode = "CANDIDATE_SESSION_DEADLINE_EXCEEDED",
            failureReason = "Candidate processing exceeded the foreground review deadline",
            completedStage = "SESSION_DEADLINE",
            now = now
        ) == 1
    }

    companion object {
        const val DEADLINE_MS = 180_000L
    }
}
