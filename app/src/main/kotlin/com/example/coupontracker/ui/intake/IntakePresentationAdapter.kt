package com.example.coupontracker.ui.intake

import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CandidateStatus
import com.example.coupontracker.domain.processing.CouponProcessingOutcome
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SessionStatus
import com.example.coupontracker.domain.processing.durableOutcome
import java.util.Date
import javax.inject.Inject
import com.example.coupontracker.domain.usecase.CandidateReviewSaveEligibilityInput
import com.example.coupontracker.domain.usecase.CandidateReviewSaveEligibilityPolicy

sealed interface IntakePresentation {
    val sessionId: String

    data class Processing(override val sessionId: String) : IntakePresentation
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
        val reason: String
    ) : IntakePresentation
    data class Failed(override val sessionId: String, val reason: String) : IntakePresentation
}

data class PersistedCandidatePresentation(
    val candidateId: String,
    val sourceUri: String?,
    val cropUri: String?,
    val completeness: String,
    val status: String,
    val acceptedFields: Map<String, String>,
    val reason: String?,
    val coupon: Coupon?,
    val selectable: Boolean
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
        val visible = snapshot.candidates
            .filter { it.regionType != CandidateRegionType.FULL_IMAGE_SENTINEL.name }
            .map { candidate -> candidate.toPresentation(snapshot) }
        val selectable = visible.filter(PersistedCandidatePresentation::selectable)
        return when {
            selectable.size == 1 -> IntakePresentation.SinglePreview(sessionId, selectable.single())
            selectable.size > 1 -> IntakePresentation.MultiPreview(
                sessionId = sessionId,
                candidates = selectable,
                diagnostics = visible.filterNot(PersistedCandidatePresentation::selectable)
            )
            snapshot.durableOutcome() == CouponProcessingOutcome.FAILED && visible.isEmpty() ->
                IntakePresentation.Failed(
                    sessionId,
                    snapshot.session.failureReason ?: "No coupon surface could be isolated."
                )
            else -> IntakePresentation.ReviewRequired(
                sessionId = sessionId,
                candidates = visible,
                reason = snapshot.session.failureReason
                    ?: visible.firstNotNullOfOrNull(PersistedCandidatePresentation::reason)
                    ?: "No complete coupon has enough crop-owned evidence to review."
            )
        }
    }

    fun candidate(snapshot: CouponProcessingSnapshot, candidateId: String): PersistedCandidatePresentation? =
        snapshot.candidates.singleOrNull { it.candidateId == candidateId }
            ?.toPresentation(snapshot)
            ?.takeIf(PersistedCandidatePresentation::selectable)

    private fun CouponProcessingCandidate.toPresentation(
        snapshot: CouponProcessingSnapshot
    ): PersistedCandidatePresentation {
        val evidence = snapshot.fieldEvidence.filter {
            it.candidateId == candidateId && it.status == "ACCEPTED"
        }
        val fields = evidence
            .filter { it.fieldType in DISPLAY_FIELDS }
            .mapNotNull { row ->
                (row.proposedValue ?: row.absenceState)
                    ?.takeIf(String::isNotBlank)
                    ?.let { row.fieldType to it }
            }
            .toMap()
        val store = evidence.ocrValue("STORE")
        val offer = evidence.ocrValue("OFFER")
        val ownershipEligible = cropArtifactUri != null && regionType in setOf(
            CandidateRegionType.CARD.name,
            CandidateRegionType.MODAL.name
        ) && completeness == "COMPLETE" && boundaryValidated && !ownershipAmbiguous &&
            status in setOf(CandidateStatus.VALIDATED.name, CandidateStatus.REVIEW_REQUIRED.name)
        val coupon = if (ownershipEligible && store != null && offer != null) {
            val code = evidence.ocrValue("CODE")
            val expiry = evidence.ocrValue("EXPIRY")?.toLongOrNull()?.let(::Date)
            Coupon(
                storeName = store,
                description = offer,
                redeemCode = code,
                expiryDate = expiry,
                imageUri = cropArtifactUri,
                rawOcrText = cropOcrText,
                extractionSource = Coupon.ExtractionSource.OCR_FAST,
                extractionStage = "candidate_review",
                codeState = when {
                    code != null -> Coupon.CodeState.PRESENT
                    evidence.acceptedAbsence("CODE", Coupon.CodeState.NO_CODE_NEEDED) ->
                        Coupon.CodeState.NO_CODE_NEEDED
                    else -> Coupon.CodeState.UNKNOWN
                },
                expiryState = when {
                    expiry != null -> Coupon.ExpiryState.PRESENT
                    evidence.acceptedAbsence("EXPIRY", Coupon.ExpiryState.NOT_VISIBLE) ->
                        Coupon.ExpiryState.NOT_VISIBLE
                    else -> Coupon.ExpiryState.UNKNOWN
                }
            )
        } else null
        val selectable = coupon?.let { candidateCoupon ->
            CandidateReviewSaveEligibilityPolicy.evaluate(
                CandidateReviewSaveEligibilityInput(
                    activeRevision = snapshot.session.layoutRevision,
                    candidate = this,
                    acceptedBoundaryEvidenceCount = snapshot.boundaryEvidence.count {
                        it.candidateId == candidateId && it.status == "ACCEPTED"
                    },
                    hasRawCropEvidence = snapshot.fieldEvidence.any {
                        it.candidateId == candidateId && it.fieldType == "RAW_CROP_OCR" &&
                            it.source == "OCR"
                    },
                    coupon = candidateCoupon
                )
            ).eligible
        } == true
        return PersistedCandidatePresentation(
            candidateId = candidateId,
            sourceUri = snapshot.session.sourceUri,
            cropUri = cropArtifactUri,
            completeness = completeness,
            status = status,
            acceptedFields = fields,
            reason = rejectionReason ?: bundleValidationReason,
            coupon = coupon,
            selectable = selectable
        )
    }

    private fun List<CouponCandidateFieldEvidence>.ocrValue(field: String): String? =
        lastOrNull {
            it.fieldType == field && it.source == "OCR" && !it.proposedValue.isNullOrBlank()
        }?.proposedValue

    private fun List<CouponCandidateFieldEvidence>.acceptedAbsence(
        field: String,
        state: String
    ): Boolean = any {
        it.fieldType == field && it.absenceState == state &&
            (it.source == "VLM_VISUAL_STATE" ||
                field == "CODE" && state == Coupon.CodeState.NO_CODE_NEEDED && it.source == "OCR")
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
