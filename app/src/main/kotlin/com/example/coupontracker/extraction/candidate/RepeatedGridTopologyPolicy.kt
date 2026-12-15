package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan

/**
 * Normalizes repeated measured surfaces before role classification and fusion.
 * It never creates ownership geometry: a rejected seed may only be retained as
 * a non-owning viewport-clipped exclusion.
 */
object RepeatedGridTopologyPolicy {
    fun apply(
        proposals: List<RegionProposal>,
        rejections: List<SurfaceProposalRejection>,
        viewport: PixelBounds,
        ocrSpans: List<OcrTextSpan> = emptyList()
    ): RepeatedGridTopologyResult {
        val normalized = proposals.collapseSameCellMeasurements()
        val complete = normalized.filter { it.isDirectCompleteSurface() }
        val core = complete.dominantConsistentComponent()
        if (core.size < MIN_CORE_SIZE) {
            return RepeatedGridTopologyResult(
                proposals = normalized,
                diagnostics = listOf("topology_core=none"),
                coreBounds = emptySet()
            )
        }

        val expectedHeight = core.map { it.bounds.height }.median()
        val downgradedIds = linkedSetOf<String>()
        val downgraded = normalized.map { proposal ->
            if (proposal in core || !proposal.isDirectCompleteSurface() ||
                !proposal.isPeerDerivedBottomClip(core, expectedHeight, viewport)
            ) {
                proposal
            } else {
                downgradedIds += proposal.proposalId
                proposal.asBottomExclusion()
            }
        }
        val coreBounds = core.map { it.bounds }
        val suppressedParentIds = downgraded.filter { proposal ->
            proposal.completeness != CandidateCompleteness.COMPLETE &&
                coreBounds.count { child ->
                    proposal.bounds.contains(child) && proposal.bounds != child
                } >= MIN_CONTAINED_CHILDREN
        }.mapTo(linkedSetOf()) { it.proposalId }
        val withoutParents = downgraded.filterNot { it.proposalId in suppressedParentIds }
        val directlyMeasuredBottomPeers = downgraded.filter {
            it.proposalId in downgradedIds && it.directMeasurement?.bounds == it.bounds
        }

        val retainedRejections = rejections.mapNotNull { rejection ->
            rejection.toInferredBottomExclusionOrNull(
                core = core,
                directlyMeasuredBottomPeers = directlyMeasuredBottomPeers,
                viewport = viewport,
                ocrSpans = ocrSpans
            )
        }.filter { exclusion ->
            withoutParents.none { it.bounds == exclusion.bounds }
        }
        return RepeatedGridTopologyResult(
            proposals = withoutParents + retainedRejections,
            coreBounds = coreBounds.toSet(),
            diagnostics = listOf(
                "topology_core=${core.size}",
                "topology_same_cell_removed=${proposals.size - normalized.size}",
                "topology_bottom_downgraded=${downgradedIds.sorted().joinToString(",").ifEmpty { "none" }}",
                "topology_rejected_bottom_retained=${retainedRejections.size}",
                "topology_parent_suppressed=${suppressedParentIds.sorted().joinToString(",").ifEmpty { "none" }}"
            )
        )
    }

    private fun List<RegionProposal>.collapseSameCellMeasurements(): List<RegionProposal> {
        val groups = mutableListOf<MutableList<RegionProposal>>()
        sortedWith(PROPOSAL_ORDER).forEach { proposal ->
            val sameCellGroup = groups.firstOrNull { members ->
                proposal.isDirectCompleteSurface() && members.all { peer ->
                    peer.isDirectCompleteSurface() && proposal.hasSameCellIdentity(peer)
                }
            }
            if (sameCellGroup == null) groups += mutableListOf(proposal) else sameCellGroup += proposal
        }
        return groups.map { members ->
            members.sortedWith(PROPOSAL_ORDER).reduce { canonical, candidate ->
                if (candidate.isPreferredCanonicalTo(canonical)) candidate else canonical
            }
        }.sortedWith(PROPOSAL_ORDER)
    }

    internal fun sameCellGeometry(first: PixelBounds, second: PixelBounds): Boolean =
        first.iou(second) >= SAME_CELL_MIN_IOU

    private fun RegionProposal.hasSameCellIdentity(other: RegionProposal): Boolean =
        regionType == other.regionType && sameCellGeometry(bounds, other.bounds) &&
            ocrSpanIds.intersect(other.ocrSpanIds).isNotEmpty()

