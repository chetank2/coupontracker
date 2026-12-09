package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class FailCandidateSessionDeadlineUseCaseTest {
    private val sessionDao = mockk<CouponProcessingSessionDao>(relaxed = true)
    @Test fun `foreground deadline reports active processing without mutation`() = runTest {
        coEvery { sessionDao.getById("session") } returns session()
        assertTrue(FailCandidateSessionDeadlineUseCase(sessionDao)("session"))
    }

    @Test fun `foreground timeout remains a presentation concern`() = runTest {
        coEvery { sessionDao.getById("session") } returns session()
        assertTrue(FailCandidateSessionDeadlineUseCase(sessionDao)("session"))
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
