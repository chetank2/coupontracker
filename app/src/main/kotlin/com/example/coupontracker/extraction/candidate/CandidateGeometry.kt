package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import kotlin.math.max
import kotlin.math.min

data class PixelBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    init {
        require(left >= 0 && top >= 0)
        require(right > left && bottom > top)
    }

    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val area: Long get() = width.toLong() * height.toLong()

    fun intersection(other: PixelBounds): PixelBounds? {
        val l = max(left, other.left)
        val t = max(top, other.top)
        val r = min(right, other.right)
        val b = min(bottom, other.bottom)
        return if (r > l && b > t) PixelBounds(l, t, r, b) else null
    }

    fun iou(other: PixelBounds): Double {
        val intersectionArea = intersection(other)?.area ?: return 0.0
        val union = area + other.area - intersectionArea
        return if (union == 0L) 0.0 else intersectionArea.toDouble() / union.toDouble()
    }

    fun contains(other: PixelBounds, tolerance: Int = 0): Boolean =
        left - tolerance <= other.left &&
            top - tolerance <= other.top &&
            right + tolerance >= other.right &&
            bottom + tolerance >= other.bottom

    fun normalized(sourceWidth: Int, sourceHeight: Int): NormalizedBounds =
        NormalizedBounds(
            left = left.toDouble() / sourceWidth,
            top = top.toDouble() / sourceHeight,
            right = right.toDouble() / sourceWidth,
            bottom = bottom.toDouble() / sourceHeight
        )
}

data class NormalizedBounds(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double
)

enum class RegionProposalSource {
    HYBRID_FUSED,
    CONTOUR,
    OCR_ANCHOR,
    VISUAL_SURFACE,
    ISOLATED_FIELD_CLUSTER,
    MODAL_FOREGROUND,
    LIST_GRID,
    GEMMA_LAYOUT,
    FULL_IMAGE_FALLBACK
}

enum class CouponSurfaceComposition {
    OUTER_SURFACE,
    MIXED,
    NESTED_PANEL,
    FRAGMENT,
    UNRESOLVED
}

data class DirectGeometryMeasurement(
    val source: RegionProposalSource,
    val bounds: PixelBounds,
    val method: String,
    val closure: FullSurfaceClosure = FullSurfaceClosure.UNSUPPORTED
)

data class RegionProposal(
    val proposalId: String,
    val source: RegionProposalSource,
    val bounds: PixelBounds,
    val regionType: CandidateRegionType,
    val completeness: CandidateCompleteness,
    val confidence: Double,
    val ocrSpanIds: Set<String> = emptySet(),
    /** Independent detector/evidence origins; derived proposals inherit these. */
    val boundaryProvenance: Set<String> = setOf(source.name),
    val foregroundRank: Int = 0,
    val boundarySupported: Boolean = false,
    val backgroundDimmingSupported: Boolean = false,
    /** Visual-role evidence may rank measured geometry, but never changes its bounds. */
    val visualRoleSupported: Boolean = false,
    /** Generic repeated-grid proof; it adds no detector origin or field authority. */
    val compositeGridSupported: Boolean = false,
    val visualModalSupported: Boolean = false,
    val visualForegroundSupported: Boolean = false,
    val surfaceComposition: CouponSurfaceComposition = CouponSurfaceComposition.UNRESOLVED,
    val directMeasurement: DirectGeometryMeasurement? = null,
    /** Structural OCR extent that any fused replacement geometry must retain. */
    val requiredEnvelope: PixelBounds? = null
)

/** Coordinates observed on the source, retained with the layout for audit. */
data class MeasuredClosure(
    val basis: String, val left: PixelBounds, val right: PixelBounds, val top: PixelBounds, val bottom: PixelBounds
) {
    fun json() = org.json.JSONObject().put("basis", basis).also { out ->
        fun side(key: String, edge: PixelBounds) {
            out.put(key, org.json.JSONArray(listOf(edge.left, edge.top, edge.right, edge.bottom)))
        }
        side("left", left)
        side("right", right)
        side("top", top)
        side("bottom", bottom)
    }
}

