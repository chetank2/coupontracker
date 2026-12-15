package com.example.coupontracker.worker

import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponProcessingStageLeaseDao
import com.example.coupontracker.domain.processing.BundleValidationDecision
import com.example.coupontracker.domain.processing.CANDIDATE_BUNDLE_VALIDATION_VERSION
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import javax.inject.Inject

internal enum class CandidateAttemptsExhaustedSettlement {
    REVIEW,
    SHADOW_FAILED,
    FAILED,
    COMMITTED_PRESERVED,
    NO_OP
}

class CandidateSessionFinalizer @Inject constructor(
    private val database: CouponDatabase,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val leaseDao: CouponProcessingStageLeaseDao,
    private val deadlineCanceller: CandidateDeadlineWorkCanceller? = null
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

    /**
     * Recovers a verification request whose durable attempt budget was already consumed.
     * The candidate and session are reconciled in one transaction so a replay cannot hide
     * an unresolved authoritative crop or overwrite a committed peer.
     */
    internal suspend fun settleAttemptsExhausted(
        sessionId: String,
        candidateId: String,
        fallbackReason: String = "CANDIDATE_ATTEMPTS_EXHAUSTED"
    ): CandidateAttemptsExhaustedSettlement {
        var cancelDeadline = false
        val settlement = database.withTransaction {
            val session = sessionDao.getById(sessionId)
                ?: return@withTransaction CandidateAttemptsExhaustedSettlement.NO_OP
            val candidate = candidateDao.get(sessionId, candidateId)
                ?: return@withTransaction CandidateAttemptsExhaustedSettlement.NO_OP
            if (candidate.layoutRevision != session.layoutRevision || session.completedAt != null ||
                session.status in setOf("COMPLETED", "FAILED")
            ) return@withTransaction CandidateAttemptsExhaustedSettlement.NO_OP

            val reason = candidate.rejectionReason
                ?.takeIf(String::isNotBlank)
                ?.take(500)
                ?: fallbackReason
            val mode = runCatching { CandidatePipelineMode.valueOf(session.rolloutMode) }
                .getOrDefault(CandidatePipelineMode.OFF)
            val now = System.currentTimeMillis()
            val outcome = when {
                candidate.status in COMMITTED_CANDIDATE_STATUSES ||
                    candidate.selectedCouponId != null ->
                    CandidateAttemptsExhaustedSettlement.COMMITTED_PRESERVED
                mode.isAuthoritative && candidate.status in EXHAUSTED_RECOVERABLE_STATUSES -> {
                    candidateDao.update(
                        candidate.copy(
                            status = "REVIEW_REQUIRED",
                            autoSaveEligible = false,
                            rejectionReason = reason,
                            bundleValidationDecision = BundleValidationDecision.REVIEW.name,
                            bundleValidationReason = reason,
                            bundleValidationVersion = CANDIDATE_BUNDLE_VALIDATION_VERSION,
                            updatedAt = now
                        )
                    )
                    CandidateAttemptsExhaustedSettlement.REVIEW
                }
                mode == CandidatePipelineMode.SHADOW &&
                    candidate.status !in TERMINAL_CANDIDATE_STATUSES -> {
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
                    CandidateAttemptsExhaustedSettlement.SHADOW_FAILED
                }
                mode == CandidatePipelineMode.OFF &&
                    candidate.status !in TERMINAL_CANDIDATE_STATUSES -> {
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
                    CandidateAttemptsExhaustedSettlement.FAILED
                }
                else -> CandidateAttemptsExhaustedSettlement.NO_OP
            }

            val candidates = candidateDao.getForRevision(sessionId, session.layoutRevision)
            val settledStatuses = if (mode.isAuthoritative) {
                REVIEW_SETTLED_STATUSES
            } else {
                TERMINAL_CANDIDATE_STATUSES
            }
            if (candidates.any { it.status !in settledStatuses }) return@withTransaction outcome

            val committed = candidates.count { it.status in COMMITTED_CANDIDATE_STATUSES }
            val reviewCount = candidates.count { it.status in USER_REVIEW_STATUSES }
            val terminalStatus = when {
                mode == CandidatePipelineMode.SHADOW -> "COMPLETED"
                mode.isAuthoritative && reviewCount > 0 -> "REVIEW_REQUIRED"
                committed > 0 -> "COMPLETED"
                else -> "FAILED"
            }
            val completedAt = now.takeIf { terminalStatus != "REVIEW_REQUIRED" }
            val failed = terminalStatus == "FAILED"
            sessionDao.settleActiveSessionCas(
                sessionId,
                session.layoutRevision,
                terminalStatus,
                committed,
                reviewCount,
                session.totalItems,
                when {
                    terminalStatus == "REVIEW_REQUIRED" -> "CANDIDATE_REVIEW_READY"
                    mode == CandidatePipelineMode.SHADOW -> "SHADOW_COMPARISON"
                    failed -> "NO_TRUSTED_CANDIDATE"
                    else -> "CANDIDATE_PROCESSING_COMPLETE"
                },
                "NO_TRUSTED_CANDIDATE".takeIf { failed },
                reason.takeIf { failed },
                now,
                completedAt
            )
            cancelDeadline = true
            outcome
        }
        if (cancelDeadline) cancelDeadlineIfSettled(sessionId)
        return settlement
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
        cancelDeadlineIfSettled(sessionId)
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
        val committed = candidates.count { it.status in COMMITTED_CANDIDATE_STATUSES }
        val now = System.currentTimeMillis()
        sessionDao.settleActiveSessionCas(sessionId, session.layoutRevision, "REVIEW_REQUIRED", committed,
            reviewCount, session.totalItems, "CANDIDATE_REVIEW_READY", null, null, now, null)
        cancelDeadlineIfSettled(sessionId)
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
        cancelDeadlineIfSettled(sessionId)
    }

    private suspend fun cancelDeadlineIfSettled(sessionId: String) {
        val session = sessionDao.getById(sessionId) ?: return
        if (session.status !in setOf("ACCEPTED", "PROPOSING", "AWAITING_LAYOUT", "EXTRACTING")) {
            deadlineCanceller?.cancel(
                sessionId,
                session.pipelineVersion,
                session.layoutRevision
            )
        }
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
        val REVIEW_SETTLED_STATUSES = USER_REVIEW_STATUSES + COMMITTED_CANDIDATE_STATUSES +
            setOf("PARTIAL_ONLY", "REJECTED", "FAILED")
        val EXHAUSTED_RECOVERABLE_STATUSES = setOf("SELECTED", "EXTRACTING")
    }
}
