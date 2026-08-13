package com.example.coupontracker.ui.intake

import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntakePresentationAdapterTest {
    private val adapter = IntakePresentationAdapter()

    @Test
    fun `missing crop-owned store keeps candidate in review`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate()),
                evidence = listOf(evidence("OFFER", value = "25% off"))
            )
        )

        assertTrue(presentation is IntakePresentation.ReviewRequired)
        val review = presentation as IntakePresentation.ReviewRequired
        assertEquals("file://crop", review.candidates.single().cropUri)
        assertEquals("file://source", review.candidates.single().sourceUri)
        assertTrue(!review.candidates.single().selectable)
    }

    @Test
    fun `missing crop remains nullable and never falls back to diagnostic source`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate(cropUri = null)),
                evidence = requiredEvidence()
            )
        ) as IntakePresentation.ReviewRequired

        assertEquals("file://source", presentation.candidates.single().sourceUri)
        assertNull(presentation.candidates.single().cropUri)
        assertNull(presentation.candidates.single().coupon)
        assertFalse(presentation.candidates.single().selectable)
    }

    @Test
    fun `complete candidate remains selectable beside partial exclusion zone`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(
                    candidate(),
                    candidate(
                        id = "partial",
                        status = "PARTIAL_ONLY",
                        regionType = CandidateRegionType.PARTIAL_CARD,
                        completeness = "PARTIAL_BOTTOM",
                        boundaryValidated = false
                    )
                ),
                evidence = requiredEvidence()
            )
        )

        assertTrue(presentation is IntakePresentation.SinglePreview)
        assertEquals(CANDIDATE, (presentation as IntakePresentation.SinglePreview).candidate.candidateId)
    }

    @Test
    fun `multiple complete candidates keep evidence scoped by candidate id`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate(), candidate(id = "second", cropUri = "file://second")),
                evidence = requiredEvidence() + requiredEvidence("second").map { row ->
                    when (row.fieldType) {
                        "STORE" -> row.copy(proposedValue = "Second Merchant")
                        "OFFER" -> row.copy(proposedValue = "Second offer")
                        else -> row
                    }
                }
            )
        ) as IntakePresentation.MultiPreview

        val first = presentation.candidates.single { it.candidateId == CANDIDATE }
        val second = presentation.candidates.single { it.candidateId == "second" }
        assertEquals("Merchant", first.coupon?.storeName)
        assertEquals("25% off", first.coupon?.description)
        assertEquals("Second Merchant", second.coupon?.storeName)
        assertEquals("Second offer", second.coupon?.description)
        assertEquals("file://second", second.cropUri)
    }

    @Test
    fun `partial candidate cannot be selected`() {
        val snapshot = snapshot(
            candidates = listOf(
                candidate(
                    id = "partial",
                    status = "PARTIAL_ONLY",
                    regionType = CandidateRegionType.PARTIAL_CARD,
                    completeness = "PARTIAL_TOP",
                    boundaryValidated = false
                )
            ),
            evidence = requiredEvidence("partial")
        )

        assertNull(adapter.candidate(snapshot, "partial"))
        val review = adapter.map(snapshot) as IntakePresentation.ReviewRequired
        assertTrue(!review.candidates.single().selectable)
    }

    @Test
    fun `accepted exact fields and grounded absence states produce preview`() {
        val presentation = adapter.map(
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
        ) as IntakePresentation.SinglePreview

        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, presentation.candidate.coupon?.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, presentation.candidate.coupon?.expiryState)
    }

    @Test
    fun `full image sentinel never becomes a preview`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(
                    candidate(
                        regionType = CandidateRegionType.FULL_IMAGE_SENTINEL,
                        boundaryValidated = true
                    )
                ),
                evidence = requiredEvidence()
            )
        )

        assertTrue(presentation is IntakePresentation.ReviewRequired)
        assertTrue((presentation as IntakePresentation.ReviewRequired).candidates.isEmpty())
    }

    @Test
    fun `mixed review candidate keeps crop and typed reason visible`() {
        val mixed = candidate(
            status = "REVIEW_REQUIRED",
            boundaryValidated = false
        ).copy(rejectionReason = "MIXED_CANDIDATE_CROP")

        val presentation = adapter.map(
            snapshot(candidates = listOf(mixed), evidence = requiredEvidence())
        ) as IntakePresentation.ReviewRequired

        assertEquals("file://crop", presentation.candidates.single().cropUri)
        assertEquals("MIXED_CANDIDATE_CROP", presentation.candidates.single().reason)
        assertFalse(presentation.candidates.single().selectable)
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
        fieldEvidence = evidence,
        boundaryEvidence = candidates.map { candidate ->
            CouponCandidateBoundaryEvidence(
                evidenceId = "${candidate.candidateId}:boundary",
                sessionId = SESSION,
                candidateId = candidate.candidateId,
                layoutRevision = 0,
                source = "VISUAL_SURFACE",
                normalizedLeft = 0.1,
                normalizedTop = 0.1,
                normalizedRight = 0.9,
                normalizedBottom = 0.9,
                pixelLeft = 10,
                pixelTop = 10,
                pixelRight = 90,
                pixelBottom = 90,
                confidence = 0.9,
                status = if (candidate.boundaryValidated) "ACCEPTED" else "OBSERVED"
            )
        }
    )

    private fun candidate(
        id: String = CANDIDATE,
        status: String = "VALIDATED",
        regionType: CandidateRegionType = CandidateRegionType.CARD,
        completeness: String = "COMPLETE",
        boundaryValidated: Boolean = true,
        cropUri: String? = "file://crop"
    ) = CouponProcessingCandidate(
        sessionId = SESSION,
        candidateId = id,
        status = status,
        regionType = regionType.name,
        completeness = completeness,
        boundaryValidated = boundaryValidated,
        ownershipAmbiguous = !boundaryValidated,
        cropArtifactUri = cropUri
    )

    private fun requiredEvidence(candidateId: String = CANDIDATE) = listOf(
        evidence("STORE", value = "Merchant", candidateId = candidateId),
        evidence("OFFER", value = "25% off", candidateId = candidateId),
        evidence("CODE", absence = Coupon.CodeState.NO_CODE_NEEDED, candidateId = candidateId),
        evidence(
            "EXPIRY",
            absence = Coupon.ExpiryState.NOT_VISIBLE,
            source = "VLM_VISUAL_STATE",
            candidateId = candidateId
        ),
        evidence("RAW_CROP_OCR", value = "Merchant 25% off", candidateId = candidateId)
    )

    private fun evidence(
        field: String,
        value: String? = null,
        absence: String? = null,
        source: String = "OCR",
        candidateId: String = CANDIDATE
    ) = CouponCandidateFieldEvidence(
        evidenceId = "$candidateId:$field:${value ?: absence}",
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