data class FusedCandidateRegion(
    val candidateId: String,
    val bounds: PixelBounds,
    val regionType: CandidateRegionType,
    val completeness: CandidateCompleteness,
    val sources: Set<RegionProposalSource>,
    /** Direct geometry-capable origins retained across derived/fused proposals. */
    val boundaryOrigins: Set<RegionProposalSource> = emptySet(),
    val ocrSpanIds: Set<String>,
    val foregroundRank: Int,
    val boundaryConfidence: Double,
    val boundaryValidated: Boolean,
    val ownershipAmbiguous: Boolean,
    /** Coupon-role support only; it is never boundary provenance or field evidence. */
    val visualRoleSupported: Boolean = false,
    val compositeGridSupported: Boolean = false,
    val surfaceComposition: CouponSurfaceComposition = CouponSurfaceComposition.UNRESOLVED,
    val ownershipRejectionReason: String? = null,
    val measuredClosure: MeasuredClosure? = null
)

/**
 * Geometry-only fusion. It intentionally produces candidate regions, never
 * Coupon fields. Partial regions remain in the result as exclusion zones.
 */
class CandidateSceneGraphFuser(
    private val mergeIouThreshold: Double = 0.55,
    private val containmentTolerancePx: Int = 4
) {
    fun fuse(proposals: List<RegionProposal>): List<FusedCandidateRegion> {
        if (proposals.isEmpty()) return emptyList()
        val clusters = mutableListOf<MutableList<RegionProposal>>()
        proposals.sortedByDescending { it.confidence }.forEach { proposal ->
            val cluster = clusters.firstOrNull { existing ->
                existing.any { peer ->
                    val eitherSentinel = proposal.isFullImageSentinel() || peer.isFullImageSentinel()
                    val mixedBoundary = proposal.surfaceComposition == CouponSurfaceComposition.MIXED ||
                        peer.surfaceComposition == CouponSurfaceComposition.MIXED
                    val compositionCompatible = !mixedBoundary || proposal.bounds.iou(peer.bounds) >= 0.90
                    val comparableArea =
                        min(proposal.bounds.area, peer.bounds.area).toDouble() /
                            max(proposal.bounds.area, peer.bounds.area).toDouble() >= 0.65
                    !eitherSentinel && compositionCompatible && (
                        proposal.bounds.iou(peer.bounds) >= mergeIouThreshold ||
                            (
                                comparableArea &&
                                    (
                                        proposal.bounds.contains(peer.bounds, containmentTolerancePx) ||
                                            peer.bounds.contains(proposal.bounds, containmentTolerancePx)
                                        )
                                ) ||
                            (
                                comparableArea &&
                                    proposal.ocrSpanIds.intersect(peer.ocrSpanIds).isNotEmpty()
                                )
                        )
                }
            }
            if (cluster == null) clusters += mutableListOf(proposal) else cluster += proposal
        }

        val fused = clusters.mapNotNull { cluster ->
            val strongest = cluster.maxBy { it.confidence }
            val requiredEnvelope = cluster.mapNotNull { it.requiredEnvelope }
                .reduceOrNull { first, second ->
                    PixelBounds(
                        left = minOf(first.left, second.left),
                        top = minOf(first.top, second.top),
                        right = maxOf(first.right, second.right),
                        bottom = maxOf(first.bottom, second.bottom)
                    )
                }
            fun RegionProposal.retainsRequiredEnvelope(): Boolean =
                requiredEnvelope == null || bounds.contains(requiredEnvelope)
            val directBoundaryOrigins = cluster
                .mapNotNull { proposal ->
                    proposal.directMeasurement?.takeIf {
                        proposal.boundarySupported && it.bounds == proposal.bounds
                    }?.source
                }
                .filterTo(linkedSetOf()) { it in SURFACE_BOUNDARY_SOURCES }
            val hasIndependentBoundaryAgreement =
                directBoundaryOrigins.size >= 2 &&
                    directBoundaryOrigins.any { it in SURFACE_BOUNDARY_SOURCES }
            val modalProof = cluster.filter {
                it.boundarySupported &&
                    it.regionType == CandidateRegionType.MODAL &&
                    it.foregroundRank > 0 &&
                    it.visualModalSupported &&
                    it.visualForegroundSupported &&
                    it.directBoundaryOrigins().isNotEmpty()
            }.maxByOrNull { it.confidence }
            val isSentinel = cluster.all {
                it.regionType == CandidateRegionType.FULL_IMAGE_SENTINEL ||
                    it.source == RegionProposalSource.FULL_IMAGE_FALLBACK
            }
            val surfaceGeometry = cluster
                .filter { it.canOwnCandidateGeometry() && it.retainsRequiredEnvelope() }
                .maxByOrNull { it.confidence }
            val mixedGeometry = cluster
                .filter {
                    it.surfaceComposition == CouponSurfaceComposition.MIXED &&
                        it.retainsRequiredEnvelope()
                }
                .maxByOrNull { it.confidence }
            val unresolvedMeasuredGeometry = cluster
                .filter {
                    it.regionType in setOf(CandidateRegionType.CARD, CandidateRegionType.MODAL) &&
                        it.completeness == CandidateCompleteness.COMPLETE &&
                        it.surfaceComposition == CouponSurfaceComposition.FRAGMENT &&
                        it.hasDirectMeasurement() && it.retainsRequiredEnvelope()
                }
                .maxByOrNull { it.confidence }
            val partialExclusionGeometry = cluster
                .filter { it.completeness != CandidateCompleteness.COMPLETE }
                .maxByOrNull { it.confidence }
            val ownedGeometry = when {
                isSentinel -> strongest
                modalProof != null -> modalProof
                surfaceGeometry != null -> surfaceGeometry
                mixedGeometry != null -> mixedGeometry
                unresolvedMeasuredGeometry != null -> unresolvedMeasuredGeometry
                else -> partialExclusionGeometry
            } ?: return@mapNotNull null
            val roleSupported = cluster.any {
                it.bounds == ownedGeometry.bounds && it.visualRoleSupported
            }
            val compositeGridSupported = cluster.any {
                it.bounds == ownedGeometry.bounds && it.compositeGridSupported
            }
            val resolvedType = if (isSentinel) {
                CandidateRegionType.FULL_IMAGE_SENTINEL
            } else if (modalProof != null) {
                CandidateRegionType.MODAL
            } else {
                ownedGeometry.regionType
            }
            FusedCandidateRegion(
                candidateId = stableCandidateId(ownedGeometry.bounds, resolvedType),
                bounds = ownedGeometry.bounds,
                regionType = resolvedType,
                completeness = ownedGeometry.completeness,
                sources = cluster.mapTo(linkedSetOf()) { it.source },
                boundaryOrigins = directBoundaryOrigins,
                ocrSpanIds = cluster.flatMapTo(linkedSetOf()) { it.ocrSpanIds },
                foregroundRank = cluster.maxOf { it.foregroundRank },
                boundaryConfidence = ownedGeometry.confidence,
                boundaryValidated = ownedGeometry.surfaceComposition ==
                    CouponSurfaceComposition.OUTER_SURFACE &&
                    mixedGeometry == null && !isSentinel && (
                    hasIndependentBoundaryAgreement ||
                        modalProof != null || compositeGridSupported
                    ),
                ownershipAmbiguous = ownedGeometry.surfaceComposition !=
                    CouponSurfaceComposition.OUTER_SURFACE ||
                    !roleSupported || mixedGeometry != null || isSentinel || (
                    !hasIndependentBoundaryAgreement &&
                        modalProof == null && !compositeGridSupported
                    ),
                visualRoleSupported = roleSupported,
                compositeGridSupported = compositeGridSupported,
                surfaceComposition = ownedGeometry.surfaceComposition
            )
        }

        return invalidatePeerBoundaryOverlap(suppressNestedOwnership(fused))
    }

    private fun stableCandidateId(
        bounds: PixelBounds,
        regionType: CandidateRegionType
    ): String = buildString {
        append("candidate-")
        append(regionType.name.lowercase())
        append('-').append(bounds.left)
        append('-').append(bounds.top)
        append('-').append(bounds.right)
        append('-').append(bounds.bottom)
    }

    private fun RegionProposal.isFullImageSentinel(): Boolean =
        regionType == CandidateRegionType.FULL_IMAGE_SENTINEL ||
            source == RegionProposalSource.FULL_IMAGE_FALLBACK

    /** OCR, Gemma, and derived list/grid bands can support a surface, but cannot own its bounds. */
    private fun RegionProposal.canOwnCandidateGeometry(): Boolean = when (source) {
        RegionProposalSource.CONTOUR,
        RegionProposalSource.VISUAL_SURFACE,
        RegionProposalSource.MODAL_FOREGROUND,
        RegionProposalSource.HYBRID_FUSED ->
            hasDirectMeasurement() && surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE
        RegionProposalSource.LIST_GRID ->
            hasDirectMeasurement() &&
                surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE &&
                boundaryProvenance.any { it in SURFACE_BOUNDARY_PROVENANCE }
        RegionProposalSource.OCR_ANCHOR,
        RegionProposalSource.GEMMA_LAYOUT,
        RegionProposalSource.ISOLATED_FIELD_CLUSTER,
        RegionProposalSource.FULL_IMAGE_FALLBACK -> false
    }

    private fun RegionProposal.hasDirectMeasurement(): Boolean =
        boundarySupported && directMeasurement?.let {
            it.source in SURFACE_BOUNDARY_SOURCES && it.bounds == bounds &&
                it.closure != FullSurfaceClosure.RECTANGLE_ONLY
        } == true

    /** Derived/fused proposals do not count as another independent detector vote. */
    private fun RegionProposal.directBoundaryOrigins(): Set<RegionProposalSource> =
        directMeasurement?.takeIf {
            boundarySupported && it.bounds == bounds && it.source in SURFACE_BOUNDARY_SOURCES
        }?.let { setOf(it.source) }.orEmpty()

    private companion object {
        val SURFACE_BOUNDARY_SOURCES = setOf(
            RegionProposalSource.CONTOUR,
            RegionProposalSource.VISUAL_SURFACE,
            RegionProposalSource.MODAL_FOREGROUND
        )
        val SURFACE_BOUNDARY_PROVENANCE =
            SURFACE_BOUNDARY_SOURCES.mapTo(linkedSetOf()) { it.name }
    }
}

