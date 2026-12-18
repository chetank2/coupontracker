package com.example.coupontracker.extraction.candidate

/** Pixel-only classification of whether four measured lines close an owned surface. */
enum class FullSurfaceClosure {
    FULL_SURFACE,
    RECTANGLE_ONLY,
    UNSUPPORTED
}

/**
 * Rejects internal dividers that happen to form a rectangle while the enclosing
 * surface rails continue through one of the alleged closing sides.
 *
 * This policy consumes pixels and bounds only. It never interprets OCR text,
 * coupon roles, or merchant identity, and it never creates or expands bounds.
 */
object FullSurfaceClosurePolicy {
    fun classify(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: PixelBounds,
        searchWindow: PixelBounds = PixelBounds(0, 0, width, height),
        requireConnectedEnds: Boolean = false
    ): FullSurfaceClosure {
        if (width < MIN_IMAGE_EDGE || height < MIN_IMAGE_EDGE || pixels.size != width * height) {
            return FullSurfaceClosure.UNSUPPORTED
        }
        if (!insideSafePixels(bounds, width, height) || !searchWindow.contains(bounds)) {
            return FullSurfaceClosure.UNSUPPORTED
        }
        val probe = maxOf(MIN_PROBE_PX, minOf(bounds.width, bounds.height) / PROBE_DIVISOR)
        val leftReference = verticalRailStrength(
            pixels, width, bounds.left, bounds.top + probe, bounds.bottom - probe
        )
        val rightReference = verticalRailStrength(
            pixels, width, bounds.right, bounds.top + probe, bounds.bottom - probe
        )
        val topReference = horizontalRailStrength(
            pixels,
            width,
            height,
            bounds.top,
            bounds.left + probe,
            bounds.right - probe
        )
        val bottomReference = horizontalRailStrength(
            pixels,
            width,
            height,
            bounds.bottom,
            bounds.left + probe,
            bounds.right - probe
        )
        val hasDistributedSideSupport =
            hasDistributedVerticalSide(pixels, width, bounds.left, bounds.top, bounds.bottom) &&
                hasDistributedVerticalSide(pixels, width, bounds.right, bounds.top, bounds.bottom) &&
                hasDistributedHorizontalSide(
                    pixels, width, height, bounds.top, bounds.left, bounds.right
                ) &&
                hasDistributedHorizontalSide(
                    pixels, width, height, bounds.bottom, bounds.left, bounds.right
                )
        val topContinues = verticalRailsContinue(
            pixels,
            width,
            bounds.left,
            bounds.right,
            maxOf(searchWindow.top, bounds.top - probe),
            bounds.top - EDGE_RADIUS_PX,
            leftReference,
            rightReference
        )
        val bottomContinues = verticalRailsContinue(
            pixels,
            width,
            bounds.left,
            bounds.right,
            bounds.bottom + EDGE_RADIUS_PX,
            minOf(searchWindow.bottom, bounds.bottom + probe),
            leftReference,
            rightReference
        )
        val leftContinues = horizontalRailsContinue(
            pixels,
            width,
            height,
            bounds.top,
            bounds.bottom,
            maxOf(searchWindow.left, bounds.left - probe),
            bounds.left - EDGE_RADIUS_PX,
            topReference,
            bottomReference
        )
        val rightContinues = horizontalRailsContinue(
            pixels,
            width,
            height,
            bounds.top,
            bounds.bottom,
            bounds.right + EDGE_RADIUS_PX,
            minOf(searchWindow.right, bounds.right + probe),
            topReference,
            bottomReference
        )
        if (requireConnectedEnds) {
            // A short continuation can disappear in the average over a long probe.
            // Only inspect a complete local window, including the edge kernel.
            val reach = EDGE_RADIUS_PX + MIN_PROBE_PX
            if (bounds.top - reach < maxOf(searchWindow.top, 0) ||
                bounds.bottom + reach > minOf(searchWindow.bottom, height) ||
                bounds.left - reach < maxOf(searchWindow.left, 0) ||
                bounds.right + reach > minOf(searchWindow.right, width)
            ) return FullSurfaceClosure.UNSUPPORTED

            fun verticalPair(from: Int) = verticalRailsContinue(
                pixels, width, bounds.left, bounds.right, from, from + MIN_PROBE_PX,
                leftReference, rightReference
            )
            fun horizontalPair(from: Int) = horizontalRailsContinue(
                pixels, width, height, bounds.top, bounds.bottom, from, from + MIN_PROBE_PX,
                topReference, bottomReference
            )
            if (verticalPair(bounds.top - reach) || verticalPair(bounds.bottom + EDGE_RADIUS_PX) ||
                horizontalPair(bounds.left - reach) || horizontalPair(bounds.right + EDGE_RADIUS_PX)
            ) return FullSurfaceClosure.RECTANGLE_ONLY

            // A control inset or a peer across a gutter may pass the broad side test.
            // At each end require direct contrast, even when the fill is a gradient.
            fun supportedEnds(start: Int, end: Int, strength: (Int) -> Double): Boolean {
                val supported: (Int) -> Boolean = { strength(it) >= MIN_EDGE_SCORE }
                return supportedRatio(
                    start + EDGE_RADIUS_PX, start + probe, MIN_CONTINUATION_SUPPORTED_RATIO, supported
                ) && supportedRatio(
                    end - probe, end - EDGE_RADIUS_PX, MIN_CONTINUATION_SUPPORTED_RATIO, supported
                )
            }
            fun verticalEnds(x: Int) = supportedEnds(bounds.top, bounds.bottom) { y ->
                verticalEdgeStrengthInBand(pixels, width, x, y)
            }
            fun horizontalEnds(y: Int) = supportedEnds(bounds.left, bounds.right) { x ->
                horizontalEdgeStrengthInBand(pixels, width, height, x, y)
            }
            if (!verticalEnds(bounds.left) || !verticalEnds(bounds.right) ||
                !horizontalEnds(bounds.top) || !horizontalEnds(bounds.bottom)
            ) return FullSurfaceClosure.UNSUPPORTED
        }
        return if (topContinues || bottomContinues || leftContinues || rightContinues) {
            FullSurfaceClosure.RECTANGLE_ONLY
        } else if (hasDistributedSideSupport) {
            FullSurfaceClosure.FULL_SURFACE
        } else {
            FullSurfaceClosure.UNSUPPORTED
        }
    }

