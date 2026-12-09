package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import kotlin.math.abs

/** Derives removable edge chrome from pixels only; no device or app constants. */
object PixelContentViewportPolicy {
    fun derive(bitmap: Bitmap): PixelBounds {
        if (bitmap.width < MIN_EDGE || bitmap.height < MIN_EDGE) {
            return PixelBounds(0, 0, bitmap.width, bitmap.height)
        }
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val top = scanEdgeBand(pixels, bitmap.width, bitmap.height, fromTop = true)
        val bottomInset = scanEdgeBand(pixels, bitmap.width, bitmap.height, fromTop = false)
        val bottom = bitmap.height - bottomInset
        return if (bottom - top >= bitmap.height * MIN_CONTENT_RATIO) {
            PixelBounds(0, top, bitmap.width, bottom)
        } else {
            PixelBounds(0, 0, bitmap.width, bitmap.height)
        }
    }

    private fun scanEdgeBand(
        pixels: IntArray,
        width: Int,
        height: Int,
        fromTop: Boolean
    ): Int {
        val edgeY = if (fromTop) 0 else height - 1
        val reference = dominantSampledColor(pixels, width, edgeY)
        val maxRows = height / MAX_EDGE_FRACTION
        var firstMismatch = -1
        var consecutiveMismatch = 0
        for (offset in 0 until maxRows) {
            val y = if (fromTop) offset else height - 1 - offset
            if (rowMatches(pixels, width, y, reference)) {
                firstMismatch = -1
                consecutiveMismatch = 0
            } else {
                if (firstMismatch < 0) firstMismatch = offset
                consecutiveMismatch++
                if (consecutiveMismatch >= REQUIRED_CONTENT_ROWS) {
                    val band = firstMismatch
                    return band.takeIf { it >= MIN_EDGE_BAND_PX } ?: 0
                }
            }
        }
        return 0
    }

    private fun dominantSampledColor(pixels: IntArray, width: Int, y: Int): Int {
        val step = (width / MAX_ROW_SAMPLES).coerceAtLeast(1)
        return (0 until width step step)
            .groupingBy { x -> quantize(pixels[y * width + x]) }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key ?: quantize(pixels[y * width])
    }

    private fun rowMatches(pixels: IntArray, width: Int, y: Int, reference: Int): Boolean {
        val step = (width / MAX_ROW_SAMPLES).coerceAtLeast(1)
        var total = 0
        var matching = 0
        for (x in 0 until width step step) {
            total++
            if (colorDistance(quantize(pixels[y * width + x]), reference) <= MAX_COLOR_DISTANCE) {
                matching++
            }
        }
        return matching.toDouble() / total >= MIN_MATCH_RATIO
    }

    private fun quantize(color: Int): Int {
        val red = (color shr 16) and 0xf8
        val green = (color shr 8) and 0xf8
        val blue = color and 0xf8
        return (red shl 16) or (green shl 8) or blue
    }

    private fun colorDistance(first: Int, second: Int): Int =
        abs(((first shr 16) and 0xff) - ((second shr 16) and 0xff)) +
            abs(((first shr 8) and 0xff) - ((second shr 8) and 0xff)) +
            abs((first and 0xff) - (second and 0xff))

    private const val MIN_EDGE = 32
    private const val MAX_EDGE_FRACTION = 4
    private const val MIN_CONTENT_RATIO = 0.50
    private const val MIN_EDGE_BAND_PX = 4
    private const val REQUIRED_CONTENT_ROWS = 3
    private const val MAX_ROW_SAMPLES = 192
    private const val MAX_COLOR_DISTANCE = 12
    private const val MIN_MATCH_RATIO = 0.68
}
