package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReviewIdentityEvidenceTest {
    private fun row(text: String, x: Int, y: Int, width: Int = 160, height: Int = 30) =
        OcrTextSpan(text, Rect(x, y, x + width, y + height), 1f)

    @Test fun ratingCaptionRequiresIndependentNameAndContiguousAward() {
        val rows = listOf(row("You won a lamp at 200", 170, 100), row("Bright4.7", 170, 151),
            row("BRIGHT", 40, 151, 70))
        assertEquals("Bright", ReviewIdentityEvidence.find(rows)?.merchant)
        assertNull(ReviewIdentityEvidence.find(rows.take(2)))
        assertNull(ReviewIdentityEvidence.find(rows + row("Other4.8", 170, 240)))
        assertNull(ReviewIdentityEvidence.find(rows + row("Redeem now", 170, 132, 100, 14)))
        assertNull(ReviewIdentityEvidence.find(rows + row("You won 20% off", 170, 330)))
    }

    @Test fun currencyLikeLogoMustBeLetterOnlyBesideRepeatedMerchant() {
        val rows = listOf(row("Expires in two days", 520, 40), row("You won 40% off on Cool", 250, 600, 500),
            row("Cool", 250, 650), row("\$Cool", 40, 655, 84, 16), row("Code: ABCDE", 40, 900))
        assertTrue(CandidateCropBoundaryValidator.validate(rows, 800, 1100) is CandidateCropBoundaryDecision.ReviewRequired)
        assertTrue(CandidateCropBoundaryValidator.validate(CandidateCropBoundaryValidator.reviewAnchors(rows, 800, 1100), 800, 1100) is CandidateCropBoundaryDecision.Clean)
        for (replacement in listOf(row("$40", 40, 655, 84, 16), row("\$Cool", 40, 730, 84, 16))) {
            val changed = rows.toMutableList().also { it[3] = replacement }
            assertTrue(CandidateCropBoundaryValidator.validate(CandidateCropBoundaryValidator.reviewAnchors(changed, 800, 1100), 800, 1100) is CandidateCropBoundaryDecision.ReviewRequired)
        }
    }
}
