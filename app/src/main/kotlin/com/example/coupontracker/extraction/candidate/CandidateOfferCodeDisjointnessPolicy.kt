package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.util.RedeemCodeSanitizer

/** Exact code tokens may not be consumed by accepted offer text or offer-role spans. */
object CandidateOfferCodeDisjointnessPolicy {
    fun requiresAdjudication(offer: String?, code: String?): Boolean {
        val token = code?.let(RedeemCodeSanitizer::comparisonKey)?.takeIf { it.length >= 4 }
            ?: return false
        return offer.orEmpty().split(NON_ALPHANUMERIC)
            .mapNotNull(RedeemCodeSanitizer::comparisonKey)
            .any { it == token }
    }

    fun resolvedBy(
        projection: CandidateOcrRoleProjection,
        exactCropOwnedCode: String? = projection.code
    ): Boolean {
        val offerIds = projection.spanIdsByField["OFFER"].orEmpty().toSet()
        val codeIds = projection.spanIdsByField["CODE"].orEmpty().toSet()
        return offerIds.intersect(codeIds).isEmpty() &&
            !requiresAdjudication(projection.offer, exactCropOwnedCode)
    }

    private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}_-]+")
}
