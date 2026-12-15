package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateRepeatedSectionCounterTest {
    @Test
    fun `one code and expiry bundle is one coupon section`() {
        val count = CandidateRepeatedSectionCounter.count(
            spans = listOf(
                span("Use code SAVE20", 60, 240, 500, 290),
                span("Valid until 31-12-2026", 60, 340, 600, 390)
            ),
            cropWidth = 1000,
            cropHeight = 1000
        )

        assertEquals(1, count)
    }

    @Test
    fun `two vertically separated code rows are repeated sections`() {
        val count = CandidateRepeatedSectionCounter.count(
            spans = listOf(
                span("Coupon code FIRST20", 60, 180, 540, 230),
                span("Coupon code NEXT30", 60, 720, 540, 770)
            ),
            cropWidth = 1000,
            cropHeight = 1000
        )

        assertEquals(2, count)
    }

    @Test
    fun `two side by side expiry rows are repeated sections`() {
        val count = CandidateRepeatedSectionCounter.count(
            spans = listOf(
                span("Expires 20-08-2026", 40, 420, 400, 470),
                span("Expires 30-08-2026", 600, 420, 960, 470)
            ),
            cropWidth = 1000,
            cropHeight = 1000
        )

        assertEquals(2, count)
    }

    @Test
    fun `ordinary crop text still represents one section`() {
        val count = CandidateRepeatedSectionCounter.count(
            spans = listOf(span("Get twenty percent off", 60, 240, 600, 290)),
            cropWidth = 1000,
            cropHeight = 1000
        )

        assertEquals(1, count)
    }

    private fun span(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrTextSpan(text, Rect(left, top, right, bottom), 0.95f)
}
