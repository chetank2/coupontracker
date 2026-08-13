package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateWorkerExecutionPolicyTest {
    @Test
    fun `deadline retries for live lease then stops at absolute cap`() {
        val createdAt = 1_000L
        assertTrue(CandidateDeadlinePolicy.shouldRetry(false, false, createdAt + 1, createdAt))
        assertEquals(
            false,
            CandidateDeadlinePolicy.shouldRetry(
                false,
                false,
                createdAt + CandidateSessionDeadlineWorker.ABSOLUTE_DEADLINE_MS,
                createdAt
            )
        )
        assertEquals(false, CandidateDeadlinePolicy.shouldRetry(true, false, createdAt + 1, createdAt))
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
    fun `transient visual failures retry but contradictions fail immediately`() {
        listOf(
            "VLM_TIMEOUT",
            "VLM_INFERENCE_FAILED:IllegalStateException",
            "VLM_MALFORMED_RESPONSE:JsonException"
        ).forEach { reason ->
            assertEquals(
                reason,
                CandidateWorkerFailureAction.RETRY,
                CandidateWorkerFailurePolicy.afterVisualFailure(reason, durableAttempt = 1)
            )
            assertEquals(
                reason,
                CandidateWorkerFailureAction.FAIL,
                CandidateWorkerFailurePolicy.afterVisualFailure(reason, durableAttempt = 3)
            )
        }
        assertEquals(
            CandidateWorkerFailureAction.FAIL,
            CandidateWorkerFailurePolicy.afterVisualFailure(
                "VLM_VISUAL_STATE_CONTRADICTION:OCR_CODE_CONTRADICTS_VLM_NO_CODE_STATE",
                durableAttempt = 1
            )
        )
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
