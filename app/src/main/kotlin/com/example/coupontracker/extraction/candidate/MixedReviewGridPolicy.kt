package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.ocr.BoundedOcrLine
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.OcrTextSpan

/** Identifies a separate inactive section without promoting a detector rectangle to an owned crop. */
internal object MixedReviewGridPolicy {
    private val heading = Regex("""(?i)expired (?:coupons|vouchers|offers)""")
    private val inactive = Regex("""(?i)(?:already )?expired""")
    private val action = Regex("""(?i)(?:claim|redeem|apply|shop|buy|join|sign up|activate|collect|avail|book) now""")
    private val code = Regex("""[A-Z0-9]+(?:-[A-Z0-9]+)*""")
    private val quantity = Regex("""(?i)(?:buy\s+)?\d+\s*@\s*\p{Sc}?\d[\d,.]*(?:/-?)?""")
    private val discount = Regex("""(?i)\d[\d,.]*\s*%?\s*(?:off|back)\b""")
    private val unsafe = Regex("""(?i)\b(?:expired|expires|enter|login|password|otp|email|phone|terms|conditions)\b""")

    /** Layout and persisted crop OCR must pass independently. Never use a page span as a field. */
    fun readings(spans: List<OcrTextSpan>): List<BoundedOcrLine>? {
        val rows = BoundedOcrTextReconstructor.lines(spans)
        if (rows.size < 4 || !action.matches(rows.last().text) || rows.any { unsafe.containsMatchIn(it.text) }) return null
        val (merchant, offer, codeRow) = rows.takeLast(4)
        // A small, detached copy control can be recognized as a second word. Never trim a token.
        val token = when (codeRow.spanIndexes.size) {
            1 -> codeRow
            2 -> {
                val (word, icon) = codeRow.spanIndexes.map(spans::get)
                val a = word.boundingBox
                val b = icon.boundingBox
                if (icon.text.length > 3 || b.width() > b.height() * 3 / 2 ||
                    b.left - a.right < maxOf(2 * a.height(), b.width() * 2)) return null
                BoundedOcrLine(word.text, a, codeRow.spanIndexes.take(1))
            }
            else -> return null
        }
        if (merchant.text.count(Char::isLetter) < 2 || CouponOcrRoleClassifier.isOfferExcluded(merchant.text) ||
            (!quantity.matches(offer.text) && (!discount.containsMatchIn(offer.text) ||
                CouponOcrRoleClassifier.isOfferExcluded(offer.text))) ||
            token.text.length !in 4..32 || !code.matches(token.text) || token.text.none(Char::isLetter) ||
            CouponOcrRoleClassifier.isOfferExcluded(token.text) ||
            rows.takeLast(4).zipWithNext().any { (a, b) -> a.bounds.bottom > b.bounds.top } ||
            rows.dropLast(1).any { action.matches(it.text) } ||
            rows.dropLast(2).any { it.text == token.text } ||
            rows.dropLast(3).any { discount.containsMatchIn(it.text) || quantity.matches(it.text) ||
                CouponOcrRoleClassifier.isStandaloneCodeToken(it.text) }
        ) return null
        return listOf(merchant, offer, token)
    }

    /** All non-clipped primary cards still need independent direct measurements and shared anchors. */
    fun activeCells(
        prior: List<PixelBounds>, cells: List<PixelBounds>, spans: List<OcrTextSpan>,
        viewport: PixelBounds, source: PixelBounds, padding: Int
    ): List<PixelBounds>? {
        val header = BoundedOcrTextReconstructor.lines(spans).singleOrNull { heading.matches(it.text) } ?: return null
        val active = cells.filter { it.bottom < header.bounds.top }
        val expired = cells.filter { it.top > header.bounds.bottom }
        if (active.isEmpty() || expired.isEmpty() || active.size + expired.size != cells.size) return null
        if (expired.any { box ->
                val text = spans.textInside(box).lines()
                !inactive.matches(text.last()) || text.any { action.matches(it) }
            }) return null
        val lastRow = expired.maxOf { it.bottom }
        if (prior.any { box ->
                bottomClipped(box, viewport, source) && (box.top <= lastRow ||
                    cells.any { box.intersection(it) != null }) ||
                    !bottomClipped(box, viewport, source) && cells.none { box.intersection(it) != null }
            }) return null
        for (cell in active) {
            val outer = CropPaddingPolicy.padded(cell, source.width, source.height, emptyList(), padding)
            if (outer.bottom >= header.bounds.top ||
                (prior + cells).any { cell.intersection(it) == null && outer.intersection(it) != null }
            ) return null
        }
        return active
    }

    fun bottomClipped(box: PixelBounds, viewport: PixelBounds, source: PixelBounds): Boolean =
        CouponEnclosureCompletenessPolicy.classifyMeasuredBounds(box, true, viewport, source) ==
            CandidateCompleteness.PARTIAL_BOTTOM
}
