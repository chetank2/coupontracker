package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponProcessingStageLeaseDao
import com.example.coupontracker.domain.processing.BundleValidationDecision
import com.example.coupontracker.domain.processing.CANDIDATE_BUNDLE_VALIDATION_VERSION
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import javax.inject.Inject

class CandidateSessionFinalizer @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val leaseDao: CouponProcessingStageLeaseDao
) {
    suspend fun reconcileCandidate(sessionId: String, candidateId: String) {
        reconcileCandidate(sessionId, candidateId, activeLeaseAllowance = 0)
    }

    suspend fun reconcileCandidateWhileOwned(sessionId: String, candidateId: String) {
        reconcileCandidate(sessionId, candidateId, activeLeaseAllowance = 1)
    }

    private suspend fun reconcileCandidate(
        sessionId: String,
        candidateId: String,
        activeLeaseAllowance: Int
    ) {
        val session = sessionDao.getById(sessionId) ?: return
        val candidate = candidateDao.get(sessionId, candidateId) ?: return
        when {
            candidate.status in USER_REVIEW_STATUSES -> requireReview(sessionId, activeLeaseAllowance)
            session.rolloutMode == CandidatePipelineMode.SHADOW.name -> completeShadowSession(sessionId, activeLeaseAllowance)
            candidate.status == "FAILED" -> settleAfterCandidate(
                sessionId,
                candidate.rejectionReason ?: "CANDIDATE_FAILED",
                activeLeaseAllowance
            )
            candidate.status in COMMITTED_CANDIDATE_STATUSES ->
                settleAfterCandidate(sessionId, "", activeLeaseAllowance)
        }
    }
    suspend fun failCandidate(sessionId: String, candidateId: String, reason: String) {
        failCandidate(sessionId, candidateId, reason, 0)
    }

    suspend fun failCandidateWhileOwned(sessionId: String, candidateId: String, reason: String) {
        failCandidate(sessionId, candidateId, reason, 1)
    }

    private suspend fun failCandidate(
        sessionId: String,
        candidateId: String,
        reason: String,
        activeLeaseAllowance: Int
    ) {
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
        settleAfterCandidate(sessionId, reason, activeLeaseAllowance)
    }

    suspend fun completeShadowSession(sessionId: String) = completeShadowSession(sessionId, 0)

    private suspend fun completeShadowSession(sessionId: String, activeLeaseAllowance: Int) {
        val session = sessionDao.getById(sessionId) ?: return
        if (leaseDao.liveCount(sessionId, session.layoutRevision, System.currentTimeMillis()) > activeLeaseAllowance) return
        val candidates = candidateDao.getForRevision(sessionId, session.layoutRevision)
        if (candidates.any { it.status !in SHADOW_TERMINAL_STATUSES }) return
        val now = System.currentTimeMillis()
        sessionDao.settleActiveSessionCas(sessionId, session.layoutRevision, "COMPLETED", 0, 0,
            session.totalItems, "SHADOW_COMPARISON", null, null, now, now)
    }

    suspend fun requireReview(sessionId: String) = requireReview(sessionId, 0)

    private suspend fun requireReview(sessionId: String, activeLeaseAllowance: Int) {
        val session = sessionDao.getById(sessionId) ?: return
        if (leaseDao.liveCount(
                sessionId,
                session.layoutRevision,
                System.currentTimeMillis()
            ) > activeLeaseAllowance
        ) return
        val candidates = candidateDao.getForRevision(sessionId, session.layoutRevision)
        if (candidates.any { it.status !in REVIEW_SETTLED_STATUSES }) return
        val reviewCount = candidates.count { it.status in USER_REVIEW_STATUSES }
        val now = System.currentTimeMillis()
        sessionDao.settleActiveSessionCas(sessionId, session.layoutRevision, "REVIEW_REQUIRED", 0,
            reviewCount, session.totalItems, "CANDIDATE_REVIEW_READY", null, null, now, null)
    }

    private suspend fun settleAfterCandidate(
        sessionId: String,
        failureReason: String,
        activeLeaseAllowance: Int = 0
    ) {
        val session = sessionDao.getById(sessionId) ?: return
        if (leaseDao.liveCount(sessionId, session.layoutRevision, System.currentTimeMillis()) > activeLeaseAllowance) return
        val candidates = candidateDao.getForRevision(sessionId, session.layoutRevision)
        if (candidates.any { it.status !in TERMINAL_CANDIDATE_STATUSES }) return
        val committed = candidates.count { it.status in COMMITTED_CANDIDATE_STATUSES }
        val failedWithoutCommit = committed == 0 &&
            session.rolloutMode != CandidatePipelineMode.SHADOW.name
        val now = System.currentTimeMillis()
        sessionDao.settleActiveSessionCas(
            sessionId, session.layoutRevision,
            if (failedWithoutCommit) "FAILED" else "COMPLETED", committed, 0,
            session.totalItems,
            if (failedWithoutCommit) "NO_TRUSTED_CANDIDATE" else "CANDIDATE_PROCESSING_COMPLETE",
            if (failedWithoutCommit) "NO_TRUSTED_CANDIDATE" else null,
            if (failedWithoutCommit) failureReason.take(500) else null, now, now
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
