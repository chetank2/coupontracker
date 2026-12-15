package com.example.coupontracker.extraction.ownership

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.ocr.OcrTextSpan
import java.util.Locale
import kotlin.math.abs

class CouponOwnershipGrouper {

    fun selectBestNoCodeGroup(source: Bitmap, spans: List<OcrTextSpan>): CouponOwnershipGroup? {
        val groups = detectNoCodeGroups(source, spans)
        val best = groups.firstOrNull() ?: return null
        val runnerUp = groups.getOrNull(1)
        return if (runnerUp != null && best.couponLikeScore - runnerUp.couponLikeScore <= OwnershipGeometryConfig.AMBIGUOUS_SCORE_DELTA) {
            best.copy(
                ambiguous = true,
                ownershipConfidence = minOf(
                    best.ownershipConfidence,
                    CouponOwnershipConfig.AMBIGUOUS_CONFIDENCE_CAP
                )
            )
        } else {
            best
        }
    }

    fun detectNoCodeGroups(source: Bitmap, spans: List<OcrTextSpan>): List<CouponOwnershipGroup> {
        val sorted = spans
            .filter { it.text.isNotBlank() && !it.boundingBox.isEmpty }
            .sortedWith(compareBy<OcrTextSpan> { it.boundingBox.top }.thenBy { it.boundingBox.left })
        return sorted
            .filter { CouponTextBlocks.isNoCodeLine(it.text) }
            .flatMap { noCodeSpan -> buildNoCodeGroupsForSpan(source, sorted, noCodeSpan) }
            .sortedWith(compareByDescending<CouponOwnershipGroup> { it.couponLikeScore }.thenBy { it.bounds.top })
    }

    private fun buildNoCodeGroupsForSpan(
        source: Bitmap,
        sorted: List<OcrTextSpan>,
        noCodeSpan: OcrTextSpan
    ): List<CouponOwnershipGroup> {
        val preceding = sorted.filter {
            it.boundingBox.bottom <= noCodeSpan.boundingBox.top + OwnershipGeometryConfig.ROW_BUCKET_PX &&
                it.boundingBox.bottom >= noCodeSpan.boundingBox.top - OwnershipGeometryConfig.VERTICAL_SEARCH_PX
        }
        val following = sorted.filter {
            it.boundingBox.top >= noCodeSpan.boundingBox.top - OwnershipGeometryConfig.ROW_BUCKET_PX &&
                it.boundingBox.top <= noCodeSpan.boundingBox.bottom + OwnershipGeometryConfig.VERTICAL_SEARCH_PX
        }
        val offers = preceding
            .filter { CouponTextBlocks.looksLikeSelectedCardOfferLine(it.text) }
            .sortedBy { abs(it.boundingBox.bottom - noCodeSpan.boundingBox.top) }
            .take(OwnershipGeometryConfig.CANDIDATE_LIMIT)
        val stores = preceding
            .filter(::looksLikeStoreLine)
            .sortedBy { abs(it.boundingBox.bottom - noCodeSpan.boundingBox.top) }
            .take(OwnershipGeometryConfig.CANDIDATE_LIMIT)
        val actions = following
            .filter { CouponTextBlocks.isActionLine(it.text) }
            .sortedBy { abs(it.boundingBox.top - noCodeSpan.boundingBox.bottom) }
            .take(OwnershipGeometryConfig.CANDIDATE_LIMIT)

        return stores.flatMap { store ->
            offers.flatMap { offer ->
                actions.mapNotNull { action ->
                    if (!isOrderedGroup(store, offer, noCodeSpan, action)) return@mapNotNull null
                    val groupSpans = listOf(store, offer, noCodeSpan, action)
                    val bounds = paddedBounds(source, groupSpans, OwnershipGeometryConfig.GROUP_PADDING_PX)
                        ?: return@mapNotNull null
                    val score = scoreNoCodeGroup(source, groupSpans, bounds)
                    CouponOwnershipGroup(
                        groupId = "ocr_no_code_${bounds.left}_${bounds.top}_${bounds.right}_${bounds.bottom}",
                        bounds = bounds,
                        ocrSpans = groupSpans,
                        groupType = CouponGroupType.MODAL,
                        signal = CouponOwnershipSignal.OCR_NO_CODE_CLUSTER,
                        couponLikeScore = score,
                        ownershipConfidence = confidenceForScore(score),
                        proofReason = "store_offer_no_code_action_group"
                    )
                }
            }
        }
    }

