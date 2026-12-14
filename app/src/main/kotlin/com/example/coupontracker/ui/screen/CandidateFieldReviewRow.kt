package com.example.coupontracker.ui.screen

import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.CandidateFieldReview
import com.example.coupontracker.domain.usecase.FieldReviewLabel
import com.example.coupontracker.domain.usecase.ReviewField

/** A field needing attention always has a text label. */
internal fun FieldReviewLabel.displayText(codeClass: CandidateCodeReviewClass? = null): String =
    when (this) {
        FieldReviewLabel.STRONG_MATCH -> when (codeClass) {
            CandidateCodeReviewClass.ConfirmedNoCode -> "Strong match - No code needed"
            CandidateCodeReviewClass.HiddenNotVisible -> "Strong match - Code not visible"
            else -> "Strong match"
        }
        FieldReviewLabel.CHECK_THIS -> "Check this"
        FieldReviewLabel.COULDNT_READ -> "Couldn't read"
    }

/** A correction clears the display hint only. Evidence and eligibility stay unchanged. */
internal fun CandidateFieldReview.hint(value: String, disputed: Boolean = false): String? {
    if (label == FieldReviewLabel.STRONG_MATCH || (value.isNotBlank() && value != prefill)) return null
    val unreadable = label == FieldReviewLabel.COULDNT_READ
    return when (field) {
        ReviewField.STORE -> if (unreadable) "Name unclear" else "Check name"
        ReviewField.OFFER -> when {
            unreadable -> "Offer unclear"
            suggestion?.any(Char::isDigit) == true -> "Check amount"
            else -> "Check wording"
        }
        ReviewField.CODE -> when {
            disputed -> "Check similar characters"
            unreadable -> "Code unclear"
            else -> "Check code"
        }
        ReviewField.EXPIRY -> if (unreadable) "Date unclear" else "Check date"
    }
}
