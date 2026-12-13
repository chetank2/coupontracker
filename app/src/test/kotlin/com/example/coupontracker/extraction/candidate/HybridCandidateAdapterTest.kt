package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.couponprototype.*
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.worker.CandidateCropReadyAnalysis
import com.example.coupontracker.worker.CandidateCropReviewAnalysis
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HybridCandidateAdapterTest {
    private val session = CouponProcessingSession(
        sessionId = "s", sourceType = "GALLERY", status = "EXTRACTING", pipelineVersion = "candidate-v2",
        configuredMode = "AUTHORITATIVE_REVIEW_ONLY", effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
        rolloutMode = "AUTHORITATIVE_REVIEW_ONLY", sourceWidth = 1000, sourceHeight = 1500,
        timestampSource = "MEDIASTORE_MEDIUM", captureTimestamp = 1_800_000_000_000, timestampConfidence = 0.7
    )
    private val candidate = CouponProcessingCandidate(
        "s", "r0-test", "EXTRACTING", "CARD", "COMPLETE",
        pixelLeft = 40, pixelTop = 100, pixelRight = 640, pixelBottom = 800,
        cropPixelLeft = 40, cropPixelTop = 100, cropPixelRight = 640, cropPixelBottom = 800,
        ownershipSource = HybridCandidateAdapter.SOURCE, boundaryValidated = true, ownershipAmbiguous = false,
        ownershipProofJson = """{"measurement":{"left":[40,100,41,800],"right":[639,100,640,800],
            "top":[40,100,640,101],"bottom":[40,799,640,800],"basis":"SURFACE_CLOSURE_VERIFIED"}}"""
    )
    private val edge = CouponCandidateBoundaryEvidence(
        "edge", "s", "r0-test", 0, "VISUAL_SURFACE", 0.04, 0.07, 0.64, 0.53, 40, 100, 640, 800, 1.0, "ACCEPTED"
    )
    private val proposal get() = HybridCandidateAdapter.persistedProposal(candidate, session, edge)
    private fun line(text: String, y: Int) = OcrLine(text, Rect(45, y, 440, y + 35))
    private val lines = listOf(line("Sample Shop", 40), line("20% off", 100), line("Expires in 2 hours", 230), line("Use now", 300))
    private fun known(i: Int) = FieldDiagnostic(FieldDiagnosticState.SUPPORTED, lines[i].text, evidence = listOf(
        OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, lines[i].text, lines[i].bounds, i)
    ))
    private val unknown = FieldDiagnostic(FieldDiagnosticState.UNRESOLVED,
        failure = FieldFailureReason.STORE_AMBIGUOUS)
    private val row get() = CandidateResult(proposal, CandidateFieldDiagnostics(
        unknown, known(1), known(2), FieldDiagnostic(FieldDiagnosticState.NO_VALUE_EMITTED,
            evidence = known(3).evidence), FieldParseResult(),
        RedeemCodeState.NOT_VISIBLE, "Use now"
    ), OcrRead("mlkit", lines), OcrRead("tess", lines))

    @Test fun strongTypedBoundaryAndCurrentRevisionRequired() {
        assertTrue(proposal.fieldStageAuthorized)
        assertEquals(Rect(40, 100, 41, 800), proposal.closure?.left)
        listOf(candidate.copy(ownershipAmbiguous = true), candidate.copy(pixelTop = 101),
            candidate.copy(cropPixelTop = 99), candidate.copy(sessionId = "different"),
            candidate.copy(layoutRevision = 1), candidate.copy(completeness = "OCCLUDED"),
            candidate.copy(ownershipSource = "NONE"), candidate.copy(boundaryValidated = false)
        ).forEach { other ->
            assertThrows(IllegalArgumentException::class.java) {
                HybridCandidateAdapter.persistedProposal(other, session, edge)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            HybridCandidateAdapter.persistedProposal(candidate, session, edge.copy(status = "OBSERVED"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HybridCandidateAdapter.persistedProposal(candidate, session.copy(rolloutMode = "SHADOW"), edge)
        }
    }

    @Test fun modelCanOnlySuggestOcrIdsAndWeakTimestampsNeverResolve() = runTest {
        val a = HybridCandidateAdapter.project(row, session, "local") {
            """{"store":["test:0"]}"""
        } as CandidateCropReadyAnalysis
        assertFalse(a.storeSupported)
        assertEquals("20% off", a.offerText)
        assertEquals(session.captureTimestamp!! + 7_200_000L, a.info.expiryDate?.time)
        val hint = a.reviewReadings.single { it.field == "STORE" }
        assertEquals("Sample Shop", hint.text)
        assertEquals(listOf(a.ocrSpanIds.first()), hint.spanIds)
        assertFalse(a.noCodeGrounded)
        val weak = HybridCandidateAdapter.project(row, session.copy(timestampSource = "IMPORT_TIME_LOW"), "local") {
            """{"store":["foreign:0"]}"""
        } as CandidateCropReadyAnalysis
        assertNull(weak.info.expiryDate)
        assertFalse(weak.expirySupported)
        assertEquals("Expires in 2 hours", weak.reviewReadings.single().text)
    }

    @Test fun customModelProposesOnlyInCropIdsForUncertainFields() = runTest {
        for (reply in listOf("""{"store":["foreign:0"]}""", """{"store":["invented"]}""",
            """{"description":["test:1"]}""", "not JSON", null)) {
            val result = HybridCandidateAdapter.project(row, session, "id", FieldReader.SELECTED_TEXT) { reply }
                as CandidateCropReadyAnalysis
            assertTrue(result.reviewReadings.none { it.reader == FieldReader.SELECTED_TEXT })
            assertFalse(result.storeSupported)
            assertEquals("20% off", result.offerText)
        }
        val result = HybridCandidateAdapter.project(row, session, "id", FieldReader.SELECTED_TEXT) {
            assertTrue(it.prompt.contains("1. \"Sample Shop\""))
            "1"
        } as CandidateCropReadyAnalysis
        assertEquals("Sample Shop", result.reviewReadings.single { it.reader == FieldReader.SELECTED_TEXT }.text)
        assertFalse(result.storeSupported)
        HybridCandidateAdapter.project(row.copy(diagnostics = row.diagnostics.copy(store = known(0))),
            session, "id", FieldReader.SELECTED_TEXT) { error("Resolved crop must skip text inference") }
    }

    @Test fun lockedOfferAndExpiryCannotBeReusedAsMerchant() = runTest {
        for (choice in listOf("2", "3", "4")) {
            val result = HybridCandidateAdapter.project(row, session, "local", FieldReader.SELECTED_TEXT) {
                choice
            } as CandidateCropReadyAnalysis
            assertTrue(result.reviewReadings.none { it.field == "STORE" })
            assertEquals("20% off", result.offerText)
        }
    }

    @Test fun siblingCropsKeepDistinctPointersAfterAFieldFails() = runTest {
        for ((i, name) in listOf("First Shop", "Second Shop").withIndex()) {
            val local = listOf(line(name, 40)) + lines.drop(1)
            val input = row.copy(
                proposal = proposal.copy(id = "crop$i"),
                diagnostics = row.diagnostics.copy(expiry = unknown),
                mlkit = OcrRead("mlkit", local), tesseract = OcrRead("tess", local)
            )
            var calls = 0
            val result = HybridCandidateAdapter.project(input, session, "crop$i", FieldReader.SELECTED_TEXT) {
                assertTrue(it.prompt.contains(name))
                calls++
                if ("store name" in it.prompt) {
                    if (i == 0) error("First crop store failed")
                    "1"
                } else "3"
            } as CandidateCropReadyAnalysis
            assertEquals(2, calls)
            assertEquals("20% off", result.offerText)
            assertFalse(result.storeSupported || result.expirySupported)
            val notes = result.reviewReadings
            assertEquals(if (i == 0) null else name, notes.singleOrNull { it.field == "STORE" }?.text)
            assertEquals("Expires in 2 hours", notes.single { it.field == "EXPIRY" }.text)
            assertTrue(notes.flatMap { it.spanIds }.all { it in result.ocrSpanIds && it.contains("crop$i") })
        }
    }

    @Test fun noIdentityAndMultipleOffersAreRejectedBeforeModel() = runTest {
        val mixed = row.copy(mlkit = OcrRead("mlkit", listOf(
            line("Save 20% today", 80), line("Code: FIRST20", 120),
            line("Free delivery offer", 480), line("Code: SECOND22", 520)
        )))
        val noIdentity = row.copy(diagnostics = row.diagnostics.copy(description = unknown))
        for (input in listOf(mixed, noIdentity)) {
            assertTrue(HybridCandidateAdapter.project(input, session, "local") {
                fail("Unexpected inference")
                null
            } is CandidateCropReviewAnalysis)
        }
    }
}
