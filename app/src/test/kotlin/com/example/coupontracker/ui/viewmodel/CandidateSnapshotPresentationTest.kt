package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateSnapshotPresentationTest {
    @Test
    fun `missing required candidate evidence never creates placeholder extracted fields`() {
        val presentation = mapCandidateSnapshot(
            snapshot(
                candidates = listOf(candidate()),
                evidence = listOf(evidence("OFFER", value = "25% off"))
            )
        )

        assertTrue(presentation is CandidateSnapshotPresentation.ReviewRequired)
        val review = presentation as CandidateSnapshotPresentation.ReviewRequired
        assertEquals("file://crop", review.candidates.single().imageUri)
        assertTrue(review.reason.contains("store"))
        assertTrue(!review.reason.contains(Coupon.Defaults.UNKNOWN_STORE))
        assertTrue(!review.reason.contains("Coupon offer"))
    }

    @Test
    fun `complete outer candidate remains editable beside partial exclusion zone`() {
        val presentation = mapCandidateSnapshot(
            snapshot(
                candidates = listOf(
                    candidate(),
                    candidate(
                        id = "partial",
                        status = "PARTIAL_ONLY",
                        regionType = CandidateRegionType.PARTIAL_CARD,
                        completeness = "PARTIAL_BOTTOM",
                        surfaceComposition = "FRAGMENT"
                    )
                ),
                evidence = requiredEvidence()
            )
        )

        assertTrue(presentation is CandidateSnapshotPresentation.Editable)
        assertEquals(CANDIDATE, (presentation as CandidateSnapshotPresentation.Editable).candidateId)
    }

    @Test
    fun `review fields remain scoped to their own candidate`() {
        val presentation = mapCandidateSnapshot(
            snapshot(
                candidates = listOf(candidate(), candidate(id = "second")),
                evidence = requiredEvidence() + listOf(
                    evidence("STORE", value = "Second Merchant", candidateId = "second"),
                    evidence("OFFER", value = "Second offer", candidateId = "second")
                )
            )
        ) as CandidateSnapshotPresentation.ReviewRequired

        val first = presentation.candidates.single { it.candidateId == CANDIDATE }
        val second = presentation.candidates.single { it.candidateId == "second" }
        assertEquals("Merchant", first.acceptedFields["STORE"])
        assertEquals("25% off", first.acceptedFields["OFFER"])
        assertEquals("Second Merchant", second.acceptedFields["STORE"])
        assertEquals("Second offer", second.acceptedFields["OFFER"])
        assertTrue(first.canReview)
        assertTrue(second.canReview)
    }

    @Test
    fun `selecting one complete candidate maps only its persisted evidence and crop`() {
        val snapshot = snapshot(
            candidates = listOf(
                candidate(cropUri = "file://first"),
                candidate(id = "second", cropUri = "file://second")
            ),
            evidence = requiredEvidence() + listOf(
                evidence("STORE", value = "Second Merchant", candidateId = "second"),
                evidence("OFFER", value = "Second offer", candidateId = "second")
            )
        )

        val selected = requireNotNull(mapCandidateForEditing(snapshot, "second"))

        assertEquals("second", selected.candidateId)
        assertEquals("Second Merchant", selected.coupon.storeName)
        assertEquals("Second offer", selected.coupon.description)
        assertEquals("file://second", selected.coupon.imageUri)
        assertEquals(SESSION, snapshot.session.sessionId)
    }

    @Test
    fun `partial candidate cannot be selected for save`() {
        val snapshot = snapshot(
            candidates = listOf(
                candidate(
                    id = "partial",
                    status = "PARTIAL_ONLY",
                    regionType = CandidateRegionType.PARTIAL_CARD,
                    completeness = "PARTIAL_TOP",
                    surfaceComposition = "FRAGMENT"
                )
            ),
            evidence = requiredEvidence("partial")
        )

        assertNull(mapCandidateForEditing(snapshot, "partial"))
        val review = mapCandidateSnapshot(snapshot) as CandidateSnapshotPresentation.ReviewRequired
        assertTrue(!review.candidates.single().canReview)
    }

    @Test
    fun `accepted exact fields and typed absence states produce editable evidence`() {
        val presentation = mapCandidateSnapshot(
            snapshot(
                candidates = listOf(candidate()),
                evidence = requiredEvidence() + listOf(
                    evidence("CODE", absence = Coupon.CodeState.NO_CODE_NEEDED),
                    evidence(
                        "EXPIRY",
                        absence = Coupon.ExpiryState.NOT_VISIBLE,
                        source = "VLM_VISUAL_STATE"
                    )
                )
            )
        ) as CandidateSnapshotPresentation.Editable

        assertEquals("Merchant", presentation.coupon.storeName)
        assertEquals("25% off", presentation.coupon.description)
        assertNull(presentation.coupon.redeemCode)
        assertNull(presentation.coupon.expiryDate)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, presentation.coupon.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, presentation.coupon.expiryState)
    }

    @Test
    fun `foreground presentation stops blocking at fifteen seconds before final deadline`() {
        assertEquals(15_000L, CandidateForegroundPresentationPolicy.BLOCKING_THRESHOLD_MS)
        assertEquals(180_000L, CandidateForegroundPresentationPolicy.FINAL_DEADLINE_MS)
        assertTrue(
            CandidateForegroundPresentationPolicy.BLOCKING_THRESHOLD_MS <
                CandidateForegroundPresentationPolicy.FINAL_DEADLINE_MS
        )
    }

    private fun snapshot(
        candidates: List<CouponProcessingCandidate>,
        evidence: List<CouponCandidateFieldEvidence>
    ) = CouponProcessingSnapshot(
        session = CouponProcessingSession(
            sessionId = SESSION,
            sourceUri = "file://source",
            sourceType = SourceType.GALLERY.name,
            status = "REVIEW_REQUIRED"
        ),
        candidates = candidates,
        fieldEvidence = evidence
    )

    private fun candidate(
        id: String = CANDIDATE,
        status: String = "VALIDATED",
        regionType: CandidateRegionType = CandidateRegionType.CARD,
        completeness: String = "COMPLETE",
        surfaceComposition: String = "OUTER_SURFACE",
        cropUri: String = "file://crop"
    ) = CouponProcessingCandidate(
        sessionId = SESSION,
        candidateId = id,
        status = status,
        regionType = regionType.name,
        completeness = completeness,
        boundaryValidated = surfaceComposition == "OUTER_SURFACE",
        ownershipAmbiguous = surfaceComposition != "OUTER_SURFACE",
        ownershipProofJson = """{"surfaceComposition":"$surfaceComposition"}""",
        cropArtifactUri = cropUri
    )

    private fun requiredEvidence(candidateId: String = CANDIDATE) = listOf(
        evidence("STORE", value = "Merchant", candidateId = candidateId),
        evidence("OFFER", value = "25% off", candidateId = candidateId)
    )

    private fun evidence(
        field: String,
        value: String? = null,
        absence: String? = null,
        source: String = "OCR",
        candidateId: String = CANDIDATE
    ) = CouponCandidateFieldEvidence(
        evidenceId = "$field:${value ?: absence}",
        sessionId = SESSION,
        candidateId = candidateId,
        fieldType = field,
        proposedValue = value,
        absenceState = absence,
        source = source,
        confidence = 0.9,
        extractionStrategy = "test",
        status = "ACCEPTED"
    )

    private companion object {
        const val SESSION = "session"
        const val CANDIDATE = "candidate"
    }
}
