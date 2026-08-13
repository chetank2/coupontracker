package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.extraction.layout.CardCompleteness
import com.example.coupontracker.extraction.layout.CouponLayoutDetection
import com.example.coupontracker.ml.HybridCouponDetector
import com.example.coupontracker.ocr.OcrTextSpan

data class ProposalContext(
    val sessionId: String,
    val bitmap: Bitmap,
    val globalOcrSpans: List<OcrTextSpan>,
    val hybridRegions: List<HybridCouponDetector.CouponRegion>,
    val heuristicDetection: CouponLayoutDetection?,
    val ocrOwnershipSeeds: List<SurfaceSearchSeed> = emptyList()
)

data class SurfaceSearchSeed(
    val bounds: PixelBounds,
    val ocrSpanIds: Set<String>
)

internal object SurfaceSearchWindowPolicy {
    fun consolidate(
        seeds: List<SurfaceSearchSeed>,
        sourceHeight: Int
    ): List<SurfaceSearchSeed> {
        if (seeds.size < 4) return seeds
        val medianHeight = seeds.map { it.bounds.height }.sorted()[seeds.size / 2]
        val maxGap = sourceHeight / 12
        val maxFragmentHeight = (medianHeight * 0.8).toInt()
        val maxEnvelopeHeight = (medianHeight * 1.7).toInt()
        val remaining = seeds.sortedBy { it.bounds.top }.toMutableList()
        var changed = true
        while (changed) {
            changed = false
            outer@ for (firstIndex in remaining.indices) {
                for (secondIndex in firstIndex + 1 until remaining.size) {
                    val first = remaining[firstIndex]
                    val second = remaining[secondIndex]
                    val gap = second.bounds.top - first.bounds.bottom
                    val horizontalOverlap = overlapWidth(first.bounds, second.bounds)
                    val horizontalRatio = horizontalOverlap.toDouble() /
                        minOf(first.bounds.width, second.bounds.width)
                    val envelope = PixelBounds(
                        minOf(first.bounds.left, second.bounds.left),
                        first.bounds.top,
                        maxOf(first.bounds.right, second.bounds.right),
                        second.bounds.bottom
                    )
                    val hasPeerColumn = remaining.any { peer ->
                        peer !== first && peer !== second &&
                            overlapWidth(peer.bounds, envelope) == 0 &&
                            overlapHeight(peer.bounds, envelope) > 0
                    }
                    if (gap in 0..maxGap &&
                        first.bounds.height <= maxFragmentHeight &&
                        second.bounds.height <= maxFragmentHeight &&
                        envelope.height <= maxEnvelopeHeight &&
                        horizontalRatio >= 0.55 &&
                        hasPeerColumn
                    ) {
                        remaining[firstIndex] = SurfaceSearchSeed(
                            bounds = envelope,
                            ocrSpanIds = first.ocrSpanIds + second.ocrSpanIds
                        )
                        remaining.removeAt(secondIndex)
                        changed = true
                        break@outer
                    }
                }
            }
        }
        return remaining
    }

