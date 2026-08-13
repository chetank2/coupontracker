package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.model.Coupon
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateReviewSaveEligibilityPolicyTest {
    @Test
    fun `valid active reviewed crop is eligible`() {
        assertTrue(CandidateReviewSaveEligibilityPolicy.evaluate(input()).eligible)
    }

    @Test
    fun `failed stale and mixed candidates cannot save`() {
        assertFalse(CandidateReviewSaveEligibilityPolicy.evaluate(
            input(candidate = candidate().copy(status = "FAILED"))
        ).eligible)
        assertFalse(CandidateReviewSaveEligibilityPolicy.evaluate(
            input(activeRevision = 2)
        ).eligible)
        assertFalse(CandidateReviewSaveEligibilityPolicy.evaluate(
            input(candidate = candidate().copy(repeatedSectionCount = 2))
        ).eligible)
    }

    @Test
    fun `source image substitution and superseded candidates cannot save`() {
        val cropMismatch = input().copy(coupon = input().coupon.copy(imageUri = "file://source"))
        assertFalse(CandidateReviewSaveEligibilityPolicy.evaluate(cropMismatch).eligible)
        assertFalse(
            CandidateReviewSaveEligibilityPolicy.evaluate(
                input(candidate = candidate().copy(supersededByCandidateId = "replacement"))
            ).eligible
        )
    }

    private fun input(
        activeRevision: Int = 1,
        candidate: CouponProcessingCandidate = candidate()
    ) = CandidateReviewSaveEligibilityInput(
        activeRevision,
        candidate,
        acceptedBoundaryEvidenceCount = 1,
        hasRawCropEvidence = true,
        coupon = Coupon(
            storeName = "Example Store",
            description = "Twenty percent off",
            redeemCode = "SAVE20",
            imageUri = "file://crop",
            codeState = Coupon.CodeState.PRESENT,
            expiryState = Coupon.ExpiryState.NOT_VISIBLE
        )
    )

    private fun candidate() = CouponProcessingCandidate(
        sessionId = "session",
        candidateId = "candidate",
        status = "REVIEW_REQUIRED",
        regionType = "CARD",
        completeness = "COMPLETE",
        boundaryValidated = true,
        ownershipAmbiguous = false,
        cropArtifactUri = "file://crop",
        layoutRevision = 1
    )
}
