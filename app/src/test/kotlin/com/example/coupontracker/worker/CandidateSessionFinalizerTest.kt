package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateSessionFinalizerTest {
    private val sessionDao = mockk<CouponProcessingSessionDao>(relaxed = true)
    private val candidateDao = mockk<CouponProcessingCandidateDao>(relaxed = true)
    private val finalizer = CandidateSessionFinalizer(sessionDao, candidateDao)

    @Test
    fun `last failed authoritative candidate closes session without a Coupon`() = runTest {
        val session = session(mode = CandidatePipelineMode.AUTHORITATIVE_SINGLE, status = "EXTRACTING")
        val candidate = candidate(status = "EXTRACTING")
        coEvery { sessionDao.getById("session") } returns session
        coEvery { candidateDao.get("session", "candidate") } returns candidate
        coEvery { candidateDao.getForSession("session") } returns listOf(candidate.copy(status = "FAILED"))

        finalizer.failCandidate("session", "candidate", "UNTRUSTED")

        coVerify { candidateDao.update(match { it.status == "FAILED" && it.rejectionReason == "UNTRUSTED" }) }
        coVerify {
            sessionDao.update(
                match {
                    it.status == "FAILED" &&
                        it.failureCode == "NO_TRUSTED_CANDIDATE" &&
                        it.persistedCouponCount == 0
                }
            )
        }
    }

    @Test
    fun `shadow session completes only after every candidate is terminal`() = runTest {
        val session = session(mode = CandidatePipelineMode.SHADOW, status = "EXTRACTING")
        coEvery { sessionDao.getById("session") } returns session
        coEvery { candidateDao.getForSession("session") } returns listOf(
            candidate(status = "VALIDATED"),
            candidate(id = "partial", status = "PARTIAL_ONLY")
        )

        finalizer.completeShadowSession("session")

        coVerify {
            sessionDao.update(
                match {
                    it.status == "COMPLETED" &&
                        it.lastCompletedStage == "SHADOW_COMPARISON" &&
                        it.persistedCouponCount == 0
                }
            )
        }
    }

    @Test
    fun `review only session exposes validated candidate without a Coupon write`() = runTest {
        val session = session(
            mode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY,
            status = "EXTRACTING"
        )
        coEvery { sessionDao.getById("session") } returns session
        coEvery { candidateDao.getForSession("session") } returns listOf(
            candidate(status = "VALIDATED")
        )

        finalizer.requireReview("session")

        coVerify {
            sessionDao.update(
                match {
                    it.status == "REVIEW_REQUIRED" &&
                        it.reviewCandidateCount == 1 &&
                        it.persistedCouponCount == 0 &&
                        it.lastCompletedStage == "CANDIDATE_REVIEW_READY"
                }
            )
        }
    }

    private fun session(
        mode: CandidatePipelineMode,
        status: String
    ) = CouponProcessingSession(
        sessionId = "session",
        sourceType = "GALLERY",
        status = status,
        rolloutMode = mode.name,
        totalItems = 1
    )

    private fun candidate(
        id: String = "candidate",
        status: String
    ) = CouponProcessingCandidate(
        sessionId = "session",
        candidateId = id,
        status = status
    )
}
