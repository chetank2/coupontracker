package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullSurfaceClosurePolicyTest {
    @Test
    fun `internal divider is rectangle only while enclosing rails remain open`() {
        val fixture = dividedSurface()

        assertEquals(
            FullSurfaceClosure.RECTANGLE_ONLY,
            FullSurfaceClosurePolicy.classify(
                fixture.pixels,
                fixture.width,
                fixture.height,
                PixelBounds(20, 100, 220, 220)
            )
        )
    }

    @Test
    fun `true outer closure is a full surface`() {
        val fixture = dividedSurface()

        assertEquals(
            FullSurfaceClosure.FULL_SURFACE,
            FullSurfaceClosurePolicy.classify(
                fixture.pixels,
                fixture.width,
                fixture.height,
                PixelBounds(20, 20, 220, 220)
            )
        )
    }

    @Test
    fun `vertical internal divider is rectangle only while horizontal rails continue`() {
        val fixture = verticallyDividedSurface()

        assertEquals(
            FullSurfaceClosure.RECTANGLE_ONLY,
            FullSurfaceClosurePolicy.classify(
                fixture.pixels,
                fixture.width,
                fixture.height,
                PixelBounds(20, 20, 120, 220)
            )
        )
    }

    @Test
    fun `one pixel rail drift still rejects an internal divider`() {
        val width = 240
        val height = 240
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        fill(pixels, width, 20, 20, 120, 220, 0xffeeeeee.toInt())
        fill(pixels, width, 120, 21, 220, 219, 0xff808080.toInt())

        assertEquals(
            FullSurfaceClosure.RECTANGLE_ONLY,
            FullSurfaceClosurePolicy.classify(
                pixels,
                width,
                height,
                PixelBounds(20, 20, 120, 220)
            )
        )
    }

    @Test
    fun `a distant peer across a real gutter does not continue the owned rails`() {
        val width = 260
        val height = 220
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        fill(pixels, width, 20, 20, 100, 200, 0xffeeeeee.toInt())
        fill(pixels, width, 150, 20, 230, 200, 0xffeeeeee.toInt())

        assertEquals(
            FullSurfaceClosure.FULL_SURFACE,
            FullSurfaceClosurePolicy.classify(
                pixels,
                width,
                height,
                PixelBounds(20, 20, 100, 200)
            )
        )
    }

    @Test
    fun `diagonal fragments cannot claim four complete closure rails`() {
        val width = 240
        val height = 240
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        fill(pixels, width, 20, 20, 120, 120, 0xffeeeeee.toInt())
        fill(pixels, width, 120, 120, 220, 220, 0xffeeeeee.toInt())

        assertEquals(
            FullSurfaceClosure.UNSUPPORTED,
            FullSurfaceClosurePolicy.classify(
                pixels,
                width,
                height,
                PixelBounds(20, 20, 220, 220)
            )
        )
    }

    @Test
    fun `strong center only horizontal control cannot close a full surface`() {
        val width = 240
        val height = 240
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        fill(pixels, width, 20, 20, 220, 220, 0xffeeeeee.toInt())
        fill(pixels, width, 80, 120, 160, 220, 0xff606060.toInt())

        assertEquals(
            FullSurfaceClosure.RECTANGLE_ONLY,
            FullSurfaceClosurePolicy.classify(
                pixels, width, height, PixelBounds(20, 20, 220, 120)
            )
        )
    }

    @Test
    fun `rounded outer rails retain distributed side support`() {
        val width = 240
        val height = 240
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        fill(pixels, width, 30, 20, 210, 220, 0xffeeeeee.toInt())
        fill(pixels, width, 20, 30, 220, 210, 0xffeeeeee.toInt())

        assertEquals(
            FullSurfaceClosure.FULL_SURFACE,
            FullSurfaceClosurePolicy.classify(
                pixels, width, height, PixelBounds(20, 20, 220, 220)
            )
        )
    }

    @Test
    fun `internal divider result is stable under translation and contrast inversion`() {
        val ordinary = verticallyDividedSurface()
        val translatedInverted = verticallyDividedSurface(
            offsetX = 7,
            offsetY = 5,
            background = 0xffeeeeee.toInt(),
            first = 0xff101010.toInt(),
            second = 0xff707070.toInt()
        )

        assertEquals(
            FullSurfaceClosure.RECTANGLE_ONLY,
            FullSurfaceClosurePolicy.classify(
                ordinary.pixels, ordinary.width, ordinary.height,
                PixelBounds(20, 20, 120, 220)
            )
        )
        assertEquals(
            FullSurfaceClosure.RECTANGLE_ONLY,
            FullSurfaceClosurePolicy.classify(
                translatedInverted.pixels,
                translatedInverted.width,
                translatedInverted.height,
                PixelBounds(27, 25, 127, 225)
            )
        )
    }

    @Test
    fun `boundary detector skips internal divider and selects outer closure`() {
        val fixture = dividedSurface()

        val result = VisualSurfaceBoundaryDetector.detectWithDiagnostics(
            pixels = fixture.pixels,
            width = fixture.width,
            height = fixture.height,
            seed = PixelBounds(50, 110, 190, 200)
        )

        val measured = requireNotNull(result.measurement)
        assertEquals(FullSurfaceClosure.FULL_SURFACE, measured.closure)
        assertTrue(measured.bounds.left in 18..22)
        assertTrue(measured.bounds.top in 18..22)
        assertTrue(measured.bounds.right in 218..222)
        assertTrue(measured.bounds.bottom in 218..222)
    }

    @Test
    fun `unsupported four-line shape cannot claim full surface closure`() {
        val width = 6
        val height = 6

        assertEquals(
            FullSurfaceClosure.UNSUPPORTED,
            FullSurfaceClosurePolicy.classify(
                IntArray(width * height) { 0xff777777.toInt() },
                width,
                height,
                PixelBounds(1, 1, 5, 5)
            )
        )
    }

    private fun dividedSurface(): PixelFixture {
        val width = 240
        val height = 240
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        fill(pixels, width, 20, 20, 220, 100, 0xffeeeeee.toInt())
        fill(pixels, width, 20, 100, 220, 220, 0xff808080.toInt())
        return PixelFixture(width, height, pixels)
    }

    private fun verticallyDividedSurface(
        offsetX: Int = 0,
        offsetY: Int = 0,
        background: Int = 0xff101010.toInt(),
        first: Int = 0xffeeeeee.toInt(),
        second: Int = 0xff808080.toInt()
    ): PixelFixture {
        val width = 260
        val height = 250
        val pixels = IntArray(width * height) { background }
        fill(
            pixels, width,
            20 + offsetX, 20 + offsetY, 120 + offsetX, 220 + offsetY,
            first
        )
        fill(
            pixels, width,
            120 + offsetX, 20 + offsetY, 220 + offsetX, 220 + offsetY,
            second
        )
        return PixelFixture(width, height, pixels)
    }

    private fun fill(
        pixels: IntArray,
        width: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        color: Int
    ) {
        for (y in top until bottom) for (x in left until right) {
            pixels[y * width + x] = color
        }
    }

    private data class PixelFixture(val width: Int, val height: Int, val pixels: IntArray)
}
