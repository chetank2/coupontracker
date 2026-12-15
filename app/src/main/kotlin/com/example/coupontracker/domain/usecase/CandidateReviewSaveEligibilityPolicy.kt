package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType

/** Explicit date-picker confirmation belongs only to this draft and the submitted date. */
data class PickedExpiryCorrection(
    val sessionId: String,
    val candidateId: String,
    val revision: Int,
    val submittedMillis: Long
)

data class CandidateReviewSaveEligibilityInput(
    val activeRevision: Int,
    val candidate: CouponProcessingCandidate,
    val acceptedBoundaryEvidenceCount: Int,
    val hasNonBlankRawCropEvidence: Boolean,
    val coupon: Coupon,
    val expirySupportedByCropOcr: Boolean = coupon.expiryDate == null,
    val sourceWidth: Int?,
    val sourceHeight: Int?,
    val expiryCorrection: PickedExpiryCorrection? = null
)

data class CandidateReviewSaveDecision(val eligible: Boolean, val reason: String? = null)

data class CandidateReviewContextEligibilityInput(
    val activeRevision: Int,
    val candidate: CouponProcessingCandidate,
    val acceptedBoundaryEvidenceCount: Int,
    val hasNonBlankRawCropEvidence: Boolean,
    val sourceWidth: Int?,
    val sourceHeight: Int?
)

fun Iterable<CouponCandidateFieldEvidence>.hasAcceptedNonBlankRawCropOcr(): Boolean = any {
    it.fieldType == "RAW_CROP_OCR" && it.source == "OCR" && it.status == "ACCEPTED" &&
        !it.proposedValue.isNullOrBlank()
}

/** Geometry and crop authority required to let a user repair incomplete fields. */
object CandidateReviewContextEligibilityPolicy {
    fun evaluate(input: CandidateReviewContextEligibilityInput): CandidateReviewSaveDecision {
        val candidate = input.candidate
        val geometryIssue = typedGeometryIssue(candidate, input.sourceWidth, input.sourceHeight)
        val reason = when {
            candidate.layoutRevision != input.activeRevision -> "STALE_LAYOUT_REVISION"
            candidate.status !in setOf("VALIDATED", "REVIEW_REQUIRED") -> "NOT_REVIEWABLE"
            candidate.regionType !in setOf(
                CandidateRegionType.CARD.name,
                CandidateRegionType.MODAL.name
            ) -> "UNSUPPORTED_REGION"
            candidate.completeness != CandidateCompleteness.COMPLETE.name -> "INCOMPLETE_REGION"
            candidate.cropArtifactUri.isNullOrBlank() -> "CROP_MISSING"
            geometryIssue != null -> geometryIssue
            candidate.supersededByCandidateId != null -> "CANDIDATE_SUPERSEDED"
            !candidate.boundaryValidated || candidate.ownershipAmbiguous -> "BOUNDARY_UNPROVEN"
            input.acceptedBoundaryEvidenceCount <= 0 -> "BOUNDARY_EVIDENCE_MISSING"
            candidate.repeatedSectionCount > 1 ||
                candidate.rejectionReason == "MIXED_CANDIDATE_CROP" -> "MIXED_CANDIDATE_CROP"
            !input.hasNonBlankRawCropEvidence -> "CROP_OCR_EVIDENCE_MISSING"
            else -> null
        }
        return CandidateReviewSaveDecision(reason == null, reason)
    }
}

object CandidateReviewSaveEligibilityPolicy {
    fun evaluate(input: CandidateReviewSaveEligibilityInput): CandidateReviewSaveDecision {
        val candidate = input.candidate
        val coupon = input.coupon
        val reviewDecision = CandidateReviewContextEligibilityPolicy.evaluate(
            CandidateReviewContextEligibilityInput(
                activeRevision = input.activeRevision,
                candidate = candidate,
                acceptedBoundaryEvidenceCount = input.acceptedBoundaryEvidenceCount,
                hasNonBlankRawCropEvidence = input.hasNonBlankRawCropEvidence,
                sourceWidth = input.sourceWidth,
                sourceHeight = input.sourceHeight
            )
        )
        if (!reviewDecision.eligible) return reviewDecision
        val reason = when {
            coupon.imageUri != candidate.cropArtifactUri -> "COUPON_CROP_IDENTITY_MISMATCH"
            coupon.storeName.isBlank() || coupon.storeName == Coupon.Defaults.UNKNOWN_STORE ->
                "STORE_REQUIRED"
            coupon.description.isBlank() || coupon.description == "Coupon offer" -> "OFFER_REQUIRED"
            coupon.redeemCode == null && coupon.codeState !in setOf(
                Coupon.CodeState.NO_CODE_NEEDED,
                Coupon.CodeState.NOT_VISIBLE
            ) -> "CODE_STATE_REQUIRED"
            input.expiryCorrection != null && (
                input.expiryCorrection.sessionId != candidate.sessionId ||
                    input.expiryCorrection.candidateId != candidate.candidateId ||
                    input.expiryCorrection.revision != input.activeRevision ||
                    input.expiryCorrection.submittedMillis != coupon.expiryDate?.time
                ) -> "STALE_EXPIRY_CORRECTION"
            coupon.expiryDate != null && !input.expirySupportedByCropOcr && input.expiryCorrection == null ->
                "EXPIRY_NOT_CROP_SUPPORTED"
            else -> null
        }
        return CandidateReviewSaveDecision(reason == null, reason)
    }
}

private fun typedGeometryIssue(
    candidate: CouponProcessingCandidate,
    sourceWidth: Int?,
    sourceHeight: Int?
): String? {
    val candidateBounds = TypedPixelBounds.from(
        candidate.pixelLeft, candidate.pixelTop, candidate.pixelRight, candidate.pixelBottom
    ) ?: return "CANDIDATE_PIXEL_BOUNDS_MISSING"
    if (!candidateBounds.hasPositiveArea()) return "CANDIDATE_PIXEL_BOUNDS_INVALID"
    val cropBounds = TypedPixelBounds.from(
        candidate.cropPixelLeft,
        candidate.cropPixelTop,
        candidate.cropPixelRight,
        candidate.cropPixelBottom
    ) ?: return "CROP_PIXEL_BOUNDS_MISSING"
    if (!cropBounds.hasPositiveArea()) return "CROP_PIXEL_BOUNDS_INVALID"
    if (!cropBounds.contains(candidateBounds)) return "CROP_CANDIDATE_BOUNDS_MISMATCH"
    if (sourceWidth == null || sourceHeight == null || sourceWidth <= 0 || sourceHeight <= 0) {
        return "SOURCE_DIMENSIONS_INVALID"
    }
    if (!TypedPixelBounds(0, 0, sourceWidth, sourceHeight).contains(cropBounds)) {
        return "CROP_SOURCE_BOUNDS_MISMATCH"
    }
    return null
}

private data class TypedPixelBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    fun hasPositiveArea(): Boolean = left >= 0 && top >= 0 && right > left && bottom > top

    fun contains(other: TypedPixelBounds): Boolean =
        left <= other.left && top <= other.top && right >= other.right && bottom >= other.bottom

    companion object {
        fun from(left: Int?, top: Int?, right: Int?, bottom: Int?): TypedPixelBounds? =
            if (left == null || top == null || right == null || bottom == null) null
            else TypedPixelBounds(left, top, right, bottom)
    }
}
