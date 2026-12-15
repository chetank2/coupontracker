package com.example.couponprototype

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualAmountReviewTest {
    private fun mark(text: String, start: Int = 0, overlap: Boolean = false): Rect? {
        val bitmap = Bitmap.createBitmap(250, 100, Bitmap.Config.ARGB_8888)
        try {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 72f }
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                drawText(text, 8f, 84f, paint)
                if (overlap) drawRect(22f, 56f, 71f, 61f, paint)
            }
            val bounds = Rect(start, 0, 250, 100)
            val amount = DisputedAmount(
                1, AmountDisputeKind.CURRENCY_UNPROVEN, Rect(0, 0, 250, 100), bounds,
                listOf(CodeDisputeRead("MLKIT", "7500"), CodeDisputeRead("TESSERACT", "#500")),
                listOf("", "7", "₹"), "500", emptyList()
            )
            return GlyphEvidence.confirmedRupee(bitmap, amount)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun printedCurrencyMustWinAgainstRealDigitsAndForeignSymbols() {
        assertNotNull(mark("₹500"))
        for (prefix in listOf("7","1","Z","£","¥","€","$", "")) {
            assertNull(prefix, mark(prefix + "500"))
        }
        assertThrows(IllegalArgumentException::class.java) { mark("₹500", start = -1) }
        assertNull(mark("₹500", start = 40))
        assertNull(mark("₹500", overlap = true))
    }
}
