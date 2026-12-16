package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.ocr.OcrTextSpan

object CandidateCropBoundaryValidator {
    const val MIXED_CANDIDATE_CROP = "MIXED_CANDIDATE_CROP"

    /** A currency glyph in a letter-only logo is not a second price. Require a separate
     * aligned caption repeated in the actual offer, and revalidate every other span. */
    internal fun reviewAnchors(spans: List<OcrTextSpan>, width: Int, height: Int): List<OcrTextSpan> {
        val original = validate(spans, width, height)
        if (original !is CandidateCropBoundaryDecision.ReviewRequired) return spans
        val logo = spans.singleOrNull { Regex("""[$₹€£]\p{L}+""").matches(it.text) } ?: return spans
        val offer = spans.singleOrNull { it.text.any(Char::isDigit) &&
            CouponOcrRoleClassifier.hasCandidateOffer(it.text) } ?: return spans
        val caption = spans.singleOrNull {
            it.text.isNotBlank() && it.text.all(Char::isLetter) && it.text.length > 2 &&
                offer.text.endsWith(" " + it.text, true) && it.boundingBox.left >= logo.boundingBox.right &&
                it.boundingBox.top >= offer.boundingBox.bottom &&
                it.boundingBox.centerY() in logo.boundingBox.top..logo.boundingBox.bottom
        } ?: return spans
        if (logo.boundingBox.height() > caption.boundingBox.height() ||
            caption.boundingBox.top - offer.boundingBox.bottom > offer.boundingBox.height()) return spans
        return spans - logo
    }

    fun validate(
        spans: List<OcrTextSpan>,
        cropWidth: Int,
        cropHeight: Int
    ): CandidateCropBoundaryDecision {
        val bundles = CouponBundleSeedGenerator.generate(spans, cropWidth, cropHeight)
        return if (bundles.size > 1) {
            CandidateCropBoundaryDecision.ReviewRequired(MIXED_CANDIDATE_CROP, bundles.size)
        } else {
            CandidateCropBoundaryDecision.Clean(bundles.singleOrNull()?.bundleId)
        }
    }
}

sealed interface CandidateCropBoundaryDecision {
    data class Clean(val bundleId: String?) : CandidateCropBoundaryDecision
    data class ReviewRequired(val reason: String, val bundleCount: Int) : CandidateCropBoundaryDecision
}
