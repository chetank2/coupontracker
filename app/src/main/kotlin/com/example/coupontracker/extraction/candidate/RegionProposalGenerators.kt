package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.extraction.layout.CardCompleteness
import com.example.coupontracker.extraction.layout.CouponLayoutDetection
import com.example.coupontracker.ml.HybridCouponDetector
import com.example.coupontracker.ocr.OcrTextSpan

internal const val EDGE_GRADIENT_RADIUS_PX = 2

data class ProposalContext(
    val sessionId: String,
    val layoutRevision: Int,
    val bitmap: Bitmap,
    val globalOcrSpans: List<OcrTextSpan>,
    val hybridRegions: List<HybridCouponDetector.CouponRegion>,
    val heuristicDetection: CouponLayoutDetection?,
    val ocrOwnershipSeeds: List<SurfaceSearchSeed> = emptyList(),
    val contentViewport: PixelBounds = PixelBounds(0, 0, bitmap.width, bitmap.height)
) {
    fun ocrEvidenceId(index: Int): String = OcrEvidenceId.global(sessionId, layoutRevision, index)
}

data class SurfaceSearchSeed(
    val bounds: PixelBounds,
    val ocrSpanIds: Set<String>,
    /** Raw OCR structure that a measured surface must fully enclose. */
    val requiredEnvelope: PixelBounds? = null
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
                            ocrSpanIds = first.ocrSpanIds + second.ocrSpanIds,
                            requiredEnvelope = unionOf(first.requiredEnvelope, second.requiredEnvelope)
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
        fun structuralCore(candidate: SurfaceSearchSeed): PixelBounds =
            candidate.requiredEnvelope ?: candidate.bounds

        val row = connected(seed, peers) { first, second ->
            overlapHeight(structuralCore(first), structuralCore(second)) > 0
        }
        val column = connected(seed, peers) { first, second ->
            overlapWidth(structuralCore(first), structuralCore(second)) > 0
        }
        val rowTop = row.minOf { structuralCore(it).top }
        val rowBottom = row.maxOf { structuralCore(it).bottom }
        val columnLeft = column.minOf { structuralCore(it).left }
        val columnRight = column.maxOf { structuralCore(it).right }
        val previousRowBottom = peers
            .filter { it !in row && structuralCore(it).bottom <= rowTop }
            .maxOfOrNull { structuralCore(it).bottom }
        val nextRowTop = peers
            .filter { it !in row && structuralCore(it).top >= rowBottom }
            .minOfOrNull { structuralCore(it).top }
        val previousColumnRight = peers
            .filter { it !in column && structuralCore(it).right <= columnLeft }
            .maxOfOrNull { structuralCore(it).right }
        val nextColumnLeft = peers
            .filter { it !in column && structuralCore(it).left >= columnRight }
            .minOfOrNull { structuralCore(it).left }
        if (seed.requiredEnvelope != null) {
            // Structural cores are positive evidence; their open gaps remain searchable,
            // while a neighbouring core is a hard ownership barrier. The padded OCR
            // seed is intentionally absent from this topology calculation and remains
            // only the detector's bounded scan origin/radius.
            return PixelBounds(
                left = previousColumnRight ?: 0,
                top = previousRowBottom ?: 0,
                right = nextColumnLeft ?: sourceWidth,
                bottom = nextRowTop ?: sourceHeight
            )
        }
        val provisionalTop = previousRowBottom?.let { (it + rowTop) / 2 } ?: 0
        val provisionalBottom = nextRowTop?.let { (rowBottom + it) / 2 } ?: sourceHeight
        return PixelBounds(
            left = previousColumnRight?.let { (it + columnLeft) / 2 } ?: 0,
            top = provisionalTop,
            right = nextColumnLeft?.let { (columnRight + it) / 2 } ?: sourceWidth,
            bottom = provisionalBottom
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
        }.map { it.toRegionProposal(context) }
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
                    CardCompleteness.COMPLETE -> pixelBounds.edgeCompleteness(
                        context.contentViewport,
                        PixelBounds(0, 0, context.bitmap.width, context.bitmap.height)
                    )
                    CardCompleteness.PARTIAL,
                    CardCompleteness.TOO_INCOMPLETE -> CandidateCompleteness.OCCLUDED
                },
                confidence = card.confidence.toDouble(),
                ocrSpanIds = inherited?.ocrSpanIndexes
                    ?.mapTo(linkedSetOf()) { context.ocrEvidenceId(it) }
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

/** Pixel-only foreground-surface proposal; OCR and detector output are not inputs. */
class ForegroundSurfaceProposalGenerator : RegionProposalGenerator {
    override val source = RegionProposalSource.MODAL_FOREGROUND

    override fun propose(context: ProposalContext): List<RegionProposal> {
        val bitmap = context.bitmap
        val scale = minOf(1.0, MAX_ANALYSIS_EDGE.toDouble() / maxOf(bitmap.width, bitmap.height))
        val analysis = if (scale < 1.0) Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            false
        ) else bitmap
        return try {
            val pixels = IntArray(analysis.width * analysis.height)
            analysis.getPixels(pixels, 0, analysis.width, 0, 0, analysis.width, analysis.height)
            val measured = ForegroundSurfaceBoundaryDetector.detect(
                pixels, analysis.width, analysis.height
            ) ?: return emptyList()
            val bounds = measured.bounds.scaled(
                1.0 / scale, bitmap.width, bitmap.height
            )
            listOf(
                RegionProposal(
                    proposalId = "pixel-foreground-surface",
                    source = source,
                    bounds = bounds,
                    regionType = CandidateRegionType.MODAL,
                    completeness = bounds.edgeCompleteness(
                        context.contentViewport,
                        PixelBounds(0, 0, bitmap.width, bitmap.height)
                    ),
                    confidence = measured.confidence,
                    boundaryProvenance = setOf(source.name),
                    foregroundRank = 50,
                    boundarySupported = true,
                    backgroundDimmingSupported = true,
                    visualRoleSupported = false,
                    visualModalSupported = false,
                    visualForegroundSupported = false,
                    directMeasurement = DirectGeometryMeasurement(
                        source,
                        bounds,
                        "PIXEL_FOREGROUND_CONTRAST",
                        measured.closure
                    )
                )
            )
        } finally {
            if (analysis !== bitmap && !analysis.isRecycled) analysis.recycle()
        }
    }

    private companion object { const val MAX_ANALYSIS_EDGE = 1200 }
}

/** Finds a bounded high-contrast surface over a dimmer surrounding scene. */
object ForegroundSurfaceBoundaryDetector {
    fun detect(pixels: IntArray, width: Int, height: Int): MeasuredSurfaceBoundary? {
        if (width < 40 || height < 40 || pixels.size != width * height) return null
        val vertical = strongLines(width, 2, width - 3) { x ->
            sampledAverage(height) { y -> colorDistance(pixels[y * width + x - EDGE_GRADIENT_RADIUS_PX], pixels[y * width + x + EDGE_GRADIENT_RADIUS_PX]) }
        }
        val horizontal = strongLines(height, 2, height - 3) { y ->
            sampledAverage(width) { x -> colorDistance(pixels[(y - EDGE_GRADIENT_RADIUS_PX) * width + x], pixels[(y + EDGE_GRADIENT_RADIUS_PX) * width + x]) }
        }
        val candidates = mutableListOf<Pair<PixelBounds, Double>>()
        for (left in vertical) for (right in vertical) {
            if (right.position - left.position !in (width / 4)..(width * 9 / 10)) continue
            for (top in horizontal) for (bottom in horizontal) {
                if (bottom.position - top.position !in (height / 10)..(height * 3 / 4)) continue
                val bounds = PixelBounds(left.position, top.position, right.position, bottom.position)
                val area = bounds.area.toDouble() / (width.toLong() * height)
                if (area !in 0.05..0.68) continue
                val localDimming = localAnnularDimming(pixels, width, height, bounds)
                val dimming = localDimming ?: continue
                val centerPenalty = kotlin.math.abs((bounds.left + bounds.right) / 2.0 - width / 2.0) / width
                val score = (left.score + right.score + top.score + bottom.score) / 4.0 + dimming - centerPenalty * 20
                candidates += bounds to score
            }
        }
        val edgeTolerance = maxOf(4, minOf(width, height) / 100)
        val unsupportedOuterWrappers = candidates.filter { outer ->
            candidates.any { inner ->
                inner !== outer &&
                    outer.first.contains(inner.first) &&
                    sharedEdgeCount(outer.first, inner.first, edgeTolerance) >= 3 &&
                    inner.second >= outer.second
            }
        }.toSet()
        val best = candidates
            .filterNot { it in unsupportedOuterWrappers }
            .filter {
                FullSurfaceClosurePolicy.classify(
                    pixels,
                    width,
                    height,
                    it.first
                ) == FullSurfaceClosure.FULL_SURFACE
            }
            .maxByOrNull { it.second }
        return best?.let {
            MeasuredSurfaceBoundary(
                it.first,
                (it.second / 90.0).coerceIn(0.72, 0.94),
                FullSurfaceClosure.FULL_SURFACE
            )
        }
    }

