package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutGemmaRoutingTest {
    @Test
    fun `resolved layout never requests Gemma`() {
        assertEquals(
            LayoutGemmaRoute.NOT_NEEDED,
            decide(resolved = true, measured = 3, requestAvailable = true)
        )
    }

    @Test
    fun `measured proposals select classification only`() {
        assertEquals(
            LayoutGemmaRoute.CLASSIFY_MEASURED_IDS,
            decide(resolved = false, measured = 2, requestAvailable = true)
        )
    }

    @Test
    fun `missing measured proposals always select review`() {
        assertEquals(
            LayoutGemmaRoute.REVIEW,
            decide(resolved = false, measured = 0, requestAvailable = true)
        )
    }

    @Test
    fun `consumed full image request always routes unresolved layout to review`() {
        assertEquals(
            LayoutGemmaRoute.REVIEW,
            decide(resolved = false, measured = 2, requestAvailable = false)
        )
    }

    private fun decide(
        resolved: Boolean,
        measured: Int,
        requestAvailable: Boolean
    ) = LayoutGemmaRoutePolicy.decide(
        LayoutGemmaRouteInput(
            layoutResolved = resolved,
            measuredClassificationProposalCount = measured,
            fullImageRequestAvailable = requestAvailable
        )
    )
}
