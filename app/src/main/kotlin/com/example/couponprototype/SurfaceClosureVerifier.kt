package com.example.couponprototype

import android.graphics.Rect
import kotlin.math.abs

/** Largest adjacent-pixel max-channel difference treated as one continuous surface. */
internal const val SURFACE_COLOR_TOLERANCE = 2

/** Largest max-channel difference treated as the same surrounding surface. */
internal const val SURROUND_COLOR_TOLERANCE = 4

internal data class SurfaceClosureVerdict(
    val admission: FieldAdmission,
    val basis: AdmissionBasis,
    val closure: SurfaceClosureEvidence?
)

/**
 * Decides field admission from final proposal geometry and source pixels alone.
 *
 * A proposal is trusted only when it is not an inner fragment of a peer (C3), every side
 * has a measured colour step near it for most samples (C1), and the ring just outside every
 * side mostly matches one common surround colour (C2). The first failing check, in that
 * order and side order top, bottom, left, right, becomes the downgrade basis.
 *
 * Revision 63: when only C2 fails, a centred foreground surface ([verify]'s `foreground`
 * predicate, the detector's unchanged `isForeground`) whose every side is bright inside and dim
 * outside at the w/12, h/12 inset ([dimmedSurround]) is trusted with basis
 * [AdmissionBasis.FOREGROUND_DIMMED_SURROUND]. A pop-up over a busy dimmed screen has its own four
 * measured edges but no single surround colour. C3 and C1 are never bypassed.
 */
