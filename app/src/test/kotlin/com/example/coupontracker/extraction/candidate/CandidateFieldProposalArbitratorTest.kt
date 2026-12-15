package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateFieldProposalArbitratorTest {
    @Test
    fun `blank proposal cannot overwrite supported OCR proposal`() {
        val result = CandidateFieldProposalArbitrator.arbitrate(
            listOf(
                proposal("OFFER", "Get 25% off", CandidateFieldProposalSource.PARSER, true),
                proposal("OFFER", null, CandidateFieldProposalSource.ROLE_RESOLVER, false)
            )
        )

        assertEquals("Get 25% off", result.value)
        assertEquals("ACCEPTED", result.proposals.first().status)
        assertEquals("BLANK_OR_UNSUPPORTED", result.proposals.last().reason)
    }

    @Test
    fun `conflicting supported OCR proposals remain review required`() {
        val result = CandidateFieldProposalArbitrator.arbitrate(
            listOf(
                proposal("STORE", "Merchant One", CandidateFieldProposalSource.PARSER, true),
                proposal("STORE", "Merchant Two", CandidateFieldProposalSource.ROLE_RESOLVER, true)
            )
        )

        assertNull(result.value)
        assertEquals("STORE_OCR_PROPOSAL_CONFLICT", result.conflictReason)
        assertEquals(setOf("REJECTED"), result.proposals.map { it.status }.toSet())
    }

    @Test
    fun `compatible role proposal narrows a longer OCR proposal`() {
        val result = CandidateFieldProposalArbitrator.arbitrate(
            listOf(
                proposal("STORE", "Offer from Merchant", CandidateFieldProposalSource.PARSER, true),
                proposal("STORE", "Merchant", CandidateFieldProposalSource.ROLE_RESOLVER, true)
            )
        )

        assertEquals("Merchant", result.value)
        assertEquals(
            CandidateFieldProposalSource.ROLE_RESOLVER,
            result.proposals.single { it.status == "ACCEPTED" }.source
        )
    }

    @Test
    fun `offer arbitration preserves the complete supported offer`() {
        val result = CandidateFieldProposalArbitrator.arbitrate(
            listOf(
                proposal("OFFER", "25% off", CandidateFieldProposalSource.PARSER, true),
                proposal(
                    "OFFER",
                    "Get 25% off on your next order",
                    CandidateFieldProposalSource.ROLE_RESOLVER,
                    true
                )
            )
        )

        assertEquals("Get 25% off on your next order", result.value)
    }

    @Test
    fun `mixed field proposals fail instead of sharing one generic arbitration rule`() {
        val result = CandidateFieldProposalArbitrator.arbitrate(
            listOf(
                proposal("STORE", "Merchant", CandidateFieldProposalSource.PARSER, true),
                proposal("OFFER", "Merchant offer", CandidateFieldProposalSource.ROLE_RESOLVER, true)
            )
        )

        assertNull(result.value)
        assertEquals("MIXED_FIELD_TYPES", result.conflictReason)
    }

    private fun proposal(
        field: String,
        value: String?,
        source: CandidateFieldProposalSource,
        supported: Boolean
    ) = CandidateFieldProposal(field, value, source, supported)
}