    private fun sharedEdgeCount(first: PixelBounds, second: PixelBounds, tolerance: Int): Int =
        listOf(
            kotlin.math.abs(first.left - second.left),
            kotlin.math.abs(first.top - second.top),
            kotlin.math.abs(first.right - second.right),
            kotlin.math.abs(first.bottom - second.bottom)
        ).count { it <= tolerance }

    private data class Line(val position: Int, val score: Double)

    private fun strongLines(limit: Int, start: Int, end: Int, score: (Int) -> Double): List<Line> =
        (start..end).asSequence().map { Line(it, score(it)) }
            .filter { it.score >= MIN_EDGE_SCORE }
            .sortedByDescending { it.score }
            .fold(mutableListOf<Line>()) { kept, line ->
                if (kept.none { kotlin.math.abs(it.position - line.position) < limit / 30 }) kept += line
                kept
            }.take(MAX_LINES)

    private fun sampledAverage(limit: Int, sample: (Int) -> Double): Double {
        val step = (limit / 100).coerceAtLeast(1)
        var sum = 0.0
        var count = 0
        for (value in 2 until limit - 2 step step) { sum += sample(value); count++ }
        return if (count == 0) 0.0 else sum / count
    }

    /**
     * A modal must brighten a local ring on every side. This is independent
     * of the four edge scans and prevents bright card/footer panels from being
     * promoted merely because the image-wide average is darker.
     */
    private fun localAnnularDimming(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: PixelBounds
    ): Double? {
        val depth = maxOf(6, minOf(width, height) / 30)
        val edgeHaloGap = EDGE_GRADIENT_RADIUS_PX + 1
        if (bounds.left < depth + edgeHaloGap || bounds.top < depth + edgeHaloGap ||
            width - bounds.right < depth + edgeHaloGap ||
            height - bounds.bottom < depth + edgeHaloGap
        ) return null
        val pairs = listOf(
            HaloBandPair(
                inside = PixelBounds(bounds.left, bounds.top + edgeHaloGap, bounds.right, bounds.top + depth + edgeHaloGap),
                outside = PixelBounds(bounds.left, bounds.top - depth - edgeHaloGap, bounds.right, bounds.top - edgeHaloGap),
                horizontal = true
            ),
            HaloBandPair(
                inside = PixelBounds(bounds.left, bounds.bottom - depth, bounds.right, bounds.bottom),
                outside = PixelBounds(bounds.left, bounds.bottom + edgeHaloGap, bounds.right, bounds.bottom + depth + edgeHaloGap),
                horizontal = true
            ),
            HaloBandPair(
                inside = PixelBounds(bounds.left + edgeHaloGap, bounds.top, bounds.left + depth + edgeHaloGap, bounds.bottom),
                outside = PixelBounds(bounds.left - depth - edgeHaloGap, bounds.top, bounds.left - edgeHaloGap, bounds.bottom),
                horizontal = false
            ),
            HaloBandPair(
                inside = PixelBounds(bounds.right - depth, bounds.top, bounds.right, bounds.bottom),
                outside = PixelBounds(bounds.right + edgeHaloGap, bounds.top, bounds.right + depth + edgeHaloGap, bounds.bottom),
                horizontal = false
            )
        )
        val sideContrasts = pairs.map { pair ->
            tileContrasts(pixels, width, pair)
        }
        if (sideContrasts.any { contrasts -> !hasRobustPositiveSupport(contrasts) }) return null
        val perimeterContrasts = sideContrasts.flatten()
        if (positiveSupportRatio(perimeterContrasts) < MIN_PERIMETER_SUPPORT_RATIO) return null
        val edgeDimming = sideContrasts.minOf(::median)
        val outsideAverage = pairs.map { meanLuma(pixels, width, it.outside) }.average()
        val interiorDimming = meanLuma(pixels, width, bounds) - outsideAverage
        return minOf(edgeDimming, interiorDimming).takeIf { it >= MIN_DIMMING_DELTA }
    }

    private data class HaloBandPair(
        val inside: PixelBounds,
        val outside: PixelBounds,
        val horizontal: Boolean
    )

    private fun tileContrasts(
        pixels: IntArray,
        width: Int,
        pair: HaloBandPair
    ): List<Double> = (0 until HALO_TILE_COUNT).mapNotNull { index ->
        val inside = pair.inside.tile(index, HALO_TILE_COUNT, pair.horizontal)
        val outside = pair.outside.tile(index, HALO_TILE_COUNT, pair.horizontal)
        if (inside.area <= 0 || outside.area <= 0) null
        else meanLuma(pixels, width, inside) - meanLuma(pixels, width, outside)
    }

    private fun PixelBounds.tile(index: Int, count: Int, horizontal: Boolean): PixelBounds =
        if (horizontal) {
            val tileLeft = left + width * index / count
            val tileRight = left + width * (index + 1) / count
            PixelBounds(tileLeft, top, tileRight, bottom)
        } else {
            val tileTop = top + height * index / count
            val tileBottom = top + height * (index + 1) / count
            PixelBounds(left, tileTop, right, tileBottom)
        }

    private fun hasRobustPositiveSupport(contrasts: List<Double>): Boolean {
        if (contrasts.isEmpty() || positiveSupportRatio(contrasts) < MIN_SIDE_SUPPORT_RATIO) return false
        val center = median(contrasts)
        if (center < MIN_DIMMING_DELTA) return false
        val medianDeviation = median(contrasts.map { kotlin.math.abs(it - center) })
        return medianDeviation <= maxOf(MAX_HALO_MAD, center * MAX_HALO_MAD_TO_CONTRAST)
    }

