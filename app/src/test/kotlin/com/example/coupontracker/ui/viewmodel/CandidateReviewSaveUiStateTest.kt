package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.usecase.CandidateCodeAlternative
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.CandidateFieldReview
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.domain.usecase.CandidateReviewFields
import com.example.coupontracker.domain.usecase.CandidateReviewResult
import com.example.coupontracker.domain.usecase.FieldReviewLabel
import com.example.coupontracker.domain.usecase.ReviewField
import com.example.coupontracker.ui.screen.displayText
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    @Test
    fun `disputed code opens with no selection and no absence`() {
        val coupon = Coupon(
            storeName = "bbnow",
            description = "",
            redeemCode = null,
            imageUri = "file://crop",
            codeState = Coupon.CodeState.UNKNOWN
        )

        assertNull(initialReviewCodeAbsence(coupon, reviewFields(disputed())))
        val opened = reviewState(disputed())
        assertNull(opened.selectedCodeAlternative)
        assertNull(opened.reviewCodeAbsence)
    }

    @Test
    fun `selecting a persisted reading sets it and clears absence`() {
        val state = reviewState(disputed()).copy(
            reviewCodeAbsence = CandidateReviewCodeAbsence.NOT_VISIBLE,
            reviewSaveError = "Enter a redeem code or confirm why no code is available."
        )

        val selected = state.withSelectedCodeAlternative(ZF7)

        assertEquals(ZF7, selected.selectedCodeAlternative)
        assertNull(selected.reviewCodeAbsence)
        assertNull(selected.reviewSaveError)
        val switched = selected.withSelectedCodeAlternative(SEVEN_F7)
        assertEquals(SEVEN_F7, switched.selectedCodeAlternative)
        assertNull(switched.withSelectedCodeAlternative(null).selectedCodeAlternative)
    }

    @Test
    fun `a value that is not a persisted reading is refused`() {
        val state = reviewState(disputed()).withSelectedCodeAlternative(ZF7)

        assertSame(state, state.withSelectedCodeAlternative("bbnowcred3-gzge7f7bahexfy"))
        assertSame(state, state.withSelectedCodeAlternative("SOMETHING-ELSE"))
        val noDispute = reviewState(CandidateCodeReviewClass.Unreadable)
        assertSame(noDispute, noDispute.withSelectedCodeAlternative(ZF7))
    }

    @Test
    fun `selection is review-stage only`() {
        listOf(
            CandidateFormStage.IDLE,
            CandidateFormStage.PREVIEW,
            CandidateFormStage.REVIEW_REQUIRED,
            CandidateFormStage.FAILED
        ).forEach { stage ->
            val state = reviewState(disputed()).copy(candidateStage = stage)
            assertNull(state.withSelectedCodeAlternative(ZF7).selectedCodeAlternative)
        }
    }

    @Test
    fun `confirmed no-code and hidden code preselect their own absence`() {
        val blank = Coupon(
            storeName = "Store",
            description = "Offer",
            redeemCode = null,
            imageUri = "file://crop",
            codeState = Coupon.CodeState.UNKNOWN
        )

        assertEquals(
            CandidateReviewCodeAbsence.NO_CODE_NEEDED,
            initialReviewCodeAbsence(blank, reviewFields(CandidateCodeReviewClass.ConfirmedNoCode))
        )
        assertEquals(
            CandidateReviewCodeAbsence.NOT_VISIBLE,
            initialReviewCodeAbsence(blank, reviewFields(CandidateCodeReviewClass.HiddenNotVisible))
        )
        assertNull(initialReviewCodeAbsence(blank, reviewFields(CandidateCodeReviewClass.Unreadable)))
        assertNull(
            initialReviewCodeAbsence(
                blank.copy(redeemCode = "ABC"),
                reviewFields(CandidateCodeReviewClass.Value("ABC"))
            )
        )
        // Without review fields the legacy codeState fallback still applies.
        assertEquals(
            CandidateReviewCodeAbsence.NOT_VISIBLE,
            initialReviewCodeAbsence(blank.copy(codeState = Coupon.CodeState.NOT_VISIBLE), null)
        )
    }

    @Test
    fun `buildCouponForFormSave keeps the chosen reading byte for byte`() {
        val baseline = Coupon(
            storeName = "bbnow",
            description = "",
            redeemCode = null,
            imageUri = "file://crop",
            extractionSource = Coupon.ExtractionSource.OCR_FAST,
            codeState = Coupon.CodeState.UNKNOWN
        )
        listOf(SEVEN_F7, "Ab-7z-Q0o", "x-Y_z.9").forEach { chosen ->
            val saved = buildCouponForFormSave(
                baseline = baseline,
                storeName = "bbnow",
                description = "Flat 150 off",
                code = chosen,
                expiryDate = null,
                category = "",
                imageUri = "file://crop",
                now = Date(0)
            )
            assertEquals(chosen, saved.redeemCode)
        }
    }

    @Test
    fun `label text is explicit for every state`() {
        assertEquals("Strong match", FieldReviewLabel.STRONG_MATCH.displayText())
        assertEquals("Check this", FieldReviewLabel.CHECK_THIS.displayText())
        assertEquals("Couldn't read", FieldReviewLabel.COULDNT_READ.displayText())
        assertEquals(
            "Strong match - No code needed",
            FieldReviewLabel.STRONG_MATCH.displayText(CandidateCodeReviewClass.ConfirmedNoCode)
        )
        assertEquals(
            "Strong match - Code not visible",
            FieldReviewLabel.STRONG_MATCH.displayText(CandidateCodeReviewClass.HiddenNotVisible)
        )
        assertEquals(
            "Check this",
            FieldReviewLabel.CHECK_THIS.displayText(disputed())
        )
    }

    private fun disputed() = CandidateCodeReviewClass.Disputed(
        listOf(
            CandidateCodeAlternative(SEVEN_F7, setOf("OCR_ALTERNATE")),
            CandidateCodeAlternative(ZF7, setOf("OCR_PRIMARY"))
        )
    )

    private fun reviewState(codeClass: CandidateCodeReviewClass) = CouponFormUiState(
        candidateStage = CandidateFormStage.REVIEW,
        candidateId = "candidate",
        reviewFields = reviewFields(codeClass)
    )

    private fun reviewFields(codeClass: CandidateCodeReviewClass) = CandidateReviewFields(
        store = CandidateFieldReview(ReviewField.STORE, FieldReviewLabel.STRONG_MATCH, "bbnow", null),
        offer = CandidateFieldReview(ReviewField.OFFER, FieldReviewLabel.CHECK_THIS, null, null),
        expiry = CandidateFieldReview(ReviewField.EXPIRY, FieldReviewLabel.STRONG_MATCH, "1746714999648", null),
        code = CandidateFieldReview(ReviewField.CODE, FieldReviewLabel.CHECK_THIS, null, null),
        codeClass = codeClass,
        expiryNotVisible = false
    )

    private companion object {
        const val SEVEN_F7 = "BBNOWCRED3-GZGE7F7BAHEXFY"
        const val ZF7 = "BBNOWCRED3-GZGEZF7BAHEXFY"
    }
}