    internal fun hasDistributedVerticalSide(
        pixels: IntArray,
        width: Int,
        x: Int,
        start: Int,
        endExclusive: Int
    ): Boolean = hasDistributedSupport(start, endExclusive) { y ->
        verticalEdgeStrengthInBand(pixels, width, x, y)
    }

    internal fun hasDistributedHorizontalSide(
        pixels: IntArray,
        width: Int,
        height: Int,
        y: Int,
        start: Int,
        endExclusive: Int
    ): Boolean = hasDistributedSupport(start, endExclusive) { x ->
        horizontalEdgeStrengthInBand(pixels, width, height, x, y)
    }

    private fun hasDistributedSupport(
        start: Int,
        endExclusive: Int,
        strength: (Int) -> Double
    ): Boolean {
        val length = endExclusive - start
        if (length < MIN_DISTRIBUTED_SIDE_LENGTH) return false
        val cornerInset = maxOf(MIN_CORNER_INSET_PX, length / CORNER_INSET_DIVISOR)
            .coerceAtMost((length - MIN_SHOULDER_LENGTH_PX * 2) / 2)
        val supportedStart = start + cornerInset
        val supportedEnd = endExclusive - cornerInset
        val shoulderLength = maxOf(
            MIN_SHOULDER_LENGTH_PX,
            (supportedEnd - supportedStart) / SHOULDER_DIVISOR
        ).coerceAtMost((supportedEnd - supportedStart) / 2)
        if (shoulderLength < MIN_SHOULDER_LENGTH_PX) return false
        val supported: (Int) -> Boolean = { position -> strength(position) >= MIN_EDGE_SCORE }
        return supportedRatio(
            start, endExclusive, MIN_OVERALL_SUPPORTED_RATIO, supported
        ) && supportedRatio(
            supportedStart,
            supportedStart + shoulderLength,
            MIN_SHOULDER_SUPPORTED_RATIO,
            supported
        ) && supportedRatio(
            supportedEnd - shoulderLength,
            supportedEnd,
            MIN_SHOULDER_SUPPORTED_RATIO,
            supported
        )
    }

    private fun verticalRailsContinue(
        pixels: IntArray,
        width: Int,
        left: Int,
        right: Int,
        start: Int,
        endExclusive: Int,
        leftReference: Double,
        rightReference: Double
    ): Boolean = endExclusive - start >= MIN_PROBE_PX &&
        verticalRailSupported(pixels, width, left, start, endExclusive, leftReference) &&
        verticalRailSupported(pixels, width, right, start, endExclusive, rightReference)

    private fun verticalRailSupported(
        pixels: IntArray,
        width: Int,
        x: Int,
        start: Int,
        endExclusive: Int,
        referenceStrength: Double
    ): Boolean = supportedRatio(
        start,
        endExclusive,
        MIN_CONTINUATION_SUPPORTED_RATIO
    ) { y ->
        verticalEdgeStrengthInBand(pixels, width, x, y) >=
            maxOf(MIN_EDGE_SCORE, referenceStrength * MIN_REFERENCE_STRENGTH_RATIO)
    }

    private fun verticalRailStrength(
        pixels: IntArray,
        width: Int,
        x: Int,
        start: Int,
        endExclusive: Int
    ): Double {
        if (endExclusive <= start) return MIN_EDGE_SCORE
        val step = ((endExclusive - start) / MAX_SAMPLES).coerceAtLeast(1)
        val strengths = (start until endExclusive step step).map { y ->
            verticalEdgeStrengthInBand(pixels, width, x, y)
        }.sorted()
        return strengths.getOrElse(strengths.size / 2) { MIN_EDGE_SCORE }
    }

