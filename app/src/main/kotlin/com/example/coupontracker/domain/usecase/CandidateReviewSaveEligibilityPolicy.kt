package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType

data class CandidateReviewSaveEligibilityInput(
    val activeRevision: Int,
    val candidate: CouponProcessingCandidate,
    val acceptedBoundaryEvidenceCount: Int,
    val hasRawCropEvidence: Boolean,
    val coupon: Coupon
)

data class CandidateReviewSaveDecision(val eligible: Boolean, val reason: String? = null)

object CandidateReviewSaveEligibilityPolicy {
    fun evaluate(input: CandidateReviewSaveEligibilityInput): CandidateReviewSaveDecision {
        val candidate = input.candidate
        val coupon = input.coupon
        val reason = when {
            candidate.layoutRevision != input.activeRevision -> "STALE_LAYOUT_REVISION"
            candidate.status !in setOf("VALIDATED", "REVIEW_REQUIRED") -> "NOT_REVIEWABLE"
            candidate.regionType !in setOf(
                CandidateRegionType.CARD.name,
                CandidateRegionType.MODAL.name
            ) -> "UNSUPPORTED_REGION"
            candidate.completeness != CandidateCompleteness.COMPLETE.name -> "INCOMPLETE_REGION"
            candidate.cropArtifactUri.isNullOrBlank() -> "CROP_MISSING"
            coupon.imageUri != candidate.cropArtifactUri -> "COUPON_CROP_IDENTITY_MISMATCH"
            candidate.supersededByCandidateId != null -> "CANDIDATE_SUPERSEDED"
            !candidate.boundaryValidated || candidate.ownershipAmbiguous -> "BOUNDARY_UNPROVEN"
            input.acceptedBoundaryEvidenceCount <= 0 -> "BOUNDARY_EVIDENCE_MISSING"
            candidate.repeatedSectionCount > 1 ||
                candidate.rejectionReason == "MIXED_CANDIDATE_CROP" -> "MIXED_CANDIDATE_CROP"
            !input.hasRawCropEvidence -> "CROP_OCR_EVIDENCE_MISSING"
            coupon.storeName.isBlank() || coupon.storeName == Coupon.Defaults.UNKNOWN_STORE ->
                "STORE_REQUIRED"
            coupon.description.isBlank() || coupon.description == "Coupon offer" -> "OFFER_REQUIRED"
            coupon.redeemCode == null && coupon.codeState !in setOf(
                Coupon.CodeState.NO_CODE_NEEDED,
                Coupon.CodeState.NOT_VISIBLE
            ) -> "CODE_STATE_REQUIRED"
            coupon.expiryDate == null && coupon.expiryState != Coupon.ExpiryState.NOT_VISIBLE ->
                "EXPIRY_STATE_REQUIRED"
            else -> null
        }
        return CandidateReviewSaveDecision(reason == null, reason)
    }
}
