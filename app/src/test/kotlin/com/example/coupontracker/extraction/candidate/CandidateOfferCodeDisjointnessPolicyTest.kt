package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateOfferCodeDisjointnessPolicyTest {
    @Test
    fun `offer consuming exact code requires span role adjudication`() {
        assertTrue(
            CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(
                "Get 30% off with code SAVE30",
                "SAVE30"
            )
        )
        assertFalse(
            CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(
                "Get 30% off today",
                "SAVE30"
            )
        )
    }

    @Test
    fun `only disjoint role spans resolve offer and code`() {
        val separated = CandidateOcrRoleProjection(
            offer = "Get 30% off",
            code = "SAVE30",
            spanIdsByField = mapOf("OFFER" to listOf("o1"), "CODE" to listOf("c1"))
        )
        val inseparable = separated.copy(
            offer = "Get 30% off SAVE30",
            spanIdsByField = mapOf("OFFER" to listOf("same"), "CODE" to listOf("same"))
        )

        assertTrue(CandidateOfferCodeDisjointnessPolicy.resolvedBy(separated))
        assertFalse(CandidateOfferCodeDisjointnessPolicy.resolvedBy(inseparable))
    }

    @Test
    fun `unrelated neighboring code does not change candidate decision`() {
        val before = CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(
            "Get 30% off", "SAVE30"
        )
        val after = CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(
            "Get 30% off NEIGHBOR99", "SAVE30"
        )
        assertFalse(before)
        assertFalse(after)
    }
}