    private fun horizontalRailsContinue(
        pixels: IntArray,
        width: Int,
        height: Int,
        top: Int,
        bottom: Int,
        start: Int,
        endExclusive: Int,
        topReference: Double,
        bottomReference: Double
    ): Boolean = endExclusive - start >= MIN_PROBE_PX &&
        horizontalRailSupported(
            pixels, width, height, top, start, endExclusive, topReference
        ) &&
        horizontalRailSupported(
            pixels, width, height, bottom, start, endExclusive, bottomReference
        )

    private fun horizontalRailSupported(
        pixels: IntArray,
        width: Int,
        height: Int,
        y: Int,
        start: Int,
        endExclusive: Int,
        referenceStrength: Double
    ): Boolean = supportedRatio(
        start,
        endExclusive,
        MIN_CONTINUATION_SUPPORTED_RATIO
    ) { x ->
        horizontalEdgeStrengthInBand(pixels, width, height, x, y) >=
            maxOf(MIN_EDGE_SCORE, referenceStrength * MIN_REFERENCE_STRENGTH_RATIO)
    }

    private fun horizontalRailStrength(
        pixels: IntArray,
        width: Int,
        height: Int,
        y: Int,
        start: Int,
        endExclusive: Int
    ): Double {
        if (endExclusive <= start) return MIN_EDGE_SCORE
        val step = ((endExclusive - start) / MAX_SAMPLES).coerceAtLeast(1)
        val strengths = (start until endExclusive step step).map { x ->
            horizontalEdgeStrengthInBand(pixels, width, height, x, y)
        }.sorted()
        return strengths.getOrElse(strengths.size / 2) { MIN_EDGE_SCORE }
    }

    /** A one-pixel band tolerates rasterization drift without widening the probe area. */
    private fun verticalEdgeStrengthInBand(
        pixels: IntArray,
        width: Int,
        x: Int,
        y: Int
    ): Double = (-RAIL_DRIFT_PX..RAIL_DRIFT_PX).maxOf { drift ->
        val sampleX = x + drift
        if (sampleX - EDGE_RADIUS_PX < 0 || sampleX + EDGE_RADIUS_PX >= width) {
            0.0
        } else {
            colorDistance(
                pixels[y * width + sampleX - EDGE_RADIUS_PX],
                pixels[y * width + sampleX + EDGE_RADIUS_PX]
            )
        }
    }

    private fun horizontalEdgeStrengthInBand(
        pixels: IntArray,
        width: Int,
        height: Int,
        x: Int,
        y: Int
    ): Double = (-RAIL_DRIFT_PX..RAIL_DRIFT_PX).maxOf { drift ->
        val sampleY = y + drift
        if (sampleY - EDGE_RADIUS_PX < 0 || sampleY + EDGE_RADIUS_PX >= height) {
            0.0
        } else {
            colorDistance(
                pixels[(sampleY - EDGE_RADIUS_PX) * width + x],
                pixels[(sampleY + EDGE_RADIUS_PX) * width + x]
            )
        }
    }

    private inline fun supportedRatio(
        start: Int,
        endExclusive: Int,
        minimumRatio: Double,
        supported: (Int) -> Boolean
    ): Boolean {
        if (endExclusive <= start) return false
        val step = ((endExclusive - start) / MAX_SAMPLES).coerceAtLeast(1)
        var total = 0
        var accepted = 0
        for (position in start until endExclusive step step) {
            total++
            if (supported(position)) accepted++
        }
        return total >= MIN_SAMPLES && accepted.toDouble() / total >= minimumRatio
    }

    private fun insideSafePixels(bounds: PixelBounds, width: Int, height: Int): Boolean =
        bounds.left >= EDGE_RADIUS_PX && bounds.top >= EDGE_RADIUS_PX &&
            bounds.right < width - EDGE_RADIUS_PX &&
            bounds.bottom < height - EDGE_RADIUS_PX

    private fun colorDistance(first: Int, second: Int): Double {
        val red = kotlin.math.abs(((first shr 16) and 0xff) - ((second shr 16) and 0xff))
        val green = kotlin.math.abs(((first shr 8) and 0xff) - ((second shr 8) and 0xff))
        val blue = kotlin.math.abs((first and 0xff) - (second and 0xff))
        return (red + green + blue) / 3.0
    }

    private const val EDGE_RADIUS_PX = 2
    private const val RAIL_DRIFT_PX = 1
    private const val MIN_IMAGE_EDGE = 8
    private const val MIN_EDGE_SCORE = 12.0
    private const val MIN_REFERENCE_STRENGTH_RATIO = 0.35
    private const val MIN_PROBE_PX = 6
    private const val PROBE_DIVISOR = 12
    private const val MIN_SAMPLES = 4
    private const val MAX_SAMPLES = 48
    private const val MIN_CONTINUATION_SUPPORTED_RATIO = 0.65
    private const val MIN_DISTRIBUTED_SIDE_LENGTH = 16
    private const val MIN_CORNER_INSET_PX = 4
    private const val CORNER_INSET_DIVISOR = 12
    private const val MIN_SHOULDER_LENGTH_PX = 4
    private const val SHOULDER_DIVISOR = 4
    private const val MIN_OVERALL_SUPPORTED_RATIO = 0.35
    private const val MIN_SHOULDER_SUPPORTED_RATIO = 0.30
}
