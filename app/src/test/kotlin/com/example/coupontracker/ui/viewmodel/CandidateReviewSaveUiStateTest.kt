package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.domain.usecase.CandidateReviewResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateReviewSaveUiStateTest {
    @Test
    fun `missing field confirmations are review only state`() {
        val normal = CouponFormUiState(candidateStage = CandidateFormStage.IDLE)

        assertNull(normal.withReviewCodeAbsence(
            CandidateReviewCodeAbsence.NO_CODE_NEEDED
        ).reviewCodeAbsence)
        val review = CouponFormUiState(
            candidateStage = CandidateFormStage.REVIEW,
            reviewSaveError = "old error"
        )
            .withReviewCodeAbsence(CandidateReviewCodeAbsence.NOT_VISIBLE)

        assertEquals(CandidateReviewCodeAbsence.NOT_VISIBLE, review.reviewCodeAbsence)
        assertNull(review.reviewSaveError)
    }

    @Test
    fun `invalid reviewed save remains reviewable with actionable message`() {
        val state = CouponFormUiState(
            isSaving = true,
            candidateStage = CandidateFormStage.REVIEW
        ).withReviewSaveFailure(
            CandidateReviewResult.Invalid("Candidate cannot be saved: EXPIRY_NOT_CROP_SUPPORTED")
        )

        assertEquals(CandidateFormStage.REVIEW, state.candidateStage)
        assertEquals(false, state.isSaving)
        assertEquals(
            "Expiry can only be saved when it is supported by this coupon crop.",
            state.reviewSaveError
        )
    }
}