    fun window(
        seed: SurfaceSearchSeed,
        peers: List<SurfaceSearchSeed>,
        sourceWidth: Int,
        sourceHeight: Int
    ): PixelBounds {
        val row = connected(seed, peers) { first, second ->
            overlapHeight(first.bounds, second.bounds) > 0
        }
        val column = connected(seed, peers) { first, second ->
            overlapWidth(first.bounds, second.bounds) > 0
        }
        val rowTop = row.minOf { it.bounds.top }
        val rowBottom = row.maxOf { it.bounds.bottom }
        val hasPeerColumn = row.any { peer ->
            peer != seed && overlapWidth(seed.bounds, peer.bounds).toDouble() /
                minOf(seed.bounds.width, peer.bounds.width) < MAX_PEER_COLUMN_OVERLAP
        }
        val columnLeft = column.minOf { it.bounds.left }
        val columnRight = column.maxOf { it.bounds.right }
        val previousRowBottom = peers
            .filter { it !in row && it.bounds.bottom <= rowTop }
            .maxOfOrNull { it.bounds.bottom }
        val nextRowTop = peers
            .filter { it !in row && it.bounds.top >= rowBottom }
            .minOfOrNull { it.bounds.top }
        val previousRowTop = peers
            .filter { it !in row && it.bounds.bottom <= rowTop }
            .maxByOrNull { it.bounds.bottom }
            ?.let { previous ->
                connected(previous, peers) { first, second ->
                    overlapHeight(first.bounds, second.bounds) > 0
                }.minOf { it.bounds.top }
            }
        val followingRowTop = peers
            .filter { it !in row && it.bounds.top >= rowBottom }
            .minByOrNull { it.bounds.top }
            ?.let { following ->
                connected(following, peers) { first, second ->
                    overlapHeight(first.bounds, second.bounds) > 0
                }.minOf { it.bounds.top }
            }
        val previousColumnRight = peers
            .filter { it !in column && it.bounds.right <= columnLeft }
            .maxOfOrNull { it.bounds.right }
        val nextColumnLeft = peers
            .filter { it !in column && it.bounds.left >= columnRight }
            .minOfOrNull { it.bounds.left }
        val provisionalTop = previousRowBottom?.let { (it + rowTop) / 2 } ?: 0
        val provisionalBottom = nextRowTop?.let { (rowBottom + it) / 2 } ?: sourceHeight
        val previousPitch = previousRowTop?.let { rowTop - it }
        val followingPitch = followingRowTop?.let { it - rowTop }
        val boundedTop = if (hasPeerColumn && previousRowBottom == null && followingPitch != null) {
            maxOf(0, provisionalBottom - followingPitch)
        } else {
            provisionalTop
        }
        val boundedBottom = if (hasPeerColumn && nextRowTop == null && previousPitch != null) {
            minOf(sourceHeight, provisionalTop + previousPitch)
        } else {
            provisionalBottom
        }
        return PixelBounds(
            left = previousColumnRight?.let { (it + columnLeft) / 2 } ?: 0,
            top = boundedTop,
            right = nextColumnLeft?.let { (columnRight + it) / 2 } ?: sourceWidth,
            bottom = boundedBottom
        )
    }

    private fun connected(
        seed: SurfaceSearchSeed,
        peers: List<SurfaceSearchSeed>,
        overlaps: (SurfaceSearchSeed, SurfaceSearchSeed) -> Boolean
    ): Set<SurfaceSearchSeed> {
        val result = linkedSetOf(seed)
        var changed = true
        while (changed) {
            changed = false
            peers.forEach { peer ->
                if (peer !in result && result.any { overlaps(it, peer) }) {
                    result += peer
                    changed = true
                }
            }
        }
        return result
    }

    private fun overlapWidth(first: PixelBounds, second: PixelBounds): Int =
        maxOf(0, minOf(first.right, second.right) - maxOf(first.left, second.left))

    private fun overlapHeight(first: PixelBounds, second: PixelBounds): Int =
        maxOf(0, minOf(first.bottom, second.bottom) - maxOf(first.top, second.top))

    private const val MAX_PEER_COLUMN_OVERLAP = 0.20
}

/**
 * Retains viewport-clipped grid/list cells as non-owning exclusion zones.
 * Geometry is extrapolated only from repeated, measured complete surfaces and
 * can never authorize extraction or saving.
 */
internal object PartialSurfaceContinuityPolicy {
    fun infer(
        proposals: List<RegionProposal>,
        sourceHeight: Int
    ): List<RegionProposal> {
        val measured = proposals.filter {
            it.source == RegionProposalSource.VISUAL_SURFACE &&
                it.regionType == CandidateRegionType.CARD &&
                it.completeness == CandidateCompleteness.COMPLETE &&
                it.boundarySupported
        }
        if (measured.size < 4) return emptyList()
        val columns = clusterColumns(measured)
        val repeatedColumns = columns.filter { column ->
            column.map { it.bounds.top }.distinct().size >= 2
        }
        if (repeatedColumns.size < 2) return emptyList()

        val rowTops = repeatedColumns
            .flatMap { column -> column.map { it.bounds.top } }
            .sorted()
            .fold(mutableListOf<Int>()) { rows, top ->
                if (rows.isEmpty() || top - rows.last() > sourceHeight / 40) rows += top
                rows
            }
        if (rowTops.size < 2) return emptyList()
        val pitches = rowTops.zipWithNext { first, second -> second - first }
            .filter { it > sourceHeight / 20 }
        if (pitches.isEmpty()) return emptyList()
        val pitch = pitches.sorted()[pitches.size / 2]
        if (pitches.any { kotlin.math.abs(it - pitch) > pitch * MAX_PITCH_DEVIATION }) {
            return emptyList()
        }

        val firstTop = rowTops.first()
        val previousTop = firstTop - pitch
        var edgeTop = firstTop
        while (edgeTop + pitch <= sourceHeight) edgeTop += pitch
        return buildList {
            if (previousTop < 0 && firstTop > 0) {
                addAll(partialsForColumns(repeatedColumns, 0, firstTop, CandidateCompleteness.PARTIAL_TOP))
            }
            if (edgeTop < sourceHeight && edgeTop + pitch > sourceHeight) {
                addAll(partialsForColumns(repeatedColumns, edgeTop, sourceHeight, CandidateCompleteness.PARTIAL_BOTTOM))
            }
        }
    }

