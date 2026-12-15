package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertTrue
import org.junit.Test

class BundleSeedRefinementTest {
    @Test
    fun `one pixel refinement pass expands OCR seed to measured surface`() {
        val width = 240
        val height = 220
        val pixels = IntArray(width * height) { 0xff151515.toInt() }
        for (y in 35 until 185) {
            for (x in 25 until 215) pixels[y * width + x] = 0xffeeeeee.toInt()
        }

        val refined = requireNotNull(
            VisualSurfaceBoundaryDetector.detect(
                pixels = pixels,
                width = width,
                height = height,
                seed = PixelBounds(80, 80, 165, 140),
                searchWindow = PixelBounds(0, 0, width, height)
            )
        )

        assertTrue(refined.bounds.left in 23..27)
        assertTrue(refined.bounds.right in 213..217)
        assertTrue(refined.bounds.top in 33..37)
        assertTrue(refined.bounds.bottom in 183..187)
    }
}
