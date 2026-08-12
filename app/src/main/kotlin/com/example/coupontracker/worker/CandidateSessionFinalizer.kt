package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.processing.BundleValidationDecision
import com.example.coupontracker.domain.processing.CANDIDATE_BUNDLE_VALIDATION_VERSION
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import javax.inject.Inject

class CandidateSessionFinalizer @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao
) {
    suspend fun failCandidate(sessionId: String, candidateId: String, reason: String) {
        val candidate = candidateDao.get(sessionId, candidateId) ?: return
        val now = System.currentTimeMillis()
        if (candidate.status !in COMMITTED_CANDIDATE_STATUSES) {
            candidateDao.update(
                candidate.copy(
                    status = "FAILED",
                    autoSaveEligible = false,
                    rejectionReason = reason,
                    bundleValidationDecision = BundleValidationDecision.REJECT.name,
                    bundleValidationReason = reason,
                    bundleValidationVersion = CANDIDATE_BUNDLE_VALIDATION_VERSION,
                    updatedAt = now
                )
            )
        }
        settleAfterCandidate(sessionId, reason)
    }

    suspend fun completeShadowSession(sessionId: String) {
        val session = sessionDao.getById(sessionId) ?: return
        val candidates = candidateDao.getForSession(sessionId)
        if (candidates.any { it.status !in SHADOW_TERMINAL_STATUSES }) return
        val now = System.currentTimeMillis()
        sessionDao.update(
            session.copy(
                status = "COMPLETED",
                persistedCouponCount = 0,
                reviewCandidateCount = 0,
                processedItems = session.totalItems,
                lastCompletedStage = "SHADOW_COMPARISON",
                updatedAt = now,
                completedAt = now
            )
        )
    }

    suspend fun requireReview(sessionId: String) {
        val session = sessionDao.getById(sessionId) ?: return
        val candidates = candidateDao.getForSession(sessionId)
        if (candidates.any { it.status !in REVIEW_SETTLED_STATUSES }) return
        val reviewCount = candidates.count { it.status in USER_REVIEW_STATUSES }
        val now = System.currentTimeMillis()
        sessionDao.update(
            session.copy(
                status = "REVIEW_REQUIRED",
                persistedCouponCount = 0,
                reviewCandidateCount = reviewCount,
                processedItems = session.totalItems,
                lastCompletedStage = "CANDIDATE_REVIEW_READY",
                failureCode = null,
                failureReason = null,
                updatedAt = now,
                completedAt = null
            )
        )
    }

    private suspend fun settleAfterCandidate(sessionId: String, failureReason: String) {
        val session = sessionDao.getById(sessionId) ?: return
        val candidates = candidateDao.getForSession(sessionId)
        if (candidates.any { it.status !in TERMINAL_CANDIDATE_STATUSES }) return
        val committed = candidates.count { it.status in COMMITTED_CANDIDATE_STATUSES }
        val failedWithoutCommit = committed == 0 &&
            session.rolloutMode != CandidatePipelineMode.SHADOW.name
        val now = System.currentTimeMillis()
        sessionDao.update(
            session.copy(
                status = if (failedWithoutCommit) "FAILED" else "COMPLETED",
                reviewCandidateCount = 0,
                processedItems = session.totalItems,
                lastCompletedStage = if (failedWithoutCommit) {
                    "NO_TRUSTED_CANDIDATE"
                } else {
                    "CANDIDATE_PROCESSING_COMPLETE"
                },
                failureCode = if (failedWithoutCommit) "NO_TRUSTED_CANDIDATE" else null,
                failureReason = if (failedWithoutCommit) failureReason.take(500) else null,
                updatedAt = now,
                completedAt = now
            )
        )
    }

    private companion object {
        val COMMITTED_CANDIDATE_STATUSES = setOf("AUTO_SAVED", "COMMITTED")
        val TERMINAL_CANDIDATE_STATUSES = COMMITTED_CANDIDATE_STATUSES + setOf(
            "VALIDATED",
            "PARTIAL_ONLY",
            "REJECTED",
            "FAILED"
        )
        val SHADOW_TERMINAL_STATUSES = setOf("VALIDATED", "PARTIAL_ONLY", "REJECTED", "FAILED")
        val USER_REVIEW_STATUSES = setOf("VALIDATED", "REVIEW_REQUIRED")
        val REVIEW_SETTLED_STATUSES = USER_REVIEW_STATUSES + setOf("PARTIAL_ONLY", "REJECTED", "FAILED")
    }
}
