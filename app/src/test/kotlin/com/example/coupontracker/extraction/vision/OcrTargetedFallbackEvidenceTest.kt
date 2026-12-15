package com.example.coupontracker.extraction.vision

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTargetedFallbackEvidenceTest {

    @Test
    fun `non fallback input is trusted-neutral`() {
        val evidence = OcrTargetedFallbackEvidence.from(input(source = "layout"))

        assertFalse(evidence.isOcrTargetedFallback)
        assertFalse(evidence.ambiguous)
        assertFalse(evidence.singleCardBoundaryProven)
        assertFalse(evidence.unprovenBoundary)
        assertFalse(evidence.reviewOnly)
    }

    @Test
    fun `fallback without proof is review only`() {
        val evidence = OcrTargetedFallbackEvidence.from(
            input(
                debugEvidence = JSONObject()
                    .put(
                        "ocrTargetedFallback",
                        JSONObject()
                            .put("ambiguous", false)
                            .put("singleCardBoundaryProven", false)
                    )
                    .toString()
            )
        )

        assertTrue(evidence.isOcrTargetedFallback)
        assertFalse(evidence.ambiguous)
        assertFalse(evidence.singleCardBoundaryProven)
        assertTrue(evidence.unprovenBoundary)
        assertTrue(evidence.reviewOnly)
    }

    @Test
    fun `fallback with proof is not review only`() {
        val evidence = OcrTargetedFallbackEvidence.from(
            input(
                debugEvidence = JSONObject()
                    .put(
                        "ocrTargetedFallback",
                        JSONObject()
                            .put("ambiguous", false)
                            .put("singleCardBoundaryProven", true)
                    )
                    .toString()
            )
        )

        assertEquals(true, evidence.singleCardBoundaryProven)
        assertFalse(evidence.reviewOnly)
    }

    private fun input(
        source: String = OcrTargetedFallbackEvidence.OCR_TARGETED_FALLBACK_SOURCE,
        debugEvidence: String? = null
    ): VisionFieldMergeInput {
        return VisionFieldMergeInput(
            usedTargetedCrop = true,
            source = source,
            normalizedBoundsJson = null,
            pixelCrop = null,
            layoutState = null,
            debugEvidence = debugEvidence
        )
    }
}