internal class SurfaceClosureVerifier(
    private val imageWidth: Int,
    private val imageHeight: Int,
    private val stride: Int,
    private val pixel: (Int, Int) -> Int
) {
    init {
        require(imageWidth > 0 && imageHeight > 0 && stride > 0)
    }

    val radius: Int = RADIUS_STRIDES * stride

    fun verify(bounds: Rect, peers: List<Rect>, foreground: (Rect) -> Boolean = { false }): SurfaceClosureVerdict {
        if (peers.any { isInnerFragment(bounds, it, radius) }) return downgrade(AdmissionBasis.INNER_FRAGMENT)
        val spans = Side.entries.associateWith { measuredSpan(bounds, it) }
        Side.entries.firstOrNull { spans[it] == null }?.let { return downgrade(it.edgeBasis) }
        val evidence = SurfaceClosureEvidence(
            left = requireNotNull(spans[Side.LEFT]),
            right = requireNotNull(spans[Side.RIGHT]),
            top = requireNotNull(spans[Side.TOP]),
            bottom = requireNotNull(spans[Side.BOTTOM])
        )
        val surround = surroundColor(bounds)
        Side.entries.firstOrNull { !surroundConsistent(bounds, it, surround) }?.let { failed ->
            if (foreground(bounds) && Side.entries.all { dimmedSurround(bounds, it) }) {
                return SurfaceClosureVerdict(FieldAdmission.TRUSTED, AdmissionBasis.FOREGROUND_DIMMED_SURROUND, evidence)
            }
            return downgrade(failed.surroundBasis)
        }
        return SurfaceClosureVerdict(FieldAdmission.TRUSTED, AdmissionBasis.SURFACE_CLOSURE_VERIFIED, evidence)
    }

    /**
     * True when, for more than half of the stride-spaced samples along [side], the pixel at the
     * foreground inset inside the side is brighter than [CouponRegionDetector.FOREGROUND_INSIDE_MIN_LUMINANCE]
     * and the pixel at the same inset outside it is darker than
     * [CouponRegionDetector.FOREGROUND_OUTSIDE_MAX_LUMINANCE]. The inset is width /
     * [CouponRegionDetector.FOREGROUND_INSET_DIVISOR] across a vertical side and height / divisor across a
     * horizontal one, the same inset and thresholds as the detector's `isForeground`. Samples
     * outside the image never count as dim.
     */
    private fun dimmedSurround(bounds: Rect, side: Side): Boolean {
        val dx = maxOf(1, bounds.width() / CouponRegionDetector.FOREGROUND_INSET_DIVISOR)
        val dy = maxOf(1, bounds.height() / CouponRegionDetector.FOREGROUND_INSET_DIVISOR)
        val samples = positions(bounds, side)
        var bright = 0
        var dim = 0
        for (along in samples) {
            val (inside, outside) = when (side) {
                Side.TOP -> (along to bounds.top + dy) to (along to bounds.top - dy)
                Side.BOTTOM -> (along to bounds.bottom - 1 - dy) to (along to bounds.bottom - 1 + dy)
                Side.LEFT -> (bounds.left + dx to along) to (bounds.left - dx to along)
                Side.RIGHT -> (bounds.right - 1 - dx to along) to (bounds.right - 1 + dx to along)
            }
            luminance(inside.first, inside.second)?.let { if (it > CouponRegionDetector.FOREGROUND_INSIDE_MIN_LUMINANCE) bright++ }
            luminance(outside.first, outside.second)?.let { if (it < CouponRegionDetector.FOREGROUND_OUTSIDE_MAX_LUMINANCE) dim++ }
        }
        return bright * 2 > samples.count() && dim * 2 > samples.count()
    }

    private fun luminance(x: Int, y: Int): Int? {
        if (x !in 0 until imageWidth || y !in 0 until imageHeight) return null
        return luminanceOf(pixel(x, y))
    }

    private fun downgrade(basis: AdmissionBasis) = SurfaceClosureVerdict(FieldAdmission.MEASURE_ONLY, basis, null)

    /** Positions along a side, at stride spacing, covering the side's full extent. */
    private fun positions(bounds: Rect, side: Side): IntProgression =
        if (side.horizontal) bounds.left until bounds.right step stride
        else bounds.top until bounds.bottom step stride

    private fun measuredSpan(bounds: Rect, side: Side): Rect? {
        val samples = positions(bounds, side)
        val supported = samples.filter { strongestStep(bounds, side, it) > SURFACE_COLOR_TOLERANCE }
        if (supported.isEmpty() || supported.size * 2 <= samples.count()) return null
        val first = supported.first()
        val last = supported.last() + 1
        return when (side) {
            Side.TOP -> Rect(first, bounds.top, last, bounds.top + 1)
            Side.BOTTOM -> Rect(first, bounds.bottom - 1, last, bounds.bottom)
            Side.LEFT -> Rect(bounds.left, first, bounds.left + 1, last)
            Side.RIGHT -> Rect(bounds.right - 1, first, bounds.right, last)
        }
    }

    /** Largest step between neighbouring pixels across any boundary within [radius] of the side. */
    private fun strongestStep(bounds: Rect, side: Side, along: Int): Int {
        val boundary = when (side) {
            Side.TOP -> bounds.top
            Side.BOTTOM -> bounds.bottom
            Side.LEFT -> bounds.left
            Side.RIGHT -> bounds.right
        }
        val limit = if (side.horizontal) imageHeight else imageWidth
        var strongest = -1
        for (across in boundary - radius..boundary + radius) {
            if (across - 1 < 0 || across >= limit) continue
            val step = if (side.horizontal) {
                colorDistance(pixel(along, across - 1), pixel(along, across))
            } else {
                colorDistance(pixel(across - 1, along), pixel(across, along))
            }
            strongest = maxOf(strongest, step)
        }
        return strongest
    }

    /** Ring sample [radius] pixels outside a side, or null when it falls outside the image. */
    private fun ringSample(bounds: Rect, side: Side, along: Int): Int? {
        val (x, y) = when (side) {
            Side.TOP -> along to bounds.top - radius
            Side.BOTTOM -> along to bounds.bottom - 1 + radius
            Side.LEFT -> bounds.left - radius to along
            Side.RIGHT -> bounds.right - 1 + radius to along
        }
        if (x !in 0 until imageWidth || y !in 0 until imageHeight) return null
        return pixel(x, y)
    }

    private fun surroundColor(bounds: Rect): Int? {
        val ring = Side.entries.flatMap { side ->
            positions(bounds, side).mapNotNull { ringSample(bounds, side, it) }
        }
        if (ring.isEmpty()) return null
        fun median(shift: Int): Int = ring.map { (it shr shift) and CHANNEL }.sorted()[ring.size / 2]
        return (median(RED_SHIFT) shl RED_SHIFT) or (median(GREEN_SHIFT) shl GREEN_SHIFT) or median(BLUE_SHIFT)
    }

    private fun surroundConsistent(bounds: Rect, side: Side, surround: Int?): Boolean {
        if (surround == null) return false
        val samples = positions(bounds, side)
        val consistent = samples.count { along ->
            ringSample(bounds, side, along)?.let { colorDistance(it, surround) <= SURROUND_COLOR_TOLERANCE } == true
        }
        return consistent * 2 > samples.count()
    }

    private enum class Side(
        val horizontal: Boolean,
        val edgeBasis: AdmissionBasis,
        val surroundBasis: AdmissionBasis
    ) {
        TOP(true, AdmissionBasis.EDGE_UNMEASURED_TOP, AdmissionBasis.SURROUND_INCONSISTENT_TOP),
        BOTTOM(true, AdmissionBasis.EDGE_UNMEASURED_BOTTOM, AdmissionBasis.SURROUND_INCONSISTENT_BOTTOM),
        LEFT(false, AdmissionBasis.EDGE_UNMEASURED_LEFT, AdmissionBasis.SURROUND_INCONSISTENT_LEFT),
        RIGHT(false, AdmissionBasis.EDGE_UNMEASURED_RIGHT, AdmissionBasis.SURROUND_INCONSISTENT_RIGHT)
    }

    companion object {
        private const val RADIUS_STRIDES = 3

        /** (3R + 6G + B) / 10, as in the detector's `isForeground`. */
        fun luminanceOf(color: Int): Int =
            (((color shr RED_SHIFT) and CHANNEL) * 3 + ((color shr GREEN_SHIFT) and CHANNEL) * 6 +
                (color and CHANNEL)) / 10
        private const val CHANNEL = 0xFF
        private const val RED_SHIFT = 16
        private const val GREEN_SHIFT = 8
        private const val BLUE_SHIFT = 0

        /**
         * True when [container] strictly contains [proposal] and extends more than [margin]
         * beyond it on at least one side. An outline within [margin] of an interior is not a
         * fragment relationship.
         */
        fun isInnerFragment(proposal: Rect, container: Rect, margin: Int): Boolean {
            val contains = container.left <= proposal.left && container.top <= proposal.top &&
                container.right >= proposal.right && container.bottom >= proposal.bottom
            val identical = container.left == proposal.left && container.top == proposal.top &&
                container.right == proposal.right && container.bottom == proposal.bottom
            if (!contains || identical) return false
            return proposal.left - container.left > margin || proposal.top - container.top > margin ||
                container.right - proposal.right > margin || container.bottom - proposal.bottom > margin
        }

        fun colorDistance(first: Int, second: Int): Int = maxOf(
            abs(((first shr RED_SHIFT) and CHANNEL) - ((second shr RED_SHIFT) and CHANNEL)),
            abs(((first shr GREEN_SHIFT) and CHANNEL) - ((second shr GREEN_SHIFT) and CHANNEL)),
            abs((first and CHANNEL) - (second and CHANNEL))
        )
    }
}
