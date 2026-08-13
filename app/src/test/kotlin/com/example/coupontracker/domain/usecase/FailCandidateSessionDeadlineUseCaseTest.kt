package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailCandidateSessionDeadlineUseCaseTest {
    private val sessionDao = mockk<CouponProcessingSessionDao>(relaxed = true)
    private val leases = mockk<CandidateStageLeaseCoordinator>()

    @Test fun `foreground deadline cannot settle across a live lease`() = runTest {
        coEvery { sessionDao.getById("session") } returns session()
        coEvery { leases.hasLiveLease("session", 2, any()) } returns true

        assertFalse(FailCandidateSessionDeadlineUseCase(sessionDao, leases)("session"))

        coVerify(exactly = 0) {
            sessionDao.settleTerminalIfNoLiveLease(any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test fun `abandoned authoritative session settles through guarded CAS`() = runTest {
        coEvery { sessionDao.getById("session") } returns session()
        coEvery { leases.hasLiveLease("session", 2, any()) } returns false
        coEvery {
            sessionDao.settleTerminalIfNoLiveLease(
                "session", 2, "FAILED", "CANDIDATE_SESSION_DEADLINE_EXCEEDED",
                any(), "SESSION_DEADLINE", any()
            )
        } returns 1

        assertTrue(FailCandidateSessionDeadlineUseCase(sessionDao, leases)("session"))
    }

    private fun session() = CouponProcessingSession(
        sessionId = "session",
        sourceType = "GALLERY",
        status = "EXTRACTING",
        pipelineVersion = "candidate-v2",
        configuredMode = "AUTHORITATIVE_REVIEW_ONLY",
        effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
        rolloutMode = "AUTHORITATIVE_REVIEW_ONLY",
        layoutRevision = 2
    )
}
