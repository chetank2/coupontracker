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
    @Test fun codeChoiceRequiresAnIsolatedCharacterAndAllSeparators() {
        val image = Bitmap.createBitmap(120, 40, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            val paint = Paint()
            canvas.drawColor(Color.WHITE)
            canvas.drawRect(Rect(2, 4, 20, 36), paint)
            canvas.drawRect(Rect(22, 18, 34, 22), paint)
            canvas.drawOval(38f, 4f, 60f, 36f, paint)
            canvas.drawRect(Rect(62, 4, 80, 36), paint)
            canvas.drawRect(Rect(82, 4, 100, 36), paint)
            assertEquals(2 to Rect(38, 4, 60, 36), GlyphEvidence.isolatedOval(image, "A-O23"))
            assertNull(GlyphEvidence.isolatedOval(image, "A-0230"))
            assertNull(GlyphEvidence.isolatedOval(image, "A-O20"))
            assertNull(GlyphEvidence.isolatedOval(image, "ABO23"))
            canvas.drawRect(Rect(59, 18, 64, 22), paint)
            assertNull(GlyphEvidence.isolatedOval(image, "A-O23"))
        } finally {
            image.recycle()
        }
    }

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

    @Test fun reviewCanSeparateTheSignWhenTheDigitsTouch() {
        val image = Bitmap.createBitmap(250, 100, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 72f }
        val bounds = Rect(0, 0, image.width, image.height)
        try {
            for (sign in listOf("₹", "$", "7", "T")) {
                Canvas(image).apply {
                    drawColor(Color.WHITE)
                    drawText(sign + "500", 8f, 84f, paint)
                    drawRect(67f, 55f, 148f, 60f, paint)
                }
                assertNull(GlyphEvidence.confirmedRupee(image, bounds, 4))
                assertEquals(sign, sign == "₹", GlyphEvidence.reviewRupee(image, bounds) != null)
            }
        } finally {
            image.recycle()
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
