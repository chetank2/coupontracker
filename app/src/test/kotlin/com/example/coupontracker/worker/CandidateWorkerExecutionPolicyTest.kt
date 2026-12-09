package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.extraction.candidate.CandidateVisualDisposition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateWorkerExecutionPolicyTest {
    @Test
    fun `verification sequence budget scales with remaining candidates`() {
        assertTrue(
            CandidateStageDeadlinePolicy.verificationSequenceBudgetMs(2) >
                CandidateStageDeadlinePolicy.verificationSequenceBudgetMs(1)
        )
        assertTrue(
            CandidateStageDeadlinePolicy.verificationSequenceBudgetMs(1) >
                CandidateStageDeadlinePolicy.gemmaPreflightBudgetMs() +
                CandidateStageDeadlinePolicy.candidateAnalysisBudgetMs()
        )
    }

    @Test
    fun `preflight identity is session revision and pipeline scoped`() {
        assertEquals(
            "candidate-gemma-preflight-candidate-v2-session-r3",
            ProcessingWorkIdentity.candidateGemmaPreflight(
                "session", "candidate-v2", 3
            )
        )
    }
    @Test
    fun `terminal session and candidate deliveries are no ops`() {
        assertEquals(
            CandidateVerificationExecutionAction.NO_OP,
            decision(sessionStatus = "COMPLETED", candidateStatus = "SELECTED")
        )
        listOf(
            "AUTO_SAVED",
            "COMMITTED",
            "REVIEW_REQUIRED",
            "PARTIAL_ONLY",
            "REJECTED",
            "FAILED"
        ).forEach { status ->
            assertEquals(
                status,
                CandidateVerificationExecutionAction.NO_OP,
                decision(sessionStatus = "EXTRACTING", candidateStatus = status)
            )
        }
    }

    @Test
    fun `crop mismatch fails safely before extraction`() {
        assertEquals(
            CandidateVerificationExecutionAction.FAIL_CROP_IDENTITY,
            decision(persistedCropUri = "file://owned", requestedCropUri = "file://other")
        )
        assertEquals(
            CandidateVerificationExecutionAction.FAIL_CROP_IDENTITY,
            decision(requestedCropUri = "file://source", sourceUri = "file://source")
        )
    }

    @Test
    fun `worker failures retry twice then fail terminally`() {
        assertEquals(
            CandidateWorkerFailureAction.RETRY,
            CandidateWorkerFailurePolicy.afterFailure(durableAttempt = 1)
        )
        assertEquals(
            CandidateWorkerFailureAction.RETRY,
            CandidateWorkerFailurePolicy.afterFailure(durableAttempt = 2)
        )
        assertEquals(
            CandidateWorkerFailureAction.FAIL,
            CandidateWorkerFailurePolicy.afterFailure(durableAttempt = 3)
        )
        assertEquals(
            CandidateWorkerFailureAction.FAIL,
            CandidateWorkerFailurePolicy.afterFailure(durableAttempt = 10)
        )
    }

    @Test
    fun `stage lease is bounded and deterministic for crash recovery`() {
        val now = 1_000_000L

        assertEquals(
            now - CandidateStageLeasePolicy.LEASE_DURATION_MS,
            CandidateStageLeasePolicy.staleBefore(now)
        )
        assertTrue(CandidateStageLeasePolicy.LEASE_DURATION_MS >= 120_000L)
    }

    @Test
    fun `typed schema violation reviews on first attempt with zero Coupon write authority`() {
        val reason = "VLM_MALFORMED_RESPONSE:ROOT_KEYS_MISMATCH"

        val settlement = CandidateVisualFailureSettlementPolicy.evaluate(
            disposition = CandidateVisualDisposition.REVIEW,
            durableAttempt = 1,
            reason = reason
        )

        assertEquals(CandidateVisualFailureSettlementAction.REVIEW, settlement.action)
        assertEquals("REVIEW_REQUIRED", settlement.candidateStatus)
        assertEquals("REVIEW", settlement.bundleDecision)
        assertEquals(reason, settlement.reason)
        assertTrue(!settlement.couponWriteAllowed)
    }

    @Test
    fun `transport inference failure still retries before final review`() {
        val reason = "VLM_INFERENCE_FAILED:IllegalStateException"

        val settlement = CandidateVisualFailureSettlementPolicy.evaluate(
            disposition = CandidateVisualDisposition.RETRYABLE_FAILURE,
            durableAttempt = 1,
            reason = reason
        )

        assertEquals(CandidateVisualFailureSettlementAction.RETRY, settlement.action)
        assertEquals("SELECTED", settlement.candidateStatus)
        assertEquals("REVIEW", settlement.bundleDecision)
        assertEquals(reason, settlement.reason)
        assertTrue(!settlement.couponWriteAllowed)
    }

    @Test
    fun `candidate correlation log contains identities and control state only`() {
        val message = CandidateWorkCorrelationLog.format(
            workId = "work-1",
            sessionId = "session-1",
            candidateId = "candidate-1",
            revision = 4,
            durableAttempt = 3,
            claim = "ATTEMPTS_EXHAUSTED",
            outcome = "REVIEW",
            result = "SUCCESS"
        )

        assertEquals(
            "CANDIDATE_WORK workId=work-1 session=session-1 candidate=candidate-1 " +
                "revision=4 durableAttempt=3 claim=ATTEMPTS_EXHAUSTED " +
                "outcome=REVIEW result=SUCCESS",
            message
        )
    }

    @Test
    fun `review disposition settles durably without retry or Coupon write authority`() {
        val reason = "VLM_TIMEOUT"

        val settlement = CandidateVisualFailureSettlementPolicy.evaluate(
            disposition = CandidateVisualDisposition.REVIEW,
            durableAttempt = 1,
            reason = reason
        )

        assertEquals(CandidateVisualFailureSettlementAction.REVIEW, settlement.action)
        assertEquals("REVIEW_REQUIRED", settlement.candidateStatus)
        assertEquals("REVIEW", settlement.bundleDecision)
        assertEquals(reason, settlement.reason)
        assertTrue(!settlement.couponWriteAllowed)
    }

    @Test
    fun `validated candidate remains restart reconstructable`() {
        assertEquals(
            CandidateVerificationExecutionAction.PROCEED,
            decision(candidateStatus = "VALIDATED")
        )
    }

    @Test
    fun `restart recovery selects only unfinished owned crops`() {
        val recovered = CandidateWorkerRecoveryPolicy.verificationCandidates(
            sessionStatus = "EXTRACTING",
            candidates = listOf(
                candidate("selected", "SELECTED", crop = "file://selected"),
                candidate("extracting", "EXTRACTING", crop = "file://extracting"),
                candidate("validated", "VALIDATED", crop = "file://validated"),
                candidate("missing-crop", "SELECTED", crop = null),
                candidate("saved", "AUTO_SAVED", crop = "file://saved", couponId = 9L),
                candidate("review", "REVIEW_REQUIRED", crop = "file://review")
            )
        )

        assertEquals(listOf("selected", "extracting", "validated"), recovered.map { it.candidateId })
        assertTrue(
            CandidateWorkerRecoveryPolicy.verificationCandidates(
                sessionStatus = "FAILED",
                candidates = recovered
            ).isEmpty()
        )
    }

    @Test
    fun `restart recovery does not enqueue a candidate with a live verification lease`() {
        val recovered = CandidateWorkerRecoveryPolicy.verificationCandidates(
            sessionStatus = "EXTRACTING",
            candidates = listOf(
                candidate("live", "EXTRACTING", crop = "file://live"),
                candidate("stale", "EXTRACTING", crop = "file://stale")
            ),
            liveLeasedCandidateIds = setOf("live")
        )

        assertEquals(listOf("stale"), recovered.map { it.candidateId })
    }

    @Test
    fun `ready crop is not extraction recoverable until layout atomically selects it`() {
        val ready = candidate("ready", "READY", crop = "file://ready")

        assertTrue(
            CandidateWorkerRecoveryPolicy.verificationCandidates(
                sessionStatus = "AWAITING_LAYOUT",
                candidates = listOf(ready)
            ).isEmpty()
        )
        assertEquals("READY", ready.status)
    }

    private fun decision(
        sessionStatus: String = "EXTRACTING",
        candidateStatus: String = "SELECTED",
        persistedCropUri: String? = "file://owned",
        requestedCropUri: String = "file://owned",
        sourceUri: String? = "file://source"
    ) = CandidateVerificationExecutionPolicy.evaluate(
        sessionStatus,
        candidateStatus,
        persistedCropUri,
        requestedCropUri,
        sourceUri
    )

    private fun candidate(
        id: String,
        status: String,
        crop: String?,
        couponId: Long? = null
    ) = CouponProcessingCandidate(
        sessionId = "session",
        candidateId = id,
        status = status,
        cropArtifactUri = crop,
        selectedCouponId = couponId
    )
}
