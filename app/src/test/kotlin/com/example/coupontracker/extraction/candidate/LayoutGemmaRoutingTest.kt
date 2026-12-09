package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutGemmaRoutingTest {
    @Test
    fun `resolved layout never requests Gemma`() {
        assertEquals(
            LayoutGemmaRoute.NOT_NEEDED,
            decide(resolved = true, measured = 3, roughAllowed = true, requestAvailable = true)
        )
    }

    @Test
    fun `measured proposals select classification only`() {
        assertEquals(
            LayoutGemmaRoute.CLASSIFY_MEASURED_IDS,
            decide(resolved = false, measured = 2, roughAllowed = true, requestAvailable = true)
        )
    }

    @Test
    fun `missing measured proposals select rough seeds only when allowed`() {
        assertEquals(
            LayoutGemmaRoute.GENERATE_ROUGH_SEEDS,
            decide(resolved = false, measured = 0, roughAllowed = true, requestAvailable = true)
        )
        assertEquals(
            LayoutGemmaRoute.REVIEW,
            decide(resolved = false, measured = 0, roughAllowed = false, requestAvailable = true)
        )
    }

    @Test
    fun `consumed full image request always routes unresolved layout to review`() {
        assertEquals(
            LayoutGemmaRoute.REVIEW,
            decide(resolved = false, measured = 2, roughAllowed = true, requestAvailable = false)
        )
    }

    private fun decide(
        resolved: Boolean,
        measured: Int,
        roughAllowed: Boolean,
        requestAvailable: Boolean
    ) = LayoutGemmaRoutePolicy.decide(
        LayoutGemmaRouteInput(
            layoutResolved = resolved,
            measuredClassificationProposalCount = measured,
            roughSeedGenerationAllowed = roughAllowed,
            fullImageRequestAvailable = requestAvailable
        )
    )
}
