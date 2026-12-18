package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan

/**
 * Corroborates the coupon role of already measured repeated surfaces. It never
 * creates geometry, changes bounds, adds provenance, or proposes field values.
 */
object RepeatedGridCouponRolePolicy {
    // Single code token and one subsequent redemption control, not expiry or artwork alone.
    internal fun hasReviewStructure(text: String): Boolean {
        val lines = text.lines()
        val codeRow = lines.indices.flatMap { row ->
            lines[row].split(' ').filter(CouponOcrRoleClassifier::isStandaloneCodeToken).map { row }
        }.singleOrNull() ?: return false
        val actionRow = lines.indices.singleOrNull {
            CouponOcrRoleClassifier.redemptionAction(lines[it]) != null
        } ?: return false
        return codeRow < actionRow &&
            CouponOcrRoleClassifier.hasCandidateOffer(lines.take(codeRow).joinToString("\n"))
    }

    /** Called only after a separate expired section and a local reread on every active cell. */
    internal fun corroborateActiveGrid(cells: List<RegionProposal>): List<RegionProposal> {
        if (!cells.all { it.isDirectCompleteSurface() && it.regionType == CandidateRegionType.CARD } ||
            !cells.hasConsistentNonOverlappingLattice() || cells.any { cell ->
                cells.none { it !== cell && it.bounds.top < cell.bounds.bottom && it.bounds.bottom > cell.bounds.top } ||
                    cells.none { it !== cell && it.bounds.left < cell.bounds.right && it.bounds.right > cell.bounds.left }
            }) return emptyList()
        return cells.map { it.copy(visualRoleSupported = true, compositeGridSupported = true) }
    }

    fun apply(
        proposals: List<RegionProposal>,
        spans: List<OcrTextSpan>,
        topologyCoreBounds: Set<PixelBounds>? = null
    ): List<RegionProposal> {
        val measured = proposals.filter { it.isDirectCompleteSurface() }
            .filter { topologyCoreBounds == null || it.bounds in topologyCoreBounds }
            .distinctBy { it.bounds }
        val topology = measured.collapseSameSurfaceDuplicates()
        val latticeSupported = topology.map { it.representative }
            .hasConsistentNonOverlappingLattice()
        val roleSupportedBounds = if (latticeSupported) {
            topology.filter { surface ->
                surface.members.any { member ->
                    CouponOcrRoleClassifier.hasPromotionAndRedemptionStructure(
                        spans.textInside(member.bounds)
                    )
                }
            }.flatMapTo(linkedSetOf()) { surface -> surface.members.map { it.bounds } }
        } else {
            emptySet()
        }
        return proposals.map { proposal ->
            if (proposal.isDirectCompleteSurface() && proposal.bounds in roleSupportedBounds) {
                proposal.copy(
                    visualRoleSupported = true,
                    compositeGridSupported = true
                )
            } else proposal
        }
    }

    /**
     * Collapses only near-identical direct measurements for topology. Original
     * proposals remain untouched and every member receives the same role result.
     */
    private fun List<RegionProposal>.collapseSameSurfaceDuplicates(): List<TopologySurface> {
        val clusters = mutableListOf<MutableList<RegionProposal>>()
        sortedWith(
            compareBy<RegionProposal> { it.bounds.top }
                .thenBy { it.bounds.left }
                .thenBy { it.bounds.bottom }
                .thenBy { it.bounds.right }
        ).forEach { proposal ->
            val sameSurface = clusters.firstOrNull { members ->
                members.all { peer -> proposal.isSameSurfaceDuplicate(peer) }
            }
            if (sameSurface == null) clusters += mutableListOf(proposal) else sameSurface += proposal
        }
        return clusters.map { members ->
            TopologySurface(
                members = members,
                representative = members.maxWith(
                    compareBy<RegionProposal> { it.bounds.area }
                        .thenByDescending { it.confidence }
                )
            )
        }
    }

    private fun RegionProposal.isSameSurfaceDuplicate(other: RegionProposal): Boolean =
        regionType == other.regionType && bounds.iou(other.bounds) >= MIN_DUPLICATE_IOU

    private fun List<RegionProposal>.hasConsistentNonOverlappingLattice(): Boolean {
        if (size < 2) return false
        if (indices.any { first ->
                (first + 1 until size).any { second ->
                    this[first].bounds.intersection(this[second].bounds) != null
                }
            }
        ) return false
        val connected = linkedSetOf(first())
        var changed = true
        while (changed) {
            changed = false
            forEach { candidate ->
                if (candidate !in connected && connected.any { it.isLatticePeer(candidate) }) {
                    connected += candidate
                    changed = true
                }
            }
        }
        return connected.size == size && all { candidate ->
            any { peer -> peer !== candidate && candidate.isLatticePeer(peer) }
        }
    }

    private fun RegionProposal.isDirectCompleteSurface(): Boolean =
        regionType in setOf(CandidateRegionType.CARD, CandidateRegionType.MODAL) &&
            completeness == CandidateCompleteness.COMPLETE &&
            surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE &&
            boundarySupported && directMeasurement?.let {
                it.bounds == bounds && it.closure == FullSurfaceClosure.FULL_SURFACE
            } == true

    private fun RegionProposal.isLatticePeer(other: RegionProposal): Boolean {
        if (bounds.intersection(other.bounds) != null) return false
        val widthSimilarity = minOf(bounds.width, other.bounds.width).toDouble() /
            maxOf(bounds.width, other.bounds.width)
        val heightSimilarity = minOf(bounds.height, other.bounds.height).toDouble() /
            maxOf(bounds.height, other.bounds.height)
        if (widthSimilarity < MIN_SIZE_SIMILARITY || heightSimilarity < MIN_SIZE_SIMILARITY) {
            return false
        }
        val horizontalOverlap = maxOf(
            0,
            minOf(bounds.right, other.bounds.right) - maxOf(bounds.left, other.bounds.left)
        )
        val verticalOverlap = maxOf(
            0,
            minOf(bounds.bottom, other.bounds.bottom) - maxOf(bounds.top, other.bounds.top)
        )
        return horizontalOverlap >= minOf(bounds.width, other.bounds.width) / 2 ||
            verticalOverlap >= minOf(bounds.height, other.bounds.height) / 2
    }

    private const val MIN_SIZE_SIMILARITY = 0.65
    private const val MIN_DUPLICATE_IOU = 0.90

    private data class TopologySurface(
        val members: List<RegionProposal>,
        val representative: RegionProposal
    )
}
