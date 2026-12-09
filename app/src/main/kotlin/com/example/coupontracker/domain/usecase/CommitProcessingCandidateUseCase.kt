package com.example.coupontracker.domain.usecase

import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponCandidateOcrSpanDao
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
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

internal enum class ReviewCommitFailurePoint {
    AFTER_COMMITTING_CLAIM,
    AFTER_EVIDENCE,
    AFTER_REPOSITORY_SAVE
}

internal class ReviewCommitInjectedFailure(point: ReviewCommitFailurePoint) :
    IllegalStateException("Injected review commit failure at $point")

class CommitProcessingCandidateUseCase @Inject constructor(
    private val database: CouponDatabase,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val evidenceDao: CouponCandidateFieldEvidenceDao,
    private val candidateOcrSpanDao: CouponCandidateOcrSpanDao,
    private val boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao,
    private val repository: CouponRepository
) {
    suspend fun commitReviewed(
        sessionId: String,
        candidateId: String,
        coupon: Coupon,
        userEvidence: List<CouponCandidateFieldEvidence>
    ): CandidateCommitResult = commitReviewedForTest(
        sessionId,
        candidateId,
        coupon,
        userEvidence,
        null
    )

    internal suspend fun commitReviewedForTest(
        sessionId: String,
        candidateId: String,
        coupon: Coupon,
        userEvidence: List<CouponCandidateFieldEvidence>,
        failAt: ReviewCommitFailurePoint?
    ): CandidateCommitResult = database.withTransaction {
        val session = requireNotNull(sessionDao.getById(sessionId))
        val candidate = requireNotNull(candidateDao.get(sessionId, candidateId))
        candidate.selectedCouponId?.let {
            return@withTransaction CandidateCommitResult(it, alreadyCommitted = true)
        }
        val persistedEvidence = evidenceDao.getForCandidate(sessionId, candidateId)
        val decision = CandidateReviewSaveEligibilityPolicy.evaluate(
            CandidateReviewSaveEligibilityInput(
                activeRevision = session.layoutRevision,
                candidate = candidate,
                acceptedBoundaryEvidenceCount = boundaryEvidenceDao.acceptedCount(sessionId, candidateId),
                hasNonBlankRawCropEvidence = persistedEvidence.hasAcceptedNonBlankRawCropOcr(),
                coupon = coupon,
                expirySupportedByCropOcr = coupon.expiryDate == null || persistedEvidence.any {
                    it.fieldType == "EXPIRY" && it.source == "OCR" && it.status == "ACCEPTED" &&
                        it.proposedValue == coupon.expiryDate.time.toString()
                },
                sourceWidth = session.sourceWidth,
                sourceHeight = session.sourceHeight
            )
        )
        require(decision.eligible) { "Candidate cannot be saved: ${decision.reason}" }
        require(
            candidate.ownershipSource == "USER_CROP" ||
                persistedEvidence.any {
                    it.source == "OCR" && it.status == "ACCEPTED" &&
                        it.fieldType == "RAW_CROP_OCR"
                }
        ) { "Candidate has no typed review ownership source" }
        val now = System.currentTimeMillis()
        require(candidateDao.claimReviewCommitCas(sessionId, candidateId, session.layoutRevision, now) == 1) {
            "Candidate review decision is already owned"
        }
        failIfRequested(failAt, ReviewCommitFailurePoint.AFTER_COMMITTING_CLAIM)
        evidenceDao.supersedeAcceptedExtractionEvidence(sessionId, candidateId, now)
        evidenceDao.insertAll(userEvidence)
        failIfRequested(failAt, ReviewCommitFailurePoint.AFTER_EVIDENCE)
        val couponId = repository.saveOrMergeCoupon(
            coupon,
            CouponDedupUtils.normalizeDescription(coupon.description),
            null,
            null
        )
        failIfRequested(failAt, ReviewCommitFailurePoint.AFTER_REPOSITORY_SAVE)
        val stored = requireNotNull(repository.getCouponById(couponId))
        require(repositoryPreservedAcceptedFields(coupon, stored)) {
            "Repository sanitation downgraded an accepted candidate field"
        }
        val owned = requireNotNull(candidateDao.get(sessionId, candidateId))
        require(owned.status == "COMMITTING" && owned.selectedCouponId == null)
        candidateDao.update(
            owned.copy(
                status = "COMMITTED",
                autoSaveEligible = false,
                selectedCouponId = couponId,
                rejectionReason = null,
                bundleValidationDecision = "REVIEW",
                bundleValidationReason = "USER_CONFIRMED",
                updatedAt = now
            )
        )
        settleReviewedGraph(sessionId, session.layoutRevision, now)
        CandidateCommitResult(couponId, alreadyCommitted = false)
    }

    private fun failIfRequested(
        requested: ReviewCommitFailurePoint?,
        current: ReviewCommitFailurePoint
    ) {
        if (requested == current) throw ReviewCommitInjectedFailure(current)
    }

    private suspend fun settleReviewedGraph(sessionId: String, revision: Int, now: Long) {
        val current = requireNotNull(sessionDao.getById(sessionId))
        val active = candidateDao.getForRevision(sessionId, revision)
            .filter { it.supersededByCandidateId == null }
        val remaining = active.count { it.status in setOf("VALIDATED", "REVIEW_REQUIRED") }
        val committed = active.mapNotNull { it.selectedCouponId }.distinct().size
        check(sessionDao.settleReviewSessionCas(
            sessionId,
            revision,
            if (remaining == 0) "COMPLETED" else "REVIEW_REQUIRED",
            committed,
            remaining,
            active.count { it.status == "REJECTED" },
            if (remaining == 0) current.totalItems else current.processedItems,
            if (remaining == 0) null else current.failureCode,
            if (remaining == 0) null else current.failureReason,
            now,
            if (remaining == 0) now else null
        ) == 1) { "Review session changed before settlement" }
    }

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
        require(candidate.layoutRevision == session.layoutRevision) {
            "Candidate is not in the active layout revision"
        }
        require(session.completedAt == null && session.status !in setOf("COMPLETED", "FAILED")) {
            "Processing session is no longer active"
        }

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
        require(boundaryEvidenceDao.acceptedCount(sessionId, candidateId) > 0) {
            "Candidate has no accepted typed boundary evidence"
        }
        require(candidate.cropArtifactUri != null) { "Candidate crop artifact is missing" }
        requireCurrentAcceptedBundle(sessionId, candidateId, coupon)
        if (validation.visualStateRequired) {
            require(evidenceDao.acceptedVisualStateVerificationCount(sessionId, candidateId) > 0) {
                "Candidate required visual state lacks accepted typed VLM evidence"
            }
        }

        require(
            candidateDao.claimCommitCas(
                sessionId = sessionId,
                candidateId = candidateId,
                layoutRevision = session.layoutRevision,
                now = System.currentTimeMillis()
            ) == 1
        ) { "Candidate commit is already owned or no longer eligible" }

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
        val candidates = candidateDao.getForRevision(session.sessionId, session.layoutRevision)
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

    private suspend fun requireCurrentAcceptedBundle(
        sessionId: String,
        candidateId: String,
        coupon: Coupon
    ) {
        val currentSpanIds = candidateOcrSpanDao.getForCandidate(sessionId, candidateId)
            .mapTo(hashSetOf()) { it.spanId }
        require(currentSpanIds.isNotEmpty()) { "Candidate has no current crop OCR snapshot" }
        val accepted = evidenceDao.getForCandidate(sessionId, candidateId).filter {
            it.status == "ACCEPTED" && it.source in EXTRACTION_EVIDENCE_SOURCES
        }

        fun spanIds(row: CouponCandidateFieldEvidence): Set<String> =
            EVIDENCE_SPAN_ID.findAll(row.ocrSpanIdsJson)
                .map { it.groupValues[1] }
                .toSet()

        fun currentOcr(field: String, value: String?, absence: String? = null): Boolean {
            val fieldRows = accepted.filter { it.source == "OCR" && it.fieldType == field }
            val current = fieldRows.filter { row ->
                row.proposedValue == value && row.absenceState == absence &&
                    spanIds(row).isNotEmpty() && spanIds(row).all(currentSpanIds::contains)
            }
            val currentValues = fieldRows.filter { row ->
                val ids = spanIds(row)
                ids.isNotEmpty() && ids.all(currentSpanIds::contains)
            }.map { it.proposedValue to it.absenceState }.distinct()
            return current.isNotEmpty() && currentValues == listOf(value to absence)
        }

        fun currentVisualAbsence(field: String, absence: String): Boolean = accepted.any {
            it.source == "VLM_VISUAL_STATE" && it.fieldType == field &&
                it.proposedValue == null && it.absenceState == absence
        }

        require(currentOcr("STORE", coupon.storeName)) {
            "Coupon store does not match current accepted crop OCR evidence"
        }
        require(currentOcr("OFFER", coupon.description)) {
            "Coupon offer does not match current accepted crop OCR evidence"
        }
        when (coupon.codeState) {
            Coupon.CodeState.PRESENT -> require(
                coupon.redeemCode != null && currentOcr("CODE", coupon.redeemCode)
            ) { "Coupon code does not match current accepted crop OCR evidence" }
            Coupon.CodeState.NO_CODE_NEEDED -> require(
                coupon.redeemCode == null && (
                    currentOcr("CODE", null, Coupon.CodeState.NO_CODE_NEEDED) ||
                        currentVisualAbsence("CODE", Coupon.CodeState.NO_CODE_NEEDED)
                    )
            ) { "Coupon no-code state lacks current accepted crop authority" }
            else -> error("Coupon code state is not commit-authorized")
        }
        when (coupon.expiryState) {
            Coupon.ExpiryState.PRESENT -> require(
                coupon.expiryDate != null &&
                    currentOcr("EXPIRY", coupon.expiryDate.time.toString())
            ) { "Coupon expiry does not match current accepted crop OCR evidence" }
            Coupon.ExpiryState.NOT_VISIBLE -> require(
                coupon.expiryDate == null &&
                    currentVisualAbsence("EXPIRY", Coupon.ExpiryState.NOT_VISIBLE)
            ) { "Coupon expiry absence lacks current accepted visual evidence" }
            else -> error("Coupon expiry state is not commit-authorized")
        }
    }

    private companion object {
        val EXTRACTION_EVIDENCE_SOURCES = setOf("OCR", "VLM_VISUAL_STATE")
        val EVIDENCE_SPAN_ID = Regex("\\\"([^\\\"]+)\\\"")
    }
}