    private fun positiveSupportRatio(contrasts: List<Double>): Double =
        contrasts.count { it >= MIN_DIMMING_DELTA }.toDouble() / contrasts.size.coerceAtLeast(1)

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        return if (sorted.size % 2 == 0) {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        } else sorted[sorted.size / 2]
    }

    private fun meanLuma(
        pixels: IntArray, width: Int, bounds: PixelBounds
    ): Double {
        val xRange = bounds.left until bounds.right
        val yRange = bounds.top until bounds.bottom
        // Sample relative to this tile. Image-wide strides can sample only a
        // single row of a narrow halo and alias ordinary texture into proof.
        val stepX = (bounds.width / LUMA_SAMPLES_PER_AXIS).coerceAtLeast(1)
        val stepY = (bounds.height / LUMA_SAMPLES_PER_AXIS).coerceAtLeast(1)
        var sum = 0.0
        var count = 0
        for (y in yRange step stepY) for (x in xRange step stepX) {
            val color = pixels[y * width + x]
            sum += 0.2126 * ((color shr 16) and 0xff) + 0.7152 * ((color shr 8) and 0xff) + 0.0722 * (color and 0xff)
            count++
        }
        return if (count == 0) 0.0 else sum / count
    }

    private fun colorDistance(first: Int, second: Int): Double =
        (kotlin.math.abs(((first shr 16) and 0xff) - ((second shr 16) and 0xff)) +
            kotlin.math.abs(((first shr 8) and 0xff) - ((second shr 8) and 0xff)) +
            kotlin.math.abs((first and 0xff) - (second and 0xff))) / 3.0

    private const val MAX_LINES = 16
    private const val MIN_EDGE_SCORE = 9.0
    private const val MIN_DIMMING_DELTA = 8.0
    private const val HALO_TILE_COUNT = 6
    private const val LUMA_SAMPLES_PER_AXIS = 8
    private const val MIN_SIDE_SUPPORT_RATIO = 0.75
    private const val MIN_PERIMETER_SUPPORT_RATIO = 0.80
    private const val MAX_HALO_MAD = 18.0
    private const val MAX_HALO_MAD_TO_CONTRAST = 0.75
}

/** One bounded original-resolution measurement after Gemma has assigned visual roles. */
object PostAdjudicationMeasuredRefiner {
    fun refine(
        bitmap: Bitmap,
        regions: List<FusedCandidateRegion>,
        viewport: PixelBounds
    ): List<FusedCandidateRegion> {
        val target = regions.filter {
            it.boundaryValidated && !it.ownershipAmbiguous &&
                (it.regionType == CandidateRegionType.MODAL || it.foregroundRank > 0)
        }.maxByOrNull { it.foregroundRank } ?: return regions
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val marginX = (target.bounds.width * 0.18).toInt().coerceAtLeast(4)
        val marginY = (target.bounds.height * 0.18).toInt().coerceAtLeast(4)
        val window = PixelBounds(
            (target.bounds.left - marginX).coerceAtLeast(0),
            (target.bounds.top - marginY).coerceAtLeast(0),
            (target.bounds.right + marginX).coerceAtMost(width),
            (target.bounds.bottom + marginY).coerceAtMost(height)
        )
        val measured = VisualSurfaceBoundaryDetector.detect(
            pixels, width, height, target.bounds, window
        ) ?: return regions
        if (measured.bounds.isNearFullImage(width, height)) return regions
        val completeness = CouponEnclosureCompletenessPolicy.classifyMeasuredBounds(
            measured.bounds,
            measured.closure == FullSurfaceClosure.FULL_SURFACE,
            viewport,
            PixelBounds(0, 0, width, height)
        )
        if (completeness != CandidateCompleteness.COMPLETE) return regions
        if (!MeasuredRefinementContainmentPolicy.accepts(target.bounds, measured.bounds)) {
            return regions
        }
        return regions.map { region ->
            if (region.candidateId == target.candidateId) {
                region.copy(
                    bounds = measured.bounds,
                    sources = region.sources + RegionProposalSource.VISUAL_SURFACE,
                    boundaryOrigins = region.boundaryOrigins + RegionProposalSource.VISUAL_SURFACE,
                    boundaryConfidence = maxOf(region.boundaryConfidence, measured.confidence)
                )
            } else region
        }
    }
}

data class RoughSeedSurfaceRefinement(
    val proposals: List<RegionProposal>,
    val rejections: List<SurfaceProposalRejection>
)

/**
 * Converts non-owning Gemma search hints into fresh, pixel-measured surfaces.
 *
 * The raw seed is never copied into a proposal. Every returned bound comes
 * from [VisualSurfaceBoundaryDetector] over original-resolution pixels and
 * carries only VISUAL_SURFACE as direct geometry provenance.
 */
object RoughSeedSurfaceRefiner {
    fun refine(
        bitmap: Bitmap,
        transform: LayoutInferenceTransform,
        seeds: List<RoughLayoutSeed>,
        ocrSpans: List<OcrTextSpan>,
        evidenceId: (Int) -> String
    ): RoughSeedSurfaceRefinement {
        require(bitmap.width == transform.sourceWidth && bitmap.height == transform.sourceHeight) {
            "Inference transform does not describe the source bitmap"
        }
        if (seeds.isEmpty()) return RoughSeedSurfaceRefinement(emptyList(), emptyList())

        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val viewport = PixelBounds(0, 0, width, height)
        val proposals = mutableListOf<RegionProposal>()
        val rejections = mutableListOf<SurfaceProposalRejection>()

        seeds.sortedBy(RoughLayoutSeed::seedId).forEach { roughSeed ->
            val sourceSeed = runCatching {
                transform.normalizedInferenceToSource(roughSeed.normalizedBounds)
            }.getOrElse {
                rejections += SurfaceProposalRejection(
                    roughSeed.seedId,
                    SurfaceProposalRejectionReason.INVALID_ANALYSIS_INPUT
                )
                return@forEach
            }
            val detection = VisualSurfaceBoundaryDetector.detectWithDiagnostics(
                pixels = pixels,
                width = width,
                height = height,
                seed = sourceSeed,
                searchWindow = viewport,
                approximateOuterBounds = true
            )
            val measured = detection.measurement
            if (measured == null) {
                rejections += SurfaceProposalRejection(
                    seedKey = roughSeed.seedId,
                    reason = requireNotNull(detection.rejectionReason),
                    supportedSides = detection.supportedSides,
                    sidePositions = detection.sidePositions
                )
                return@forEach
            }
            if (measured.bounds.isNearFullImage(width, height)) {
                rejections += SurfaceProposalRejection(
                    roughSeed.seedId,
                    SurfaceProposalRejectionReason.NEAR_FULL_IMAGE,
                    SurfaceSide.entries.toSet()
                )
                return@forEach
            }

            val peerDetection = RepeatedPeerSurfaceDetector.detect(
                pixels = pixels,
                width = width,
                height = height,
                parent = measured.bounds
            )
            if (peerDetection.compositeEvidence) {
                rejections += SurfaceProposalRejection(
                    roughSeed.seedId,
                    SurfaceProposalRejectionReason.COMPOSITE_INTERIOR_SPLIT,
                    SurfaceSide.entries.toSet()
                )
            }
            val ownedMeasurements = peerDetection.children.ifEmpty {
                if (peerDetection.compositeEvidence) emptyList() else listOf(measured)
            }
            ownedMeasurements.forEach { owned ->
                val ownedEvidence = ocrSpans.mapIndexedNotNullTo(linkedSetOf()) { index, span ->
                    val bounds = span.boundingBox
                    if (bounds.width() <= 0 || bounds.height() <= 0) return@mapIndexedNotNullTo null
                    val centerX = bounds.left + bounds.width() / 2
                    val centerY = bounds.top + bounds.height() / 2
                    if (centerX in owned.bounds.left until owned.bounds.right &&
                        centerY in owned.bounds.top until owned.bounds.bottom
                    ) evidenceId(index) else null
                }
                proposals += RegionProposal(
                    proposalId = "recovered-surface-${owned.bounds.stableKey()}",
                    source = RegionProposalSource.VISUAL_SURFACE,
                    bounds = owned.bounds,
                    regionType = CandidateRegionType.CARD,
                    completeness = owned.bounds.edgeCompleteness(viewport, viewport),
                    confidence = owned.confidence,
                    ocrSpanIds = ownedEvidence,
                    boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
                    foregroundRank = 0,
                    boundarySupported = true,
                    visualRoleSupported = false,
                    visualModalSupported = false,
                    visualForegroundSupported = false,
                    directMeasurement = DirectGeometryMeasurement(
                        source = RegionProposalSource.VISUAL_SURFACE,
                        bounds = owned.bounds,
                        method = "ROUGH_SEED_PIXEL_EDGE_SCAN",
                        closure = owned.closure
                    )
                )
            }
        }

        val deduplicated = proposals.groupBy(RegionProposal::bounds).map { (bounds, duplicates) ->
            val strongest = duplicates.maxBy(RegionProposal::confidence)
            duplicates.drop(1).forEach {
                rejections += SurfaceProposalRejection(
                    it.proposalId,
                    SurfaceProposalRejectionReason.DUPLICATE_MEASUREMENT,
                    SurfaceSide.entries.toSet()
                )
            }
            strongest.copy(
                proposalId = "recovered-surface-${bounds.stableKey()}",
                ocrSpanIds = duplicates.flatMapTo(linkedSetOf(), RegionProposal::ocrSpanIds)
            )
        }.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        return RoughSeedSurfaceRefinement(deduplicated, rejections)
    }
}

