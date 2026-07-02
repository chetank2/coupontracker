package com.example.coupontracker.extraction.vision

import org.json.JSONObject

data class OcrTargetedFallbackEvidence(
    val isOcrTargetedFallback: Boolean,
    val ambiguous: Boolean,
    val singleCardBoundaryProven: Boolean
) {
    val unprovenBoundary: Boolean
        get() = isOcrTargetedFallback && !singleCardBoundaryProven

    val reviewOnly: Boolean
        get() = ambiguous || unprovenBoundary

    companion object {
        fun from(visionInput: VisionFieldMergeInput): OcrTargetedFallbackEvidence {
            val isFallback = visionInput.source == OCR_TARGETED_FALLBACK_SOURCE
            if (!isFallback) {
                return OcrTargetedFallbackEvidence(
                    isOcrTargetedFallback = false,
                    ambiguous = false,
                    singleCardBoundaryProven = false
                )
            }
            val fallback = visionInput.debugEvidence
                ?.let { evidence ->
                    runCatching { JSONObject(evidence).optJSONObject("ocrTargetedFallback") }.getOrNull()
                }
            return OcrTargetedFallbackEvidence(
                isOcrTargetedFallback = true,
                ambiguous = fallback?.optBoolean("ambiguous", false) == true,
                singleCardBoundaryProven = fallback?.optBoolean("singleCardBoundaryProven", false) == true
            )
        }

        const val OCR_TARGETED_FALLBACK_SOURCE = "ocr_targeted_fallback"
    }
}
