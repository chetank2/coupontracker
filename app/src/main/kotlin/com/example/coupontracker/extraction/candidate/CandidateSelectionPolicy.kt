package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CandidateStatus

data class CandidateSelectionDecision(
    val candidateId: String,
    val status: CandidateStatus,
    val selected: Boolean,
    val reason: String? = null
)

object CandidateSelectionPolicy {
    fun decide(candidates: List<FusedCandidateRegion>): List<CandidateSelectionDecision> {
        val complete = candidates.filter {
            it.completeness == CandidateCompleteness.COMPLETE &&
                it.surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE &&
                it.regionType in setOf(CandidateRegionType.CARD, CandidateRegionType.MODAL)
        }
        val provenModal = complete
            .filter { it.regionType == CandidateRegionType.MODAL && it.boundaryValidated && !it.ownershipAmbiguous }
            .maxByOrNull { it.foregroundRank }

        return candidates.map { candidate ->
            when {
                candidate.surfaceComposition == CouponSurfaceComposition.NESTED_PANEL ->
                    CandidateSelectionDecision(
                        candidate.candidateId,
                        CandidateStatus.REJECTED,
                        false,
                        "NESTED_PANEL_NOT_OWNERSHIP_ELIGIBLE"
                    )
                candidate.regionType == CandidateRegionType.FULL_IMAGE_SENTINEL ->
                    CandidateSelectionDecision(
                        candidate.candidateId,
                        CandidateStatus.REVIEW_REQUIRED,
                        false,
                        "FULL_IMAGE_SENTINEL_NOT_OWNERSHIP_ELIGIBLE"
                    )
                candidate.regionType == CandidateRegionType.NON_COUPON ->
                    CandidateSelectionDecision(
                        candidate.candidateId,
                        CandidateStatus.REJECTED,
                        false,
                        "NON_COUPON_REGION"
                    )
                candidate.regionType == CandidateRegionType.PARTIAL_CARD &&
                    candidate.completeness in setOf(
                        CandidateCompleteness.PARTIAL_TOP,
                        CandidateCompleteness.PARTIAL_BOTTOM
                    ) ->
                    CandidateSelectionDecision(
                        candidate.candidateId,
                        CandidateStatus.PARTIAL_ONLY,
                        false,
                        "INCOMPLETE_REGION"
                    )
                candidate.completeness != CandidateCompleteness.COMPLETE ->
                    CandidateSelectionDecision(
                        candidate.candidateId,
                        CandidateStatus.REVIEW_REQUIRED,
                        false,
                        "INCOMPLETE_REGION_UNRESOLVED"
                    )
                candidate.surfaceComposition != CouponSurfaceComposition.OUTER_SURFACE ->
                    CandidateSelectionDecision(
                        candidate.candidateId,
                        CandidateStatus.REVIEW_REQUIRED,
                        false,
                        "OUTER_ENCLOSURE_NOT_PROVEN"
                    )
                candidate.ownershipAmbiguous || !candidate.boundaryValidated ->
                    CandidateSelectionDecision(
                        candidate.candidateId,
                        CandidateStatus.REVIEW_REQUIRED,
                        false,
                        "BOUNDARY_OR_OWNERSHIP_AMBIGUOUS"
                    )
                provenModal != null && candidate.candidateId != provenModal.candidateId ->
                    CandidateSelectionDecision(
                        candidate.candidateId,
                        CandidateStatus.REVIEW_REQUIRED,
                        false,
                        "BACKGROUND_TO_PROVEN_MODAL"
                    )
                else ->
                    CandidateSelectionDecision(candidate.candidateId, CandidateStatus.READY, true)
            }
        }
    }
}
