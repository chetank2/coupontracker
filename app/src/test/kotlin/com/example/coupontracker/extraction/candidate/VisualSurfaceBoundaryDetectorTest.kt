package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualSurfaceBoundaryDetectorTest {
    @Test
    fun `measures a generic high contrast surface around a seed`() {
        val width = 200
        val height = 200
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        for (y in 40 until 160) {
            for (x in 30 until 170) {
                pixels[y * width + x] = 0xfff4f4f4.toInt()
            }
        }

        val measured = requireNotNull(
            VisualSurfaceBoundaryDetector.detect(
                pixels = pixels,
                width = width,
                height = height,
                seed = PixelBounds(40, 50, 160, 150)
            )
        )

        assertTrue(measured.bounds.left in 28..32)
        assertTrue(measured.bounds.right in 168..172)
        assertTrue(measured.bounds.top in 38..42)
        assertTrue(measured.bounds.bottom in 158..162)
    }

    @Test
    fun `centered OCR seed can reach the outer card sides`() {
        val width = 200
        val height = 200
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        for (y in 40 until 160) {
            for (x in 30 until 170) {
                pixels[y * width + x] = 0xfff4f4f4.toInt()
            }
        }

        val measured = requireNotNull(
            VisualSurfaceBoundaryDetector.detect(
                pixels = pixels,
                width = width,
                height = height,
                seed = PixelBounds(80, 50, 140, 150)
            )
        )

        assertTrue(measured.bounds.left in 28..32)
        assertTrue(measured.bounds.right in 168..172)
    }

    @Test
    fun `small OCR padding beyond a card edge is tolerated`() {
        val width = 200
        val height = 200
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        for (y in 40 until 160) {
            for (x in 30 until 170) {
                pixels[y * width + x] = 0xfff4f4f4.toInt()
            }
        }

        val measured = requireNotNull(
            VisualSurfaceBoundaryDetector.detect(
                pixels = pixels,
                width = width,
                height = height,
                seed = PixelBounds(25, 50, 175, 150)
            )
        )

        assertTrue(measured.bounds.left in 28..32)
        assertTrue(measured.bounds.right in 168..172)
    }

    @Test
    fun `strong inner content edges cannot replace outward card edges`() {
        val width = 220
        val height = 220
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        for (y in 30 until 190) {
            for (x in 20 until 200) {
                pixels[y * width + x] = 0xffeeeeee.toInt()
            }
        }
        // Strong content rectangle fully inside the OCR seed.
        for (y in 70 until 150) {
            for (x in 80 until 140) {
                pixels[y * width + x] = 0xff202020.toInt()
            }
        }

        val measured = requireNotNull(
            VisualSurfaceBoundaryDetector.detect(
                pixels = pixels,
                width = width,
                height = height,
                seed = PixelBounds(70, 60, 150, 160)
            )
        )

        assertTrue(measured.bounds.left in 18..22)
        assertTrue(measured.bounds.right in 198..202)
        assertTrue(measured.bounds.top in 28..32)
        assertTrue(measured.bounds.bottom in 188..192)
    }

    @Test
    fun `structural envelope rejects an internal closure and retains the outer surface`() {
        val width = 220
        val height = 220
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        for (y in 30 until 190) for (x in 20 until 200) {
            pixels[y * width + x] = 0xffeeeeee.toInt()
        }
        for (y in 60 until 140) for (x in 70 until 150) {
            pixels[y * width + x] = 0xff202020.toInt()
        }
        val seed = PixelBounds(80, 70, 140, 130)
        val internal = requireNotNull(
            VisualSurfaceBoundaryDetector.detect(pixels, width, height, seed)
        )
        val outer = requireNotNull(
            VisualSurfaceBoundaryDetector.detectWithDiagnostics(
                pixels = pixels,
                width = width,
                height = height,
                seed = seed,
                requiredEnvelope = PixelBounds(40, 40, 180, 170)
            ).measurement
        )

        assertTrue(internal.bounds.bottom < 170)
        assertTrue(outer.bounds.contains(PixelBounds(40, 40, 180, 170)))
        assertTrue(outer.bounds.left in 18..22)
        assertTrue(outer.bounds.right in 198..202)
        assertTrue(outer.bounds.top in 28..32)
        assertTrue(outer.bounds.bottom in 188..192)
    }

    @Test
    fun `detector skips a vertical internal divider and retains the outer surface`() {
        val width = 240
        val height = 240
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        for (y in 20 until 220) for (x in 20 until 120) {
            pixels[y * width + x] = 0xffeeeeee.toInt()
        }
        for (y in 20 until 220) for (x in 120 until 220) {
            pixels[y * width + x] = 0xff808080.toInt()
        }

        val measured = requireNotNull(
            VisualSurfaceBoundaryDetector.detect(
                pixels = pixels,
                width = width,
                height = height,
                seed = PixelBounds(20, 50, 120, 190)
            )
        )

        assertTrue(measured.bounds.left in 18..22)
        assertTrue(measured.bounds.right in 218..222)
        assertTrue(measured.bounds.top in 18..22)
        assertTrue(measured.bounds.bottom in 218..222)
        assertTrue(measured.closure == FullSurfaceClosure.FULL_SURFACE)
    }

    @Test
    fun `flat pixels cannot manufacture a surface boundary`() {
        assertNull(
            VisualSurfaceBoundaryDetector.detect(
                pixels = IntArray(100 * 100) { 0xff777777.toInt() },
                width = 100,
                height = 100,
                seed = PixelBounds(10, 10, 90, 90)
            )
        )
    }

    @Test
    fun `measures a surface whose one edge has subtle mobile card contrast`() {
        val width = 200
        val height = 200
        val pixels = IntArray(width * height) { 0xffe0e0e0.toInt() }
        for (y in 40 until 160) {
            for (x in 30 until 170) {
                pixels[y * width + x] = 0xfff0f0f0.toInt()
            }
        }
        // Keep three edges high contrast while the right side remains the
        // common white-on-light-gray card treatment.
        for (y in 40 until 160) {
            pixels[y * width + 28] = 0xff202020.toInt()
            pixels[y * width + 29] = 0xff202020.toInt()
        }
        for (x in 30 until 170) {
            pixels[38 * width + x] = 0xff202020.toInt()
            pixels[39 * width + x] = 0xff202020.toInt()
            pixels[160 * width + x] = 0xff202020.toInt()
            pixels[161 * width + x] = 0xff202020.toInt()
        }

        val measured = VisualSurfaceBoundaryDetector.detect(
            pixels = pixels,
            width = width,
            height = height,
            seed = PixelBounds(35, 50, 165, 150)
        )

        assertTrue(measured != null)
    }
}
