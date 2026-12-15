package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateOfferProposalPolicyTest {
    @Test
    fun `sole clean offer wins after code contaminated proposal is rejected`() {
        val decision = CandidateOfferProposalPolicy.select(
            proposals = listOf(
                proposal("Get 30% off using SAVEAB", CandidateFieldProposalSource.PARSER),
                proposal("Get 30% off", CandidateFieldProposalSource.ROLE_RESOLVER)
            ),
            exactCropOwnedCode = "SAVEAB"
        )

        assertEquals("Get 30% off", decision.arbitration.value)
        assertFalse(decision.allSupportedProposalsContaminated)
        assertEquals(
            CandidateOfferProposalPolicy.OFFER_CONTAINS_OWNED_CODE,
            decision.arbitration.proposals.first().reason
        )
        assertEquals("ACCEPTED", decision.arbitration.proposals.last().status)
    }

    @Test
    fun `conflicting clean offers require role adjudication`() {
        val decision = CandidateOfferProposalPolicy.select(
            proposals = listOf(
                proposal("Get 30% off", CandidateFieldProposalSource.PARSER),
                proposal("Free delivery", CandidateFieldProposalSource.ROLE_RESOLVER)
            ),
            exactCropOwnedCode = "SAVEAB"
        )

        assertNull(decision.arbitration.value)
        assertEquals("OFFER_OCR_PROPOSAL_CONFLICT", decision.arbitration.conflictReason)
        assertTrue(decision.arbitration.proposals.all { it.status == "REJECTED" })
    }

    @Test
    fun `all code contaminated offers remain inseparable`() {
        val decision = CandidateOfferProposalPolicy.select(
            proposals = listOf(
                proposal("Use SAVEAB for 30% off", CandidateFieldProposalSource.PARSER),
                proposal("30% off with SAVEAB", CandidateFieldProposalSource.ROLE_RESOLVER)
            ),
            exactCropOwnedCode = "SAVEAB"
        )

        assertNull(decision.arbitration.value)
        assertTrue(decision.allSupportedProposalsContaminated)
        assertEquals(
            CandidateOfferProposalPolicy.OFFER_CODE_ROLE_INSEPARABLE,
            decision.arbitration.conflictReason
        )
        assertTrue(decision.arbitration.proposals.all {
            it.reason == CandidateOfferProposalPolicy.OFFER_CONTAINS_OWNED_CODE
        })
    }

    private fun proposal(value: String, source: CandidateFieldProposalSource) =
        CandidateFieldProposal("OFFER", value, source, supported = true)
}
