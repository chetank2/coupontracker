package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.ocr.BoundedOcrLine
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.util.StoreCandidateValidator
import kotlin.math.abs

/** A repeated row of detached captions can belong to the tiles directly above it. */
internal object GridMerchantCaptionPolicy {
    fun locate(
        tiles: Set<PixelBounds>,
        spans: List<OcrTextSpan>,
        viewport: PixelBounds
    ): Map<PixelBounds, PixelBounds> {
        val captions = tiles.mapNotNull { tile ->
            val nextTop = tiles.filter {
                it.top >= tile.bottom && it.left < tile.right && it.right > tile.left
            }.minOfOrNull { it.top } ?: viewport.bottom
            val gapBottom = minOf(nextTop, tile.bottom + tile.height / 5)
            if (gapBottom <= tile.bottom) return@mapNotNull null
            val gap = PixelBounds(tile.left, tile.bottom, tile.right, gapBottom)
            val line = merchantLine(spans, gap) ?: return@mapNotNull null
            // Leave OCR breathing room below the baseline without entering the next tile.
            tile to gap.copy(bottom = minOf(gap.bottom, line.bounds.bottom + line.bounds.height() / 3))
        }.toMap()
        return captions.filter { (tile, caption) ->
            captions.any { (peer, peerCaption) ->
                peer != tile && (peer.right <= tile.left || tile.right <= peer.left) &&
                    abs(peer.top - tile.top) <= tile.height / 10 &&
                    abs(peer.bottom - tile.bottom) <= tile.height / 10 &&
                    abs(peerCaption.bottom - caption.bottom) <= (caption.height + peerCaption.height) / 5
            }
        }
    }

    fun merchantLine(spans: List<OcrTextSpan>, area: PixelBounds): BoundedOcrLine? {
        // Reconstruct per column, so captions at the same height never join across columns.
        val ownedIndexes = spans.indices.filter { index ->
            val box = spans[index].boundingBox
            box.left >= area.left && box.right <= area.right &&
                box.top >= area.top && box.bottom <= area.bottom
        }
        return BoundedOcrTextReconstructor.lines(ownedIndexes.map(spans::get)).singleOrNull()
            ?.takeIf { line ->
                line.text.any(Char::isLetter) &&
                    StoreCandidateValidator.isAcceptable(line.text, line.text)
            }
            ?.let { line -> line.copy(spanIndexes = line.spanIndexes.map(ownedIndexes::get)) }
    }
}
