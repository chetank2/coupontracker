package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponProcessingStageLeaseDao
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateSessionFinalizerTest {
    private val database = mockk<CouponDatabase>(relaxed = true)
    private val sessionDao = mockk<CouponProcessingSessionDao>(relaxed = true)
    private val candidateDao = mockk<CouponProcessingCandidateDao>(relaxed = true)
    private val leaseDao = mockk<CouponProcessingStageLeaseDao>(relaxed = true)
    private val finalizer = CandidateSessionFinalizer(database, sessionDao, candidateDao, leaseDao)

    @Test
    fun `peer failure cannot terminalize while another candidate lease is active`() = runTest {
        val session = session(mode = CandidatePipelineMode.AUTHORITATIVE_MULTI, status = "EXTRACTING")
        val failed = candidate(status = "EXTRACTING")
        val peer = candidate(id = "peer", status = "VALIDATED")
        coEvery { sessionDao.getById("session") } returns session
        coEvery { candidateDao.get("session", "candidate") } returns failed
        coEvery { candidateDao.getForRevision("session", 0) } returns listOf(failed.copy(status = "FAILED"), peer)
        coEvery { leaseDao.liveCount("session", 0, any()) } returns 1

        finalizer.failCandidate("session", "candidate", "UNTRUSTED")

        coVerify(exactly = 0) { sessionDao.settleActiveSessionCas(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `last failed authoritative candidate closes session without a Coupon`() = runTest {
        val session = session(mode = CandidatePipelineMode.AUTHORITATIVE_SINGLE, status = "EXTRACTING")
        val candidate = candidate(status = "EXTRACTING")
        coEvery { sessionDao.getById("session") } returns session
        coEvery { candidateDao.get("session", "candidate") } returns candidate
        coEvery { candidateDao.getForRevision("session", 0) } returns listOf(candidate.copy(status = "FAILED"))

        val reason = "VLM_MALFORMED_RESPONSE:ROOT_KEYS_MISMATCH"
        finalizer.failCandidate("session", "candidate", reason)

        coVerify {
            candidateDao.update(match {
                it.status == "FAILED" &&
                    it.rejectionReason == reason &&
                    it.bundleValidationDecision == "REJECT" &&
                    it.bundleValidationReason == reason &&
                    !it.autoSaveEligible &&
                    it.selectedCouponId == null
            })
        }
        coVerify { sessionDao.settleActiveSessionCas("session", 0, "FAILED", 0, 0, 1,
            "NO_TRUSTED_CANDIDATE", "NO_TRUSTED_CANDIDATE", reason, any(), any()) }
    }

    @Test
    fun `shadow session completes only after every candidate is terminal`() = runTest {
        val session = session(mode = CandidatePipelineMode.SHADOW, status = "EXTRACTING")
        coEvery { sessionDao.getById("session") } returns session
        coEvery { candidateDao.getForRevision("session", 0) } returns listOf(
            candidate(status = "VALIDATED"),
            candidate(id = "partial", status = "PARTIAL_ONLY")
        )

        finalizer.completeShadowSession("session")

        coVerify { sessionDao.settleActiveSessionCas("session", 0, "COMPLETED", 0, 0, 1,
            "SHADOW_COMPARISON", null, null, any(), any()) }
    }

    @Test
    fun `review only session exposes validated candidate without a Coupon write`() = runTest {
        val session = session(
            mode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY,
            status = "EXTRACTING"
        )
        coEvery { sessionDao.getById("session") } returns session
        coEvery { candidateDao.getForRevision("session", 0) } returns listOf(
            candidate(status = "VALIDATED")
        )

        finalizer.requireReview("session")

        coVerify { sessionDao.settleActiveSessionCas("session", 0, "REVIEW_REQUIRED", 0, 1, 1,
            "CANDIDATE_REVIEW_READY", null, null, any(), null) }
    }

    @Test
    fun `review settlement waits for a peer live lease`() = runTest {
        val session = session(
            mode = CandidatePipelineMode.AUTHORITATIVE_MULTI,
            status = "EXTRACTING"
        )
        coEvery { sessionDao.getById("session") } returns session
        coEvery { candidateDao.get("session", "candidate") } returns candidate(status = "VALIDATED")
        coEvery { candidateDao.getForRevision("session", 0) } returns listOf(
            candidate(status = "VALIDATED"),
            candidate(id = "peer", status = "VALIDATED")
        )
        coEvery { leaseDao.liveCount("session", 0, any()) } returns 2

        finalizer.reconcileCandidateWhileOwned("session", "candidate")

        coVerify(exactly = 0) {
            sessionDao.settleActiveSessionCas(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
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