internal fun invalidatePeerBoundaryOverlap(
    candidates: List<FusedCandidateRegion>
): List<FusedCandidateRegion> = candidates.map { candidate ->
    val overlapsPeer = candidate.completeness == CandidateCompleteness.COMPLETE &&
        candidate.regionType != CandidateRegionType.FULL_IMAGE_SENTINEL &&
        candidates.any { other ->
            other.candidateId != candidate.candidateId &&
                other.completeness == CandidateCompleteness.COMPLETE &&
                other.regionType != CandidateRegionType.FULL_IMAGE_SENTINEL &&
                other.foregroundRank == candidate.foregroundRank &&
                candidate.bounds.intersection(other.bounds) != null &&
                !isProvenForegroundModal(candidate) &&
                !isProvenForegroundModal(other) &&
                !isSubordinateRegion(candidate, other) &&
                !isSubordinateRegion(other, candidate)
        }
    if (overlapsPeer) {
        candidate.copy(
            boundaryValidated = false,
            ownershipAmbiguous = true,
            ownershipRejectionReason = PEER_BOUNDARY_OVERLAP
        )
    } else {
        candidate
    }
}

internal fun isProvenForegroundModal(candidate: FusedCandidateRegion): Boolean =
    candidate.regionType == CandidateRegionType.MODAL &&
        candidate.foregroundRank > 0 && candidate.boundaryValidated &&
        !candidate.ownershipAmbiguous