    private fun clusterColumns(proposals: List<RegionProposal>): List<List<RegionProposal>> {
        val columns = mutableListOf<MutableList<RegionProposal>>()
        proposals.sortedBy { it.bounds.left }.forEach { proposal ->
            val column = columns.firstOrNull { existing ->
                val reference = existing.first().bounds
                val overlap = maxOf(
                    0,
                    minOf(reference.right, proposal.bounds.right) -
                        maxOf(reference.left, proposal.bounds.left)
                )
                overlap.toDouble() / minOf(reference.width, proposal.bounds.width) >= MIN_COLUMN_OVERLAP
            }
            if (column == null) columns += mutableListOf(proposal) else column += proposal
        }
        return columns
    }

    private fun partialsForColumns(
        columns: List<List<RegionProposal>>,
        top: Int,
        bottom: Int,
        completeness: CandidateCompleteness
    ): List<RegionProposal> = columns.mapIndexed { index, column ->
        val lefts = column.map { it.bounds.left }.sorted()
        val rights = column.map { it.bounds.right }.sorted()
        RegionProposal(
            proposalId = "grid-partial-${completeness.name.lowercase()}-$index",
            source = RegionProposalSource.LIST_GRID,
            bounds = PixelBounds(
                lefts[lefts.size / 2],
                top,
                rights[rights.size / 2],
                bottom
            ),
            regionType = CandidateRegionType.CARD,
            completeness = completeness,
            confidence = PARTIAL_CONFIDENCE,
            boundaryProvenance = setOf(RegionProposalSource.LIST_GRID.name),
            boundarySupported = false
        )
    }

    private const val MIN_COLUMN_OVERLAP = 0.65
    private const val MAX_PITCH_DEVIATION = 0.20
    private const val PARTIAL_CONFIDENCE = 0.55
}

interface RegionProposalGenerator {
    val source: RegionProposalSource
    fun propose(context: ProposalContext): List<RegionProposal>
}

/** Adapts existing detector output without merging or manufacturing provenance. */
class HybridDetectorProposalGenerator : RegionProposalGenerator {
    override val source = RegionProposalSource.HYBRID_FUSED

    override fun propose(context: ProposalContext): List<RegionProposal> =
        context.hybridRegions.filter {
            it.source != HybridCouponDetector.DetectionSource.OCR_ANCHOR_ONLY
        }.map { it.toRegionProposal(context.bitmap) }
}

/** Adapts repeated layout evidence; it inherits the detector that measured its bounds. */
class RepeatedLayoutProposalGenerator : RegionProposalGenerator {
    override val source = RegionProposalSource.LIST_GRID