    private fun List<RegionProposal>.dominantConsistentComponent(): List<RegionProposal> {
        if (size < MIN_CORE_SIZE) return emptyList()
        val remaining = toMutableSet()
        val components = mutableListOf<List<RegionProposal>>()
        while (remaining.isNotEmpty()) {
            val component = linkedSetOf(remaining.first())
            var changed = true
            while (changed) {
                changed = false
                remaining.toList().forEach { candidate ->
                    if (candidate !in component && component.any { it.isGridPeer(candidate) }) {
                        component += candidate
                        changed = true
                    }
                }
            }
            remaining.removeAll(component)
            components += component.toList()
        }
        val ranked = components.filter { it.hasNoPositiveOverlap() }
            .sortedByDescending { it.size }
        val largest = ranked.firstOrNull().orEmpty()
        val runnerUpSize = ranked.getOrNull(1)?.size ?: 0
        val dominant = largest.takeIf {
            it.size >= MIN_CORE_SIZE && it.size > runnerUpSize
        }.orEmpty()
        if (dominant.isEmpty()) return emptyList()
        val outsiders = this - dominant.toSet()
        return dominant.takeIf { core ->
            outsiders.none { outsider ->
                core.any { member -> outsider.bounds.intersection(member.bounds) != null }
            }
        }.orEmpty()
    }

    private fun List<RegionProposal>.hasNoPositiveOverlap(): Boolean = indices.none { first ->
        (first + 1 until size).any { second ->
            this[first].bounds.intersection(this[second].bounds) != null
        }
    }

    private fun RegionProposal.isPeerDerivedBottomClip(
        core: List<RegionProposal>,
        expectedHeight: Int,
        viewport: PixelBounds
    ): Boolean {
        if (bounds.bottom > viewport.bottom || bounds.height >= expectedHeight * MIN_COMPLETE_HEIGHT_RATIO) {
            return false
        }
        val column = core.filter { it.bounds.hasColumnAlignment(bounds) }.sortedBy { it.bounds.top }
        if (column.size < MIN_COLUMN_HISTORY) return false
        val pitch = column.zipWithNext { first, second -> second.bounds.top - first.bounds.top }
            .filter { it > 0 }
            .median()
        if (pitch <= 0) return false
        val expectedTop = column.last().bounds.top + pitch
        val topTolerance = maxOf(expectedHeight / TOP_TOLERANCE_DIVISOR, MIN_TOP_TOLERANCE_PX)
        return kotlin.math.abs(bounds.top - expectedTop) <= topTolerance &&
            expectedTop + expectedHeight > viewport.bottom
    }

    private fun SurfaceProposalRejection.toInferredBottomExclusionOrNull(
        core: List<RegionProposal>,
        directlyMeasuredBottomPeers: List<RegionProposal>,
        viewport: PixelBounds,
        ocrSpans: List<OcrTextSpan>
    ): RegionProposal? {
        if (reason != SurfaceProposalRejectionReason.INVALID_MEASURED_BOUNDS ||
            !supportedSides.containsAll(
                setOf(SurfaceSide.LEFT, SurfaceSide.RIGHT)
            )
        ) return null
        val seed = seedKey.toPixelBoundsOrNull() ?: return null
        if (seed.bottom < viewport.bottom || seed.top >= viewport.bottom) return null
        val measuredLeft = sidePositions[SurfaceSide.LEFT] ?: return null
        val measuredRight = sidePositions[SurfaceSide.RIGHT] ?: return null
        if (measuredLeft < viewport.left || measuredRight > viewport.right ||
            measuredRight <= measuredLeft
        ) return null
        val peerRowTop = directlyMeasuredBottomPeers
            .filter { peer ->
                peer.completeness == CandidateCompleteness.PARTIAL_BOTTOM &&
                    peer.bounds.left >= measuredRight
            }
            .map { it.bounds.top }
            .distinct()
            .singleOrNull() ?: return null
        if (peerRowTop >= viewport.bottom) return null
        val inferred = PixelBounds(measuredLeft, peerRowTop, measuredRight, viewport.bottom)
        val column = core.filter { it.bounds.hasColumnAlignment(inferred) }.sortedBy { it.bounds.top }
        if (column.size < MIN_COLUMN_HISTORY) return null
        val hasLocalOccupancyBelowPeerTop = ocrSpans.any { span ->
            val centerX = (span.boundingBox.left + span.boundingBox.right) / 2
            val centerY = (span.boundingBox.top + span.boundingBox.bottom) / 2
            centerX in measuredLeft until measuredRight &&
                centerY in peerRowTop until viewport.bottom
        }
        if (!hasLocalOccupancyBelowPeerTop ||
            core.any { it.bounds.intersection(inferred) != null }
        ) return null
        return RegionProposal(
            proposalId = "visual-inferred-partial-${inferred.stableKey()}",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = inferred,
            regionType = CandidateRegionType.PARTIAL_CARD,
            completeness = CandidateCompleteness.PARTIAL_BOTTOM,
            confidence = PARTIAL_EXCLUSION_CONFIDENCE,
            boundaryProvenance = emptySet(),
            boundarySupported = false,
            surfaceComposition = CouponSurfaceComposition.FRAGMENT
        )
    }

