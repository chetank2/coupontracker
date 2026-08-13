package com.example.coupontracker.domain.processing

import com.example.coupontracker.data.local.CouponProcessingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessingSessionCompatibilityBoundaryTest {
    @Test fun `legacy statuses remain readable but never become candidate queue state`() {
        val running = session("legacy-v1", "RUNNING")
        val extracted = session("legacy-v1", "EXTRACTED")

        assertEquals(LegacyProcessingStatus.RUNNING, ProcessingSessionCompatibilityBoundary.legacyStatus(running))
        assertEquals(LegacyProcessingStatus.EXTRACTED, ProcessingSessionCompatibilityBoundary.legacyStatus(extracted))
        assertFalse(ProcessingSessionCompatibilityBoundary.isCandidateHomeQueueEligible(running))
        assertFalse(ProcessingSessionCompatibilityBoundary.isCandidateHomeQueueEligible(extracted))
    }

    @Test fun `only visible typed candidate state is queue eligible`() {
        val candidate = session("candidate-v2", "REVIEW_REQUIRED")
        assertNull(ProcessingSessionCompatibilityBoundary.legacyStatus(candidate))
        assertTrue(ProcessingSessionCompatibilityBoundary.isCandidateHomeQueueEligible(candidate))
        assertFalse(
            ProcessingSessionCompatibilityBoundary.isCandidateHomeQueueEligible(
                candidate.copy(status = "COMPLETED", completedAt = 2L)
            )
        )
    }

    private fun session(pipeline: String, status: String) = CouponProcessingSession(
        sessionId = "$pipeline-$status",
        sourceType = "GALLERY",
        pipelineVersion = pipeline,
        status = status
    )
}
