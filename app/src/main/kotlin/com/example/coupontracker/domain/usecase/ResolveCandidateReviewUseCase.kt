package com.example.coupontracker.domain.usecase

import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.model.Coupon
import java.util.Date
import javax.inject.Inject

sealed interface CandidateReviewResult {
    data class Accepted(val couponId: Long, val alreadyCommitted: Boolean) : CandidateReviewResult
    data object Rejected : CandidateReviewResult
    data object AlreadyResolved : CandidateReviewResult
    data object LegacyUnsupported : CandidateReviewResult
    data class Invalid(val reason: String) : CandidateReviewResult
}

enum class CandidateReviewCodeAbsence(val persistedState: String) {
    NO_CODE_NEEDED(Coupon.CodeState.NO_CODE_NEEDED),
    NOT_VISIBLE(Coupon.CodeState.NOT_VISIBLE)
}

data class CandidateReviewSaveCommand(
    val coupon: Coupon,
    val codeAbsence: CandidateReviewCodeAbsence? = null
)

/** User-confirmed recovery for a persisted ambiguous candidate. */
class ResolveCandidateReviewUseCase @Inject constructor(
    private val database: CouponDatabase,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val evidenceDao: CouponCandidateFieldEvidenceDao,
    private val boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao,
    private val commitCandidate: CommitProcessingCandidateUseCase
) {
    suspend fun accept(
        sessionId: String,
        candidateId: String,
        coupon: Coupon
    ): CandidateReviewResult = accept(
        sessionId,
        candidateId,
        CandidateReviewSaveCommand(coupon)
    )

    suspend fun accept(
        sessionId: String,
        candidateId: String,
        command: CandidateReviewSaveCommand
    ): CandidateReviewResult {
        val session = sessionDao.getById(sessionId)
            ?: return CandidateReviewResult.Invalid("Session was not found")
        val candidate = candidateDao.get(sessionId, candidateId)
            ?: return CandidateReviewResult.Invalid("Candidate was not found")
        candidate.selectedCouponId?.let {
            return CandidateReviewResult.Accepted(it, alreadyCommitted = true)
        }
        reviewContractIssue(session, candidate)?.let { return it }
        val coupon = resolveReviewedCoupon(command)
            ?: return CandidateReviewResult.Invalid(
                "A missing-field confirmation cannot be used when that field has a value"
            )
        val persistedEvidence = evidenceDao.getForCandidate(sessionId, candidateId)
        val acceptedBoundaryEvidenceCount = boundaryEvidenceDao
            .getForCandidate(sessionId, candidateId)
            .count { it.layoutRevision == session.layoutRevision && it.status == "ACCEPTED" }
        val saveDecision = CandidateReviewSaveEligibilityPolicy.evaluate(
            CandidateReviewSaveEligibilityInput(
                activeRevision = session.layoutRevision,
                candidate = candidate,
                acceptedBoundaryEvidenceCount = acceptedBoundaryEvidenceCount,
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
        if (!saveDecision.eligible) {
            return CandidateReviewResult.Invalid("Candidate cannot be saved: ${saveDecision.reason}")
        }

        val now = System.currentTimeMillis()
        return runCatching {
            commitCandidate.commitReviewed(
                sessionId,
                candidateId,
                coupon,
                userEvidence(sessionId, candidateId, coupon, now)
            )
        }.fold(
            onSuccess = { CandidateReviewResult.Accepted(it.couponId, it.alreadyCommitted) },
            onFailure = {
                val current = candidateDao.get(sessionId, candidateId)
                when {
                    current?.selectedCouponId != null -> CandidateReviewResult.Accepted(
                        current.selectedCouponId,
                        alreadyCommitted = true
                    )
                    current?.status == "REJECTED" -> CandidateReviewResult.AlreadyResolved
                    else -> CandidateReviewResult.Invalid(it.message ?: "Candidate commit failed")
                }
            }
        )
    }

    suspend fun reject(sessionId: String, candidateId: String): CandidateReviewResult =
        database.withTransaction {
        val session = sessionDao.getById(sessionId)
            ?: return@withTransaction CandidateReviewResult.Invalid("Session was not found")
        val candidate = candidateDao.get(sessionId, candidateId)
            ?: return@withTransaction CandidateReviewResult.Invalid("Candidate was not found")
        if (candidate.selectedCouponId != null || candidate.status !in RECOVERABLE_STATUSES) {
            return@withTransaction CandidateReviewResult.AlreadyResolved
        }
        reviewContractIssue(session, candidate)?.let { return@withTransaction it }
        val now = System.currentTimeMillis()
        if (candidateDao.rejectReviewCas(sessionId, candidateId, session.layoutRevision, now) != 1) {
            return@withTransaction CandidateReviewResult.AlreadyResolved
        }
        settleSession(session.sessionId, session.layoutRevision, now)
        CandidateReviewResult.Rejected
    }

    private fun reviewContractIssue(
        session: CouponProcessingSession,
        candidate: CouponProcessingCandidate
    ): CandidateReviewResult? = when {
        !session.pipelineVersion.startsWith("candidate-") ->
            CandidateReviewResult.LegacyUnsupported
        session.effectiveMode !in AUTHORITATIVE_MODES ->
            CandidateReviewResult.Invalid("Session is not authoritative")
        session.status != "REVIEW_REQUIRED" || session.completedAt != null ->
            CandidateReviewResult.Invalid("Session is not awaiting candidate review")
        candidate.layoutRevision != session.layoutRevision ->
            CandidateReviewResult.Invalid("Stale candidate revision")
        candidate.supersededByCandidateId != null ->
            CandidateReviewResult.Invalid("Candidate was superseded")
        candidate.status !in RECOVERABLE_STATUSES ->
            CandidateReviewResult.Invalid("Candidate is not awaiting user review")
        else -> null
    }

    private suspend fun settleSession(sessionId: String, revision: Int, now: Long) {
        val session = requireNotNull(sessionDao.getById(sessionId))
        val candidates = candidateDao.getForRevision(sessionId, revision)
        val activeCandidates = candidates.filter { it.supersededByCandidateId == null }
        val remainingReview = activeCandidates.count { it.status in RECOVERABLE_STATUSES }
        val committedCount = activeCandidates.mapNotNull { it.selectedCouponId }.distinct().size
        check(sessionDao.settleReviewSessionCas(
            sessionId, revision,
            if (remainingReview == 0) "COMPLETED" else "REVIEW_REQUIRED",
            committedCount, remainingReview,
            activeCandidates.count { it.status == "REJECTED" },
            if (remainingReview == 0) session.totalItems else session.processedItems,
            if (remainingReview == 0) null else session.failureCode,
            if (remainingReview == 0) null else session.failureReason,
            now, if (remainingReview == 0) now else null
        ) == 1) { "Review session changed before rejection settlement" }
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
            coupon.redeemCode?.let { null } ?: coupon.codeState.takeIf {
                it == Coupon.CodeState.NO_CODE_NEEDED || it == Coupon.CodeState.NOT_VISIBLE
            },
            now
        ),
        evidence(
            sessionId,
            candidateId,
            "EXPIRY",
            coupon.expiryDate?.time?.toString(),
            coupon.expiryDate?.let { null } ?: coupon.expiryState,
            now
        )
    )

    private fun resolveReviewedCoupon(command: CandidateReviewSaveCommand): Coupon? {
        val coupon = command.coupon
        if (coupon.redeemCode != null && command.codeAbsence != null) return null
        return coupon.copy(
            codeState = when {
                coupon.redeemCode != null -> Coupon.CodeState.PRESENT
                command.codeAbsence != null -> command.codeAbsence.persistedState
                else -> coupon.codeState
            },
            expiryState = if (coupon.expiryDate != null) {
                Coupon.ExpiryState.PRESENT
            } else {
                Coupon.ExpiryState.UNKNOWN
            }
        )
    }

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
        val RECOVERABLE_STATUSES = setOf("VALIDATED", "REVIEW_REQUIRED")
        val AUTHORITATIVE_MODES = setOf(
            "AUTHORITATIVE_REVIEW_ONLY",
            "AUTHORITATIVE_SINGLE",
            "AUTHORITATIVE_MULTI"
        )
    }
}
