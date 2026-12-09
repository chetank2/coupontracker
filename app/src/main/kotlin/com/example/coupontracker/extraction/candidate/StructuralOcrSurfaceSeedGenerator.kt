package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.ml.BoundedOcrSpatialSegmenter
import com.example.coupontracker.ocr.OcrTextSpan
import kotlin.math.abs

/**
 * Builds bounded pixel-search seeds from repeated OCR geometry. Text content
 * never participates. A seed is a search envelope only; pixels still have to
 * measure every candidate boundary.
 */
object StructuralOcrSurfaceSeedGenerator {
    fun generate(
        spans: List<OcrTextSpan>,
        sourceWidth: Int,
        sourceHeight: Int,
        evidenceId: (Int) -> String
    ): List<SurfaceSearchSeed> {
        if (sourceWidth <= 0 || sourceHeight <= 0 || spans.isEmpty()) return emptyList()
        val components = BoundedOcrSpatialSegmenter().rawComponents(
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            spans = spans.mapIndexed { index, span ->
                BoundedOcrSpatialSegmenter.Span(
                    index = index,
                    text = span.text,
                    left = span.boundingBox.left,
                    top = span.boundingBox.top,
                    right = span.boundingBox.right,
                    bottom = span.boundingBox.bottom
                )
            }
        )
        if (components.isEmpty()) return emptyList()

        val baseCandidates = components.filter { it.spanIndexes.size >= MIN_BASE_SPANS }
        val bases = baseCandidates.filter { base ->
            baseCandidates.any { peer -> peer !== base && areRepeatedPeers(base, peer, sourceWidth, sourceHeight) }
        }
        if (bases.isEmpty()) return emptyList()

        val continuationsByBase = mutableMapOf<BoundedOcrSpatialSegmenter.Segment, MutableList<BoundedOcrSpatialSegmenter.Segment>>()
        components.filterNot(bases::contains).forEach { fragment ->
            val possibleOwners = bases.filter { base -> isPossiblyAligned(fragment, base, sourceHeight) }
            if (possibleOwners.size == 1 && isContinuationOf(fragment, possibleOwners.single(), sourceHeight)) {
                continuationsByBase.getOrPut(possibleOwners.single()) { mutableListOf() } += fragment
            }
        }

        val medianSpanHeight = spans.map { it.boundingBox.height() }
            .filter { it > 0 }
            .sorted()
            .let { heights -> heights.getOrNull(heights.size / 2) ?: 1 }
        val paddingX = maxOf(sourceWidth / 50, medianSpanHeight * 2)
        val paddingY = maxOf(sourceHeight / 100, medianSpanHeight * 2)
        return bases.map { base ->
            val members = listOf(base) + continuationsByBase[base].orEmpty()
            val requiredEnvelope = PixelBounds(
                left = members.minOf { it.left },
                top = members.minOf { it.top },
                right = members.maxOf { it.right },
                bottom = members.maxOf { it.bottom }
            )
            val bounds = PixelBounds(
                left = (requiredEnvelope.left - paddingX).coerceAtLeast(0),
                top = (requiredEnvelope.top - paddingY).coerceAtLeast(0),
                right = (requiredEnvelope.right + paddingX).coerceAtMost(sourceWidth),
                bottom = (requiredEnvelope.bottom + paddingY).coerceAtMost(sourceHeight)
            )
            SurfaceSearchSeed(
                bounds = bounds,
                ocrSpanIds = members.flatMapTo(linkedSetOf()) { component ->
                    component.spanIndexes.map(evidenceId)
                },
                requiredEnvelope = requiredEnvelope
            )
        }.distinctBy { it.bounds }.sortedWith(
            compareBy<SurfaceSearchSeed> { it.bounds.top }.thenBy { it.bounds.left }
        )
    }