internal const val PEER_BOUNDARY_OVERLAP = "PEER_BOUNDARY_OVERLAP"

internal fun suppressNestedOwnership(
    candidates: List<FusedCandidateRegion>
): List<FusedCandidateRegion> = candidates.map { candidate ->
    val enclosedByValidatedComplete = candidate.completeness == CandidateCompleteness.COMPLETE &&
        candidates.any { enclosing ->
            enclosing.candidateId != candidate.candidateId &&
                enclosing.boundaryValidated &&
                !enclosing.ownershipAmbiguous &&
                enclosing.completeness == CandidateCompleteness.COMPLETE &&
                isSubordinateRegion(enclosing, candidate)
        }
    if (enclosedByValidatedComplete) {
        candidate.copy(boundaryValidated = false, ownershipAmbiguous = true)
    } else {
        candidate
    }
}

internal fun isSubordinateRegion(
    enclosing: FusedCandidateRegion,
    candidate: FusedCandidateRegion
): Boolean {
    val areaRatio = candidate.bounds.area.toDouble() / enclosing.bounds.area
    if (areaRatio >= 0.65) return false
    if (enclosing.bounds.contains(candidate.bounds)) return true
    val horizontalOverlap = maxOf(
        0,
        min(enclosing.bounds.right, candidate.bounds.right) -
            max(enclosing.bounds.left, candidate.bounds.left)
    )
    val horizontalRatio = horizontalOverlap.toDouble() / candidate.bounds.width
    val verticalGap = maxOf(
        0,
        max(enclosing.bounds.top, candidate.bounds.top) -
            min(enclosing.bounds.bottom, candidate.bounds.bottom)
    )
    val sharesOwnedSpans = enclosing.ocrSpanIds.intersect(candidate.ocrSpanIds).isNotEmpty()
    val isolatedNonRepeatingControl =
        RegionProposalSource.ISOLATED_FIELD_CLUSTER in enclosing.sources &&
            RegionProposalSource.LIST_GRID !in candidate.sources
    return horizontalRatio >= 0.60 &&
        verticalGap <= enclosing.bounds.height * 0.15 &&
        (sharesOwnedSpans || isolatedNonRepeatingControl)
}

