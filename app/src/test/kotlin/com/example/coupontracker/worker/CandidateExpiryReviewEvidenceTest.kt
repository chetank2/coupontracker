package com.example.coupontracker.worker

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.candidate.CandidateFieldProposal
import com.example.coupontracker.extraction.candidate.CandidateFieldProposalSource
import com.example.coupontracker.ocr.OcrTextSpan
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateExpiryReviewEvidenceTest {
    private val service = CandidateCropExtractionService(mockk(relaxed = true), mockk(relaxed = true))

    @Test
    fun `unresolved relative hours retains owned rejected expiry and accepted crop evidence`() {
        val spans = listOf(
            OcrTextSpan("Merchant", Rect(10, 10, 150, 35), 0.95f),
            OcrTextSpan("Save twenty percent", Rect(10, 45, 240, 70), 0.95f),
            OcrTextSpan("Expires in 01 hour", Rect(10, 80, 230, 105), 0.95f)
        )
        val ids = listOf("crop-S1", "crop-S2", "crop-S3")

        val evidence = service.buildEvidence(
            sessionId = "session",
            candidateId = "candidate",
            cropOcr = spans.joinToString("\n") { it.text },
            store = "Merchant",
            offer = "Save twenty percent",
            code = null,
            codeState = Coupon.CodeState.UNKNOWN,
            expiry = null,
            timestampSource = "IMPORT_TIME_LOW",
            timestampConfidence = 0.1,
            spans = spans,
            cropWidth = 300,
            cropHeight = 150,
            now = 123L,
            fieldProposals = listOf(
                CandidateFieldProposal(
                    fieldType = "STORE",
                    value = spans[0].text,
                    source = CandidateFieldProposalSource.VLM_SPAN_ROLE,
                    supported = true,
                    status = "ACCEPTED"
                ),
                CandidateFieldProposal(
                    fieldType = "OFFER",
                    value = spans[1].text,
                    source = CandidateFieldProposalSource.VLM_SPAN_ROLE,
                    supported = true,
                    status = "ACCEPTED"
                ),
                CandidateFieldProposal(
                    fieldType = "EXPIRY",
                    value = spans.last().text,
                    source = CandidateFieldProposalSource.VLM_SPAN_ROLE,
                    supported = true,
                    status = "ACCEPTED"
                )
            ),
            ocrSpanIds = ids,
            acceptedSpanIdsByField = mapOf(
                "STORE" to listOf(ids[0]),
                "OFFER" to listOf(ids[1]),
                "EXPIRY" to listOf(ids[2])
            ),
            expiryReviewReason = "RELATIVE_HOURS_UNSUPPORTED"
        )

        val expiry = evidence.single { it.fieldType == "EXPIRY" }
        assertEquals("REJECTED", expiry.status)
        assertEquals("RELATIVE_HOURS_UNSUPPORTED", expiry.reason)
        assertTrue(expiry.ocrSpanIdsJson, expiry.ocrSpanIdsJson.contains(ids.last()))
        assertFalse(evidence.any { it.fieldType == "EXPIRY" && it.status == "ACCEPTED" })
        assertEquals("ACCEPTED", evidence.single { it.fieldType == "STORE" }.status)
        assertEquals("ACCEPTED", evidence.single { it.fieldType == "OFFER" }.status)
        assertEquals("ACCEPTED", evidence.single { it.fieldType == "RAW_CROP_OCR" }.status)
    }
}
