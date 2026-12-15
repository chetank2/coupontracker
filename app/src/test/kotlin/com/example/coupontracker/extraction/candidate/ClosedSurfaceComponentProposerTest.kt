package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Test

class ClosedSurfaceComponentProposerTest {
    @Test
    fun `measures separated closed tiles and leaves the viewport clip unowned`() {
        val width = 600
        val height = 800
        val pixels = IntArray(width * height) { 0xffffff }
        val viewport = PixelBounds(0, 40, width, 760)
        val tiles = listOf(
            PixelBounds(30, 100, 275, 300), PixelBounds(325, 100, 570, 300),
            PixelBounds(30, 350, 275, 550), PixelBounds(325, 350, 570, 550)
        )
        (tiles + PixelBounds(30, 650, 275, 760)).forEach { box ->
            for (y in box.top until box.bottom) {
                pixels.fill(0x304860, y * width + box.left, y * width + box.right)
            }
        }
        val recovered = ClosedSurfaceComponentProposer.measure(pixels, width, height, viewport)
        assertEquals(4, recovered.size)
        assertEquals(4, tiles.count { expected -> recovered.any { it.bounds.iou(expected) > 0.95 } })
    }

    @Test
    fun `thin outlined cards survive sampling while the clipped outline stays excluded`() {
        val width = 600
        val height = 1600
        val pixels = IntArray(width * height) { 0xffffff }
        val viewport = PixelBounds(0, 40, width, 1560)
        val tiles = listOf(
            PixelBounds(31, 101, 275, 401), PixelBounds(325, 101, 569, 401),
            PixelBounds(31, 451, 275, 751), PixelBounds(325, 451, 569, 751)
        )
        val clip = PixelBounds(31, 1251, 275, 1560)
        (tiles + clip).forEach { box ->
            for (y in box.top until box.bottom) {
                if (y == box.top || y == box.bottom - 1 && box != clip) {
                    pixels.fill(0xb0b0b0, y * width + box.left, y * width + box.right)
                } else {
                    pixels[y * width + box.left] = 0xb0b0b0
                    pixels[y * width + box.right - 1] = 0xb0b0b0
                }
            }
        }
        val recovered = ClosedSurfaceComponentProposer.measure(pixels, width, height, viewport)
        assertEquals(4, recovered.size)
        assertEquals(4, tiles.count { expected -> recovered.any { it.bounds.iou(expected) > 0.95 } })
    }
}
