package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import kotlin.math.max
import kotlin.math.min

/**
 * Proposes a bounded search seed only when one coherent exact-field cluster is
 * visible. OCR anchors narrow pixel-surface detection work; they do not prove
 * card edges, candidate ownership, or save eligibility.
 */
class IsolatedFieldClusterProposer {
    fun propose(
        sourceWidth: Int,
        sourceHeight: Int,
        spans: List<OcrTextSpan>,
        evidenceId: (Int) -> String
    ): RegionProposal? {
        if (sourceWidth <= 0 || sourceHeight <= 0 || spans.isEmpty()) return null
        val valid = spans.withIndex().filter { (_, span) ->
            span.text.isNotBlank() &&
                span.boundingBox.left >= 0 &&
                span.boundingBox.top >= 0 &&
                span.boundingBox.right > span.boundingBox.left &&
                span.boundingBox.bottom > span.boundingBox.top &&
                span.boundingBox.left < sourceWidth &&
                span.boundingBox.top < sourceHeight
        }
        val lines = BoundedOcrTextReconstructor.lines(spans)
        val codeAnchors = lines.filter { CODE_LABEL_REGEX.containsMatchIn(it.text) }
        val expiryAnchors = lines.filter { EXPIRY_REGEX.containsMatchIn(it.text) }
        if (codeAnchors.size != 1 || expiryAnchors.size != 1) return null

        val code = codeAnchors.single().bounds
        val expiry = expiryAnchors.single().bounds
        val verticalDistance = max(code.top, expiry.top) - min(code.bottom, expiry.bottom)
        if (verticalDistance > sourceHeight * MAX_ANCHOR_GAP_RATIO) return null

        val anchorTop = min(code.top, expiry.top)
        val anchorBottom = max(code.bottom, expiry.bottom)
        val windowTop = max(
            (sourceHeight * MIN_CONTENT_TOP_RATIO).toInt(),
            anchorTop - (sourceHeight * TOP_CONTEXT_RATIO).toInt()
        )
        val windowBottom = min(
            (sourceHeight * MAX_CONTENT_BOTTOM_RATIO).toInt(),
            anchorBottom + (sourceHeight * BOTTOM_CONTEXT_RATIO).toInt()
        )
        val owned = valid.filter { (_, span) ->
            val centerY = (span.boundingBox.top + span.boundingBox.bottom) / 2
            centerY in windowTop..windowBottom
        }
        if (owned.size < MIN_OWNED_SPANS) return null

        val bounds = PixelBounds(
            left = (sourceWidth * HORIZONTAL_INSET_RATIO).toInt().coerceAtLeast(0),
            top = owned.minOf { it.value.boundingBox.top }
                .minus((sourceHeight * EDGE_PADDING_RATIO).toInt())
                .coerceAtLeast(windowTop),
            right = (sourceWidth * (1.0 - HORIZONTAL_INSET_RATIO)).toInt()
                .coerceAtMost(sourceWidth),
            bottom = owned.maxOf { it.value.boundingBox.bottom }
                .plus((sourceHeight * EDGE_PADDING_RATIO).toInt())
                .coerceAtMost(windowBottom)
        )
        val normalizedArea = bounds.area.toDouble() / (sourceWidth.toLong() * sourceHeight)
        if (normalizedArea !in MIN_AREA_RATIO..MAX_AREA_RATIO) return null

        return RegionProposal(
            proposalId = "isolated-field-cluster",
            source = RegionProposalSource.ISOLATED_FIELD_CLUSTER,
            bounds = bounds,
            regionType = CandidateRegionType.CARD,
            completeness = CandidateCompleteness.COMPLETE,
            confidence = CONFIDENCE,
            ocrSpanIds = owned.mapTo(linkedSetOf()) { evidenceId(it.index) },
            boundaryProvenance = emptySet(),
            boundarySupported = false
        )
    }

    private companion object {
        const val CONFIDENCE = 0.9
        const val MIN_OWNED_SPANS = 4
        const val MIN_AREA_RATIO = 0.08
        const val MAX_AREA_RATIO = 0.72
        const val MAX_ANCHOR_GAP_RATIO = 0.35
        const val MIN_CONTENT_TOP_RATIO = 0.10
        const val MAX_CONTENT_BOTTOM_RATIO = 0.92
        const val TOP_CONTEXT_RATIO = 0.18
        const val BOTTOM_CONTEXT_RATIO = 0.10
        const val EDGE_PADDING_RATIO = 0.02
        const val HORIZONTAL_INSET_RATIO = 0.01

        val CODE_LABEL_REGEX = Regex(
            """(?i)\b(?:code|coupon\s+code|promo\s+code)\s*[:#-]?\s*[A-Z0-9][A-Z0-9_-]{2,31}\b"""
        )
        val EXPIRY_REGEX = Regex(
            """(?i)\b(?:expires?|expiry|valid)\b[^\n]{0,60}\d"""
        )
    }
}
