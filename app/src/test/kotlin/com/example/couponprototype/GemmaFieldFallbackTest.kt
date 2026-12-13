package com.example.couponprototype

import kotlinx.coroutines.test.runTest
import android.graphics.Rect
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GemmaFieldFallbackTest {
    private val trusted = RegionProposal(
        "a", Rect(10, 30, 170, 220), "measured", fieldAdmission = FieldAdmission.TRUSTED,
        closure = SurfaceClosureEvidence(
            Rect(10, 30, 11, 220), Rect(169, 30, 170, 220),
            Rect(10, 30, 170, 31), Rect(10, 219, 170, 220)
        ), admissionBasis = AdmissionBasis.SURFACE_CLOSURE_VERIFIED
    )
    private val bounds = Rect(1, 2, 100, 20)
    private val evidence = listOf(OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, "shown", bounds, 0))
    private fun supported(text: String) = FieldDiagnostic(FieldDiagnosticState.SUPPORTED, text, evidence = evidence)
    private val open = FieldDiagnostic(FieldDiagnosticState.UNRESOLVED, failure = FieldFailureReason.STORE_AMBIGUOUS)
    private val missing = FieldDiagnostic(FieldDiagnosticState.NO_VALUE_EMITTED, evidence = evidence)
    private val row = CandidateResult(
        trusted, CandidateFieldDiagnostics(
            open, supported("Offer"), missing, missing, FieldParseResult(),
            RedeemCodeState.NOT_VISIBLE, "Use now", ExpiryState.NOT_PRINTED
        ),
        OcrRead("mlkit", listOf(OcrLine("Shop", bounds), OcrLine("Offer", Rect(1, 25, 90, 50)))),
        OcrRead("tess", emptyList())
    )
    private val complete = row.copy(diagnostics = row.diagnostics.copy(store = supported("Shop")))
    @Test fun lockedAndUnsafeRowsDoNotCallTheModel() = runTest {
        val untrusted = row.copy(proposal = RegionProposal("u", trusted.bounds, "measured"),
            diagnostics = row.diagnostics.copy(expiryState = null))
        val noIdentity = row.copy(diagnostics = row.diagnostics.copy(description = open))
        for (candidate in listOf(complete, noIdentity, untrusted)) {
            assertTrue(GemmaFieldFallback.suggest(candidate) { fail("Unexpected request"); null }.isEmpty())
        }
    }

    @Test fun exactPointersAndUniqueEchoesOnly() = runTest {
        val valid = mapOf("store" to listOf(0))
        assertEquals(valid, GemmaFieldFallback.suggest(row) { """{"store":["a:0"]}""" })
        assertEquals(valid, GemmaFieldFallback.suggest(row) { """{"store":["Shop"]}""" })
        val duplicate = row.copy(mlkit = OcrRead("mlkit", row.mlkit.lines + OcrLine("Shop", bounds)))
        assertTrue(GemmaFieldFallback.suggest(duplicate) { """{"store":["Shop"]}""" }.isEmpty())
        listOf(
            """{"store":["b:0"]}""", """{"store":["a:99"]}""", """{"store":"Shop"}""",
            """{"store":[1]}""", """{"store":["a:0","a:1"]}""", """{"store":[],"expiry":[]}""",
            """{"store":[],"store":[]}""", """{"store":[],"bounds":[]}""", """{"store":null}""",
            """{"store":["invented"]}""", "{}", "invalid", " ".repeat(513)
        ).forEach { bad ->
            assertTrue(bad, GemmaFieldFallback.suggest(row) { bad }.isEmpty())
        }
        val fields = setOf("store", "description")
        val ids = mapOf("a:0" to 0, "a:1" to 1)
        assertNull(GemmaFieldFallback.parse("""{"store":["a:0"],"description":["a:0"]}""", fields, ids))
        assertNull(GemmaFieldFallback.parse("""{"store":[],"description":["a:1","a:0"]}""", fields, ids))
        assertNull(GemmaFieldFallback.parse("""{"store":["a:0"],"description":["Offer"]}""", fields, ids))
        assertEquals(CandidateReviewOutcome.NEEDS_REVIEW, row.reviewCandidate()?.outcome)
    }

    @Test fun unavailableAndFailedModelsPreserveReviewAndCancellationEscapes() = runTest {
        assertTrue(GemmaFieldFallback.suggest(row) { null }.isEmpty())
        assertTrue(GemmaFieldFallback.suggest(row) { throw java.util.concurrent.TimeoutException() }.isEmpty())
        assertTrue(GemmaFieldFallback.suggest(row) { throw UnsatisfiedLinkError() }.isEmpty())
        try {
            GemmaFieldFallback.suggest(row) { throw CancellationException() }
            fail("Swallowed cancellation")
        } catch (_: CancellationException) {
            assertEquals(CandidateReviewOutcome.NEEDS_REVIEW, row.reviewCandidate()?.outcome)
        }
    }
}
