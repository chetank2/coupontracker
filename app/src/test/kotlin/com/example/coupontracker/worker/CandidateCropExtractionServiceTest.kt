package com.example.coupontracker.worker

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.candidate.CandidateCropVisualStateVerifier
import com.example.coupontracker.extraction.candidate.CandidateFieldProposal
import com.example.coupontracker.extraction.candidate.CandidateFieldProposalSource
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ocr.OcrTextSpan
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateCropExtractionServiceTest {
    private val service = CandidateCropExtractionService(
        ocrEngine = mockk<OcrEngine>(),
        visualStateVerifier = mockk<CandidateCropVisualStateVerifier>()
    )

    @Test
    fun `spatial conflict counters remain crop scoped`() {
        assertEquals(1, service.labeledCodeCandidates("Coupon code: SAVE50").size)
        assertEquals(
            2,
            service.labeledCodeCandidates("Code SAVE50\nPromo code OTHER20").size
        )
        assertEquals(
            2,
            service.expirySignalCount("Expires in 2 days\nValid till 31/12/2026")
        )
    }

    @Test
    fun `evidence references candidate crop spans and grounded absence`() {
        val spans = listOf(
            OcrTextSpan("Example Store", Rect(0, 0, 100, 20), 0.95f),
            OcrTextSpan("No code needed", Rect(0, 30, 100, 50), 0.93f)
        )

        val evidence = service.buildEvidence(
            sessionId = "session",
            candidateId = "candidate",
            cropOcr = "Example Store\nNo code needed",
            store = "Example Store",
            offer = null,
            code = null,
            codeState = Coupon.CodeState.NO_CODE_NEEDED,
            expiry = null,
            timestampSource = "EXIF_HIGH",
            timestampConfidence = 1.0,
            spans = spans,
            cropWidth = 100,
            cropHeight = 100,
            now = 123L
        )

        val code = evidence.single { it.fieldType == "CODE" }
        assertEquals("candidate", code.candidateId)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, code.absenceState)
        assertEquals("ACCEPTED", code.status)
        assertTrue(code.ocrSpanIdsJson.contains("session-candidate-crop-1"))
        assertNotNull(code.cropRelativeBoundsJson)
        assertEquals("OCR", code.source)
    }

    @Test
    fun `typed accepted field proposal retains crop span ownership`() {
        val spans = listOf(OcrTextSpan("Example Store", Rect(0, 0, 100, 20), 0.95f))
        val evidence = service.buildEvidence(
            sessionId = "session",
            candidateId = "candidate",
            cropOcr = "Example Store",
            store = "Example Store",
            offer = null,
            code = null,
            codeState = Coupon.CodeState.UNKNOWN,
            expiry = null,
            timestampSource = "IMPORT_TIME_LOW",
            timestampConfidence = 0.2,
            spans = spans,
            cropWidth = 100,
            cropHeight = 100,
            now = 123L,
            fieldProposals = listOf(
                CandidateFieldProposal(
                    fieldType = "STORE",
                    value = "Example Store",
                    source = CandidateFieldProposalSource.ROLE_RESOLVER,
                    supported = true,
                    status = "ACCEPTED"
                )
            )
        )

        val store = evidence.single { it.fieldType == "STORE" }
        assertTrue(store.ocrSpanIdsJson.contains("session-candidate-crop-0"))
        assertNotNull(store.cropRelativeBoundsJson)
        assertEquals("ROLE_RESOLVER", store.extractionStrategy)
    }
}
