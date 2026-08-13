package com.example.coupontracker.worker

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.candidate.CandidateCropVisualStateVerifier
import com.example.coupontracker.extraction.candidate.CandidateFieldProposal
import com.example.coupontracker.extraction.candidate.CandidateFieldProposalSource
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.ocr.BoxedOcrResult
import io.mockk.mockk
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.test.runTest
import android.graphics.Bitmap
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@RunWith(RobolectricTestRunner::class)
class CandidateCropExtractionServiceTest {
    private val ocrEngine = mockk<OcrEngine>()
    private val visualVerifier = mockk<CandidateCropVisualStateVerifier>()
    private val service = CandidateCropExtractionService(ocrEngine, visualVerifier)

    @Test
    fun `mixed crop stops before visual model verification`() = runTest {
        val spans = listOf(
            OcrTextSpan("Save 20% today", Rect(20, 30, 260, 55), 0.95f),
            OcrTextSpan("Code: FIRST20", Rect(20, 70, 260, 95), 0.95f),
            OcrTextSpan("Free delivery offer", Rect(20, 330, 260, 355), 0.95f),
            OcrTextSpan("Code: SECOND22", Rect(20, 370, 260, 395), 0.95f)
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            spans.joinToString("\n") { it.text },
            spans,
            "TEST"
        )
        val bitmap = Bitmap.createBitmap(300, 450, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap,
            null,
            boundaryValidated = true,
            ownershipAmbiguous = false
        )
        bitmap.recycle()

        assertTrue(analysis is CandidateCropReviewAnalysis)
        analysis as CandidateCropReviewAnalysis
        assertEquals(2, analysis.boundaryDecision.bundleCount)
        assertFalse(analysis.cropOcr.isBlank())
        assertEquals(spans, analysis.spans)
        coVerify(exactly = 0) { visualVerifier.verify(any(), any()) }
    }

    @Test
    fun `mixed crop raw evidence retains all bounded spans as diagnostic only`() {
        val spans = listOf(
            OcrTextSpan("Save 20% today", Rect(20, 30, 260, 55), 0.95f),
            OcrTextSpan("Code: FIRST20", Rect(20, 70, 260, 95), 0.95f),
            OcrTextSpan("Free delivery offer", Rect(20, 330, 260, 355), 0.95f),
            OcrTextSpan("Code: SECOND22", Rect(20, 370, 260, 395), 0.95f)
        )

        val evidence = service.buildRawCropEvidence(
            sessionId = "session",
            candidateId = "candidate",
            cropOcr = spans.joinToString("\n") { it.text },
            spans = spans,
            cropWidth = 300,
            cropHeight = 450,
            now = 123L,
            diagnosticReason = "MIXED_CANDIDATE_CROP"
        )

        assertEquals("RAW_CROP_OCR", evidence.fieldType)
        assertEquals("OBSERVED", evidence.status)
        assertEquals("MIXED_CANDIDATE_CROP", evidence.reason)
        spans.indices.forEach { index ->
            assertTrue(evidence.ocrSpanIdsJson.contains("session-candidate-crop-$index"))
        }
    }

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