    private fun areRepeatedPeers(
        first: BoundedOcrSpatialSegmenter.Segment,
        second: BoundedOcrSpatialSegmenter.Segment,
        sourceWidth: Int,
        sourceHeight: Int
    ): Boolean {
        val widthRatio = minOf(first.width, second.width).toDouble() / maxOf(first.width, second.width)
        val heightRatio = minOf(first.height, second.height).toDouble() / maxOf(first.height, second.height)
        if (widthRatio < MIN_PEER_WIDTH_RATIO || heightRatio < MIN_PEER_HEIGHT_RATIO) return false
        val maximumWidth = maxOf(first.width, second.width)
        val maximumHeight = maxOf(first.height, second.height)
        val rowPeers = abs(first.centerY() - second.centerY()) <= maximumHeight * MAX_ROW_CENTER_DELTA_RATIO &&
            horizontalGap(first, second) <= sourceWidth * MAX_ROW_GAP_RATIO
        val columnPeers = abs(first.centerX() - second.centerX()) <= maximumWidth * MAX_COLUMN_CENTER_DELTA_RATIO &&
            verticalGap(first, second) <= maxOf(sourceHeight * MAX_COLUMN_GAP_RATIO, maximumHeight * 3.0)
        return rowPeers || columnPeers
    }

    private fun isContinuationOf(
        fragment: BoundedOcrSpatialSegmenter.Segment,
        base: BoundedOcrSpatialSegmenter.Segment,
        sourceHeight: Int
    ): Boolean {
        val gap = fragment.top - base.bottom
        if (gap !in 0..maxOf((sourceHeight * MAX_CONTINUATION_GAP_RATIO).toInt(), base.height)) return false
        if (fragment.width > base.width * MAX_CONTINUATION_WIDTH_RATIO) return false
        val overlap = maxOf(0, minOf(fragment.right, base.right) - maxOf(fragment.left, base.left))
        if (overlap.toDouble() / fragment.width < MIN_CONTINUATION_OVERLAP_RATIO) return false
        return abs(fragment.centerX() - base.centerX()) <= base.width * MAX_CONTINUATION_CENTER_DELTA_RATIO
    }

    /**
     * Uses a deliberately wider alignment envelope only to detect competing
     * owners. Actual attachment still has to pass [isContinuationOf].
     */
    private fun isPossiblyAligned(
        fragment: BoundedOcrSpatialSegmenter.Segment,
        base: BoundedOcrSpatialSegmenter.Segment,
        sourceHeight: Int
    ): Boolean {
        val gap = fragment.top - base.bottom
        if (gap !in 0..maxOf((sourceHeight * MAX_CONTINUATION_GAP_RATIO).toInt(), base.height)) return false
        if (fragment.width > base.width * MAX_CONTINUATION_WIDTH_RATIO) return false
        val overlap = maxOf(0, minOf(fragment.right, base.right) - maxOf(fragment.left, base.left))
        return overlap.toDouble() / fragment.width >= MIN_POSSIBLE_OVERLAP_RATIO &&
            abs(fragment.centerX() - base.centerX()) <= base.width * MAX_POSSIBLE_CENTER_DELTA_RATIO
    }

    private fun BoundedOcrSpatialSegmenter.Segment.centerX() = (left + right) / 2
    private fun BoundedOcrSpatialSegmenter.Segment.centerY() = (top + bottom) / 2
    private val BoundedOcrSpatialSegmenter.Segment.width get() = right - left
    private val BoundedOcrSpatialSegmenter.Segment.height get() = bottom - top

    private fun horizontalGap(
        first: BoundedOcrSpatialSegmenter.Segment,
        second: BoundedOcrSpatialSegmenter.Segment
    ) = maxOf(0, maxOf(first.left, second.left) - minOf(first.right, second.right))

    private fun verticalGap(
        first: BoundedOcrSpatialSegmenter.Segment,
        second: BoundedOcrSpatialSegmenter.Segment
    ) = maxOf(0, maxOf(first.top, second.top) - minOf(first.bottom, second.bottom))

    private const val MIN_BASE_SPANS = 3
    private const val MIN_PEER_WIDTH_RATIO = 0.55
    private const val MIN_PEER_HEIGHT_RATIO = 0.45
    private const val MAX_ROW_CENTER_DELTA_RATIO = 0.65
    private const val MAX_ROW_GAP_RATIO = 0.30
    private const val MAX_COLUMN_CENTER_DELTA_RATIO = 0.35
    private const val MAX_COLUMN_GAP_RATIO = 0.34
    private const val MAX_CONTINUATION_GAP_RATIO = 0.11
    private const val MAX_CONTINUATION_WIDTH_RATIO = 1.10
    private const val MIN_CONTINUATION_OVERLAP_RATIO = 0.65
    private const val MAX_CONTINUATION_CENTER_DELTA_RATIO = 0.30
    private const val MIN_POSSIBLE_OVERLAP_RATIO = 0.25
    private const val MAX_POSSIBLE_CENTER_DELTA_RATIO = 0.70
}
