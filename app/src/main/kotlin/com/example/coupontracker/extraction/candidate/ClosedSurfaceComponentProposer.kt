package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import kotlin.math.abs

/** A bounded pixel search for surfaces separated from a common outer gutter. */
internal object ClosedSurfaceComponentProposer {
    fun propose(context: ProposalContext): List<RegionProposal> {
        val bitmap = context.bitmap
        val width = bitmap.width
        val height = bitmap.height
        val viewport = context.contentViewport
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return measure(pixels, width, height, viewport).map { measurement ->
            val bounds = measurement.bounds
            RegionProposal(
                proposalId = "gutter-surface-${bounds.left}-${bounds.top}-${bounds.right}-${bounds.bottom}",
                source = RegionProposalSource.VISUAL_SURFACE,
                bounds = bounds,
                regionType = CandidateRegionType.CARD,
                completeness = CandidateCompleteness.COMPLETE,
                confidence = measurement.confidence,
                boundarySupported = true,
                boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
                directMeasurement = DirectGeometryMeasurement(
                    RegionProposalSource.VISUAL_SURFACE, bounds, "GUTTER_COMPONENT_EDGE_SCAN",
                    FullSurfaceClosure.FULL_SURFACE
                )
            )
        }
    }

    internal fun measure(
        pixels: IntArray, width: Int, height: Int, viewport: PixelBounds
    ): List<MeasuredSurfaceBoundary> {
        val stride = ((maxOf(width, height) + ANALYSIS_EDGE - 1) / ANALYSIS_EDGE).coerceAtLeast(1)
        val columns = viewport.width / stride
        val rows = viewport.height / stride
        if (columns < 16 || rows < 16) return emptyList()
        fun sample(x: Int, y: Int) =
            pixels[(viewport.top + y * stride + stride / 2) * width + viewport.left + x * stride + stride / 2]
        val gutter = IntArray(4096)
        for (y in 0 until rows) {
            gutter[colorBin(sample(0, y))]++
            gutter[colorBin(sample(columns - 1, y))]++
        }
        val background = gutter.indices.maxBy { gutter[it] }
        if (gutter[background] <= rows) return emptyList()
        fun differsFromGutter(color: Int): Boolean {
            val distance = abs((color shr 16 and 255) - ((background shr 8) * 16 + 8)) +
                abs((color shr 8 and 255) - ((background shr 4 and 15) * 16 + 8)) +
                abs((color and 255) - ((background and 15) * 16 + 8))
            return distance > BACKGROUND_DISTANCE
        }
        val mask = BooleanArray(columns * rows)
        // Keep narrow outlines that fall between sample centers. The resulting
        // component only seeds the original-resolution four-side closure check.
        for (y in viewport.top until viewport.top + rows * stride) {
            val row = (y - viewport.top) / stride * columns
            for (x in viewport.left until viewport.left + columns * stride) {
                val cell = row + (x - viewport.left) / stride
                if (!mask[cell] && differsFromGutter(pixels[y * width + x])) mask[cell] = true
            }
        }
        val queue = IntArray(mask.size)
        val components = mutableListOf<PixelBounds>()
        for (start in mask.indices) {
            if (!mask[start]) continue
            var end = 0
            fun enqueue(index: Int) {
                if (mask[index]) {
                    mask[index] = false
                    queue[end++] = index
                }
            }
            enqueue(start)
            var left = columns
            var top = rows
            var right = 0
            var bottom = 0
            var head = 0
            while (head < end) {
                val index = queue[head++]
                val x = index % columns
                val y = index / columns
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x + 1)
                bottom = maxOf(bottom, y + 1)
                if (x > 0) enqueue(index - 1)
                if (x + 1 < columns) enqueue(index + 1)
                if (y > 0) enqueue(index - columns)
                if (y + 1 < rows) enqueue(index + columns)
            }
            if (left == 0 || right == columns || top == 0 || bottom == rows) continue
            if (right - left < columns * MIN_WIDTH || bottom - top < rows * MIN_HEIGHT) continue
            components += PixelBounds(
                viewport.left + left * stride, viewport.top + top * stride,
                viewport.left + right * stride, viewport.top + bottom * stride
            )
        }
        return components.sortedByDescending { it.area }.take(MAX_COMPONENTS).mapNotNull { bounds ->
            // The sample grid seeds the search. Final edges are measured at full resolution.
            val inset = stride * 2
            val window = PixelBounds(
                maxOf(viewport.left, bounds.left - inset), maxOf(viewport.top, bounds.top - inset),
                minOf(viewport.right, bounds.right + inset), minOf(viewport.bottom, bounds.bottom + inset)
            )
            if (bounds.width <= 2 * inset || bounds.height <= 2 * inset) return@mapNotNull null
            val interior = PixelBounds(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset)
            VisualSurfaceBoundaryDetector.detect(pixels, width, height, interior, window)?.takeIf {
                // The larger viewport must also prove closure and exclude clipped edges.
                FullSurfaceClosurePolicy.classify(pixels, width, height, it.bounds, viewport) ==
                    FullSurfaceClosure.FULL_SURFACE &&
                    it.bounds.top > viewport.top + inset && it.bounds.bottom < viewport.bottom - inset
            }
        }
    }

    private fun colorBin(color: Int) =
        ((color shr 20 and 15) shl 8) or ((color shr 12 and 15) shl 4) or (color shr 4 and 15)

    internal const val ANALYSIS_EDGE = 800
    private const val BACKGROUND_DISTANCE = 54
    internal const val MIN_WIDTH = 0.15
    internal const val MIN_HEIGHT = 0.04
    internal const val MAX_COMPONENTS = 16
}
