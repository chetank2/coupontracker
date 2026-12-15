package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.ocr.OcrTextSpan

object CandidateCropBoundaryValidator {
    const val MIXED_CANDIDATE_CROP = "MIXED_CANDIDATE_CROP"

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