/** Refinement may tighten an owned surface; it cannot enlarge Gemma's parent proposal. */
object MeasuredRefinementContainmentPolicy {
    fun accepts(parent: PixelBounds, refined: PixelBounds, allowedHaloPx: Int = 0): Boolean {
        require(allowedHaloPx >= 0)
        return parent.left - allowedHaloPx <= refined.left &&
            parent.top - allowedHaloPx <= refined.top &&
            parent.right + allowedHaloPx >= refined.right &&
            parent.bottom + allowedHaloPx >= refined.bottom
    }
}

/**
 * Measures high-contrast surface edges around detector/OCR seeds. The seed only
 * limits search cost; every returned side is selected from image pixels.
 */
enum class SurfaceSide { LEFT, RIGHT, TOP, BOTTOM }

enum class SurfaceProposalRejectionReason {
    NO_BOUNDED_SEEDS,
    INVALID_ANALYSIS_INPUT,
    INSUFFICIENT_DIRECT_SIDE_SUPPORT,
    INVALID_MEASURED_BOUNDS,
    RECTANGLE_ONLY,
    SURFACE_SIZE_OUT_OF_RANGE,
    NEAR_FULL_IMAGE,
    COMPOSITE_INTERIOR_SPLIT,
    DUPLICATE_MEASUREMENT
}

data class SurfaceProposalRejection(
    val seedKey: String,
    val reason: SurfaceProposalRejectionReason,
    val supportedSides: Set<SurfaceSide> = emptySet(),
    /** Source-image coordinates measured from pixels; never OCR seed geometry. */
    val sidePositions: Map<SurfaceSide, Int> = emptyMap()
)

data class VisualSurfaceProposalResult(
    val proposals: List<RegionProposal>,
    val rejections: List<SurfaceProposalRejection>,
    val analysisScale: Double
) {
    val usedDownscaledPixels: Boolean get() = analysisScale < 1.0
}

data class RepeatedPeerSurfaceDetection(
    val children: List<MeasuredSurfaceBoundary>,
    val compositeEvidence: Boolean
)

/**
 * Finds repeated peer surfaces only when a measured parent contains a pair of
 * pixel-supported interior edges and every emitted child independently passes
 * the existing four-side boundary detector.
 */
object RepeatedPeerSurfaceDetector {
    fun detect(
        pixels: IntArray,
        width: Int,
        height: Int,
        parent: PixelBounds
    ): RepeatedPeerSurfaceDetection {
        if (pixels.size != width * height || parent.width < 16 || parent.height < 16) {
            return RepeatedPeerSurfaceDetection(emptyList(), false)
        }
        val vertical = detectAlongAxis(pixels, width, height, parent, vertical = true)
        val horizontal = detectAlongAxis(pixels, width, height, parent, vertical = false)
        val valid = listOf(vertical, horizontal)
            .filter { it.children.size >= MIN_PEER_COUNT }
            .maxWithOrNull(compareBy<RepeatedPeerSurfaceDetection> { it.children.size }
                .thenBy { it.children.sumOf(MeasuredSurfaceBoundary::confidence) })
        return valid ?: RepeatedPeerSurfaceDetection(
            children = emptyList(),
            compositeEvidence = vertical.compositeEvidence || horizontal.compositeEvidence
        )
    }

    private fun detectAlongAxis(
        pixels: IntArray,
        width: Int,
        height: Int,
        parent: PixelBounds,
        vertical: Boolean
    ): RepeatedPeerSurfaceDetection {
        val parentExtent = if (vertical) parent.width else parent.height
        val orthogonalExtent = if (vertical) parent.height else parent.width
        if (parentExtent.toDouble() / orthogonalExtent < MIN_COMPOSITE_AXIS_ASPECT) {
            return RepeatedPeerSurfaceDetection(emptyList(), false)
        }
        val sourceExtent = if (vertical) width else height
        val minimumPeerExtent = maxOf(
            MIN_PEER_PIXELS,
            (parentExtent * MIN_PEER_PARENT_RATIO).toInt(),
            (sourceExtent * MIN_PEER_SOURCE_RATIO).toInt()
        )
        val axisStart = (if (vertical) parent.left else parent.top) + minimumPeerExtent
        val axisEnd = (if (vertical) parent.right else parent.bottom) - minimumPeerExtent
        if (axisEnd <= axisStart) return RepeatedPeerSurfaceDetection(emptyList(), false)

        val bands = edgeBands(axisStart, axisEnd) { position ->
            if (vertical) {
                VisualSurfaceBoundaryDetector.verticalEdgeScore(
                    pixels, width, position, parent.top, parent.bottom
                )
            } else {
                VisualSurfaceBoundaryDetector.horizontalEdgeScore(
                    pixels, width, position, parent.left, parent.right
                )
            }
        }
        val maximumGutter = maxOf(MIN_GUTTER_PIXELS, (parentExtent * MAX_GUTTER_RATIO).toInt())
        val gutters = bands.zipWithNext().mapNotNull { (first, second) ->
            val gap = second.start - first.end
            if (gap !in MIN_GUTTER_PIXELS..maximumGutter) return@mapNotNull null
            InteriorGutter(first, second)
        }
        if (gutters.isEmpty()) return RepeatedPeerSurfaceDetection(emptyList(), false)

        val split = gutters.mapNotNull split@{ gutter ->
            val windows = windowsFor(parent, gutter, vertical)
            val extents = windows.map { if (vertical) it.width else it.height }
            if (extents.any { it < minimumPeerExtent }) return@split null
            val comparability = extents.min().toDouble() / extents.max().toDouble()
            if (comparability < MIN_PEER_EXTENT_RATIO) return@split null
            val children = windows.mapNotNull child@{ window ->
                val seed = window.insetForPeerMeasurement() ?: return@child null
                VisualSurfaceBoundaryDetector.detectWithDiagnostics(
                    pixels = pixels,
                    width = width,
                    height = height,
                    seed = seed,
                    searchWindow = window
                ).measurement?.takeIf { measured ->
                    window.contains(measured.bounds, EDGE_HALO_PIXELS)
                }
            }.distinctBy { it.bounds }
            if (children.size != MIN_PEER_COUNT) return@split null
            PeerSplit(children, comparability, gutter.second.start - gutter.first.end)
        }.maxWithOrNull(
            compareBy<PeerSplit> { it.extentComparability }
                .thenByDescending { it.gutterWidth }
                .thenBy { it.children.sumOf(MeasuredSurfaceBoundary::confidence) }
        )

        return RepeatedPeerSurfaceDetection(
            children = split?.children.orEmpty(),
            compositeEvidence = true
        )
    }

    private fun edgeBands(
        start: Int,
        endInclusive: Int,
        score: (Int) -> Double
    ): List<EdgeBand> {
        val bands = mutableListOf<EdgeBand>()
        var bandStart: Int? = null
        var bandEnd = start
        for (position in start..endInclusive) {
            if (score(position) >= MIN_INTERIOR_EDGE_SCORE) {
                if (bandStart == null) bandStart = position
                bandEnd = position
            } else if (bandStart != null) {
                bands += EdgeBand(bandStart, bandEnd)
                bandStart = null
            }
        }
        if (bandStart != null) bands += EdgeBand(bandStart, bandEnd)
        return bands
    }

