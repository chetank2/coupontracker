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
    fun `missing expiry is eligible while unknown code remains strict`() {
        val unknownExpiry = CandidateReviewSaveEligibilityPolicy.evaluate(
            input().copy(coupon = input().coupon.copy(
                expiryDate = null,
                expiryState = Coupon.ExpiryState.UNKNOWN
            ))
        )
        val unknownCode = CandidateReviewSaveEligibilityPolicy.evaluate(
            input().copy(coupon = input().coupon.copy(
                redeemCode = null,
                codeState = Coupon.CodeState.UNKNOWN
            ))
        )

        assertTrue(unknownExpiry.eligible)
        assertFalse(unknownCode.eligible)
        assertTrue(unknownCode.reason == "CODE_STATE_REQUIRED")
    }

    @Test
    fun `persisted expiry requires crop OCR evidence`() {
        val coupon = input().coupon.copy(
            expiryDate = java.util.Date(1_800_000_000_000L),
            expiryState = Coupon.ExpiryState.PRESENT
        )

        val unsupported = CandidateReviewSaveEligibilityPolicy.evaluate(
            input().copy(coupon = coupon, expirySupportedByCropOcr = false)
        )
        val supported = CandidateReviewSaveEligibilityPolicy.evaluate(
            input().copy(coupon = coupon, expirySupportedByCropOcr = true)
        )

        assertFalse(unsupported.eligible)
        assertTrue(unsupported.reason == "EXPIRY_NOT_CROP_SUPPORTED")
        assertTrue(supported.eligible)
    }

    @Test
    fun `ownership safe crop is editable before required offer is repaired`() {
        val review = CandidateReviewContextEligibilityPolicy.evaluate(
            CandidateReviewContextEligibilityInput(
                activeRevision = 1,
                candidate = candidate(),
                acceptedBoundaryEvidenceCount = 1,
                hasNonBlankRawCropEvidence = true,
                sourceWidth = 100,
                sourceHeight = 100
            )
        )
        val finalSave = CandidateReviewSaveEligibilityPolicy.evaluate(
            input().copy(coupon = input().coupon.copy(description = ""))
        )

        assertTrue(review.eligible)
        assertFalse(finalSave.eligible)
    }

    @Test
    fun `review context rejects stale mixed and unowned crops`() {
        fun decision(candidate: CouponProcessingCandidate = candidate(), revision: Int = 1) =
            CandidateReviewContextEligibilityPolicy.evaluate(
                CandidateReviewContextEligibilityInput(revision, candidate, 1, true, 100, 100)
            )

        assertFalse(decision(revision = 2).eligible)
        assertFalse(decision(candidate().copy(repeatedSectionCount = 2)).eligible)
        assertFalse(decision(candidate().copy(boundaryValidated = false)).eligible)
        assertFalse(decision(candidate().copy(ownershipAmbiguous = true)).eligible)
    }

    @Test
    fun `review context rejects missing zero and inverted typed bounds`() {
        fun eligible(candidate: CouponProcessingCandidate) =
            CandidateReviewContextEligibilityPolicy.evaluate(
                CandidateReviewContextEligibilityInput(1, candidate, 1, true, 100, 100)
            ).eligible

        assertFalse(eligible(candidate().copy(pixelLeft = null)))
        assertFalse(eligible(candidate().copy(pixelRight = 10)))
        assertFalse(eligible(candidate().copy(cropPixelBottom = 5)))
        assertFalse(eligible(candidate().copy(cropPixelLeft = 20, cropPixelRight = 15)))
        assertFalse(eligible(candidate().copy(cropPixelRight = 80)))
    }

    @Test
    fun `review context requires positive complete source dimensions`() {
        fun eligible(sourceWidth: Int?, sourceHeight: Int?) =
            CandidateReviewContextEligibilityPolicy.evaluate(
                CandidateReviewContextEligibilityInput(
                    1, candidate(), 1, true, sourceWidth, sourceHeight
                )
            ).eligible

        assertFalse(eligible(null, null))
        assertFalse(eligible(null, 100))
        assertFalse(eligible(100, null))
        assertFalse(eligible(0, 100))
        assertFalse(eligible(100, -1))
    }

    @Test
    fun `review context rejects crop outside source image`() {
        val decision = CandidateReviewContextEligibilityPolicy.evaluate(
            CandidateReviewContextEligibilityInput(
                1,
                candidate().copy(cropPixelRight = 101),
                1,
                true,
                100,
                100
            )
        )

        assertFalse(decision.eligible)
        assertTrue(decision.reason == "CROP_SOURCE_BOUNDS_MISMATCH")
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
        hasNonBlankRawCropEvidence = true,
        coupon = Coupon(
            storeName = "Example Store",
            description = "Twenty percent off",
            redeemCode = "SAVE20",
            imageUri = "file://crop",
            codeState = Coupon.CodeState.PRESENT,
            expiryState = Coupon.ExpiryState.NOT_VISIBLE
        ),
        sourceWidth = 100,
        sourceHeight = 100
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
        pixelLeft = 10,
        pixelTop = 10,
        pixelRight = 90,
        pixelBottom = 90,
        cropPixelLeft = 5,
        cropPixelTop = 5,
        cropPixelRight = 95,
        cropPixelBottom = 95,
        layoutRevision = 1
    )
}
