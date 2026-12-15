package com.example.couponprototype

import android.graphics.Bitmap
import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CouponRegionDetectorEquivalenceTest {
    // A short action band cannot supply a whole card through the uniform component path.
    private fun proposals(scale: Int, topColor: Int): List<RegionProposal> {
        val width = 500 * scale
        val height = 320 * scale
        val pixels = IntArray(width * height) { i ->
            val x = (i % width) / scale
            val y = (i / width) / scale
            when {
                x !in 100 until 400 || y !in 40 until 280 -> 0
                y < 230 -> topColor
                else -> 0x565656
            } or 0xff000000.toInt()
        }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return try {
            val action = OcrLine("Redeem now", Rect(200 * scale, 240 * scale, 300 * scale, 260 * scale))
            CouponRegionDetector(bitmap).measured(listOf(action))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun actionAnchoredBandsKeepExactGeometryAndStrictInsideToleranceAtBothStrides() {
        for (scale in 1..2) {
            assertTrue(proposals(scale, 4).isEmpty())
            val card = proposals(scale, 5).single()
            assertEquals("m1", card.id)
            assertEquals(Rect(100 * scale, 40 * scale, 400 * scale, 280 * scale), card.bounds)
            assertEquals(FieldAdmission.TRUSTED, card.fieldAdmission)
            assertEquals(AdmissionBasis.SURFACE_CLOSURE_VERIFIED, card.admissionBasis)
        }
    }
}