    private fun RegionProposal.asBottomExclusion() = copy(
        regionType = CandidateRegionType.PARTIAL_CARD,
        completeness = CandidateCompleteness.PARTIAL_BOTTOM,
        boundarySupported = false,
        visualRoleSupported = false,
        compositeGridSupported = false,
        surfaceComposition = CouponSurfaceComposition.FRAGMENT
    )

    private fun RegionProposal.isPreferredCanonicalTo(other: RegionProposal): Boolean =
        bounds.area > other.bounds.area ||
            (bounds.area == other.bounds.area && confidence > other.confidence)

    private fun RegionProposal.isDirectCompleteSurface(): Boolean =
        completeness == CandidateCompleteness.COMPLETE &&
            regionType in setOf(CandidateRegionType.CARD, CandidateRegionType.MODAL) &&
            surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE &&
            boundarySupported && directMeasurement?.let {
                it.bounds == bounds && it.closure == FullSurfaceClosure.FULL_SURFACE
            } == true

    private fun RegionProposal.isGridPeer(other: RegionProposal): Boolean {
        if (bounds.intersection(other.bounds) != null) return false
        val widthSimilarity = minOf(bounds.width, other.bounds.width).toDouble() /
            maxOf(bounds.width, other.bounds.width)
        val heightSimilarity = minOf(bounds.height, other.bounds.height).toDouble() /
            maxOf(bounds.height, other.bounds.height)
        return widthSimilarity >= MIN_SIZE_SIMILARITY &&
            heightSimilarity >= MIN_SIZE_SIMILARITY &&
            (bounds.hasColumnAlignment(other.bounds) || bounds.hasRowAlignment(other.bounds))
    }

    private fun PixelBounds.hasColumnAlignment(other: PixelBounds): Boolean =
        overlap(left, right, other.left, other.right) >= minOf(width, other.width) / 2

    private fun PixelBounds.hasRowAlignment(other: PixelBounds): Boolean =
        overlap(top, bottom, other.top, other.bottom) >= minOf(height, other.height) / 2

    private fun String.toPixelBoundsOrNull(): PixelBounds? {
        val values = split('-').mapNotNull(String::toIntOrNull)
        if (values.size != 4) return null
        return runCatching { PixelBounds(values[0], values[1], values[2], values[3]) }.getOrNull()
    }

    private fun PixelBounds.stableKey(): String = "$left-$top-$right-$bottom"

    private fun List<Int>.median(): Int {
        if (isEmpty()) return 0
        val sorted = sorted()
        return sorted[sorted.size / 2]
    }

    private fun overlap(firstStart: Int, firstEnd: Int, secondStart: Int, secondEnd: Int): Int =
        maxOf(0, minOf(firstEnd, secondEnd) - maxOf(firstStart, secondStart))

    private val PROPOSAL_ORDER = compareBy<RegionProposal> { it.bounds.top }
        .thenBy { it.bounds.left }
        .thenByDescending { it.bounds.area }
        .thenByDescending { it.confidence }

    private const val SAME_CELL_MIN_IOU = 0.90
    private const val MIN_CORE_SIZE = 2
    private const val MIN_CONTAINED_CHILDREN = 2
    private const val MIN_SIZE_SIMILARITY = 0.65
    private const val MIN_COLUMN_HISTORY = 2
    private const val MIN_COMPLETE_HEIGHT_RATIO = 0.85
    private const val TOP_TOLERANCE_DIVISOR = 4
    private const val MIN_TOP_TOLERANCE_PX = 4
    private const val PARTIAL_EXCLUSION_CONFIDENCE = 0.55
}

data class RepeatedGridTopologyResult(
    val proposals: List<RegionProposal>,
    val diagnostics: List<String>,
    val coreBounds: Set<PixelBounds> = emptySet()
)