    private fun windowsFor(
        parent: PixelBounds,
        gutter: InteriorGutter,
        vertical: Boolean
    ): List<PixelBounds> {
        val firstEnd = gutter.first.end + EDGE_HALO_PIXELS
        val secondStart = gutter.second.start - EDGE_HALO_PIXELS
        return if (vertical) {
            listOf(
                PixelBounds(parent.left, parent.top, firstEnd, parent.bottom),
                PixelBounds(secondStart, parent.top, parent.right, parent.bottom)
            )
        } else {
            listOf(
                PixelBounds(parent.left, parent.top, parent.right, firstEnd),
                PixelBounds(parent.left, secondStart, parent.right, parent.bottom)
            )
        }
    }

    private fun PixelBounds.insetForPeerMeasurement(): PixelBounds? {
        val insetX = (width * CHILD_SEED_INSET_RATIO).toInt().coerceAtLeast(3)
        val insetY = (height * CHILD_SEED_INSET_RATIO).toInt().coerceAtLeast(3)
        val result = PixelBounds(left + insetX, top + insetY, right - insetX, bottom - insetY)
        return result.takeIf { it.right > it.left && it.bottom > it.top }
    }

    private data class EdgeBand(val start: Int, val end: Int)
    private data class InteriorGutter(val first: EdgeBand, val second: EdgeBand)
    private data class PeerSplit(
        val children: List<MeasuredSurfaceBoundary>,
        val extentComparability: Double,
        val gutterWidth: Int
    )

    private const val MIN_PEER_COUNT = 2
    private const val MIN_COMPOSITE_AXIS_ASPECT = 1.45
    private const val MIN_PEER_PIXELS = 12
    private const val MIN_PEER_PARENT_RATIO = 0.22
    private const val MIN_PEER_SOURCE_RATIO = 0.12
    private const val MIN_PEER_EXTENT_RATIO = 0.55
    private const val MIN_GUTTER_PIXELS = 3
    private const val MAX_GUTTER_RATIO = 0.18
    private const val EDGE_HALO_PIXELS = 3
    private const val CHILD_SEED_INSET_RATIO = 0.20
    private const val MIN_INTERIOR_EDGE_SCORE = 12.0
}

object SurfaceOcrEvidencePartitionPolicy {
    fun ownedBy(
        surface: PixelBounds,
        seedEvidenceIds: Set<String>,
        evidenceBounds: Map<String, PixelBounds>
    ): Set<String> = seedEvidenceIds.filterTo(linkedSetOf()) { evidenceId ->
        evidenceBounds[evidenceId]?.let { bounds ->
            val centerX = (bounds.left + bounds.right) / 2
            val centerY = (bounds.top + bounds.bottom) / 2
            centerX in surface.left until surface.right &&
                centerY in surface.top until surface.bottom
        } == true
    }
}

class VisualSurfaceProposalGenerator : RegionProposalGenerator {
    override val source = RegionProposalSource.VISUAL_SURFACE

    override fun propose(context: ProposalContext): List<RegionProposal> =
        proposeWithDiagnostics(context).proposals

    fun proposeWithDiagnostics(
        context: ProposalContext,
        originalResolution: Boolean = false
    ): VisualSurfaceProposalResult {
        val detectorSeeds = context.hybridRegions.filter {
            it.source != HybridCouponDetector.DetectionSource.FALLBACK
        }.map { region ->
            SurfaceSearchSeed(
                bounds = region.boundingBox.toPixelBounds(),
                ocrSpanIds = region.ocrSpanIndexes.mapTo(linkedSetOf()) { context.ocrEvidenceId(it) }
            )
        }
        // Exact OCR clusters may guide where pixels should be inspected, but
        // they never become candidate geometry or ownership proof themselves.
        val seeds = mergeSeeds(SurfaceSearchWindowPolicy.consolidate(
            seeds = detectorSeeds + context.ocrOwnershipSeeds,
            sourceHeight = context.bitmap.height
        )).sortedWith(compareBy(
            { it.bounds.top }, { it.bounds.left }, { it.bounds.bottom }, { it.bounds.right }
        ))
        if (seeds.isEmpty()) return VisualSurfaceProposalResult(
            proposals = emptyList(),
            rejections = listOf(
                SurfaceProposalRejection("none", SurfaceProposalRejectionReason.NO_BOUNDED_SEEDS)
            ),
            analysisScale = 1.0
        )

        val scale = if (originalResolution) 1.0 else minOf(
            1.0, MAX_ANALYSIS_EDGE.toDouble() / maxOf(context.bitmap.width, context.bitmap.height)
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
            val proposals = mutableListOf<RegionProposal>()
            val rejections = mutableListOf<SurfaceProposalRejection>()
            val evidenceBounds = context.globalOcrSpans.mapIndexedNotNull { index, span ->
                span.boundingBox.takeIf { it.width() > 0 && it.height() > 0 }?.let { bounds ->
                    context.ocrEvidenceId(index) to PixelBounds(
                        bounds.left,
                        bounds.top,
                        bounds.right,
                        bounds.bottom
                    )
                }
            }.toMap()
            val scaledViewport = context.contentViewport.scaled(
                scale = scale,
                maxWidth = analysisBitmap.width,
                maxHeight = analysisBitmap.height
            )
            seeds.forEach { seed ->
                val scaledSeed = seed.bounds.scaled(
                    scale = scale,
                    maxWidth = analysisBitmap.width,
                    maxHeight = analysisBitmap.height
                ).intersection(scaledViewport) ?: return@forEach
                val searchWindow = SurfaceSearchWindowPolicy.window(
                    seed = seed,
                    peers = seeds,
                    sourceWidth = context.bitmap.width,
                    sourceHeight = context.bitmap.height
                ).scaled(
                    scale = scale,
                    maxWidth = analysisBitmap.width,
                    maxHeight = analysisBitmap.height
                ).intersection(scaledViewport) ?: return@forEach
                val detection = VisualSurfaceBoundaryDetector.detectWithDiagnostics(
                    pixels = pixels,
                    width = analysisBitmap.width,
                    height = analysisBitmap.height,
                    seed = scaledSeed,
                    searchWindow = searchWindow,
                    requiredEnvelope = seed.requiredEnvelope?.scaled(
                        scale = scale,
                        maxWidth = analysisBitmap.width,
                        maxHeight = analysisBitmap.height
                    )
                )
                val measured = detection.measurement
                if (measured == null) {
                    detection.toViewportPartial(
                        seed = scaledSeed,
                        searchWindow = searchWindow,
                        viewport = scaledViewport
                    )?.let { partial ->
                        val sourceBounds = partial.bounds.scaled(
                            scale = 1.0 / scale,
                            maxWidth = context.bitmap.width,
                            maxHeight = context.bitmap.height
                        )
                        proposals += RegionProposal(
                            proposalId = "visual-partial-${sourceBounds.stableKey()}",
                            source = RegionProposalSource.VISUAL_SURFACE,
                            bounds = sourceBounds,
                            regionType = CandidateRegionType.PARTIAL_CARD,
                            completeness = partial.completeness,
                            confidence = PARTIAL_EXCLUSION_CONFIDENCE,
                            ocrSpanIds = seed.ocrSpanIds,
                            boundaryProvenance = emptySet(),
                            boundarySupported = false,
                            surfaceComposition = CouponSurfaceComposition.FRAGMENT
                        )
                    }
                    rejections += SurfaceProposalRejection(
                        seedKey = seed.bounds.stableKey(),
                        reason = requireNotNull(detection.rejectionReason),
                        supportedSides = detection.supportedSides,
                        sidePositions = detection.sidePositions.mapValues { (side, position) ->
                            (position / scale).toInt().coerceIn(
                                0,
                                if (side in setOf(SurfaceSide.LEFT, SurfaceSide.RIGHT)) {
                                    context.bitmap.width
                                } else {
                                    context.bitmap.height
                                }
                            )
                        }
                    )
                    return@forEach
                }
                val sourceBounds = measured.bounds.scaled(
                    scale = 1.0 / scale,
                    maxWidth = context.bitmap.width,
                    maxHeight = context.bitmap.height
                )
                if (sourceBounds.isNearFullImage(context.bitmap.width, context.bitmap.height)) {
                    rejections += SurfaceProposalRejection(
                        seed.bounds.stableKey(),
                        SurfaceProposalRejectionReason.NEAR_FULL_IMAGE,
                        SurfaceSide.entries.toSet()
                    )
                    return@forEach
                }
                val peerDetection = RepeatedPeerSurfaceDetector.detect(
                    pixels = pixels,
                    width = analysisBitmap.width,
                    height = analysisBitmap.height,
                    parent = measured.bounds
                )
                if (peerDetection.compositeEvidence) {
                    rejections += SurfaceProposalRejection(
                        seed.bounds.stableKey(),
                        SurfaceProposalRejectionReason.COMPOSITE_INTERIOR_SPLIT,
                        SurfaceSide.entries.toSet()
                    )
                }
                val ownedMeasurements = peerDetection.children.ifEmpty {
                    if (peerDetection.compositeEvidence) emptyList() else listOf(measured)
                }
                ownedMeasurements.forEach { ownedMeasurement ->
                    val ownedSourceBounds = ownedMeasurement.bounds.scaled(
                        scale = 1.0 / scale,
                        maxWidth = context.bitmap.width,
                        maxHeight = context.bitmap.height
                    )
                    proposals += RegionProposal(
                        proposalId = "visual-surface-${ownedSourceBounds.stableKey()}",
                        source = RegionProposalSource.VISUAL_SURFACE,
                        bounds = ownedSourceBounds,
                        regionType = CandidateRegionType.CARD,
                        completeness = ownedSourceBounds.edgeCompleteness(
                            context.contentViewport,
                            PixelBounds(0, 0, context.bitmap.width, context.bitmap.height)
                        ),
                        confidence = ownedMeasurement.confidence,
                        ocrSpanIds = if (peerDetection.children.isEmpty()) {
                            seed.ocrSpanIds
                        } else {
                            SurfaceOcrEvidencePartitionPolicy.ownedBy(
                                surface = ownedSourceBounds,
                                seedEvidenceIds = seed.ocrSpanIds,
                                evidenceBounds = evidenceBounds
                            )
                        },
                        boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
                        boundarySupported = true,
                        directMeasurement = DirectGeometryMeasurement(
                            RegionProposalSource.VISUAL_SURFACE,
                            ownedSourceBounds,
                            "PIXEL_EDGE_SCAN",
                            ownedMeasurement.closure
                        ),
                        requiredEnvelope = seed.requiredEnvelope?.takeIf(ownedSourceBounds::contains)
                    )
                }
            }
            val deduplicated = proposals.groupBy { it.bounds }
                .toSortedMap(compareBy(
                    { it.top }, { it.left }, { it.bottom }, { it.right }
                ))
                .map { (bounds, duplicates) ->
                    val strongest = duplicates.maxBy { it.confidence }
                    if (duplicates.size > 1) {
                        duplicates.drop(1).forEach {
                            rejections += SurfaceProposalRejection(
                                it.bounds.stableKey(),
                                SurfaceProposalRejectionReason.DUPLICATE_MEASUREMENT,
                                SurfaceSide.entries.toSet()
                            )
                        }
                    }
                    strongest.copy(
                        proposalId = "visual-surface-${bounds.stableKey()}",
                        ocrSpanIds = duplicates.flatMapTo(linkedSetOf()) { it.ocrSpanIds }
                    )
                }
            VisualSurfaceProposalResult(deduplicated, rejections, scale)
        } finally {
            if (analysisBitmap !== context.bitmap && !analysisBitmap.isRecycled) {
                analysisBitmap.recycle()
            }
        }
    }

