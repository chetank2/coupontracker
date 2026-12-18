package com.example.coupontracker.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import com.example.coupontracker.ui.components.CouponCropSelection
import com.example.coupontracker.ui.components.pickerDateFormat
import com.example.coupontracker.ui.components.reviewDateLabel
import com.example.coupontracker.domain.usecase.CandidateFieldReview
import com.example.coupontracker.domain.usecase.FieldReviewLabel
import com.example.coupontracker.domain.usecase.ReviewField
import com.example.coupontracker.domain.usecase.CandidateCodeAlternative
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.domain.usecase.CandidateReviewFields
import com.example.coupontracker.ui.screen.ReviewCodeDraft
import com.example.coupontracker.ui.screen.hint
import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewCouponUiTest {
    @Test
    fun inlineHintsExplainOnlyUncorrectedReadings() {
        val check = CandidateFieldReview(ReviewField.STORE, FieldReviewLabel.CHECK_THIS, "Name", null)
        assertEquals("Check name", check.hint("Name"))
        assertEquals(null, check.hint("Corrected name"))
        assertEquals(null, check.copy(label = FieldReviewLabel.STRONG_MATCH).hint("Name"))
        assertEquals("Check similar characters", check.copy(field = ReviewField.CODE).hint("", disputed = true))
        assertEquals("Check amount", check.copy(field = ReviewField.OFFER, suggestion = "₹90 off").hint(""))
        assertEquals("Date unclear", check.copy(field = ReviewField.EXPIRY, label = FieldReviewLabel.COULDNT_READ).hint(""))
    }

    @Test
    fun reviewFormatsOnlyCompletePickerDates() {
        val picker = pickerDateFormat()
        val date = picker.parse("02/28/2025")!!
        val expected = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).apply { timeZone = picker.timeZone }
        assertEquals(expected.format(date), reviewDateLabel(picker.format(date)))
        listOf("", "02/31/2025", "02/28/2025 11:59", "Tomorrow").forEach {
            assertEquals(it, reviewDateLabel(it))
        }
    }

    @Test
    fun selectedCouponStaysAlignedInWholeImageAndWidthViews() {
        val selection = CouponCropSelection.validated(1000, 2000, 200, 1400, 800, 1600)!!
        val image = Size(500f, 1000f)
        val whole = selection.fit(image, Size(350f, 270f), LayoutDirection.Ltr)!!
        val wide = selection.fit(image, Size(350f, 700f), LayoutDirection.Ltr)!!
        assertEquals(202.5f, whole.center.y, 0.01f)
        assertEquals(525f, wide.center.y, 0.01f)
        assertEquals(210f, wide.width, 0.01f)
    }

    private fun evidence(type: CandidateCodeReviewClass, suggestion: String? = null): CandidateReviewFields {
        val code = CandidateFieldReview(ReviewField.CODE, FieldReviewLabel.CHECK_THIS, null, null, suggestion)
        return CandidateReviewFields(code.copy(field = ReviewField.STORE), code.copy(field = ReviewField.OFFER),
            code.copy(field = ReviewField.EXPIRY), code, type, expiryNotVisible = false)
    }

    @Test
    fun alternativesCycleWithoutChangingTheDraftUntilConfirmed() {
        val first = "A".repeat(76) + "0"
        val second = "A".repeat(76) + "O"
        val disputed = CandidateCodeReviewClass.Disputed(
            listOf(first, second, first).map { CandidateCodeAlternative(it, emptySet()) }
        )
        val draft = ReviewCodeDraft("", evidence(disputed))
        assertEquals(first, draft.pending)
        assertEquals(2, draft.count)
        draft.next()
        assertEquals(second, draft.pending)
        assertEquals("", draft.accepted)
        assertEquals(false, draft.needsAbsenceChoice(null))
        draft.next()
        assertEquals(first, draft.pending)
        draft.next()
        val selected = mutableListOf<String>()
        draft.confirm { selected.add(it) }
        draft.confirm { selected.add(it) }
        assertEquals(listOf(second), selected)
        assertEquals(second, draft.accepted)
        assertEquals(null, draft.pending)
        assertEquals(false, draft.needsAbsenceChoice(null))
    }

    @Test
    fun suggestionIsDisplayOnlyAndACorrectionOrNewCandidateCannotAcceptIt() {
        val evidence = evidence(CandidateCodeReviewClass.Unreadable, "READING")
        val first = ReviewCodeDraft("", evidence)
        first.edit("typed")
        first.confirm { error("Stale choice") }
        assertEquals("typed", first.accepted)
        assertEquals(null, first.pending)
        val next = ReviewCodeDraft("", evidence)
        assertEquals("", next.accepted)
        assertEquals("READING", next.pending)
        next.confirm { error("Not a disputed alternative") }
        assertEquals("READING", next.accepted)
        assertEquals(null, ReviewCodeDraft("existing", evidence).pending)
    }

    @Test
    fun dismissalCannotDeclareCodeAbsence() {
        val draft = ReviewCodeDraft("", evidence(CandidateCodeReviewClass.Unreadable, "READING"))
        draft.edit("")
        assertEquals(null, draft.pending)
        assertEquals(true, draft.needsAbsenceChoice(null))
        assertEquals(false, draft.needsAbsenceChoice(CandidateReviewCodeAbsence.NO_CODE_NEEDED))
        assertEquals(false, draft.needsAbsenceChoice(CandidateReviewCodeAbsence.NOT_VISIBLE))
        draft.edit("manual")
        assertEquals(false, draft.needsAbsenceChoice(null))
    }

    @Test fun dismissingABoxedCodeLeavesItBlankAndManualEntryStillWorks() {
        val disputed = CandidateCodeReviewClass.Disputed(listOf(
            CandidateCodeAlternative("SOUTH14", setOf("HYBRID_CODE_TOKEN")),
            CandidateCodeAlternative("SOUTHI4", setOf("HYBRID_CODE_MLKIT"))
        ))
        val draft = ReviewCodeDraft("", evidence(disputed))
        draft.next()
        assertEquals("SOUTHI4", draft.pending)
        assertEquals("", draft.accepted)
        draft.edit("")
        draft.confirm { error("Dismissed token") }
        assertEquals(null, draft.pending)
        draft.edit("typed")
        assertEquals("typed", draft.accepted)
    }
}
