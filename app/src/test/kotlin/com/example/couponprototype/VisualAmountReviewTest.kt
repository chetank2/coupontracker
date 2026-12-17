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
    @Test fun onlyPreviousWordInkInsideAddedMarginCanBeRemoved() {
        val bitmap = Bitmap.createBitmap(180, 60, Bitmap.Config.ARGB_8888)
        val box = Rect(40, 10, 170, 50)
        val window = ReviewPriceBand(box, 70, Rect(5, 10, 40, 50))
        val canvas = Canvas(bitmap)
        try {
            canvas.drawColor(Color.WHITE)
            canvas.drawRect(Rect(40, 19, 43, 36), Paint())
            assertEquals(box, GlyphEvidence.priceWindow(bitmap, window))
            canvas.drawRect(Rect(32, 19, 40, 36), Paint())
            assertEquals(Rect(43, 10, 170, 50), GlyphEvidence.priceWindow(bitmap, window))
            assertEquals(box, GlyphEvidence.priceWindow(bitmap, window.copy(previous = null)))
            assertEquals(box, GlyphEvidence.priceWindow(bitmap, window.copy(tokenLeft = 42)))
            canvas.drawRect(Rect(45, 19, 68, 36), Paint())
            assertEquals(box, GlyphEvidence.priceWindow(bitmap, window))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun independentWholeNumberReadingsMustAgreeExactly() {
        fun reading(value: String) = OcrRead(CropOcr.TESSERACT_ID, listOf(OcrLine(value, Rect(3, 4, 88, 42))), value)
        val native = reading("808")
        assertEquals("₹808", CropOcr.agreedPrice("808", native, native))
        for (other in listOf("", "80", "809", "8O8", "£808")) {
            assertNull(CropOcr.agreedPrice("808", native, reading(other)))
            assertNull(CropOcr.agreedPrice("808", reading(other), native))
        }
    }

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