/** Use the same isolation geometry for layout routing and artifact creation. */
internal fun FusedCandidateRegion.cropExclusionBounds(
    peers: List<FusedCandidateRegion>
): List<PixelBounds> = peers.filter { other ->
    other.candidateId != candidateId &&
        other.regionType != CandidateRegionType.FULL_IMAGE_SENTINEL &&
        (!isProvenForegroundModal(this) || other.foregroundRank == foregroundRank)
}.map { it.bounds }

internal fun FusedCandidateRegion.hasIsolatedBounds(peers: List<FusedCandidateRegion>): Boolean =
    cropExclusionBounds(peers).none { bounds.intersection(it) != null }

object CropPaddingPolicy {
    fun paddedOrNull(
        owned: PixelBounds,
        sourceWidth: Int,
        sourceHeight: Int,
        exclusionZones: List<PixelBounds>,
        requestedPaddingPx: Int
    ): PixelBounds? {
        if (exclusionZones.any { owned.intersection(it) != null }) return null
        val padded = padded(
            owned,
            sourceWidth,
            sourceHeight,
            exclusionZones,
            requestedPaddingPx
        )
        return padded.takeIf { candidate ->
            exclusionZones.none { candidate.intersection(it) != null }
        }
    }

    fun padded(
        owned: PixelBounds,
        sourceWidth: Int,
        sourceHeight: Int,
        exclusionZones: List<PixelBounds>,
        requestedPaddingPx: Int
    ): PixelBounds {
        require(requestedPaddingPx >= 0)
        var result = PixelBounds(
            left = max(0, owned.left - requestedPaddingPx),
            top = max(0, owned.top - requestedPaddingPx),
            right = min(sourceWidth, owned.right + requestedPaddingPx),
            bottom = min(sourceHeight, owned.bottom + requestedPaddingPx)
        )
        exclusionZones.forEach { exclusion ->
            if (exclusion.left >= owned.right && result.right > exclusion.left) {
                result = result.copy(right = exclusion.left)
            }
            if (exclusion.right <= owned.left && result.left < exclusion.right) {
                result = result.copy(left = exclusion.right)
            }
            if (exclusion.top >= owned.bottom && result.bottom > exclusion.top) {
                result = result.copy(bottom = exclusion.top)
            }
            if (exclusion.bottom <= owned.top && result.top < exclusion.bottom) {
                result = result.copy(top = exclusion.bottom)
            }
        }
        return result
    }
}
