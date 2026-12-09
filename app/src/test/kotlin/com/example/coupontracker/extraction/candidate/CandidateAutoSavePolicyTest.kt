package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidateRegionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateAutoSavePolicyTest {
    @Test
    fun `trusted complete crop bundle is auto saveable`() {
        assertTrue(CandidateAutoSavePolicy.evaluate(validInput()).eligible)
    }

    @Test
    fun `shadow mode performs zero writes`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(mode = CandidatePipelineMode.SHADOW)
        )
        assertFalse(decision.eligible)
        assertEquals("MODE_FORBIDS_WRITES", decision.rejectionReason)
    }

    @Test
    fun `full image sentinel is never auto saveable`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(regionType = CandidateRegionType.FULL_IMAGE_SENTINEL)
        )
        assertFalse(decision.eligible)
        assertEquals("REGION_NOT_OWNERSHIP_ELIGIBLE", decision.rejectionReason)
    }

    @Test
    fun `partial candidate is never auto saveable`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(completeness = CandidateCompleteness.PARTIAL_BOTTOM)
        )
        assertFalse(decision.eligible)
        assertEquals("CANDIDATE_INCOMPLETE", decision.rejectionReason)
    }

    @Test
    fun `relative expiry requires medium confidence timestamp`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(relativeExpiry = true, timestampConfidence = 0.35)
        )
        assertFalse(decision.eligible)
        assertEquals("RELATIVE_EXPIRY_TIMESTAMP_WEAK", decision.rejectionReason)
    }

    @Test
    fun `unknown expiry routes otherwise trusted candidate to review`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(
                expiryState = Coupon.ExpiryState.UNKNOWN,
                expiryGroundedInCrop = false,
                relativeExpiry = false,
                timestampConfidence = null
            )
        )

        assertFalse(decision.eligible)
        assertEquals("EXPIRY_STATE_UNTRUSTED", decision.rejectionReason)
    }

    @Test
    fun `single rollout rejects multiple complete peers`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(
                mode = CandidatePipelineMode.AUTHORITATIVE_SINGLE,
                completePeerCandidateCount = 2
            )
        )
        assertFalse(decision.eligible)
        assertEquals("MULTI_CANDIDATE_AUTOSAVE_DISABLED", decision.rejectionReason)
    }

    @Test
    fun `candidate requiring visual state cannot save without verification`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(visualStateRequired = true, visualStateVerified = false)
        )
        assertFalse(decision.eligible)
        assertEquals("VLM_VISUAL_STATE_NOT_VERIFIED", decision.rejectionReason)
    }

    @Test
    fun `independently owned crop with exact OCR code and expiry does not require VLM`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(visualStateRequired = false, visualStateVerified = false)
        )
        assertTrue(decision.eligible)
    }

    @Test
    fun `candidate with OCR VLM contradiction is never auto saveable`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(visualStateContradiction = true)
        )
        assertFalse(decision.eligible)
        assertEquals("VLM_VISUAL_STATE_CONTRADICTION", decision.rejectionReason)
    }

    @Test
    fun `field crossing a candidate section boundary is never auto saveable`() {
        val decision = CandidateAutoSavePolicy.evaluate(
            validInput().copy(
                fieldOwnershipConflictReason = "EXPIRY_CROSSES_ACTION_BOUNDARY"
            )
        )
        assertFalse(decision.eligible)
        assertEquals("EXPIRY_CROSSES_ACTION_BOUNDARY", decision.rejectionReason)
    }

    @Test
    fun `verified code absence validates for review only`() {
        val input = validInput().copy(
            codeState = Coupon.CodeState.NOT_VISIBLE,
            codeHasSingleCropOwnedOcrEvidence = false,
            visualStateVerified = true
        )

        assertTrue(CandidateAutoSavePolicy.evaluateReview(input, codeAbsenceGroundedInCrop = true).eligible)
        assertFalse(CandidateAutoSavePolicy.evaluateReview(input, codeAbsenceGroundedInCrop = false).eligible)
        assertFalse(CandidateAutoSavePolicy.evaluateReview(
            input.copy(visualStateVerified = false), codeAbsenceGroundedInCrop = true
        ).eligible)
        assertEquals("CODE_STATE_UNTRUSTED", CandidateAutoSavePolicy.evaluate(input).rejectionReason)
    }

    private fun validInput() = CandidateBundleValidationInput(
        mode = CandidatePipelineMode.AUTHORITATIVE_MULTI,
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        boundaryValidated = true,
        ownershipAmbiguous = false,
        ownershipConfidence = 0.95,
        configuredOwnershipThreshold = 0.8,
        repeatedSectionCount = 1,
        spatiallyConsistent = true,
        storeSupportedByCrop = true,
        offerSupportedByCrop = true,
        codeState = Coupon.CodeState.PRESENT,
        codeHasSingleCropOwnedOcrEvidence = true,
        noCodeStateGroundedInCrop = false,
        expiryState = Coupon.ExpiryState.PRESENT,
        expiryGroundedInCrop = true,
        relativeExpiry = false,
        timestampConfidence = 1.0,
        repositoryWouldDowngradeAcceptedField = false,
        completePeerCandidateCount = 1,
        visualStateRequired = false,
        visualStateVerified = true,
        visualStateContradiction = false
    )
}
