package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateCropVisualStateVerifierTest {
    private val crop = mockk<Bitmap>(relaxed = true)

    @Test
    fun `verified visual states contain no exact VLM values`() = runTest {
        val result = verifier(validPresentCodeResponse()).verify(
            crop,
            authority(exactCode = "SAVE50")
        )

        assertTrue(result is CandidateVisualVerification.Verified)
        assertEquals(VisualDiagnosticOutcome.SUCCESS_WITH_RESULT, result.toDiagnostic().outcome)
        val rows = CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result, now = 10L)
        assertEquals(6, rows.size)
        assertTrue(rows.all { it.source == CandidateVisualEvidenceMapper.SOURCE })
        assertTrue(rows.all { it.proposedValue == null })
        assertTrue(rows.all { it.status == "ACCEPTED" })
        assertEquals(
            Coupon.CodeState.PRESENT,
            rows.first { it.fieldType == "CODE" }.absenceState
        )
    }

    @Test
    fun `OCR exact code contradicting VLM no-code routes to review`() = runTest {
        val result = verifier(
            compactResponse(codeState = Coupon.CodeState.NO_CODE_NEEDED, codeVisible = true)
        ).verify(crop, authority(exactCode = "SAVE50"))

        assertTrue(result is CandidateVisualVerification.ReviewRequired)
        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.reason.contains("OCR_CODE_CONTRADICTS_VLM_NO_CODE_STATE"))
        val rows = CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result)
        assertTrue(rows.all { it.status == "REJECTED" })
        assertTrue(rows.all { it.proposedValue == null })
    }

    @Test
    fun `visual no-code and expiry absence persist as typed state without exact values`() = runTest {
        val result = verifier(
            compactResponse(codeState = Coupon.CodeState.NO_CODE_NEEDED, codeVisible = true)
        ).verify(
            crop,
            CandidateCropOcrAuthority(
                rawText = "Fresh Mart\nFlat 50 off groceries\nNo code needed",
                exactCode = null,
                noCodeGrounded = true,
                expiryGrounded = false
            )
        )

        assertTrue(result is CandidateVisualVerification.Verified)
        val rows = CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result)
        assertEquals(
            Coupon.CodeState.NO_CODE_NEEDED,
            rows.first { it.fieldType == "CODE" }.absenceState
        )
        assertEquals(
            Coupon.ExpiryState.NOT_VISIBLE,
            rows.first { it.fieldType == "EXPIRY" }.absenceState
        )
        assertTrue(rows.all { it.proposedValue == null })
    }

    @Test
    fun `OCR expiry contradicting VLM not-visible routes to review`() = runTest {
        val result = verifier(validPresentCodeResponse()).verify(
            crop,
            authority(exactCode = "SAVE50", expiryGrounded = true)
        )

        assertTrue(result is CandidateVisualVerification.ReviewRequired)
        assertTrue(
            (result as CandidateVisualVerification.ReviewRequired).reason
                .contains("OCR_EXPIRY_CONTRADICTS_VLM_NOT_VISIBLE_STATE")
        )
    }

    @Test
    fun `unsupported VLM exact code is diagnostic only and routes to review`() = runTest {
        val response = """
            {"ls":"COMPLETE","sv":true,"dv":true,"cs":"PRESENT","cv":true,
             "c":"HALLUCINATED99","es":"NOT_VISIBLE","ev":false,"conf":0.9}
        """.trimIndent()

        val result = verifier(response).verify(crop, authority(exactCode = null))

        assertTrue(result is CandidateVisualVerification.ReviewRequired)
        val state = (result as CandidateVisualVerification.ReviewRequired).state
        assertTrue(
            state?.contradictionReasons.orEmpty()
                .contains("VLM_EXACT_TEXT_NOT_SUPPORTED_BY_CROP_OCR:CODE")
        )
        CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result).forEach {
            assertNull(it.proposedValue)
        }
    }

    @Test
    fun `disabled VLM routes to review without inference`() = runTest {
        var called = false
        val verifier = CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Unavailable("VLM_DISABLED") },
            inference = { _, _ -> called = true; validPresentCodeResponse() }
        )

        val result = verifier.verify(crop, authority(exactCode = "SAVE50"))

        assertEquals("VLM_DISABLED", (result as CandidateVisualVerification.ReviewRequired).reason)
        assertEquals(VisualDiagnosticOutcome.DISABLED, result.toDiagnostic().outcome)
        assertTrue(!called)
    }

    @Test
    fun `missing VLM model routes to review`() = runTest {
        val verifier = CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Unavailable("VLM_MODEL_MISSING") },
            inference = { _, _ -> validPresentCodeResponse() }
        )

        val result = verifier.verify(crop, authority(exactCode = "SAVE50"))

        assertEquals("VLM_MODEL_MISSING", (result as CandidateVisualVerification.ReviewRequired).reason)
        assertEquals(VisualDiagnosticOutcome.UNAVAILABLE, result.toDiagnostic().outcome)
    }

    @Test
    fun `malformed VLM response routes to review`() = runTest {
        val result = verifier("not-json").verify(crop, authority(exactCode = "SAVE50"))

        val reason = (result as CandidateVisualVerification.ReviewRequired).reason
        assertTrue(reason.startsWith("VLM_MALFORMED_RESPONSE"))
        assertTrue(!reason.endsWith("IllegalArgumentException"))
        assertEquals(VisualDiagnosticOutcome.MALFORMED, result.toDiagnostic().outcome)
    }

    @Test
    fun `VLM timeout routes to review`() = runTest {
        val verifier = CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Available },
            inference = { _, _ -> delay(100); validPresentCodeResponse() },
            runtimePolicy = VisionRuntimePolicy(
                fieldLabelResponseTimeoutMs = 5L,
                fieldLabelTimeoutGraceMs = 0L,
                layoutResponseTimeoutMs = 5L,
                layoutMaxImageEdge = 384,
                layoutDetectorTimeoutMs = 5L
            )
        )

        val result = verifier.verify(crop, authority(exactCode = "SAVE50"))

        assertEquals("VLM_TIMEOUT", (result as CandidateVisualVerification.ReviewRequired).reason)
        assertEquals(VisualDiagnosticOutcome.TIMEOUT, result.toDiagnostic().outcome)
    }

    @Test
    fun `exact crop owned code and expiry with trusted boundary skip visual verification`() {
        assertTrue(
            !CandidateVisualStateRequirement.isRequired(
                exactCodeCropOwned = true,
                expiryCropOwned = true,
                boundaryValidated = true,
                ownershipAmbiguous = false
            )
        )
    }

    @Test
    fun `absence or unresolved ownership requires visual verification`() {
        assertTrue(
            CandidateVisualStateRequirement.isRequired(
                exactCodeCropOwned = false,
                expiryCropOwned = true,
                boundaryValidated = true,
                ownershipAmbiguous = false
            )
        )
        assertTrue(
            CandidateVisualStateRequirement.isRequired(
                exactCodeCropOwned = true,
                expiryCropOwned = true,
                boundaryValidated = false,
                ownershipAmbiguous = true
            )
        )
    }

    private fun verifier(response: String): CandidateCropVisualStateVerifier =
        CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Available },
            inference = { _, _ -> response }
        )

    private fun authority(
        exactCode: String?,
        expiryGrounded: Boolean = false
    ): CandidateCropOcrAuthority = CandidateCropOcrAuthority(
        rawText = buildString {
            append("Fresh Mart\nFlat 50 off groceries\n")
            exactCode?.let { append("Code $it\n") }
            if (expiryGrounded) append("Expires on 20 August 2026")
        },
        exactCode = exactCode,
        noCodeGrounded = false,
        expiryGrounded = expiryGrounded
    )

    private fun validPresentCodeResponse(): String = compactResponse(
        codeState = Coupon.CodeState.PRESENT,
        codeVisible = true
    )

    private fun compactResponse(codeState: String, codeVisible: Boolean): String =
        """
        {"ls":"COMPLETE","sv":true,"dv":true,"cs":"$codeState","cv":$codeVisible,
         "es":"NOT_VISIBLE","ev":false,"conf":0.9}
        """.trimIndent()
}
