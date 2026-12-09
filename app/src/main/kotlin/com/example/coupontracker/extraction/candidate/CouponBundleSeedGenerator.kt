package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.OcrTextSpan
import kotlin.math.abs

/**
 * Partitions bounded OCR into stable, spatial coupon bundles. Text suggests
 * anchors; only existing OCR bounds define the returned seed geometry.
 */
object CouponBundleSeedGenerator {
    fun generate(
        spans: List<OcrTextSpan>,
        sourceWidth: Int,
        sourceHeight: Int
    ): List<CouponBundleSeed> {
        require(sourceWidth > 0 && sourceHeight > 0)
        if (spans.isEmpty()) return emptyList()
        val offerAnchors = spans.indices.filter {
            OFFER_SIGNAL.containsMatchIn(spans[it].text) &&
                !CouponOcrRoleClassifier.isOfferExcluded(spans[it].text)
        }
        val anchors = offerAnchors.ifEmpty {
            spans.indices.filter { isStructuralAnchor(spans[it].text) }
        }
        if (anchors.isEmpty()) return emptyList()
        val maxGap = (sourceHeight * MAX_ANCHOR_GAP_RATIO).toInt().coerceAtLeast(MIN_GAP_PX)
        val anchorGroups = mutableListOf<MutableList<Int>>()
        anchors.sortedWith(compareBy<Int> { spans[it].centerY() }.thenBy { spans[it].centerX() })
            .forEach { index ->
                val group = anchorGroups.lastOrNull()
                val belongs = group?.any { peer ->
                    abs(spans[index].centerY() - spans[peer].centerY()) <= maxGap &&
                        horizontalAffinity(spans[index], spans[peer], sourceWidth)
                } == true
                if (belongs) group!!.add(index) else anchorGroups += mutableListOf(index)
            }
        val orderedGroups = anchorGroups.sortedWith(
            compareBy<MutableList<Int>> { group -> group.map { spans[it].centerY() }.average() }
                .thenBy { group -> group.map { spans[it].centerX() }.average() }
        )
        return orderedGroups.mapIndexedNotNull { bundleIndex, group ->
            val members = spans.indices.filter { index ->
                nearestGroup(index, orderedGroups, spans, sourceWidth, sourceHeight) === group
            }.ifEmpty { group }
            val memberText = members.map { spans[it].text }
            if (!hasBundleEvidence(memberText)) return@mapIndexedNotNull null
            CouponBundleSeed(
                bundleId = "bundle-$bundleIndex",
                bounds = members.envelope(spans),
                spanIndexes = members.toSet()
            )
        }.sortedWith(compareBy<CouponBundleSeed> { it.bounds.top }.thenBy { it.bounds.left })
            .mapIndexed { index, seed -> seed.copy(bundleId = "bundle-$index") }
    }

    /** Offer and redemption rows constrain a new pixel search, never an owned crop. */
    internal fun redemptionSearchSeeds(context: ProposalContext): List<SurfaceSearchSeed> {
        val spans = context.globalOcrSpans
        val viewport = context.contentViewport
        val lines = BoundedOcrTextReconstructor.lines(spans)
            .filter { it.bounds.top >= viewport.top && it.bounds.bottom <= viewport.bottom }
        val maxGap = (viewport.height * MAX_ANCHOR_GAP_RATIO).toInt().coerceAtLeast(MIN_GAP_PX)
        var previousRedemption = -1
        return lines.mapIndexedNotNull { index, row ->
            val action = CouponOcrRoleClassifier.redemptionAction(row.text) != null
            if (!action && !REDEMPTION_ROW.containsMatchIn(row.text)) return@mapIndexedNotNull null
            val start = previousRedemption + 1
            previousRedemption = index
            val codeRow = if (action) (start until index).lastOrNull { candidate ->
                row.bounds.top - lines[candidate].bounds.bottom in 0..maxGap &&
                    lines[candidate].spanIndexes.any {
                        CouponOcrRoleClassifier.isStandaloneCodeToken(spans[it].text)
                    }
            } else null
            val redemptionTop = lines[codeRow ?: index].bounds.top
            val offer = (start until (codeRow ?: index)).lastOrNull { candidate ->
                val line = lines[candidate]
                redemptionTop - line.bounds.bottom in 0..maxGap &&
                    (OFFER_SIGNAL.containsMatchIn(line.text) ||
                        CouponOcrRoleClassifier.hasCandidateOffer(line.text)) &&
                    !CouponTextBlocks.isPhoneStatusBarNoise(line.text) &&
                    !CouponOcrRoleClassifier.isOfferExcluded(line.text)
            } ?: return@mapIndexedNotNull null
            val first = if (action) {
                (start until offer).lastOrNull { candidate ->
                    EXPIRY_SIGNAL.containsMatchIn(lines[candidate].text) &&
                        lines[offer].bounds.top - lines[candidate].bounds.bottom <= maxGap * 2
                } ?: offer
            } else offer
            val members = lines.subList(first, index + 1).flatMap { it.spanIndexes }
            val envelope = members.envelope(spans)
            if (!viewport.contains(envelope)) return@mapIndexedNotNull null
            SurfaceSearchSeed(
                bounds = envelope,
                ocrSpanIds = members.mapTo(linkedSetOf(), context::ocrEvidenceId),
                requiredEnvelope = envelope
            )
        }
    }