    private companion object {
        const val MAX_ANALYSIS_EDGE = 720
        const val PARTIAL_EXCLUSION_CONFIDENCE = 0.55
    }
}

private data class ViewportPartialBoundary(
    val bounds: PixelBounds,
    val completeness: CandidateCompleteness
)

/** Three measured sides can exclude a clipped edge surface, never own it. */
private fun SurfaceBoundaryDetectionResult.toViewportPartial(
    seed: PixelBounds,
    searchWindow: PixelBounds,
    viewport: PixelBounds
): ViewportPartialBoundary? {
    if (supportedSides.size != 3) return null
    val missing = (SurfaceSide.entries.toSet() - supportedSides).single()
    val left = sidePositions[SurfaceSide.LEFT] ?: return null
    val right = sidePositions[SurfaceSide.RIGHT] ?: return null
    if (right <= left) return null
    return when (missing) {
        SurfaceSide.TOP -> {
            val bottom = sidePositions[SurfaceSide.BOTTOM] ?: return null
            if (searchWindow.top != viewport.top ||
                seed.top > viewport.top + viewport.height / 3 || bottom <= viewport.top
            ) return null
            ViewportPartialBoundary(
                PixelBounds(left, viewport.top, right, bottom),
                CandidateCompleteness.PARTIAL_TOP
            )
        }
        SurfaceSide.BOTTOM -> {
            val top = sidePositions[SurfaceSide.TOP] ?: return null
            if (searchWindow.bottom != viewport.bottom ||
                seed.bottom < viewport.top + viewport.height * 2 / 3 || top >= viewport.bottom
            ) return null
            ViewportPartialBoundary(
                PixelBounds(left, top, right, viewport.bottom),
                CandidateCompleteness.PARTIAL_BOTTOM
            )
        }
        SurfaceSide.LEFT, SurfaceSide.RIGHT -> null
    }
}

/** Exactly one original-resolution retry over individual bounded seeds. */
class RefinedVisualSurfaceProposalGenerator : RegionProposalGenerator {
    override val source = RegionProposalSource.VISUAL_SURFACE
    private val delegate = VisualSurfaceProposalGenerator()

    override fun propose(context: ProposalContext): List<RegionProposal> =
        proposeWithDiagnostics(context).proposals

    fun proposeWithDiagnostics(context: ProposalContext): VisualSurfaceProposalResult =
        delegate.proposeWithDiagnostics(context, originalResolution = true)
}

data class MeasuredSurfaceBoundary(
    val bounds: PixelBounds,
    val confidence: Double,
    val closure: FullSurfaceClosure
)

data class SurfaceBoundaryDetectionResult(
    val measurement: MeasuredSurfaceBoundary?,
    val rejectionReason: SurfaceProposalRejectionReason?,
    val supportedSides: Set<SurfaceSide>,
    val sidePositions: Map<SurfaceSide, Int> = emptyMap(),
    val closure: FullSurfaceClosure = FullSurfaceClosure.UNSUPPORTED
)

data class BoundaryPositionCandidate(
    val position: Int,
    val strength: Double,
    val inwardFallback: Boolean = false
)

data class SeedRelativeBoundarySelection(
    val bounds: PixelBounds,
    val averageStrength: Double
)

