package com.example.coupontracker.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CouponEvidenceUiParserTest {
    @Test
    fun `parses owned OCR candidate evidence for review UI`() {
        val model = CouponEvidenceUiParser.parse(
            """
            {
              "stage": "owned_ocr_candidate_field_extraction",
              "groupId": "group_be10x",
              "signal": "OCR_NO_CODE_CLUSTER",
              "groupType": "MODAL",
              "proofReason": "no_code_cluster",
              "ownershipConfidence": 0.86,
              "fieldCandidates": [
                {"field":"STORE","text":"BE 10X","supportCount":1,"exactCodeEvidence":false},
                {"field":"CODE","text":"NO_CODE_NEEDED","supportCount":1,"exactCodeEvidence":true}
              ]
            }
            """.trimIndent()
        )

        assertTrue(model.hasStructuredReviewData)
        assertEquals("OCR_NO_CODE_CLUSTER", model.ownership?.source)
        assertEquals("MODAL", model.ownership?.groupType)
        assertEquals(0.86f, model.ownership?.confidence ?: 0f, 0.001f)
        assertEquals(2, model.fieldCandidates.size)
        assertEquals("BE 10X", model.fieldCandidates[0].text)
        assertEquals("NO_CODE_NEEDED", model.fieldCandidates[1].text)
    }

    @Test
    fun `parses typed ownership proof evidence`() {
        val model = CouponEvidenceUiParser.parse(
            """
            {
              "stage": "detected_crop_ownership",
              "ownershipProof": {
                "source": "DETECTOR_REGION",
                "groupType": "CARD",
                "confidence": 0.91,
                "ambiguous": false,
                "reason": "detected_coupon_crop_complete"
              }
            }
            """.trimIndent()
        )

        assertTrue(model.hasStructuredReviewData)
        assertEquals("DETECTOR_REGION", model.ownership?.source)
        assertEquals("CARD", model.ownership?.groupType)
        assertFalse(model.ownership?.ambiguous ?: true)
        assertEquals("detected_coupon_crop_complete", model.ownership?.reason)
    }

    @Test
    fun `ignores legacy non json evidence`() {
        val model = CouponEvidenceUiParser.parse("source=single_detected_crop_ocr_only")

        assertFalse(model.hasStructuredReviewData)
        assertNull(model.ownership)
        assertTrue(model.fieldCandidates.isEmpty())
    }
}
