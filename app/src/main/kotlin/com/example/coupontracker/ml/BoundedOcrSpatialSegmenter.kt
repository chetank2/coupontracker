package com.example.coupontracker.ml

import kotlin.math.max
import kotlin.math.min

/**
 * Produces spatial coupon hints from OCR boxes without inventing coordinates
 * from OCR line order. These are proposals only; they never establish field
 * ownership or authorize persistence.
 */
class BoundedOcrSpatialSegmenter {
    data class Span(
        val index: Int,
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    data class Segment(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val spanIndexes: Set<Int>
    )

    fun segment(sourceWidth: Int, sourceHeight: Int, spans: List<Span>): List<Segment> {
        val clustered = cluster(sourceWidth, sourceHeight, spans) ?: return emptyList()
        val paddingX = max(sourceWidth / 50, clustered.medianHeight * 2)
        val paddingY = max(sourceHeight / 100, clustered.medianHeight * 2)
        return clustered.components.mapNotNull { component ->
            if (!isCouponLike(component)) return@mapNotNull null
            component.toSegment(sourceWidth, sourceHeight, paddingX, paddingY)
        }.sortedWith(compareBy<Segment> { it.top }.thenBy { it.left })
    }

    /**
     * Returns geometry-only OCR components without coupon-word filtering or
     * padding. These bounds may seed pixel inspection; they are never coupon
     * geometry or ownership proof.
     */
    fun rawComponents(
        sourceWidth: Int,
        sourceHeight: Int,
        spans: List<Span>
    ): List<Segment> {
        val clustered = cluster(sourceWidth, sourceHeight, spans) ?: return emptyList()
        return clustered.components.map { component ->
            component.toSegment(sourceWidth, sourceHeight, paddingX = 0, paddingY = 0)
        }.sortedWith(compareBy<Segment> { it.top }.thenBy { it.left })
    }

    private fun cluster(
        sourceWidth: Int,
        sourceHeight: Int,
        spans: List<Span>
    ): ClusteredComponents? {
        require(sourceWidth > 0 && sourceHeight > 0)
        val valid = spans.filter {
            it.text.isNotBlank() && it.left >= 0 && it.top >= 0 &&
                it.right > it.left && it.bottom > it.top &&
                it.left < sourceWidth && it.top < sourceHeight
        }
        if (valid.isEmpty()) return null

        val medianHeight = valid.map { it.height }.sorted().let { it[it.size / 2] }.coerceAtLeast(1)
        val verticalGapLimit = max(medianHeight * 3, sourceHeight / 40)
        val horizontalGapLimit = max(medianHeight * 2, sourceWidth / 40)
        val parents = IntArray(valid.size) { it }

        fun root(value: Int): Int {
            var current = value
            while (parents[current] != current) {
                parents[current] = parents[parents[current]]
                current = parents[current]
            }
            return current
        }

        fun join(first: Int, second: Int) {
            val firstRoot = root(first)
            val secondRoot = root(second)
            if (firstRoot != secondRoot) parents[secondRoot] = firstRoot
        }

        for (firstIndex in valid.indices) {
            for (secondIndex in firstIndex + 1 until valid.size) {
                val first = valid[firstIndex]
                val second = valid[secondIndex]
                if (first.width >= sourceWidth * WIDE_SPAN_RATIO ||
                    second.width >= sourceWidth * WIDE_SPAN_RATIO
                ) {
                    continue
                }
                val horizontalOverlap = min(first.right, second.right) - max(first.left, second.left)
                val verticalOverlap = min(first.bottom, second.bottom) - max(first.top, second.top)
                val horizontalGap = max(0, max(first.left, second.left) - min(first.right, second.right))
                val verticalGap = max(0, max(first.top, second.top) - min(first.bottom, second.bottom))
                val minimumHorizontalOverlap = max(1, min(first.width, second.width) / 10)
                val verticallyRelated = verticalGap <= verticalGapLimit &&
                    horizontalOverlap >= minimumHorizontalOverlap
                val sameTextRow = verticalOverlap > 0 && horizontalGap <= horizontalGapLimit
                if (verticallyRelated || sameTextRow) join(firstIndex, secondIndex)
            }
        }

        return ClusteredComponents(
            medianHeight = medianHeight,
            components = valid.indices.groupBy(::root).values.map { indexes ->
                indexes.map(valid::get)
            }
        )
    }

    private fun List<Span>.toSegment(
        sourceWidth: Int,
        sourceHeight: Int,
        paddingX: Int,
        paddingY: Int
    ) = Segment(
        left = (minOf { it.left } - paddingX).coerceAtLeast(0),
        top = (minOf { it.top } - paddingY).coerceAtLeast(0),
        right = (maxOf { it.right } + paddingX).coerceAtMost(sourceWidth),
        bottom = (maxOf { it.bottom } + paddingY).coerceAtMost(sourceHeight),
        spanIndexes = mapTo(linkedSetOf()) { it.index }
    )

    private data class ClusteredComponents(
        val medianHeight: Int,
        val components: List<List<Span>>
    )

    private fun isCouponLike(spans: List<Span>): Boolean {
        val text = spans.joinToString(" ") { it.text }.lowercase()
        val signals = COUPON_SIGNALS.count { it.containsMatchIn(text) }
        return spans.size >= 2 && signals >= 1
    }

    private companion object {
        const val WIDE_SPAN_RATIO = 0.82

        val COUPON_SIGNALS = listOf(
            Regex("""\b(?:coupon|offer|deal|discount|redeem|code|promo)\b"""),
            Regex("""\b(?:save|claim|collect|apply|activate|shop|buy|grab|get)\b"""),
            Regex("""\b(?:valid|expire|expiry|minimum order)\b"""),
            Regex("""\bfree\b"""),
            Regex("""(?:\d+\s*%\s*(?:off)?|(?:rs\.?|inr|₹|\$)\s*\d+)""")
        )
    }
}