/** Pure geometry ordering: proximity to the seed wins; strength only breaks ties. */
object SeedRelativeBoundarySelector {
    fun select(
        seed: PixelBounds,
        candidates: Map<SurfaceSide, List<BoundaryPositionCandidate>>,
        qualifies: (PixelBounds) -> Boolean,
        rankingReference: PixelBounds = seed,
        requireUniqueNearest: Boolean = false
    ): SeedRelativeBoundarySelection? {
        val lefts = candidates[SurfaceSide.LEFT].orEmpty().filter {
            it.position <= seed.left || it.inwardFallback
        }
        val tops = candidates[SurfaceSide.TOP].orEmpty().filter {
            it.position <= seed.top || it.inwardFallback
        }
        val rights = candidates[SurfaceSide.RIGHT].orEmpty().filter {
            it.position >= seed.right || it.inwardFallback
        }
        val bottoms = candidates[SurfaceSide.BOTTOM].orEmpty().filter {
            it.position >= seed.bottom || it.inwardFallback
        }
        if (listOf(lefts, tops, rights, bottoms).any { it.isEmpty() }) return null

        val choices = buildList {
            for (left in lefts) for (top in tops) for (right in rights) for (bottom in bottoms) {
                if (right.position <= left.position || bottom.position <= top.position) continue
                val bounds = PixelBounds(left.position, top.position, right.position, bottom.position)
                if (!qualifies(bounds)) continue
                val expansion = kotlin.math.abs(rankingReference.left - left.position) +
                    kotlin.math.abs(rankingReference.top - top.position) +
                    kotlin.math.abs(right.position - rankingReference.right) +
                    kotlin.math.abs(bottom.position - rankingReference.bottom)
                add(
                    Triple(
                        expansion,
                        (left.strength + top.strength + right.strength + bottom.strength) / 4.0,
                        bounds
                    )
                )
            }
        }
        val best = choices.minWithOrNull(compareBy<Triple<Int, Double, PixelBounds>> { it.first }
            .thenByDescending { it.second }) ?: return null
        if (requireUniqueNearest && choices.any { it.first == best.first && it.third != best.third }) return null
        return SeedRelativeBoundarySelection(best.third, best.second)
    }
}

/** Pure scan-line boundary measurement, separated for deterministic tests. */
object VisualSurfaceBoundaryDetector {
    fun detect(
        pixels: IntArray,
        width: Int,
        height: Int,
        seed: PixelBounds,
        searchWindow: PixelBounds = PixelBounds(0, 0, width, height)
    ): MeasuredSurfaceBoundary? = detectWithDiagnostics(
        pixels, width, height, seed, searchWindow
    ).measurement

    fun detectWithDiagnostics(
        pixels: IntArray,
        width: Int,
        height: Int,
        seed: PixelBounds,
        searchWindow: PixelBounds = PixelBounds(0, 0, width, height),
        requiredEnvelope: PixelBounds? = null,
        approximateOuterBounds: Boolean = false
    ): SurfaceBoundaryDetectionResult {
        if (width < 8 || height < 8 || pixels.size != width * height) {
            return rejected(SurfaceProposalRejectionReason.INVALID_ANALYSIS_INPUT)
        }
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
        val minimumScanCoordinate = EDGE_GRADIENT_RADIUS_PX
        val maximumScanX = width - EDGE_GRADIENT_RADIUS_PX - 1
        val maximumScanY = height - EDGE_GRADIENT_RADIUS_PX - 1
        val seedLeft = seed.left.coerceIn(minimumScanCoordinate, maximumScanX)
        val seedRight = seed.right.coerceIn(minimumScanCoordinate, maximumScanX)
        val seedTop = seed.top.coerceIn(minimumScanCoordinate, maximumScanY)
        val seedBottom = seed.bottom.coerceIn(minimumScanCoordinate, maximumScanY)
        val outward = mapOf(
            SurfaceSide.LEFT to edgeBands(seedLeft downTo maxOf(seed.left - radiusX, searchWindow.left, minimumScanCoordinate)) {
                x -> verticalEdgeScore(pixels, width, x, seed.top, seed.bottom)
            },
            SurfaceSide.RIGHT to edgeBands(seedRight..minOf(seed.right + radiusX, searchWindow.right, maximumScanX)) {
                x -> verticalEdgeScore(pixels, width, x, seed.top, seed.bottom)
            },
            SurfaceSide.TOP to edgeBands(seedTop downTo maxOf(seed.top - radiusY, searchWindow.top, minimumScanCoordinate)) {
                y -> horizontalEdgeScore(pixels, width, y, seed.left, seed.right)
            },
            SurfaceSide.BOTTOM to edgeBands(seedBottom..minOf(seed.bottom + radiusY, searchWindow.bottom, maximumScanY)) {
                y -> horizontalEdgeScore(pixels, width, y, seed.left, seed.right)
            }
        )
        val inwardFallback = mapOf(
            SurfaceSide.LEFT to edgeBands(seedLeft..minOf(seed.left + innerSlopX, searchWindow.right, maximumScanX), inwardFallback = true) {
                x -> verticalEdgeScore(pixels, width, x, seed.top, seed.bottom)
            },
            SurfaceSide.RIGHT to edgeBands(seedRight downTo maxOf(seed.right - innerSlopX, searchWindow.left, minimumScanCoordinate), inwardFallback = true) {
                x -> verticalEdgeScore(pixels, width, x, seed.top, seed.bottom)
            },
            SurfaceSide.TOP to edgeBands(seedTop..minOf(seed.top + innerSlopY, searchWindow.bottom, maximumScanY), inwardFallback = true) {
                y -> horizontalEdgeScore(pixels, width, y, seed.left, seed.right)
            },
            SurfaceSide.BOTTOM to edgeBands(seedBottom downTo maxOf(seed.bottom - innerSlopY, searchWindow.top, minimumScanCoordinate), inwardFallback = true) {
                y -> horizontalEdgeScore(pixels, width, y, seed.left, seed.right)
            }
        )
        var sawRectangleOnly = false
        val qualifies: (PixelBounds) -> Boolean = { bounds ->
            val structurallyEligible = isSizedSurface(bounds, width, height) &&
                (requiredEnvelope == null || bounds.contains(requiredEnvelope)) &&
                hasBoundaryContinuity(pixels, width, height, bounds)
            if (!structurallyEligible) {
                false
            } else {
                when (
                    FullSurfaceClosurePolicy.classify(
                        pixels,
                        width,
                        height,
                        bounds,
                        searchWindow,
                        requireConnectedEnds = approximateOuterBounds
                    )
                ) {
                    FullSurfaceClosure.FULL_SURFACE -> true
                    FullSurfaceClosure.RECTANGLE_ONLY -> {
                        sawRectangleOnly = true
                        false
                    }
                    FullSurfaceClosure.UNSUPPORTED -> false
                }
            }
        }
        val combinedCandidates = SurfaceSide.entries.associateWith { side ->
            (outward[side].orEmpty() + inwardFallback[side].orEmpty())
                .distinctBy { it.position }
        }
        val selection = if (approximateOuterBounds) {
            // Unlike interior OCR components, an estimated exterior may overshoot a
            // real edge. A farther enclosing panel must not win just by being outside.
            val centerX = seed.left + seed.width / 2
            val centerY = seed.top + seed.height / 2
            SeedRelativeBoundarySelector.select(
                seed, combinedCandidates,
                qualifies = { bounds ->
                    centerX in bounds.left until bounds.right && centerY in bounds.top until bounds.bottom &&
                        qualifies(bounds)
                },
                requireUniqueNearest = true
            )
        } else if (requiredEnvelope != null) {
            SeedRelativeBoundarySelector.select(
                seed = seed,
                candidates = combinedCandidates,
                qualifies = qualifies,
                rankingReference = requiredEnvelope
            )
        } else {
            SeedRelativeBoundarySelector.select(seed, outward, qualifies)
                ?: SeedRelativeBoundarySelector.select(seed, combinedCandidates, qualifies)
        }
        val observed = if (selection == null) {
            SurfaceSide.entries.associateWith { side ->
                outward[side].orEmpty().firstOrNull() ?: inwardFallback[side].orEmpty().firstOrNull()
            }.filterValues { it != null }.mapValues { requireNotNull(it.value) }
        } else {
            mapOf(
                SurfaceSide.LEFT to BoundaryPositionCandidate(selection.bounds.left, selection.averageStrength),
                SurfaceSide.TOP to BoundaryPositionCandidate(selection.bounds.top, selection.averageStrength),
                SurfaceSide.RIGHT to BoundaryPositionCandidate(selection.bounds.right, selection.averageStrength),
                SurfaceSide.BOTTOM to BoundaryPositionCandidate(selection.bounds.bottom, selection.averageStrength)
            )
        }
        val supportedSides = observed.keys
        val sidePositions = observed.mapValues { it.value.position }
        if (supportedSides.size != SurfaceSide.entries.size) return rejected(
            SurfaceProposalRejectionReason.INSUFFICIENT_DIRECT_SIDE_SUPPORT,
            supportedSides,
            sidePositions
        )
        if (selection == null) {
            return rejected(
                if (sawRectangleOnly) {
                    SurfaceProposalRejectionReason.RECTANGLE_ONLY
                } else {
                    SurfaceProposalRejectionReason.INVALID_MEASURED_BOUNDS
                },
                supportedSides,
                sidePositions,
                if (sawRectangleOnly) {
                    FullSurfaceClosure.RECTANGLE_ONLY
                } else {
                    FullSurfaceClosure.UNSUPPORTED
                }
            )
        }
        return SurfaceBoundaryDetectionResult(
            measurement = MeasuredSurfaceBoundary(
                bounds = selection.bounds,
                confidence = (selection.averageStrength / CONFIDENCE_NORMALIZER).coerceIn(
                    MIN_FOUR_EDGE_CONFIDENCE,
                    0.92
                ),
                closure = FullSurfaceClosure.FULL_SURFACE
            ),
            rejectionReason = null,
            supportedSides = supportedSides,
            sidePositions = sidePositions,
            closure = FullSurfaceClosure.FULL_SURFACE
        )
    }

