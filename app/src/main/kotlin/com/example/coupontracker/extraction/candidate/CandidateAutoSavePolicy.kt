package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidateRegionType

data class CandidateBundleValidationInput(
    val mode: CandidatePipelineMode,
    val regionType: CandidateRegionType,
    val completeness: CandidateCompleteness,
    val boundaryValidated: Boolean,
    val ownershipAmbiguous: Boolean,
    val ownershipConfidence: Double,
    val configuredOwnershipThreshold: Double,
    val repeatedSectionCount: Int,
    val spatiallyConsistent: Boolean,
    val fieldOwnershipConflictReason: String? = null,
    val storeSupportedByCrop: Boolean,
    val offerSupportedByCrop: Boolean,
    val codeState: String,
    val codeHasSingleCropOwnedOcrEvidence: Boolean,
    val noCodeStateGroundedInCrop: Boolean,
    val expiryState: String,
    val expiryGroundedInCrop: Boolean,
    val relativeExpiry: Boolean,
    val timestampConfidence: Double?,
    val repositoryWouldDowngradeAcceptedField: Boolean,
    val alreadyCommittedCouponId: Long? = null,
    val completePeerCandidateCount: Int = 1,
    val visualStateRequired: Boolean = false,
    val visualStateVerified: Boolean = false,
    val visualStateContradiction: Boolean = false
)

data class CandidateAutoSaveDecision(
    val eligible: Boolean,
    val rejectionReason: String? = null
)

object CandidateAutoSavePolicy {
    fun evaluate(input: CandidateBundleValidationInput): CandidateAutoSaveDecision =
        evaluateBundle(input, reviewCodeAbsenceVerified = false)

    /** A verified absence is valid evidence for review, but does not authorize a save. */
    fun evaluateReview(
        input: CandidateBundleValidationInput,
        codeAbsenceGroundedInCrop: Boolean
    ): CandidateAutoSaveDecision = evaluateBundle(
        input,
        reviewCodeAbsenceVerified = input.visualStateVerified && codeAbsenceGroundedInCrop
    )

    private fun evaluateBundle(
        input: CandidateBundleValidationInput,
        reviewCodeAbsenceVerified: Boolean
    ): CandidateAutoSaveDecision {
        val codeStateTrusted = input.codeState in setOf(Coupon.CodeState.PRESENT, Coupon.CodeState.NO_CODE_NEEDED) ||
            (reviewCodeAbsenceVerified && input.codeState == Coupon.CodeState.NOT_VISIBLE)
        val rejection = when {
            input.mode == CandidatePipelineMode.OFF || input.mode == CandidatePipelineMode.SHADOW ->
                "MODE_FORBIDS_WRITES"
            input.mode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY ->
                "REVIEW_ONLY_MODE"
            input.mode == CandidatePipelineMode.AUTHORITATIVE_SINGLE &&
                input.completePeerCandidateCount != 1 ->
                "MULTI_CANDIDATE_AUTOSAVE_DISABLED"
            input.regionType !in setOf(CandidateRegionType.CARD, CandidateRegionType.MODAL) ->
                "REGION_NOT_OWNERSHIP_ELIGIBLE"
            input.completeness != CandidateCompleteness.COMPLETE ->
                "CANDIDATE_INCOMPLETE"
            !input.boundaryValidated ->
                "BOUNDARY_NOT_VALIDATED"
            input.ownershipAmbiguous ->
                "OWNERSHIP_AMBIGUOUS"
            input.ownershipConfidence < input.configuredOwnershipThreshold ->
                "OWNERSHIP_BELOW_THRESHOLD"
            input.repeatedSectionCount > 1 ->
                "REPEATED_COUPON_SECTIONS"
            input.visualStateContradiction ->
                "VLM_VISUAL_STATE_CONTRADICTION"
            input.visualStateRequired && !input.visualStateVerified ->
                "VLM_VISUAL_STATE_NOT_VERIFIED"
            input.fieldOwnershipConflictReason != null ->
                input.fieldOwnershipConflictReason
            !input.spatiallyConsistent ->
                "SPATIAL_FIELD_CONFLICT"
            !input.storeSupportedByCrop || !input.offerSupportedByCrop ->
                "REQUIRED_FIELD_NOT_CROP_SUPPORTED"
            input.codeState == Coupon.CodeState.PRESENT &&
                !input.codeHasSingleCropOwnedOcrEvidence ->
                "CODE_NOT_SINGLE_CROP_OWNED_OCR"
            input.codeState == Coupon.CodeState.NO_CODE_NEEDED &&
                !input.noCodeStateGroundedInCrop ->
                "NO_CODE_STATE_NOT_GROUNDED"
            !codeStateTrusted ->
                "CODE_STATE_UNTRUSTED"
            input.expiryState == Coupon.ExpiryState.PRESENT && !input.expiryGroundedInCrop ->
                "EXPIRY_NOT_CROP_GROUNDED"
            input.expiryState == Coupon.ExpiryState.NOT_VISIBLE && !input.expiryGroundedInCrop ->
                "EXPIRY_ABSENCE_NOT_GROUNDED"
            input.expiryState !in setOf(
                Coupon.ExpiryState.PRESENT,
                Coupon.ExpiryState.NOT_VISIBLE
            ) -> "EXPIRY_STATE_UNTRUSTED"
            input.relativeExpiry && (input.timestampConfidence ?: 0.0) < 0.7 ->
                "RELATIVE_EXPIRY_TIMESTAMP_WEAK"
            input.repositoryWouldDowngradeAcceptedField ->
                "REPOSITORY_SANITATION_WOULD_DOWNGRADE"
            input.alreadyCommittedCouponId != null ->
                "ALREADY_COMMITTED"
            else -> null
        }
        return CandidateAutoSaveDecision(eligible = rejection == null, rejectionReason = rejection)
    }
}
