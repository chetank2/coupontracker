package com.example.coupontracker.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import com.example.coupontracker.ui.components.CouponCropSelection
import com.example.coupontracker.ui.components.pickerDateFormat
import com.example.coupontracker.ui.components.reviewDateLabel
import com.example.coupontracker.domain.usecase.CandidateFieldReview
import com.example.coupontracker.domain.usecase.FieldReviewLabel
import com.example.coupontracker.domain.usecase.ReviewField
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
}
