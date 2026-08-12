package com.example.coupontracker.domain.usecase

import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.data.util.CouponDedupUtils
import java.util.Date
import javax.inject.Inject

/** User-confirmed recovery for a persisted ambiguous candidate. */
class ResolveCandidateReviewUseCase @Inject constructor(
    private val database: CouponDatabase,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val evidenceDao: CouponCandidateFieldEvidenceDao,
    private val repository: CouponRepository
) {
    suspend fun accept(
        sessionId: String,
        candidateId: String,
        coupon: Coupon
    ): Long = database.withTransaction {
        val session = requireNotNull(sessionDao.getById(sessionId))
        val candidate = requireRecoverableCandidate(sessionId, candidateId)
        candidate.selectedCouponId?.let { return@withTransaction it }

        val now = System.currentTimeMillis()
        evidenceDao.insertAll(userEvidence(sessionId, candidateId, coupon, now))
        val couponId = repository.saveOrMergeCoupon(
            coupon = coupon,
            normalizedDescription = CouponDedupUtils.normalizeDescription(coupon.description),
            imagePhash = null,
            imageSignature = null
        )
        candidateDao.update(
            candidate.copy(
                status = "COMMITTED",
                autoSaveEligible = false,
                selectedCouponId = couponId,
                rejectionReason = null,
                bundleValidationDecision = "REVIEW",
                bundleValidationReason = "USER_CONFIRMED",
                updatedAt = now
            )
        )
        settleSession(session, now)
        couponId
    }

    suspend fun reject(sessionId: String, candidateId: String) = database.withTransaction {
        val session = sessionDao.getById(sessionId) ?: return@withTransaction
        val candidate = candidateDao.get(sessionId, candidateId) ?: return@withTransaction
        if (candidate.selectedCouponId != null || candidate.status !in RECOVERABLE_STATUSES) {
            return@withTransaction
        }
        val now = System.currentTimeMillis()
        candidateDao.update(
            candidate.copy(
                status = "REJECTED",
                autoSaveEligible = false,
                rejectionReason = "USER_REJECTED",
                bundleValidationDecision = "REJECT",
                bundleValidationReason = "USER_REJECTED",
                updatedAt = now
            )
        )
        settleSession(session, now)
    }

    private suspend fun requireRecoverableCandidate(
        sessionId: String,
        candidateId: String
    ): CouponProcessingCandidate {
        val candidate = requireNotNull(candidateDao.get(sessionId, candidateId))
        require(candidate.status in RECOVERABLE_STATUSES || candidate.selectedCouponId != null) {
            "Candidate is not awaiting user review"
        }
        return candidate
    }

    private suspend fun settleSession(session: CouponProcessingSession, now: Long) {
        val candidates = candidateDao.getForSession(session.sessionId)
        val remainingReview = candidates.count { it.status in RECOVERABLE_STATUSES }
        val committedCount = candidates.mapNotNull { it.selectedCouponId }.distinct().size
        sessionDao.update(
            session.copy(
                status = if (remainingReview == 0) "COMPLETED" else "REVIEW_REQUIRED",
                persistedCouponCount = committedCount,
                reviewCandidateCount = remainingReview,
                rejectedCandidateCount = candidates.count { it.status == "REJECTED" },
                lastCompletedStage = "USER_REVIEW",
                failureCode = if (remainingReview == 0) null else session.failureCode,
                failureReason = if (remainingReview == 0) null else session.failureReason,
                processedItems = if (remainingReview == 0) session.totalItems else session.processedItems,
                updatedAt = now,
                completedAt = if (remainingReview == 0) now else null
            )
        )
    }

    private fun userEvidence(
        sessionId: String,
        candidateId: String,
        coupon: Coupon,
        now: Long
    ): List<CouponCandidateFieldEvidence> = listOf(
        evidence(sessionId, candidateId, "STORE", coupon.storeName, null, now),
        evidence(sessionId, candidateId, "OFFER", coupon.description, null, now),
        evidence(
            sessionId,
            candidateId,
            "CODE",
            coupon.redeemCode,
            coupon.redeemCode?.let { null } ?: "NOT_PROVIDED",
            now
        ),
        evidence(
            sessionId,
            candidateId,
            "EXPIRY",
            coupon.expiryDate?.time?.toString(),
            coupon.expiryDate?.let { null } ?: "NOT_PROVIDED",
            now
        )
    )

    private fun evidence(
        sessionId: String,
        candidateId: String,
        fieldType: String,
        value: String?,
        absence: String?,
        now: Long
    ) = CouponCandidateFieldEvidence(
        evidenceId = "$sessionId:$candidateId:user:$fieldType",
        sessionId = sessionId,
        candidateId = candidateId,
        fieldType = fieldType,
        proposedValue = value,
        absenceState = absence,
        source = "USER",
        confidence = 1.0,
        extractionStrategy = "USER_REVIEW",
        status = "ACCEPTED",
        reason = "USER_CONFIRMED",
        createdAt = now,
        updatedAt = now
    )

    private companion object {
        val RECOVERABLE_STATUSES = setOf("VALIDATED", "REVIEW_REQUIRED", "FAILED")
    }
}
