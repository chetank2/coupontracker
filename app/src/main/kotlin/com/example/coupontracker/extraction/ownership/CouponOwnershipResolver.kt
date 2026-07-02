package com.example.coupontracker.extraction.ownership

import android.graphics.Rect
import com.example.coupontracker.extraction.layout.CardCompleteness
import com.example.coupontracker.extraction.layout.CouponCardRegion
import com.example.coupontracker.extraction.layout.CouponLayoutDetection
import com.example.coupontracker.extraction.layout.LayoutDetectionSource
import com.example.coupontracker.ocr.OcrTextSpan

class CouponOwnershipResolver(
    private val candidateExtractor: CouponFieldCandidateExtractor = CouponFieldCandidateExtractor()
) {

    fun resolve(
        detection: CouponLayoutDetection,
        ocrSpans: List<OcrTextSpan>,
        imageWidth: Int,
        imageHeight: Int
    ): CouponOwnershipResult {
        if (imageWidth <= 0 || imageHeight <= 0 || detection.cards.isEmpty()) {
            return CouponOwnershipResult(
                groups = emptyList(),
                activeGroupId = null,
                unownedSpans = ocrSpans,
                diagnostics = listOf("no_layout_regions")
            )
        }

        val groups = detection.cards.mapIndexed { index, card ->
            val groupId = "layout_${card.sourceIndex}_$index"
            val ownedSpans = ocrSpans.filter { span -> span.centerInside(card.bounds) }
            card.toOwnershipGroup(
                groupId = groupId,
                source = detection.source,
                ownedSpans = ownedSpans
            )
        }
        val activeGroup = groups
            .filter { it.ownershipConfidence >= MIN_TRUSTED_LAYOUT_CONFIDENCE }
            .sortedWith(
                compareByDescending<CouponOwnershipGroup> { it.groupType == CouponGroupType.MODAL }
                    .thenByDescending { it.ownershipConfidence }
                    .thenByDescending { it.bounds.area() }
            )
            .firstOrNull()

        return CouponOwnershipResult(
            groups = groups,
            activeGroupId = activeGroup?.groupId,
            unownedSpans = ocrSpans.filter { span ->
                detection.cards.none { card -> span.centerInside(card.bounds) }
            },
            fieldCandidates = candidateExtractor.extract(groups),
            diagnostics = buildList {
                if (activeGroup == null) add("no_trusted_active_group")
                if (groups.any { it.ocrSpans.isEmpty() }) add("empty_layout_group")
            }
        )
    }

    private fun CouponCardRegion.toOwnershipGroup(
        groupId: String,
        source: LayoutDetectionSource,
        ownedSpans: List<OcrTextSpan>
    ): CouponOwnershipGroup {
        val signal = when (source) {
            LayoutDetectionSource.VLM -> CouponOwnershipSignal.VLM_LAYOUT
            LayoutDetectionSource.HYBRID_DETECTOR -> CouponOwnershipSignal.DETECTOR_REGION
            LayoutDetectionSource.HEURISTIC,
            LayoutDetectionSource.FALLBACK -> CouponOwnershipSignal.HEURISTIC_REGION
        }
        return CouponOwnershipGroup(
            groupId = groupId,
            bounds = Rect(bounds),
            ocrSpans = ownedSpans,
            groupType = when (completeness) {
                CardCompleteness.COMPLETE -> CouponGroupType.CARD
                CardCompleteness.PARTIAL -> CouponGroupType.UNKNOWN
                CardCompleteness.TOO_INCOMPLETE -> CouponGroupType.UNKNOWN
            },
            signal = signal,
            couponLikeScore = (confidence * 100).toInt(),
            ownershipConfidence = confidence,
            proofReason = "layout_region_${source.name.lowercase()}",
            ambiguous = completeness == CardCompleteness.TOO_INCOMPLETE
        )
    }

    private fun OcrTextSpan.centerInside(rect: Rect): Boolean {
        val centerX = (boundingBox.left + boundingBox.right) / 2
        val centerY = (boundingBox.top + boundingBox.bottom) / 2
        return centerX in rect.left..rect.right && centerY in rect.top..rect.bottom
    }

    private fun Rect.area(): Int = width().coerceAtLeast(0) * height().coerceAtLeast(0)

    private companion object {
        private const val MIN_TRUSTED_LAYOUT_CONFIDENCE = 0.35f
    }
}
