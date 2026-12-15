package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only the ticks actually drawn on this request may be used as search hints. */
internal data class RoughLayoutEdgeMarkers(val x: List<Int>, val y: List<Int>)

/** A separate perimeter keeps labels out of coupon pixels, including on narrow grids. */
internal object RoughLayoutFrame {
    private const val SIDE = 28
    private const val CAP = 22
    private const val TICK = 5
    private const val GAP = 2
    private const val MAX_MARKERS = 8
    private const val SAMPLE_COUNT = 120
    private const val EDGE_RADIUS = 2
    private const val MIN_CONTRAST = 12

    private data class Label(val value: Int, val tick: Int, val opposite: Boolean, val ink: Rect)

    fun create(source: Bitmap, limit: Int): LayoutInferenceArtifact? {
        val w = source.width
        val h = source.height
        val scale = minOf(1.0, (limit - 2.0 * SIDE) / w, (limit - 2.0 * CAP) / h)
        if (scale <= 0) return null
        val cw = (w * scale).roundToInt()
        val ch = (h * scale).roundToInt()
        if (cw < 2 * TICK || ch < 2 * TICK) return null
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            strokeWidth = 2f
        }
        val xs = labels(peaks(source, true), w, cw, ch, true, paint)
        if (xs.size < 2) return null
        val ys = labels(peaks(source, false), h, ch, cw, false, paint)
        if (ys.size < 2) return null
        val bitmap = Bitmap.createBitmap(cw + 2 * SIDE, ch + 2 * CAP, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val content = Rect(SIDE, CAP, SIDE + cw, CAP + ch)
            canvas.drawBitmap(source, null, content, Paint(Paint.FILTER_BITMAP_FLAG))
            for (label in xs + ys) {
                val text = label.value.toString()
                val bounds = Rect()
                paint.getTextBounds(text, 0, text.length, bounds)
                canvas.drawText(text, (label.ink.left - bounds.left).toFloat(),
                    (label.ink.top - bounds.top).toFloat(), paint)
            }
            for (label in xs) {
                val x = (SIDE + label.tick).toFloat()
                val y = if (label.opposite) content.bottom else content.top - TICK
                canvas.drawLine(x, y.toFloat(), x, (y + TICK).toFloat(), paint)
            }
            for (label in ys) {
                val y = (CAP + label.tick).toFloat()
                val x = if (label.opposite) content.right else content.left - TICK
                canvas.drawLine(x.toFloat(), y, (x + TICK).toFloat(), y, paint)
            }
            return LayoutInferenceArtifact.framed(source, bitmap,
                PixelBounds(content.left, content.top, content.right, content.bottom),
                RoughLayoutEdgeMarkers(xs.map { it.value }.sorted(), ys.map { it.value }.sorted()))
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }

    // Every position on an axis uses the same sample count. Rank by the fraction
    // of the scan line with direct contrast across the detector's two-pixel radius.
    private fun peaks(source: Bitmap, horizontal: Boolean): List<Int> {
        val size = if (horizontal) source.width else source.height
        val across = if (horizontal) source.height else source.width
        val support = IntArray(size)
        val strip = IntArray(size)
        val step = (across + SAMPLE_COUNT - 1) / SAMPLE_COUNT
        for (q in 0 until across step step) {
            if (horizontal) source.getPixels(strip, 0, size, 0, q, size, 1)
            else source.getPixels(strip, 0, 1, q, 0, 1, size)
            for (p in EDGE_RADIUS until size - EDGE_RADIUS) {
                val a = strip[p - EDGE_RADIUS]
                val b = strip[p + EDGE_RADIUS]
                if (abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) +
                    abs(Color.blue(a) - Color.blue(b)) >= 3 * MIN_CONTRAST
                ) support[p]++
            }
        }
        // One central location per flat peak, including a sharp color transition.
        val maxima = mutableListOf<Int>()
        var p = EDGE_RADIUS
        while (p < size - EDGE_RADIUS) {
            val start = p
            while (p < size - EDGE_RADIUS && support[p] == support[start]) p++
            if (support[start] > support[start - 1] && support[start] > support[p]) {
                maxima += (start + p) / 2
            }
        }
        return maxima.sortedWith(compareByDescending<Int> { support[it] }.thenBy { it })
    }

    private fun labels(peaks: List<Int>, size: Int, extent: Int, other: Int, horizontal: Boolean, paint: Paint): List<Label> {
        val labels = mutableListOf<Label>()
        for (peak in peaks) {
            val value = (100.0 * peak / size).roundToInt()
            val tick = (extent.toDouble() * peak / size).roundToInt()
            // Suppress nearby bands within one tick stroke plus a gap on either side.
            if (labels.any { it.value == value || abs(it.tick - tick) < paint.strokeWidth + 2 * GAP }) continue
            val text = value.toString()
            val bounds = Rect()
            paint.getTextBounds(text, 0, text.length, bounds)
            val length = if (horizontal) bounds.width() else bounds.height()
            if (bounds.isEmpty || length > extent ||
                bounds.width() + TICK + GAP > SIDE || bounds.height() + TICK + GAP > CAP) continue
            val start = (tick - length / 2).coerceIn(0, extent - length)
            for (opposite in listOf(false, true)) {
                val ink = Rect(0, 0, bounds.width(), bounds.height())
                if (horizontal) {
                    ink.offsetTo(SIDE + start, if (opposite) CAP + other + TICK + GAP else CAP - TICK - GAP - ink.height())
                } else {
                    ink.offsetTo(if (opposite) SIDE + other + TICK + GAP else SIDE - TICK - GAP - ink.width(), CAP + start)
                }
                val padded = Rect(ink).apply { inset(-GAP, -GAP) }
                if (labels.none { Rect.intersects(padded, it.ink) }) {
                    labels += Label(value, tick, opposite, ink)
                    break
                }
            }
            if (labels.size == MAX_MARKERS) break
        }
        return labels
    }
}
