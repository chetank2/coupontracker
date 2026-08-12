package com.example.coupontracker.ocr

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class BoundedOcrTextReconstructorTest {
    @Test
    fun `tokens are ordered into spatial reading lines`() {
        val spans = listOf(
            span("KAPW1M3LAfAhSe", 300, 1102, 629, 1128),
            span("Code:", 192, 1102, 285, 1128),
            span("31", 396, 1471, 428, 1507),
            span("Expires", 203, 1471, 318, 1507),
            span("on", 331, 1471, 368, 1507),
            span("May,", 430, 1471, 504, 1507),
            span("2025", 520, 1471, 608, 1507)
        )

        assertEquals(
            "Code: KAPW1M3LAfAhSe\nExpires on 31 May, 2025",
            BoundedOcrTextReconstructor.reconstruct(spans)
        )
    }

    private fun span(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrTextSpan(text, Rect(left, top, right, bottom), 0.95f)
}
