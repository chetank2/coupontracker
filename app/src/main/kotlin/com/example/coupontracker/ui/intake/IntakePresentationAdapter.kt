package com.example.coupontracker.ui.intake

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CouponProcessingOutcome
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SessionStatus
import com.example.coupontracker.domain.processing.durableOutcome
import com.example.coupontracker.ui.components.CouponCropSelection
import com.example.coupontracker.ui.components.ReviewSourceImage
import java.util.Date
import javax.inject.Inject
import com.example.coupontracker.domain.usecase.CandidateReviewContextEligibilityInput
import com.example.coupontracker.domain.usecase.CandidateReviewContextEligibilityPolicy
import com.example.coupontracker.domain.usecase.hasAcceptedNonBlankRawCropOcr
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.CandidateFieldReviewPolicy
import com.example.coupontracker.domain.usecase.CandidateReviewFields
import com.example.coupontracker.domain.usecase.acceptedAbsence
import com.example.coupontracker.domain.usecase.unconflictedOcrValue

sealed interface IntakePresentation {
    val sessionId: String

    data class Processing(override val sessionId: String) : IntakePresentation
    data class Saved(override val sessionId: String, val couponId: Long) : IntakePresentation
    data class SavedGroup(override val sessionId: String) : IntakePresentation
    data class SinglePreview(
        override val sessionId: String,
        val candidate: PersistedCandidatePresentation
    ) : IntakePresentation
    data class MultiPreview(
        override val sessionId: String,
        val candidates: List<PersistedCandidatePresentation>,
        val diagnostics: List<PersistedCandidatePresentation>
    ) : IntakePresentation
    data class ReviewRequired(
        override val sessionId: String,
        val candidates: List<PersistedCandidatePresentation>,
        val reason: String,
        val userCropTarget: UserCropRecoveryTarget? = null
    ) : IntakePresentation
    data class Failed(override val sessionId: String, val reason: String) : IntakePresentation
}

data class UserCropRecoveryTarget(
    val sessionId: String,
    val layoutRevision: Int
)

data class PersistedCandidatePresentation(
    val candidateId: String,
    val sourceUri: String?,
    val cropUri: String?,
    val completeness: String,
    val status: String,
    val acceptedFields: Map<String, String>,
    val reason: String?,
    val coupon: Coupon?,
    val selectable: Boolean,
    val reviewFields: CandidateReviewFields? = null,
    val reviewSourceImage: ReviewSourceImage? = null
)

/** Maps durable typed candidate state to UI state. It never starts extraction or writes Coupons. */
class IntakePresentationAdapter @Inject constructor() {
    fun map(snapshot: CouponProcessingSnapshot): IntakePresentation {
        val sessionId = snapshot.session.sessionId
        if (snapshot.durableOutcome() == CouponProcessingOutcome.PROCESSING &&
            snapshot.session.status in IN_FLIGHT_SESSION_STATUSES
        ) {
            return IntakePresentation.Processing(sessionId)
        }
        val count = snapshot.session.persistedCouponCount
        if (snapshot.session.status == SessionStatus.COMPLETED.name && count > 0) {
            val links = snapshot.candidates.filter {
                it.sessionId == sessionId && it.layoutRevision == snapshot.session.layoutRevision &&
                    it.supersededByCandidateId == null && it.status in setOf("AUTO_SAVED", "COMMITTED")
            }.map { it.selectedCouponId }
            if (links.all { it != null && it > 0L } && links.distinct().size == count) {
                return if (count == 1) IntakePresentation.Saved(sessionId, requireNotNull(links.first()))
                else IntakePresentation.SavedGroup(sessionId)
            }
        }
        val visible = snapshot.candidates
            .filter { it.regionType != CandidateRegionType.FULL_IMAGE_SENTINEL.name }
            .map { candidate -> candidate.toPresentation(snapshot) }
        val selectable = visible.filter(PersistedCandidatePresentation::selectable)
        val userCropTarget = if (selectable.isEmpty()) snapshot.userCropRecoveryTarget() else null
        return when {
            selectable.size == 1 -> IntakePresentation.SinglePreview(sessionId, selectable.single())
            selectable.size > 1 -> IntakePresentation.MultiPreview(
                sessionId = sessionId,
                candidates = selectable,
                diagnostics = visible.filterNot(PersistedCandidatePresentation::selectable)
            )
            snapshot.durableOutcome() == CouponProcessingOutcome.FAILED &&
                visible.isEmpty() && userCropTarget == null ->
                IntakePresentation.Failed(
                    sessionId,
                    snapshot.session.failureReason ?: "No coupon surface could be isolated."
                )
            else -> IntakePresentation.ReviewRequired(
                sessionId = sessionId,
                candidates = visible,
                reason = snapshot.session.failureReason
                    ?: visible.firstNotNullOfOrNull(PersistedCandidatePresentation::reason)
                    ?: "Couldn’t read a complete coupon from this image.",
                userCropTarget = userCropTarget
            )
        }
    }

    private fun CouponProcessingSnapshot.userCropRecoveryTarget(): UserCropRecoveryTarget? {
        val mode = CandidatePipelineMode.entries.firstOrNull { it.name == session.effectiveMode }
        if (!session.pipelineVersion.startsWith("candidate-") || mode?.isAuthoritative != true ||
            session.status !in setOf(SessionStatus.REVIEW_REQUIRED.name, SessionStatus.FAILED.name) ||
            session.originalSourceUri.isNullOrBlank() || session.normalizedSourceUri.isNullOrBlank() ||
            session.sourceContentHash.isNullOrBlank() || (session.sourceWidth ?: 0) <= 0 ||
            (session.sourceHeight ?: 0) <= 0
        ) return null
        if (session.persistedCouponCount != 0 || candidates.any { it.selectedCouponId != null }) return null
        return UserCropRecoveryTarget(session.sessionId, session.layoutRevision)
    }

