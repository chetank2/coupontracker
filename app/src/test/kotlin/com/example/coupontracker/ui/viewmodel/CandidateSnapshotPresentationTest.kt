package com.example.coupontracker.ui.intake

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
        assertTrue(!review.candidates.single().selectable)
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
                evidence = requiredEvidence() + listOf(
                    evidence("STORE", value = "Second Merchant", candidateId = "second"),
                    evidence("OFFER", value = "Second offer", candidateId = "second")
                )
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
        boundaryValidated: Boolean = true,
        cropUri: String = "file://crop"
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
        evidence("OFFER", value = "25% off", candidateId = candidateId)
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