    override fun propose(context: ProposalContext): List<RegionProposal> =
        context.heuristicDetection?.cards.orEmpty().mapIndexedNotNull { index, card ->
            val inherited = card.sourceRegion
            if (inherited?.source !in setOf(
                    HybridCouponDetector.DetectionSource.CONTOUR_ONLY,
                    HybridCouponDetector.DetectionSource.FUSED
                )
            ) {
                return@mapIndexedNotNull null
            }
            val pixelBounds = card.bounds.toPixelBounds()
            val fullImage = pixelBounds.isNearFullImage(context.bitmap.width, context.bitmap.height)
            val isModal = card.modal ||
                card.reason?.contains("modal_foreground", ignoreCase = true) == true
            val foregroundModal = isModal && card.foreground
            RegionProposal(
                proposalId = "heuristic-$index",
                source = RegionProposalSource.LIST_GRID,
                bounds = pixelBounds,
                regionType = when {
                    fullImage -> CandidateRegionType.FULL_IMAGE_SENTINEL
                    isModal -> CandidateRegionType.MODAL
                    else -> CandidateRegionType.CARD
                },
                completeness = when (card.completeness) {
                    CardCompleteness.COMPLETE -> pixelBounds.edgeCompleteness(context.bitmap)
                    CardCompleteness.PARTIAL,
                    CardCompleteness.TOO_INCOMPLETE -> CandidateCompleteness.OCCLUDED
                },
                confidence = card.confidence.toDouble(),
                ocrSpanIds = inherited?.ocrSpanIndexes
                    ?.mapTo(linkedSetOf()) { "global-$it" }
                    .orEmpty(),
                boundaryProvenance = inherited?.boundaryProvenance().orEmpty(),
                foregroundRank = if (foregroundModal) 100 else 0,
                boundarySupported = inherited != null &&
                    inherited.source != HybridCouponDetector.DetectionSource.FALLBACK &&
                    !fullImage,
                visualRoleSupported = foregroundModal,
                visualModalSupported = foregroundModal,
                visualForegroundSupported = foregroundModal
            )
        }
}

/**
 * Measures high-contrast surface edges around detector/OCR seeds. The seed only
 * limits search cost; every returned side is selected from image pixels.
 */
class VisualSurfaceProposalGenerator : RegionProposalGenerator {
    override val source = RegionProposalSource.VISUAL_SURFACE