    /** Count drafts with exactly the same evidence and geometry checks as the editor. */
    fun editableCount(snapshot: CouponProcessingSnapshot): Int = when (val result = map(snapshot)) {
        is IntakePresentation.SinglePreview -> 1
        is IntakePresentation.MultiPreview -> result.candidates.size
        else -> 0
    }

    fun candidate(snapshot: CouponProcessingSnapshot, candidateId: String): PersistedCandidatePresentation? =
        snapshot.candidates.singleOrNull { it.candidateId == candidateId }
            ?.toPresentation(snapshot)
            ?.takeIf(PersistedCandidatePresentation::selectable)

    private fun CouponProcessingCandidate.toPresentation(
        snapshot: CouponProcessingSnapshot
    ): PersistedCandidatePresentation {
        val candidateEvidence = snapshot.fieldEvidence.filter {
            it.sessionId == sessionId && it.candidateId == candidateId
        }
        val evidence = candidateEvidence.filter {
            it.status == "ACCEPTED"
        }
        val fields = evidence
            .filter { it.fieldType in DISPLAY_FIELDS }
            .mapNotNull { row ->
                (row.proposedValue ?: row.absenceState)
                    ?.takeIf(String::isNotBlank)
                    ?.let { row.fieldType to it }
            }
            .toMap()
        val reviewDecision = CandidateReviewContextEligibilityPolicy.evaluate(
            CandidateReviewContextEligibilityInput(
                activeRevision = snapshot.session.layoutRevision,
                candidate = this,
                acceptedBoundaryEvidenceCount = snapshot.boundaryEvidence.count {
                    it.sessionId == sessionId && it.candidateId == candidateId && it.status == "ACCEPTED" &&
                        it.layoutRevision == snapshot.session.layoutRevision
                },
                hasNonBlankRawCropEvidence = candidateEvidence.hasAcceptedNonBlankRawCropOcr(),
                sourceWidth = snapshot.session.sourceWidth,
                sourceHeight = snapshot.session.sourceHeight
            )
        )
        val reviewFields = if (reviewDecision.eligible && sessionId == snapshot.session.sessionId && selectedCouponId == null) {
            CandidateFieldReviewPolicy.derive(candidateEvidence)
        } else null
        val coupon = if (reviewFields != null) {
            // Review can withhold a default or display exact caption casing, never add a new identity.
            val store = candidateEvidence.unconflictedOcrValue("STORE")
            val offer = candidateEvidence.unconflictedOcrValue("OFFER")
            val expiry = reviewFields.expiry.prefill
                ?.toLongOrNull()?.let(::Date)
            Coupon(
                storeName = reviewFields.store.prefill?.takeIf { it.equals(store, ignoreCase = true) }.orEmpty(),
                description = reviewFields.offer.prefill?.takeIf { it == offer }.orEmpty(),
                redeemCode = reviewFields.code.prefill,
                expiryDate = expiry,
                imageUri = cropArtifactUri,
                rawOcrText = cropOcrText,
                extractionSource = Coupon.ExtractionSource.OCR_FAST,
                extractionStage = "candidate_review",
                codeState = when (reviewFields.codeClass) {
                    is CandidateCodeReviewClass.Value -> Coupon.CodeState.PRESENT
                    CandidateCodeReviewClass.ConfirmedNoCode -> Coupon.CodeState.NO_CODE_NEEDED
                    CandidateCodeReviewClass.HiddenNotVisible -> Coupon.CodeState.NOT_VISIBLE
                    is CandidateCodeReviewClass.Disputed,
                    CandidateCodeReviewClass.Unreadable -> Coupon.CodeState.UNKNOWN
                },
                expiryState = when {
                    expiry != null -> Coupon.ExpiryState.PRESENT
                    evidence.acceptedAbsence("EXPIRY", Coupon.ExpiryState.NOT_VISIBLE) ->
                        Coupon.ExpiryState.NOT_VISIBLE
                    else -> Coupon.ExpiryState.UNKNOWN
                }
            )
        } else null
        return PersistedCandidatePresentation(
            candidateId = candidateId,
            sourceUri = snapshot.session.sourceUri,
            cropUri = cropArtifactUri,
            completeness = completeness,
            status = status,
            acceptedFields = fields,
            reason = rejectionReason ?: bundleValidationReason,
            coupon = coupon,
            selectable = reviewFields != null,
            reviewFields = reviewFields,
            reviewSourceImage = snapshot.session.normalizedSourceUri
                ?.takeIf { reviewDecision.eligible && supersededByCandidateId == null && it.isNotBlank() }
                ?.let { uri ->
                    ReviewSourceImage(
                        sessionId = snapshot.session.sessionId,
                        uri = uri,
                        selection = CouponCropSelection.validated(
                            sourceWidth = snapshot.session.sourceWidth,
                            sourceHeight = snapshot.session.sourceHeight,
                            left = cropPixelLeft,
                            top = cropPixelTop,
                            right = cropPixelRight,
                            bottom = cropPixelBottom
                        )
                    )
                }
        )
    }

    private companion object {
        val DISPLAY_FIELDS = setOf("STORE", "OFFER", "CODE", "EXPIRY")
        val IN_FLIGHT_SESSION_STATUSES = setOf(
            SessionStatus.ACCEPTED.name,
            SessionStatus.PROPOSING.name,
            SessionStatus.AWAITING_LAYOUT.name,
            SessionStatus.EXTRACTING.name
        )
    }
}
