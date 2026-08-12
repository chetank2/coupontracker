package com.example.coupontracker.domain.usecase

import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.data.util.CouponDedupUtils
import com.example.coupontracker.extraction.candidate.CandidateAutoSavePolicy
import com.example.coupontracker.extraction.candidate.CandidateBundleValidationInput
import com.example.coupontracker.domain.processing.BundleValidationDecision
import com.example.coupontracker.domain.processing.CANDIDATE_BUNDLE_VALIDATION_VERSION
import java.util.Date
import javax.inject.Inject

data class CandidateCommitResult(
    val couponId: Long,
    val alreadyCommitted: Boolean
)

class CommitProcessingCandidateUseCase @Inject constructor(
    private val database: CouponDatabase,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val evidenceDao: CouponCandidateFieldEvidenceDao,
    private val repository: CouponRepository
) {
    suspend operator fun invoke(
        sessionId: String,
        candidateId: String,
        coupon: Coupon,
        validation: CandidateBundleValidationInput,
        imagePhash: String? = null,
        imageSignature: String? = null
    ): CandidateCommitResult = database.withTransaction {
        val session = requireNotNull(sessionDao.getById(sessionId)) {
            "Processing session was not found"
        }
        val candidate = requireNotNull(candidateDao.get(sessionId, candidateId)) {
            "Processing candidate was not found"
        }
        candidate.selectedCouponId?.let { linkedCouponId ->
            if (repository.getCouponById(linkedCouponId) != null) {
                return@withTransaction CandidateCommitResult(
                    linkedCouponId,
                    alreadyCommitted = true
                )
            }
        }
        require(candidate.idempotencyKey != null) { "Candidate idempotency key is missing" }

        require(validation.mode.name == session.effectiveMode) {
            "Validation mode does not match the persisted effective session mode"
        }
        require(candidate.status == "VALIDATED") {
            "Candidate has not reached the validated state"
        }
        require(candidate.bundleValidationDecision == BundleValidationDecision.ACCEPT.name) {
            "Persisted candidate bundle was not accepted"
        }
        require(candidate.bundleValidationVersion == CANDIDATE_BUNDLE_VALIDATION_VERSION) {
            "Candidate bundle validation is missing or stale"
        }

        val decision = CandidateAutoSavePolicy.evaluate(
            // A valid direct link returned above. A remaining value is dangling and must not
            // suppress a guarded repair commit.
            validation.copy(alreadyCommittedCouponId = null)
        )
        require(decision.eligible) {
            "Candidate is not auto-saveable: ${decision.rejectionReason}"
        }
        require(candidate.boundaryValidated && !candidate.ownershipAmbiguous) {
            "Persisted candidate ownership is not valid"
        }
        require(candidate.cropArtifactUri != null) { "Candidate crop artifact is missing" }
        require(evidenceDao.acceptedCount(sessionId, candidateId) > 0) {
            "Candidate has no accepted field provenance"
        }
        require(
            evidenceDao.acceptedRequiredFieldCountWithAuthority(sessionId, candidateId) == 4
        ) {
            "Candidate required fields lack crop-scoped authority evidence"
        }
        if (validation.visualStateRequired) {
            require(evidenceDao.acceptedVisualStateVerificationCount(sessionId, candidateId) > 0) {
                "Candidate required visual state lacks accepted typed VLM evidence"
            }
        }

        val existingCouponId = candidateDao.getByIdempotencyKey(candidate.idempotencyKey)
            ?.selectedCouponId
        if (existingCouponId != null && repository.getCouponById(existingCouponId) != null) {
                finalizeCommitState(
                    session = session,
                    candidate = candidate,
                    couponId = existingCouponId,
                    candidateStatus = "COMMITTED"
                )
                return@withTransaction CandidateCommitResult(
                    existingCouponId,
                    alreadyCommitted = true
                )
        }

        val couponId = repository.saveOrMergeCoupon(
            coupon = coupon,
            normalizedDescription = CouponDedupUtils.normalizeDescription(coupon.description),
            imagePhash = imagePhash,
            imageSignature = imageSignature
        )
        val stored = requireNotNull(repository.getCouponById(couponId)) {
            "Repository did not return the committed coupon"
        }
        require(repositoryPreservedAcceptedFields(coupon, stored)) {
            "Repository sanitation downgraded an accepted candidate field"
        }

        finalizeCommitState(
            session = session,
            candidate = candidate,
            couponId = couponId,
            candidateStatus = "AUTO_SAVED"
        )
        CandidateCommitResult(couponId, alreadyCommitted = false)
    }

    private suspend fun finalizeCommitState(
        session: com.example.coupontracker.data.local.CouponProcessingSession,
        candidate: com.example.coupontracker.data.local.CouponProcessingCandidate,
        couponId: Long,
        candidateStatus: String
    ) {
        val now = System.currentTimeMillis()
        candidateDao.update(
            candidate.copy(
                status = candidateStatus,
                autoSaveEligible = true,
                selectedCouponId = couponId,
                updatedAt = now
            )
        )
        val candidates = candidateDao.getForSession(session.sessionId)
        val committedCount = candidates.mapNotNull { it.selectedCouponId }.distinct().size
        val reviewCount = candidates.count {
            it.status == "REVIEW_REQUIRED"
        }
        val complete = candidates.all {
            it.status in setOf(
                "AUTO_SAVED",
                "COMMITTED",
                "REVIEW_REQUIRED",
                "PARTIAL_ONLY",
                "REJECTED",
                "FAILED"
            )
        }
        sessionDao.update(
            session.copy(
                status = when {
                    !complete -> session.status
                    reviewCount > 0 -> "REVIEW_REQUIRED"
                    else -> "COMPLETED"
                },
                persistedCouponCount = committedCount,
                reviewCandidateCount = reviewCount,
                lastCompletedStage = "COMMIT",
                processedItems = if (complete) session.totalItems else session.processedItems,
                updatedAt = now,
                completedAt = if (complete && reviewCount == 0) now else session.completedAt
            )
        )
    }

    private fun repositoryPreservedAcceptedFields(expected: Coupon, stored: Coupon): Boolean =
        stored.storeName == expected.storeName &&
            stored.description == expected.description &&
            stored.redeemCode == expected.redeemCode &&
            stored.codeState == expected.codeState &&
            stored.expiryState == expected.expiryState &&
            datesEqual(stored.expiryDate, expected.expiryDate)

    private fun datesEqual(left: Date?, right: Date?): Boolean =
        left?.time == right?.time
}
