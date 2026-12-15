package com.example.coupontracker.domain.processing

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import org.junit.Assert.assertEquals
import org.junit.Test

class CouponProcessingOutcomeTest {
    @Test
    fun `validated candidate maps to preview and ambiguous candidate maps to review`() {
        assertEquals(
            CouponProcessingOutcome.PREVIEW,
            snapshot("EXTRACTING", "VALIDATED").durableOutcome()
        )
        assertEquals(
            CouponProcessingOutcome.REVIEW,
            snapshot("REVIEW_REQUIRED", "REVIEW_REQUIRED").durableOutcome()
        )
    }

    @Test
    fun `session failure remains a typed failure`() {
        assertEquals(
            CouponProcessingOutcome.FAILED,
            snapshot("FAILED", "FAILED").durableOutcome()
        )
    }

    private fun snapshot(sessionStatus: String, candidateStatus: String) =
        CouponProcessingSnapshot(
            session = CouponProcessingSession(
                sessionId = "session",
                sourceType = SourceType.GALLERY.name,
                status = sessionStatus
            ),
            candidates = listOf(
                CouponProcessingCandidate(
                    sessionId = "session",
                    candidateId = "candidate",
                    status = candidateStatus
                )
            )
        )
}