    override fun propose(context: ProposalContext): List<RegionProposal> {
        val detectorSeeds = context.hybridRegions.filter {
            it.source != HybridCouponDetector.DetectionSource.FALLBACK
        }.map { region ->
            SurfaceSearchSeed(
                bounds = region.boundingBox.toPixelBounds(),
                ocrSpanIds = region.ocrSpanIndexes.mapTo(linkedSetOf()) { "global-$it" }
            )
        }
        // Exact OCR clusters may guide where pixels should be inspected, but
        // they never become candidate geometry or ownership proof themselves.
        val seeds = SurfaceSearchWindowPolicy.consolidate(
            seeds = (detectorSeeds + context.ocrOwnershipSeeds).distinctBy {
            listOf(it.bounds.left, it.bounds.top, it.bounds.right, it.bounds.bottom)
            },
            sourceHeight = context.bitmap.height
        )
        if (seeds.isEmpty()) return emptyList()

        val scale = minOf(
            1.0,
            MAX_ANALYSIS_EDGE.toDouble() / maxOf(context.bitmap.width, context.bitmap.height)
        )
        val analysisBitmap = if (scale < 1.0) {
            Bitmap.createScaledBitmap(
                context.bitmap,
                (context.bitmap.width * scale).toInt().coerceAtLeast(1),
                (context.bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            context.bitmap
        }
        return try {
            val pixels = IntArray(analysisBitmap.width * analysisBitmap.height)
            analysisBitmap.getPixels(
                pixels,
                0,
                analysisBitmap.width,
                0,
                0,
                analysisBitmap.width,
                analysisBitmap.height
            )
            seeds.mapIndexedNotNull { index, seed ->
                val scaledSeed = seed.bounds.scaled(
                    scale = scale,
                    maxWidth = analysisBitmap.width,
                    maxHeight = analysisBitmap.height
                )
                val searchWindow = SurfaceSearchWindowPolicy.window(
                    seed = seed,
                    peers = seeds,
                    sourceWidth = context.bitmap.width,
                    sourceHeight = context.bitmap.height
                ).scaled(
                    scale = scale,
                    maxWidth = analysisBitmap.width,
                    maxHeight = analysisBitmap.height
                )
                val measured = VisualSurfaceBoundaryDetector.detect(
                    pixels = pixels,
                    width = analysisBitmap.width,
                    height = analysisBitmap.height,
                    seed = scaledSeed,
                    searchWindow = searchWindow
                ) ?: return@mapIndexedNotNull null
                val sourceBounds = measured.bounds.scaled(
                    scale = 1.0 / scale,
                    maxWidth = context.bitmap.width,
                    maxHeight = context.bitmap.height
                )
                if (sourceBounds.isNearFullImage(context.bitmap.width, context.bitmap.height)) {
                    return@mapIndexedNotNull null
                }
                RegionProposal(
                    proposalId = "visual-surface-$index",
                    source = RegionProposalSource.VISUAL_SURFACE,
                    bounds = sourceBounds,
                    regionType = CandidateRegionType.CARD,
                    completeness = sourceBounds.edgeCompleteness(context.bitmap),
                    confidence = measured.confidence,
                    ocrSpanIds = seed.ocrSpanIds,
                    boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
                    boundarySupported = true,
                    directMeasurement = DirectGeometryMeasurement(
                        RegionProposalSource.VISUAL_SURFACE,
                        sourceBounds,
                        "PIXEL_EDGE_SCAN"
                    )
                )
            }
        } finally {
            if (analysisBitmap !== context.bitmap && !analysisBitmap.isRecycled) {
                analysisBitmap.recycle()
            }
        }
    }

    private companion object {
        const val MAX_ANALYSIS_EDGE = 720
    }

}

/** Exactly one original-resolution retry over individual bounded seeds. */
class RefinedVisualSurfaceProposalGenerator : RegionProposalGenerator {
    override val source = RegionProposalSource.VISUAL_SURFACE

    override fun propose(context: ProposalContext): List<RegionProposal> {
        val detectorSeeds = context.hybridRegions.filter {
            it.source != HybridCouponDetector.DetectionSource.FALLBACK
        }.map { region ->
            SurfaceSearchSeed(
                region.boundingBox.toPixelBounds(),
                region.ocrSpanIndexes.mapTo(linkedSetOf()) { "global-$it" }
            )
        }
        val seeds = (detectorSeeds + context.ocrOwnershipSeeds).distinctBy { it.bounds }
        if (seeds.isEmpty()) return emptyList()
        val width = context.bitmap.width
        val height = context.bitmap.height
        val pixels = IntArray(width * height)
        context.bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return seeds.mapIndexedNotNull { index, seed ->
            val window = SurfaceSearchWindowPolicy.window(seed, seeds, width, height)
            val measured = VisualSurfaceBoundaryDetector.detect(
                pixels = pixels,
                width = width,
                height = height,
                seed = seed.bounds,
                searchWindow = window
            ) ?: return@mapIndexedNotNull null
            if (measured.bounds.isNearFullImage(width, height)) return@mapIndexedNotNull null
            RegionProposal(
                proposalId = "refined-visual-surface-$index",
                source = RegionProposalSource.VISUAL_SURFACE,
                bounds = measured.bounds,
                regionType = CandidateRegionType.CARD,
                completeness = measured.bounds.edgeCompleteness(context.bitmap),
                confidence = measured.confidence,
                ocrSpanIds = seed.ocrSpanIds,
                boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
                boundarySupported = true,
                directMeasurement = DirectGeometryMeasurement(
                    RegionProposalSource.VISUAL_SURFACE,
                    measured.bounds,
                    "PIXEL_EDGE_REFINED"
                )
            )
        }
    }
}

data class MeasuredSurfaceBoundary(
    val bounds: PixelBounds,
    val confidence: Double
)

/** Pure scan-line boundary measurement, separated for deterministic tests. */
object VisualSurfaceBoundaryDetector {
    fun detect(
        pixels: IntArray,
        width: Int,
        height: Int,
        seed: PixelBounds,
        searchWindow: PixelBounds = PixelBounds(0, 0, width, height)
    ): MeasuredSurfaceBoundary? {
        if (width < 8 || height < 8 || pixels.size != width * height) return null
        // OCR components usually cover only the centered text column of a
        // card. Search one seed-width to either side so the pixel detector can
        // reach the measured outer edges without turning OCR bounds into card
        // geometry.
        val radiusX = maxOf(seed.width, (width * 0.04).toInt(), 4)
        // A spatial OCR component can represent only the upper or lower half
        // of a card, so vertical search must cover one component height.
        val radiusY = maxOf(seed.height, (height * 0.04).toInt(), 4)
        // OCR grouping adds small padding and may extend just beyond a faint
        // card edge. Permit a bounded inward slop, never a symmetric search
        // across the whole seed where internal controls can win.
        val innerSlopX = maxOf((seed.width * 0.08).toInt(), (width * 0.03).toInt(), 2)
        val innerSlopY = maxOf((seed.height * 0.08).toInt(), (height * 0.015).toInt(), 2)
        val left = outermost(
            maxOf(seed.left - radiusX, searchWindow.left, 2),
            minOf(seed.left + innerSlopX, searchWindow.right, width - 3),
            fromStart = true
        ) { x -> verticalScore(pixels, width, x, seed.top, seed.bottom) }
        val right = outermost(
            maxOf(seed.right - innerSlopX, searchWindow.left, 2),
            minOf(seed.right + radiusX, searchWindow.right, width - 3),
            fromStart = false
        ) { x -> verticalScore(pixels, width, x, seed.top, seed.bottom) }
        val top = outermost(
            maxOf(seed.top - radiusY, searchWindow.top, 2),
            minOf(seed.top + innerSlopY, searchWindow.bottom, height - 3),
            fromStart = true
        ) { y -> horizontalScore(pixels, width, y, seed.left, seed.right) }
        val bottom = outermost(
            maxOf(seed.bottom - innerSlopY, searchWindow.top, 2),
            minOf(seed.bottom + radiusY, searchWindow.bottom, height - 3),
            fromStart = false
        ) { y -> horizontalScore(pixels, width, y, seed.left, seed.right) }
        val edges = listOf(left, right, top, bottom)
        if (edges.any { it == null || it.score < MIN_EDGE_SCORE }) return null
        val measuredLeft = requireNotNull(left).position
        val measuredTop = requireNotNull(top).position
        val measuredRight = requireNotNull(right).position
        val measuredBottom = requireNotNull(bottom).position
        if (measuredRight <= measuredLeft || measuredBottom <= measuredTop) return null
        val measured = PixelBounds(measuredLeft, measuredTop, measuredRight, measuredBottom)
        val areaRatio = measured.area.toDouble() / (width.toLong() * height)
        if (measured.width < width * MIN_WIDTH_RATIO ||
            measured.height < height * MIN_HEIGHT_RATIO ||
            areaRatio !in MIN_AREA_RATIO..MAX_AREA_RATIO
        ) {
            return null
        }
        val averageEdge = edges.map { requireNotNull(it).score }.average()
        return MeasuredSurfaceBoundary(
            bounds = measured,
            confidence = (averageEdge / CONFIDENCE_NORMALIZER).coerceIn(
                MIN_FOUR_EDGE_CONFIDENCE,
                0.92
            )
        )
    }

    private data class Edge(val position: Int, val score: Double)

    private fun outermost(
        start: Int,
        endInclusive: Int,
        fromStart: Boolean,
        score: (Int) -> Double
    ): Edge? {
        if (endInclusive < start) return null
        val positions = if (fromStart) start..endInclusive else endInclusive downTo start
        return positions.asSequence()
            .map { Edge(it, score(it)) }
            .firstOrNull { it.score >= MIN_EDGE_SCORE }
    }

    private fun verticalScore(
        pixels: IntArray,
        width: Int,
        x: Int,
        top: Int,
        bottom: Int
    ): Double {
        val start = top.coerceAtLeast(0)
        val end = bottom.coerceAtMost(pixels.size / width)
        val step = ((end - start) / MAX_SAMPLES).coerceAtLeast(1)
        var total = 0.0
        var count = 0
        for (y in start until end step step) {
            total += colorDistance(pixels[y * width + x - 2], pixels[y * width + x + 2])
            count++
        }
        return if (count == 0) 0.0 else total / count
    }

    private fun horizontalScore(
        pixels: IntArray,
        width: Int,
        y: Int,
        left: Int,
        right: Int
    ): Double {
        val start = left.coerceAtLeast(0)
        val end = right.coerceAtMost(width)
        val step = ((end - start) / MAX_SAMPLES).coerceAtLeast(1)
        var total = 0.0
        var count = 0
        for (x in start until end step step) {
            total += colorDistance(pixels[(y - 2) * width + x], pixels[(y + 2) * width + x])
            count++
        }
        return if (count == 0) 0.0 else total / count
    }

    private fun colorDistance(first: Int, second: Int): Double {
        val red = kotlin.math.abs(((first shr 16) and 0xff) - ((second shr 16) and 0xff))
        val green = kotlin.math.abs(((first shr 8) and 0xff) - ((second shr 8) and 0xff))
        val blue = kotlin.math.abs((first and 0xff) - (second and 0xff))
        return (red + green + blue) / 3.0
    }

    private const val MAX_SAMPLES = 120
    // Mobile cards often use a white-on-light-gray or faint tinted outline.
    // All four independently measured sides must still clear this floor, and
    // weak multi-card surfaces require visual-role adjudication before they
    // can own fields.
    private const val MIN_EDGE_SCORE = 12.0
    private const val MIN_FOUR_EDGE_CONFIDENCE = 0.72
    private const val CONFIDENCE_NORMALIZER = 80.0
    private const val MIN_WIDTH_RATIO = 0.12
    private const val MIN_HEIGHT_RATIO = 0.05
    private const val MIN_AREA_RATIO = 0.015
    private const val MAX_AREA_RATIO = 0.85
}

internal fun HybridCouponDetector.CouponRegion.toRegionProposal(bitmap: Bitmap): RegionProposal {
    val bounds = boundingBox.toPixelBounds()
    val fullImage = bounds.isNearFullImage(bitmap.width, bitmap.height)
    return RegionProposal(
        proposalId = "hybrid-$regionIndex",
        source = when (source) {
            HybridCouponDetector.DetectionSource.FUSED -> RegionProposalSource.HYBRID_FUSED
            HybridCouponDetector.DetectionSource.CONTOUR_ONLY -> RegionProposalSource.CONTOUR
            HybridCouponDetector.DetectionSource.OCR_ANCHOR_ONLY -> RegionProposalSource.OCR_ANCHOR
            HybridCouponDetector.DetectionSource.FALLBACK -> RegionProposalSource.FULL_IMAGE_FALLBACK
        },
        bounds = bounds,
        regionType = if (fullImage) {
            CandidateRegionType.FULL_IMAGE_SENTINEL
        } else {
            CandidateRegionType.CARD
        },
        completeness = bounds.edgeCompleteness(bitmap),
        confidence = confidence.toDouble(),
        ocrSpanIds = ocrSpanIndexes.mapTo(linkedSetOf()) { "global-$it" },
        boundaryProvenance = boundaryProvenance(),
        boundarySupported = source in setOf(
            HybridCouponDetector.DetectionSource.CONTOUR_ONLY,
            HybridCouponDetector.DetectionSource.FUSED
        ) && !fullImage,
        directMeasurement = if (source in setOf(
                HybridCouponDetector.DetectionSource.CONTOUR_ONLY,
                HybridCouponDetector.DetectionSource.FUSED
            ) && !fullImage
        ) {
            DirectGeometryMeasurement(RegionProposalSource.CONTOUR, bounds, "CONTOUR_DETECTOR")
        } else null
    )
}

internal fun HybridCouponDetector.CouponRegion.boundaryProvenance(): Set<String> = when (source) {
    HybridCouponDetector.DetectionSource.FUSED -> setOf(
        RegionProposalSource.CONTOUR.name,
        RegionProposalSource.OCR_ANCHOR.name
    )
    HybridCouponDetector.DetectionSource.CONTOUR_ONLY -> setOf(RegionProposalSource.CONTOUR.name)
    HybridCouponDetector.DetectionSource.OCR_ANCHOR_ONLY -> setOf(RegionProposalSource.OCR_ANCHOR.name)
    HybridCouponDetector.DetectionSource.FALLBACK -> emptySet()
}

internal fun android.graphics.Rect.toPixelBounds(): PixelBounds = PixelBounds(
    left = left.coerceAtLeast(0),
    top = top.coerceAtLeast(0),
    right = right.coerceAtLeast(left + 1),
    bottom = bottom.coerceAtLeast(top + 1)
)

internal fun PixelBounds.edgeCompleteness(bitmap: Bitmap): CandidateCompleteness = when {
    top <= 1 && bottom < bitmap.height - 1 -> CandidateCompleteness.PARTIAL_TOP
    bottom >= bitmap.height - 1 && top > 1 -> CandidateCompleteness.PARTIAL_BOTTOM
    else -> CandidateCompleteness.COMPLETE
}

private fun PixelBounds.scaled(scale: Double, maxWidth: Int, maxHeight: Int): PixelBounds {
    val scaledLeft = (left * scale).toInt().coerceIn(0, maxWidth - 1)
    val scaledTop = (top * scale).toInt().coerceIn(0, maxHeight - 1)
    val scaledRight = (right * scale).toInt().coerceIn(scaledLeft + 1, maxWidth)
    val scaledBottom = (bottom * scale).toInt().coerceIn(scaledTop + 1, maxHeight)
    return PixelBounds(scaledLeft, scaledTop, scaledRight, scaledBottom)
}
