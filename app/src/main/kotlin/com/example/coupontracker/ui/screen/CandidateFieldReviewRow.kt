package com.example.coupontracker.ui.screen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.domain.usecase.CandidateReviewFields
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

/** Ephemeral to one candidate. Only a typed or confirmed value can enter the save command. */
internal class ReviewCodeDraft(initial: String, fields: CandidateReviewFields?) {
    private val disputed = fields?.codeClass as? CandidateCodeReviewClass.Disputed
    private val choices = when {
        initial.isNotBlank() -> emptyList()
        disputed != null -> disputed.alternatives.map { it.value }
        fields?.codeClass == CandidateCodeReviewClass.Unreadable -> listOfNotNull(fields.code.suggestion)
        else -> emptyList()
    }.filter(String::isNotBlank).distinct()
    var index by mutableIntStateOf(0)
        private set
    var accepted by mutableStateOf(initial)
        private set
    val count get() = choices.size
    val pending get() = choices.getOrNull(index)

    fun next() {
        if (pending != null) index = (index + 1) % count
    }

    fun edit(value: String) {
        accepted = value
        index = -1
    }

    fun confirm(selectAlternative: (String) -> Unit) {
        val reading = pending ?: return
        edit(reading)
        if (disputed != null) selectAlternative(reading)
    }

    fun needsAbsenceChoice(absence: CandidateReviewCodeAbsence?) =
        pending == null && accepted.isBlank() && absence == null
}
