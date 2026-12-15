package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType

/** Peer geometry may bound a new measurement; it never becomes candidate geometry itself. */
object RepeatedRowBoundaryAgreementPolicy {
    fun windowFor(
        target: RegionProposal,
        proposals: List<RegionProposal>,
        sourceWidth: Int,
        sourceHeight: Int
    ): PixelBounds? {
        val envelope = target.requiredEnvelope ?: return null
        if (target.ocrSpanIds.isEmpty() || target.regionType != CandidateRegionType.CARD) return null
        val peers = qualifyingPeers(target, proposals)
        val evidenceCrossesTarget = !target.bounds.contains(envelope)
        val materiallyInset = peers.any { peer -> materiallyInset(target.bounds, peer.bounds) }
        if (peers.isEmpty() || (!evidenceCrossesTarget && !materiallyInset)) return null
        val seeds = (peers + target).map {
            SurfaceSearchSeed(
                bounds = it.bounds,
                ocrSpanIds = it.ocrSpanIds,
                requiredEnvelope = it.requiredEnvelope
            )
        }
        return SurfaceSearchWindowPolicy.window(
            seed = SurfaceSearchSeed(target.bounds, target.ocrSpanIds, envelope),
            peers = seeds,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight
        )
    }

    fun accepts(
        target: RegionProposal,
        proposals: List<RegionProposal>,
        window: PixelBounds,
        measurement: MeasuredSurfaceBoundary
    ): Boolean {
        val envelope = target.requiredEnvelope ?: return false
        val peers = qualifyingPeers(target, proposals)
        val hadPeerInconsistency = peers.any { peer -> materiallyInset(target.bounds, peer.bounds) }
        val resolvesPeerInconsistency = !hadPeerInconsistency ||
            peers.none { peer -> materiallyInset(measurement.bounds, peer.bounds) }
        return target.ocrSpanIds.isNotEmpty() &&
            measurement.closure == FullSurfaceClosure.FULL_SURFACE &&
            window.contains(measurement.bounds) &&
            measurement.bounds.contains(envelope) &&
            resolvesPeerInconsistency
    }

    fun invalidate(target: RegionProposal): RegionProposal = target.copy(
        completeness = CandidateCompleteness.OCCLUDED,
        boundarySupported = false,
        surfaceComposition = CouponSurfaceComposition.UNRESOLVED
    )

    private fun qualifyingPeers(
        target: RegionProposal,
        proposals: List<RegionProposal>
    ): List<RegionProposal> = proposals.filter { peer ->
        peer.proposalId != target.proposalId &&
            peer.regionType == CandidateRegionType.CARD &&
            peer.completeness == CandidateCompleteness.COMPLETE &&
            peer.boundarySupported &&
            peer.ocrSpanIds.isNotEmpty() &&
            peer.directMeasurement?.closure == FullSurfaceClosure.FULL_SURFACE &&
            horizontalPeers(target.bounds, peer.bounds)
    }

    private fun materiallyInset(target: PixelBounds, peer: PixelBounds): Boolean {
        val tolerance = maxOf(8, (maxOf(target.height, peer.height) * 0.05).toInt())
        return target.top > peer.top + tolerance ||
            target.bottom < peer.bottom - tolerance
    }

    private fun horizontalPeers(first: PixelBounds, second: PixelBounds): Boolean {
        val maxHeight = maxOf(first.height, second.height).toDouble()
        val centerDelta = kotlin.math.abs(
            (first.top + first.bottom) / 2 - (second.top + second.bottom) / 2
        )
        val heightRatio = minOf(first.height, second.height).toDouble() / maxHeight
        val separated = first.right <= second.left || second.right <= first.left
        return separated && centerDelta <= maxHeight * 0.35 && heightRatio >= 0.55
    }
}

object RepeatedRowBoundaryRemeasurer {
    fun refine(bitmap: Bitmap, proposals: List<RegionProposal>): List<RegionProposal> {
        val windows = proposals.mapNotNull { target ->
            RepeatedRowBoundaryAgreementPolicy.windowFor(
                target, proposals, bitmap.width, bitmap.height
            )?.let { target.proposalId to it }
        }.toMap()
        if (windows.isEmpty()) return proposals
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return proposals.map { target ->
            val window = windows[target.proposalId] ?: return@map target
            val envelope = target.requiredEnvelope ?: return@map target
            val measured = VisualSurfaceBoundaryDetector.detectWithDiagnostics(
                pixels = pixels,
                width = bitmap.width,
                height = bitmap.height,
                seed = envelope,
                searchWindow = window,
                requiredEnvelope = envelope
            ).measurement ?: return@map RepeatedRowBoundaryAgreementPolicy.invalidate(target)
            if (!RepeatedRowBoundaryAgreementPolicy.accepts(target, proposals, window, measured)) {
                return@map RepeatedRowBoundaryAgreementPolicy.invalidate(target)
            }
            target.copy(
                bounds = measured.bounds,
                confidence = maxOf(target.confidence, measured.confidence),
                boundaryProvenance = target.boundaryProvenance + RegionProposalSource.VISUAL_SURFACE.name,
                boundarySupported = true,
                directMeasurement = DirectGeometryMeasurement(
                    RegionProposalSource.VISUAL_SURFACE,
                    measured.bounds,
                    "REPEATED_ROW_ORIGINAL_REMEASUREMENT",
                    measured.closure
                )
            )
        }
    }
}