    private fun looksLikeStoreLine(span: OcrTextSpan): Boolean {
        val text = span.text.trim()
        if (text.isBlank()) return false
        if (CouponTextBlocks.isNoCodeLine(text) ||
            CouponTextBlocks.isActionLine(text) ||
            CouponTextBlocks.isChromeLine(text) ||
            CouponTextBlocks.isExpiryLine(text) ||
            CouponTextBlocks.looksLikeSelectedCardOfferLine(text)
        ) {
            return false
        }
        val normalized = normalize(text)
        if (normalized in GENERIC_DESCRIPTION_ANCHORS) return false
        val hasLetter = normalized.any(Char::isLetter)
        val hasBrandShape = Regex("""\b[a-z]{2,}\s*\d+[a-z0-9]*\b""").containsMatchIn(normalized) ||
            Regex("""\b[a-z0-9]{3,}(?:\s+[a-z0-9]{2,}){0,3}\b""").matches(normalized)
        return hasLetter && hasBrandShape
    }

    private fun isOrderedGroup(
        store: OcrTextSpan,
        offer: OcrTextSpan,
        noCode: OcrTextSpan,
        action: OcrTextSpan
    ): Boolean {
        val storeY = centerY(store.boundingBox)
        val offerY = centerY(offer.boundingBox)
        val noCodeY = centerY(noCode.boundingBox)
        val actionY = centerY(action.boundingBox)
        return storeY <= offerY + OwnershipGeometryConfig.ROW_BUCKET_PX &&
            offerY <= noCodeY + OwnershipGeometryConfig.ROW_BUCKET_PX &&
            noCodeY <= actionY + OwnershipGeometryConfig.ROW_BUCKET_PX
    }

    private fun paddedBounds(source: Bitmap, spans: List<OcrTextSpan>, padding: Int): Rect? {
        if (spans.isEmpty()) return null
        val left = (spans.minOf { it.boundingBox.left } - padding).coerceAtLeast(0)
        val top = (spans.minOf { it.boundingBox.top } - padding).coerceAtLeast(0)
        val right = (spans.maxOf { it.boundingBox.right } + padding).coerceAtMost(source.width)
        val bottom = (spans.maxOf { it.boundingBox.bottom } + padding).coerceAtMost(source.height)
        if (right <= left || bottom <= top) return null
        return Rect(left, top, right, bottom)
    }

    private fun scoreNoCodeGroup(source: Bitmap, spans: List<OcrTextSpan>, bounds: Rect): Int {
        val centerDistance = abs(centerY(bounds) - source.height / 2)
        val compactHeightBonus = (OwnershipGeometryConfig.MAX_GROUP_HEIGHT_PX - bounds.height()).coerceAtLeast(0) / 20
        val centerBonus = (source.height / 2 - centerDistance).coerceAtLeast(0) / 80
        val horizontalSpreadPenalty = spans.map { centerX(it.boundingBox) }
            .let { centers -> (centers.maxOrNull().orZero() - centers.minOrNull().orZero()) / 80 }
        val sequenceGapPenalty = spans
            .zipWithNext { first, second ->
                (
                    centerY(second.boundingBox) -
                        centerY(first.boundingBox) -
                        OwnershipGeometryConfig.MAX_EXPECTED_ROW_GAP_PX
                    ).coerceAtLeast(0)
            }
            .sum() / 40
        val textBonus = spans.map { span ->
            when {
                CouponTextBlocks.isNoCodeLine(span.text) -> 8
                CouponTextBlocks.isActionLine(span.text) -> 5
                CouponTextBlocks.looksLikeSelectedCardOfferLine(span.text) -> 5
                else -> 3
            }
        }.sum()
        return textBonus + compactHeightBonus + centerBonus - horizontalSpreadPenalty - sequenceGapPenalty
    }

    private fun confidenceForScore(score: Int): Float {
        return (score / 40f).coerceIn(
            CouponOwnershipConfig.LOW_CONFIDENCE_BOUND,
            CouponOwnershipConfig.HIGH_CONFIDENCE_BOUND
        )
    }

    private fun normalize(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun centerY(rect: Rect): Int = (rect.top + rect.bottom) / 2

    private fun centerX(rect: Rect): Int = (rect.left + rect.right) / 2

    private fun Int?.orZero(): Int = this ?: 0

    private companion object {
        private val GENERIC_DESCRIPTION_ANCHORS = setOf(
            "coupon",
            "offer",
            "details",
            "redeem",
            "cashback",
            "valid",
            "expires",
            "prime",
            "more",
            "with"
        )
    }
}