    private fun isStructuralAnchor(text: String): Boolean =
        OFFER_SIGNAL.containsMatchIn(text) || CODE_SIGNAL.containsMatchIn(text) ||
            EXPIRY_SIGNAL.containsMatchIn(text) || NO_CODE_SIGNAL.containsMatchIn(text)

    private fun hasBundleEvidence(lines: List<String>): Boolean =
        lines.any { OFFER_SIGNAL.containsMatchIn(it) && !CouponOcrRoleClassifier.isOfferExcluded(it) } &&
            lines.any {
                CODE_SIGNAL.containsMatchIn(it) || EXPIRY_SIGNAL.containsMatchIn(it) ||
                    NO_CODE_SIGNAL.containsMatchIn(it)
            }

    private fun horizontalAffinity(first: OcrTextSpan, second: OcrTextSpan, width: Int): Boolean {
        val overlap = minOf(first.boundingBox.right, second.boundingBox.right) -
            maxOf(first.boundingBox.left, second.boundingBox.left)
        if (overlap > 0) return true
        return abs(first.centerX() - second.centerX()) <= width * MAX_HORIZONTAL_CENTER_GAP_RATIO
    }

    private fun nearestGroup(
        spanIndex: Int,
        groups: List<MutableList<Int>>,
        spans: List<OcrTextSpan>,
        sourceWidth: Int,
        sourceHeight: Int
    ): MutableList<Int> = groups.minBy { group ->
        val centerX = group.map { spans[it].centerX() }.average()
        val centerY = group.map { spans[it].centerY() }.average()
        val dx = (spans[spanIndex].centerX() - centerX) / sourceWidth
        val dy = (spans[spanIndex].centerY() - centerY) / sourceHeight
        dx * dx + dy * dy
    }

    private fun List<Int>.envelope(spans: List<OcrTextSpan>): PixelBounds = PixelBounds(
        minOf { spans[it].boundingBox.left }.coerceAtLeast(0),
        minOf { spans[it].boundingBox.top }.coerceAtLeast(0),
        maxOf { spans[it].boundingBox.right },
        maxOf { spans[it].boundingBox.bottom }
    )

    private fun OcrTextSpan.centerX() = (boundingBox.left + boundingBox.right) / 2
    private fun OcrTextSpan.centerY() = (boundingBox.top + boundingBox.bottom) / 2

    private const val MIN_GAP_PX = 32
    private const val MAX_ANCHOR_GAP_RATIO = 0.16
    private const val MAX_HORIZONTAL_CENTER_GAP_RATIO = 0.38
    private val REDEMPTION_ROW = Regex("""(?i)\b(?:copy|redeem\s+now|code\s*:)""")
    private val OFFER_SIGNAL = Regex("""(?i)(?:\b(?:off|discount|cashback|save|free)\b|[%₹$€£])""")
    private val CODE_SIGNAL = Regex("""(?i)\b(?:coupon|promo|voucher|redeem)?\s*code\s*[:#-]?""")
    private val EXPIRY_SIGNAL = Regex("""(?i)\b(?:expir(?:y|es|ed)|valid\s+(?:till|until|through|for|in))\b""")
    private val NO_CODE_SIGNAL = Regex("""(?i)\bno\s+(?:coupon\s+|promo\s+)?code\b""")
}

data class CouponBundleSeed(
    val bundleId: String,
    val bounds: PixelBounds,
    val spanIndexes: Set<Int>
)
