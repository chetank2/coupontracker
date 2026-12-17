package com.example.coupontracker.domain.usecase

import com.example.coupontracker.domain.processing.GalleryAutoSavePolicy
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import com.example.coupontracker.domain.processing.CandidatePipelineMode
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
        userEvidence: List<CouponCandidateFieldEvidence>,
        expiryCorrection: PickedExpiryCorrection? = null
    ): CandidateCommitResult = commitReviewedForTest(
        sessionId,
        candidateId,
        coupon,
        userEvidence,
        null,
        expiryCorrection
    )

    internal suspend fun commitReviewedForTest(
        sessionId: String,
        candidateId: String,
        coupon: Coupon,
        userEvidence: List<CouponCandidateFieldEvidence>,
        failAt: ReviewCommitFailurePoint?,
        expiryCorrection: PickedExpiryCorrection? = null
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
                expiryCorrection = expiryCorrection,
                sourceWidth = session.sourceWidth,
                sourceHeight = session.sourceHeight
            )
        )
        require(decision.eligible) { "Candidate cannot be saved: ${decision.reason}" }
        if (expiryCorrection != null) {
            val expiry = userEvidence.single { it.fieldType == "EXPIRY" }
            require(expiry.source == "USER" && expiry.status == "ACCEPTED" &&
                expiry.sessionId == sessionId && expiry.candidateId == candidateId &&
                expiry.absenceState == null && expiry.proposedValue == expiryCorrection.submittedMillis.toString())
        }
        require(
            candidate.ownershipSource == "USER_CROP" ||
                persistedEvidence.any {
                    it.source == "OCR" && it.status == "ACCEPTED" &&
                        it.fieldType == "RAW_CROP_OCR"
                }
        ) { "Candidate has no typed review ownership source" }
        if (GalleryAutoSavePolicy.isGalleryAttempt(session)) {
            require(noGalleryCollision(coupon.storeName, coupon.description, coupon.redeemCode)) {
                "Another coupon already has this offer or code"
            }
        }
        val now = System.currentTimeMillis()
        require(candidateDao.claimReviewCommitCas(sessionId, candidateId, session.layoutRevision, now) == 1) {
            "Candidate review decision is already owned"
        }
        failIfRequested(failAt, ReviewCommitFailurePoint.AFTER_COMMITTING_CLAIM)
        evidenceDao.supersedeAcceptedExtractionEvidence(sessionId, candidateId, now)
        evidenceDao.insertAll(userEvidence)
        failIfRequested(failAt, ReviewCommitFailurePoint.AFTER_EVIDENCE)
        val sibling = reviewedSibling(session, coupon)
        val reuse = sibling?.takeIf { it.expiryDate != null && coupon.expiryDate == null }
        val couponId = reuse?.id ?: repository.saveOrMergeCoupon(
            coupon,
            CouponDedupUtils.normalizeDescription(coupon.description),
            null,
            null
        )
        failIfRequested(failAt, ReviewCommitFailurePoint.AFTER_REPOSITORY_SAVE)
        val stored = requireNotNull(repository.getCouponById(couponId))
        require(sibling == null || sibling.id == couponId)
        require(repositoryPreservedAcceptedFields(reuse ?: coupon, stored)) {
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
        database.settleCandidateReview(session, now)
        CandidateCommitResult(couponId, alreadyCommitted = false)
    }

    private suspend fun reviewedSibling(session: CouponProcessingSession, coupon: Coupon): Coupon? {
        if (session.rolloutMode != CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name ||
            session.sourceType != "GALLERY" || coupon.redeemCode != null ||
            coupon.codeState !in setOf(Coupon.CodeState.NOT_VISIBLE, Coupon.CodeState.NO_CODE_NEEDED)
        ) return null
        val matches = candidateDao.getForRevision(session.sessionId, session.layoutRevision)
            .filter { it.status == "COMMITTED" && it.bundleValidationReason == "USER_CONFIRMED" }
            .mapNotNull { it.selectedCouponId }.distinct()
            .mapNotNull { repository.getCouponById(it) }
            .filter { it.redeemCode == null && it.codeState == coupon.codeState &&
                it.storeName == coupon.storeName && it.description == coupon.description }
        require(matches.size <= 1) { "Multiple matching reviewed coupons" }
        val sibling = matches.singleOrNull() ?: return null
        require(sibling.expiryDate == null || coupon.expiryDate == null || datesEqual(sibling.expiryDate, coupon.expiryDate)) {
            "Reviewed coupons have conflicting expiries"
        }
        return sibling
    }

    private fun failIfRequested(
        requested: ReviewCommitFailurePoint?,
        current: ReviewCommitFailurePoint
    ) {
        if (requested == current) throw ReviewCommitInjectedFailure(current)
    }

    private suspend fun noGalleryCollision(store: String, description: String, code: String?): Boolean {
        val dao = database.couponDao()
        return dao.findByStoreAndDescription(
            store, CouponDedupUtils.normalizeDescription(description), null, null
        ) == null && (code == null || dao.findByRedeemCode(code) == null)
    }

    internal suspend fun galleryCanInsert(
        session: CouponProcessingSession, store: String, description: String, code: String?
    ): Boolean = !code.isNullOrBlank() && store.isNotBlank() && description.isNotBlank() &&
        sessionDao.hasSubmittedGalleryImage(requireNotNull(session.intakeItemKey), session.sessionId) &&
        sessionDao.latestSavedBySourceIdentity(
            requireNotNull(session.sourceContentHash), CandidatePipelineMode.AUTHORITATIVE_SINGLE.name,
            includeAuthoritative = true
        ) == null && noGalleryCollision(store, description, code)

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
        if (GalleryAutoSavePolicy.isGalleryAttempt(session) || candidate.ownershipSource == HybridCandidateAdapter.SOURCE) {
            require(GalleryAutoSavePolicy.enabled && GalleryAutoSavePolicy.inScope(session))
            require(session.status == "EXTRACTING" && candidate.autoSaveEligible &&
                candidate.supersededByCandidateId == null && candidate.cropArtifactUri == coupon.imageUri &&
                candidate.repeatedSectionCount == validation.repeatedSectionCount &&
                candidate.ownershipConfidence == validation.ownershipConfidence &&
                session.timestampConfidence == validation.timestampConfidence &&
                candidate.regionType == validation.regionType.name && candidate.completeness == validation.completeness.name)
            val edge = boundaryEvidenceDao.getForCandidate(sessionId, candidateId).single {
                it.layoutRevision == session.layoutRevision && it.status == "ACCEPTED"
            }
            HybridCandidateAdapter.persistedProposal(candidate, session, edge)
            val rows = evidenceDao.getForCandidate(sessionId, candidateId)
            val expected = setOf("STORE", "OFFER", "CODE", "EXPIRY")
            val fields = rows.filter { it.fieldType in expected }
            val complete = fields.size == expected.size && fields.map { it.fieldType }.toSet() == expected &&
                fields.all {
                    it.status == "ACCEPTED" && it.source == "OCR" && it.absenceState == null &&
                        it.extractionStrategy == "candidate_crop_deterministic" && !it.proposedValue.isNullOrBlank() &&
                        !it.cropRelativeBoundsJson.isNullOrBlank() && (it.fieldType != "EXPIRY" ||
                        it.timestampSource == session.timestampSource && it.timestampConfidence == session.timestampConfidence)
                } && rows.hasAcceptedNonBlankRawCropOcr() && rows.all { it.source == "OCR" }
            require(GalleryAutoSavePolicy.eligible(validation,
                candidateDao.getForRevision(sessionId, session.layoutRevision).size == 1, complete))
            require(coupon.codeState == validation.codeState && coupon.expiryState == validation.expiryState)
            require(galleryCanInsert(session, coupon.storeName, coupon.description, coupon.redeemCode))
        }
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