    private fun rejected(
        reason: SurfaceProposalRejectionReason,
        supportedSides: Set<SurfaceSide> = emptySet(),
        sidePositions: Map<SurfaceSide, Int> = emptyMap(),
        closure: FullSurfaceClosure = FullSurfaceClosure.UNSUPPORTED
    ) = SurfaceBoundaryDetectionResult(
        measurement = null,
        rejectionReason = reason,
        supportedSides = supportedSides,
        sidePositions = sidePositions,
        closure = closure
    )

    private fun edgeBands(
        positions: IntProgression,
        inwardFallback: Boolean = false,
        score: (Int) -> Double
    ): List<BoundaryPositionCandidate> {
        val result = mutableListOf<BoundaryPositionCandidate>()
        var current: BoundaryPositionCandidate? = null
        positions.forEach { position ->
            val strength = score(position)
            if (strength >= MIN_EDGE_SCORE) {
                val candidate = BoundaryPositionCandidate(position, strength, inwardFallback)
                current = current?.let { existing ->
                    if (candidate.strength > existing.strength) candidate else existing
                } ?: candidate
            } else if (current != null) {
                result += requireNotNull(current)
                current = null
            }
        }
        current?.let(result::add)
        return result.take(MAX_EDGE_BANDS_PER_SIDE)
    }

    private fun isSizedSurface(bounds: PixelBounds, width: Int, height: Int): Boolean {
        val areaRatio = bounds.area.toDouble() / (width.toLong() * height)
        return bounds.width >= width * MIN_WIDTH_RATIO &&
            bounds.height >= height * MIN_HEIGHT_RATIO &&
            areaRatio in MIN_AREA_RATIO..MAX_AREA_RATIO
    }

    private fun hasBoundaryContinuity(
        pixels: IntArray,
        width: Int,
        height: Int,
        bounds: PixelBounds
    ): Boolean =
        FullSurfaceClosurePolicy.hasDistributedVerticalSide(
            pixels, width, bounds.left, bounds.top, bounds.bottom
        ) && FullSurfaceClosurePolicy.hasDistributedVerticalSide(
            pixels, width, bounds.right, bounds.top, bounds.bottom
        ) && FullSurfaceClosurePolicy.hasDistributedHorizontalSide(
            pixels, width, height,
            bounds.top, bounds.left, bounds.right
        ) && FullSurfaceClosurePolicy.hasDistributedHorizontalSide(
            pixels, width, height,
            bounds.bottom, bounds.left, bounds.right
        )

    internal fun verticalEdgeScore(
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
            total += colorDistance(pixels[y * width + x - EDGE_GRADIENT_RADIUS_PX], pixels[y * width + x + EDGE_GRADIENT_RADIUS_PX])
            count++
        }
        return if (count == 0) 0.0 else total / count
    }

    internal fun horizontalEdgeScore(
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
            total += colorDistance(pixels[(y - EDGE_GRADIENT_RADIUS_PX) * width + x], pixels[(y + EDGE_GRADIENT_RADIUS_PX) * width + x])
            count++
        }
        return if (count == 0) 0.0 else total / count
    }

    internal fun colorDistance(first: Int, second: Int): Double {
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
    internal const val MIN_EDGE_SCORE = 12.0
    private const val MIN_FOUR_EDGE_CONFIDENCE = 0.72
    private const val CONFIDENCE_NORMALIZER = 80.0
    private const val MIN_WIDTH_RATIO = 0.12
    private const val MIN_HEIGHT_RATIO = 0.05
    private const val MIN_AREA_RATIO = 0.015
    private const val MAX_AREA_RATIO = 0.85
    private const val MAX_EDGE_BANDS_PER_SIDE = 6
}

internal fun HybridCouponDetector.CouponRegion.toRegionProposal(context: ProposalContext): RegionProposal {
    val bitmap = context.bitmap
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
        ocrSpanIds = ocrSpanIndexes.mapTo(linkedSetOf()) { context.ocrEvidenceId(it) },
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

internal fun PixelBounds.edgeCompleteness(
    viewport: PixelBounds,
    sourceBounds: PixelBounds = viewport
): CandidateCompleteness = when {
    viewport.top == sourceBounds.top && top <= sourceBounds.top + 1 &&
        bottom < sourceBounds.bottom - 1 -> CandidateCompleteness.PARTIAL_TOP
    viewport.bottom == sourceBounds.bottom && bottom >= sourceBounds.bottom - 1 &&
        top > sourceBounds.top + 1 -> CandidateCompleteness.PARTIAL_BOTTOM
    else -> CandidateCompleteness.COMPLETE
}

internal fun PixelBounds.edgeCompleteness(bitmap: Bitmap): CandidateCompleteness =
    edgeCompleteness(PixelBounds(0, 0, bitmap.width, bitmap.height))

private fun PixelBounds.scaled(scale: Double, maxWidth: Int, maxHeight: Int): PixelBounds {
    val scaledLeft = (left * scale).toInt().coerceIn(0, maxWidth - 1)
    val scaledTop = (top * scale).toInt().coerceIn(0, maxHeight - 1)
    val scaledRight = (right * scale).toInt().coerceIn(scaledLeft + 1, maxWidth)
    val scaledBottom = (bottom * scale).toInt().coerceIn(scaledTop + 1, maxHeight)
    return PixelBounds(scaledLeft, scaledTop, scaledRight, scaledBottom)
}

private fun mergeSeeds(seeds: List<SurfaceSearchSeed>): List<SurfaceSearchSeed> =
    seeds.groupBy { it.bounds }
        .map { (bounds, duplicates) ->
            SurfaceSearchSeed(
                bounds = bounds,
                ocrSpanIds = duplicates.flatMapTo(linkedSetOf()) { it.ocrSpanIds },
                requiredEnvelope = duplicates.mapNotNull { it.requiredEnvelope }
                    .reduceOrNull(::unionOf)
            )
        }

private fun unionOf(first: PixelBounds?, second: PixelBounds?): PixelBounds? = when {
    first == null -> second
    second == null -> first
    else -> PixelBounds(
        left = minOf(first.left, second.left),
        top = minOf(first.top, second.top),
        right = maxOf(first.right, second.right),
        bottom = maxOf(first.bottom, second.bottom)
    )
}

private fun PixelBounds.stableKey(): String = "$left-$top-$right-$bottom"
