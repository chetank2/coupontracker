package com.example.couponprototype

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs

/** Measures repeated structural surfaces without interpreting their OCR text. */
internal class RepeatedGridSurfaceDetector(bitmap: Bitmap) {
    private val width = bitmap.width
    private val height = bitmap.height
    private val pixels = IntArray(width * height).also {
        bitmap.getPixels(it, 0, width, 0, 0, width, height)
    }
    private val visited = BooleanArray(pixels.size)
    private val queue = IntArray(pixels.size)
    private val contrastHistogram = contrastHistogram()
    private val edgeThreshold = otsu(contrastHistogram)
    private val componentTolerance = lowerMedian(contrastHistogram, edgeThreshold)

    fun detect(lines: List<OcrLine>): List<RegionProposal> {
        if (lines.isEmpty()) return emptyList()
        val lineHeight = median(lines.map { it.bounds.height() }.filter { it > 0 }) ?: return emptyList()
        val lineWidth = median(lines.map { it.bounds.width() }.filter { it > 0 }) ?: return emptyList()
        val components = mutableListOf<PixelComponent>()
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val index = y * width + x
            if (visited[index] || localContrast(x, y) <= componentTolerance) continue
            component(x, y)?.let(components::add)
        }

        val thin = components.filter(PixelComponent::isThin)
        val direct = thin.filter { component ->
            component.bounds.width() > lineWidth && component.bounds.height() > lineHeight &&
                ownsStructuredCluster(component.bounds, lines)
        }.map { component ->
            SurfaceSeed(
                component.bounds,
                Rect(component.bounds.left, component.bounds.top, component.bounds.left + 1, component.bounds.bottom),
                Rect(component.bounds.right - 1, component.bounds.top, component.bounds.right, component.bounds.bottom)
            )
        }
        val vertical = thin.filter { it.bounds.height() > it.bounds.width() && it.bounds.height() > lineHeight }
        val paired = buildList {
            for (leftIndex in vertical.indices) for (rightIndex in leftIndex + 1 until vertical.size) {
                val first = vertical[leftIndex]
                val second = vertical[rightIndex]
                val left = if (first.bounds.left < second.bounds.left) first else second
                val right = if (left === first) second else first
                if (distance(left.color, right.color) > componentTolerance) continue
                if (abs(left.bounds.top - right.bounds.top) > lineHeight ||
                    abs(left.bounds.bottom - right.bounds.bottom) > lineHeight ||
                    right.bounds.left - left.bounds.right <= lineWidth
                ) continue
                val bounds = Rect(
                    left.bounds.left,
                    minOf(left.bounds.top, right.bounds.top),
                    right.bounds.right,
                    maxOf(left.bounds.bottom, right.bounds.bottom)
                )
                if (bounds.isUsable(width, height) && ownsStructuredCluster(bounds, lines)) {
                    add(SurfaceSeed(bounds, left.bounds, right.bounds))
                }
            }
        }
        val seeds = direct + nonOverlappingRows(paired, lineHeight)
        val measured = seeds.mapNotNull { fourSideClosure(it, lineHeight) }
            .fold(mutableListOf<MeasuredSurface>()) { result, surface ->
            if (result.none { close(it.bounds, surface.bounds, lineHeight) }) result += surface
            result
        }
        val outermost = measured.filterNot { surface ->
            measured.any { peer -> peer !== surface && peer.bounds.contains(surface.bounds) }
        }
        val repeated = outermost.filter { surface ->
            outermost.any { peer ->
                peer !== surface && abs(surface.bounds.width() - peer.bounds.width()) <= lineHeight &&
                    abs(surface.bounds.height() - peer.bounds.height()) <= lineHeight &&
                    (abs(surface.bounds.left - peer.bounds.left) <= lineHeight ||
                        abs(surface.bounds.top - peer.bounds.top) <= lineHeight)
            }
        }.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        return repeated.mapIndexed { index, surface ->
            RegionProposal(
                "rg${index + 1}",
                surface.bounds,
                "repeated_grid_measured",
                fieldAdmission = FieldAdmission.MEASURE_ONLY,
                closure = surface.evidence,
                admissionBasis = AdmissionBasis.REPEATED_GRID_DIAGNOSTIC
            )
        }
    }

    private fun fourSideClosure(seed: SurfaceSeed, tolerance: Int): MeasuredSurface? {
        val top = horizontalEvidence(seed.bounds.top, seed.bounds.left, seed.bounds.right, tolerance)
            ?: return null
        val bottom = horizontalEvidence(seed.bounds.bottom - 1, seed.bounds.left, seed.bounds.right, tolerance)
            ?: return null
        if (top.top >= bottom.top) return null
        val left = verticalEvidence(seed.bounds.left, top.top, bottom.bottom, tolerance) ?: return null
        val right = verticalEvidence(seed.bounds.right - 1, top.top, bottom.bottom, tolerance) ?: return null
        if (left.left >= right.left) return null
        val bounds = Rect(left.left, top.top, right.right, bottom.bottom)
        if (!bounds.isUsable(width, height) || bounds.left <= 0 || bounds.top <= 0 ||
            bounds.right >= width || bounds.bottom >= height
        ) return null
        return MeasuredSurface(bounds, SurfaceClosureEvidence(left, right, top, bottom))
    }

    private fun horizontalEvidence(centerY: Int, left: Int, right: Int, tolerance: Int): Rect? {
        var best: Rect? = null
        var bestSupport = -1
        val startY = maxOf(1, centerY - tolerance)
        val endY = minOf(height - 2, centerY + tolerance)
        for (y in startY..endY) {
            val positions = (maxOf(1, left)..minOf(width - 2, right - 1)).filter { x ->
                verticalContrast(x, y) > componentTolerance
            }
            if (!continuous(positions, left, right - 1, tolerance)) continue
            if (positions.size > bestSupport) {
                bestSupport = positions.size
                best = Rect(positions.first(), y, positions.last() + 1, y + 1)
            }
        }
        return best
    }

    private fun verticalEvidence(centerX: Int, top: Int, bottom: Int, tolerance: Int): Rect? {
        var best: Rect? = null
        var bestSupport = -1
        val startX = maxOf(1, centerX - tolerance)
        val endX = minOf(width - 2, centerX + tolerance)
        for (x in startX..endX) {
            val positions = (maxOf(1, top)..minOf(height - 2, bottom - 1)).filter { y ->
                horizontalContrast(x, y) > componentTolerance
            }
            if (!continuous(positions, top, bottom - 1, tolerance)) continue
            if (positions.size > bestSupport) {
                bestSupport = positions.size
                best = Rect(x, positions.first(), x + 1, positions.last() + 1)
            }
        }
        return best
    }

    private fun continuous(positions: List<Int>, start: Int, end: Int, boundedGap: Int): Boolean {
        if (positions.isEmpty() || positions.first() - start > boundedGap || end - positions.last() > boundedGap) {
            return false
        }
        return positions.zipWithNext().all { (first, second) -> second - first <= boundedGap }
    }

    private fun verticalContrast(x: Int, y: Int): Int =
        distance(pixels[(y - 1) * width + x], pixels[(y + 1) * width + x])

    private fun horizontalContrast(x: Int, y: Int): Int =
        distance(pixels[y * width + x - 1], pixels[y * width + x + 1])

    private fun component(seedX: Int, seedY: Int): PixelComponent? {
        val seedIndex = seedY * width + seedX
        val seedColor = pixels[seedIndex]
        var size = 1
        var cursor = 0
        var left = seedX
        var right = seedX
        var top = seedY
        var bottom = seedY
        queue[0] = seedIndex
        visited[seedIndex] = true
        while (cursor < size) {
            val index = queue[cursor++]
            val x = index % width
            val y = index / width
            left = minOf(left, x)
            right = maxOf(right, x)
            top = minOf(top, y)
            bottom = maxOf(bottom, y)
            fun visit(next: Int) {
                if (!visited[next] && distance(seedColor, pixels[next]) <= componentTolerance) {
                    visited[next] = true
                    queue[size++] = next
                }
            }
            if (x > 0) visit(index - 1)
            if (x + 1 < width) visit(index + 1)
            if (y > 0) visit(index - width)
            if (y + 1 < height) visit(index + width)
        }
        val bounds = Rect(left, top, right + 1, bottom + 1)
        if (bounds.left == 0 || bounds.top == 0 || bounds.right == width || bounds.bottom == height) return null
        return PixelComponent(bounds, size, seedColor)
    }

    private fun contrastHistogram(): IntArray {
        val histogram = IntArray(256)
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            histogram[localContrast(x, y)]++
        }
        return histogram
    }

    private fun localContrast(x: Int, y: Int): Int {
        val color = pixels[y * width + x]
        return maxOf(
            distance(color, pixels[y * width + x - 1]),
            distance(color, pixels[y * width + x + 1]),
            distance(color, pixels[(y - 1) * width + x]),
            distance(color, pixels[(y + 1) * width + x])
        )
    }

    private fun otsu(histogram: IntArray): Int {
        val total = histogram.sumOf(Int::toLong)
        val weighted = histogram.indices.sumOf { it.toLong() * histogram[it] }
        var backgroundWeight = 0L
        var backgroundSum = 0L
        var bestVariance = -1.0
        var threshold = 0
        for (value in histogram.indices) {
            backgroundWeight += histogram[value]
            if (backgroundWeight == 0L) continue
            val foregroundWeight = total - backgroundWeight
            if (foregroundWeight == 0L) break
            backgroundSum += value.toLong() * histogram[value]
            val backgroundMean = backgroundSum.toDouble() / backgroundWeight
            val foregroundMean = (weighted - backgroundSum).toDouble() / foregroundWeight
            val variance = backgroundWeight.toDouble() * foregroundWeight *
                (backgroundMean - foregroundMean) * (backgroundMean - foregroundMean)
            if (variance > bestVariance) {
                bestVariance = variance
                threshold = value
            }
        }
        return threshold
    }

    private fun lowerMedian(histogram: IntArray, limit: Int): Int {
        val total = (0..limit).sumOf { histogram[it].toLong() }
        var cumulative = 0L
        for (value in 0..limit) {
            cumulative += histogram[value]
            if (cumulative * 2 >= total) return value
        }
        return 0
    }

    private fun ownsStructuredCluster(bounds: Rect, lines: List<OcrLine>): Boolean {
        val local = lines.filter { line ->
            bounds.contains(line.bounds.centerX(), line.bounds.centerY()) &&
                Rect.intersects(bounds, line.bounds)
        }.sortedBy { it.bounds.centerY() }
        val medianHeight = median(local.map { it.bounds.height() }.filter { it > 0 }) ?: return false
        val bands = mutableListOf<MutableList<OcrLine>>()
        local.forEach { line ->
            bands.lastOrNull()?.takeIf { band ->
                abs(band.map { it.bounds.centerY() }.average() - line.bounds.centerY()) <= medianHeight
            }?.add(line) ?: bands.add(mutableListOf(line))
        }
        return bands.size >= 2
    }

    private fun nonOverlappingRows(candidates: List<SurfaceSeed>, tolerance: Int): List<SurfaceSeed> {
        val rows = mutableListOf<MutableList<SurfaceSeed>>()
        candidates.sortedBy { it.bounds.top }.forEach { candidate ->
            rows.firstOrNull { abs(it.first().bounds.top - candidate.bounds.top) <= tolerance }?.add(candidate)
                ?: rows.add(mutableListOf(candidate))
        }
        return rows.flatMap { row ->
            val selected = mutableListOf<SurfaceSeed>()
            row.sortedWith(compareBy({ it.bounds.right }, { it.bounds.left })).forEach { candidate ->
                if (selected.none { Rect.intersects(it.bounds, candidate.bounds) }) selected += candidate
            }
            selected
        }
    }

    private fun close(first: Rect, second: Rect, tolerance: Int): Boolean =
        abs(first.left - second.left) <= tolerance && abs(first.top - second.top) <= tolerance &&
            abs(first.right - second.right) <= tolerance && abs(first.bottom - second.bottom) <= tolerance

    private fun median(values: List<Int>): Int? = values.sorted().let { it.getOrNull(it.size / 2) }

    private fun distance(first: Int, second: Int): Int = maxOf(
        abs(Color.red(first) - Color.red(second)),
        abs(Color.green(first) - Color.green(second)),
        abs(Color.blue(first) - Color.blue(second))
    )

    private data class PixelComponent(val bounds: Rect, val size: Int, val color: Int) {
        fun isThin(): Boolean {
            val area = bounds.width().toLong() * bounds.height()
            val perimeter = (bounds.width() + bounds.height()).toLong() * 2
            return size.toLong() * size < area * perimeter
        }
    }

    private data class SurfaceSeed(val bounds: Rect, val left: Rect, val right: Rect)
    private data class MeasuredSurface(val bounds: Rect, val evidence: SurfaceClosureEvidence)
}
