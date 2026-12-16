package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import kotlin.math.abs

/** Original-resolution contours, before role adjudication. No candidate is yet owned. */
internal object MeasuredReviewGridProposer {
    fun measure(context: ProposalContext): List<FusedCandidateRegion> {
        val w = context.bitmap.width
        val h = context.bitmap.height
        if (w.toLong() * h > ClosedCouponContourProposer.MAX_PIXELS || minOf(w, h) < 8) return emptyList()
        val pixels = IntArray(w * h)
        context.bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val viewport = context.contentViewport
        val components = ClosedCouponContourProposer.sourceComponents(pixels, w, h).orEmpty()
        val step = com.example.couponprototype.CouponRegionDetector.sourceStride(w)
        val cells = components.filter {
            it.left > viewport.left + step && it.right < viewport.right - step &&
                it.top > viewport.top + step && it.bottom < viewport.bottom - step &&
                !it.isNearFullImage(w, h)
        }
        fun close(a: Int, b: Int) = abs(a - b) <= 2 * step
        val tiles = cells.filter { tile ->
            val peers = cells.filter { close(it.width, tile.width) && close(it.height, tile.height) }
            peers.any { close(it.top, tile.top) && (it.right < tile.left || it.left > tile.right) } &&
                peers.any { close(it.left, tile.left) && (it.bottom < tile.top || it.top > tile.bottom) }
        }
        val boxes = if (tiles.isEmpty()) {
            listOfNotNull(ReviewCouponSurfaceProposer.redemptionPanel(context, cells, pixels, step))
        } else tiles
        val source = RegionProposalSource.VISUAL_SURFACE
        val proposals = boxes.mapNotNull { box ->
            if (boxes.any { it != box && box.intersection(it) != null }) return@mapNotNull null
            val frame = Rect(box.left, box.top, box.right, box.bottom)
            val words = context.globalOcrSpans
            val local = words.indices.filter { frame.contains(words[it].boundingBox) }
            if (words.any { Rect.intersects(frame, it.boundingBox) && !frame.contains(it.boundingBox) }) return@mapNotNull null
            if (tiles.isNotEmpty()) {
                if (FullSurfaceClosurePolicy.classify(pixels, w, h, box, viewport) != FullSurfaceClosure.FULL_SURFACE)
                    return@mapNotNull null
                val captions = local.map { words[it] }.filter { it.boundingBox.top > frame.centerY() }
                if (captions.none { row -> row.text.any(Char::isLetter) && captions.any {
                        it.boundingBox.top > row.boundingBox.bottom && it.text.any(Char::isLetter)
                    } }) return@mapNotNull null
            }
            val method = if (tiles.isEmpty()) "REDEMPTION_PANEL" else "CAPTIONED_TILE"
            RegionProposal("$method-${box.left}-${box.top}", source, box, CandidateRegionType.CARD,
                CandidateCompleteness.COMPLETE, confidence = 1.0,
                ocrSpanIds = local.mapTo(linkedSetOf(), context::ocrEvidenceId),
                boundarySupported = true, surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE,
                directMeasurement = DirectGeometryMeasurement(source, box, method, FullSurfaceClosure.FULL_SURFACE))
        }
        return CandidateSceneGraphFuser().fuse(proposals)
    }
}
