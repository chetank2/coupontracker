package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingCandidate

internal enum class CandidateVerificationExecutionAction {
    PROCEED,
    NO_OP,
    FAIL_CROP_IDENTITY
}

internal enum class CandidateWorkerFailureAction { RETRY, FAIL }

internal object CandidateDeadlinePolicy {
    fun shouldRetry(settled: Boolean, completed: Boolean, now: Long, createdAt: Long): Boolean =
        !settled && !completed && now < createdAt + CandidateSessionDeadlineWorker.ABSOLUTE_DEADLINE_MS
}

/**
 * A DB claim prevents concurrent at-least-once deliveries. The expiry is only
 * crash recovery; normal retries explicitly release their claim.
 */
internal object CandidateStageLeasePolicy {
    // Longer than OCR plus the bounded Gemma request and expected runtime-lock wait.
    const val LEASE_DURATION_MS = 10 * 60 * 1000L

    fun staleBefore(now: Long): Long = now - LEASE_DURATION_MS
}

/** WorkManager attempts are zero-based; three total attempts keeps recovery bounded. */
internal object CandidateWorkerFailurePolicy {
    const val MAX_ATTEMPTS = 3

    fun afterFailure(durableAttempt: Int): CandidateWorkerFailureAction =
        if (durableAttempt < MAX_ATTEMPTS) {
            CandidateWorkerFailureAction.RETRY
        } else {
            CandidateWorkerFailureAction.FAIL
        }

    fun afterVisualFailure(
        reason: String,
        durableAttempt: Int
    ): CandidateWorkerFailureAction = if (RETRYABLE_VISUAL_PREFIXES.any(reason::startsWith)) {
        afterFailure(durableAttempt)
    } else {
        CandidateWorkerFailureAction.FAIL
    }

    private val RETRYABLE_VISUAL_PREFIXES = listOf(
        "VLM_TIMEOUT",
        "VLM_INFERENCE_FAILED",
        "VLM_MALFORMED_RESPONSE"
    )
}

/**
 * Pure persisted-state gate shared by normal execution and process restart.
 * WorkManager delivery is at-least-once, so a stale request must be harmless
 * before OCR, model, or commit work begins.
 */
internal object CandidateVerificationExecutionPolicy {
    fun evaluate(
        sessionStatus: String,
        candidateStatus: String,
        persistedCropUri: String?,
        requestedCropUri: String,
        sourceUri: String?
    ): CandidateVerificationExecutionAction = when {
        sessionStatus in TERMINAL_SESSION_STATUSES ->
            CandidateVerificationExecutionAction.NO_OP
        candidateStatus in TERMINAL_CANDIDATE_STATUSES ->
            CandidateVerificationExecutionAction.NO_OP
        persistedCropUri != requestedCropUri || requestedCropUri == sourceUri ->
            CandidateVerificationExecutionAction.FAIL_CROP_IDENTITY
        else -> CandidateVerificationExecutionAction.PROCEED
    }

    private val TERMINAL_SESSION_STATUSES = setOf("COMPLETED", "FAILED")
    private val TERMINAL_CANDIDATE_STATUSES = setOf(
        "AUTO_SAVED",
        "COMMITTED",
        "REVIEW_REQUIRED",
        "PARTIAL_ONLY",
        "REJECTED",
        "FAILED"
    )
}

internal object CandidateWorkerRecoveryPolicy {
    fun verificationCandidates(
        sessionStatus: String,
        candidates: List<CouponProcessingCandidate>,
        liveLeasedCandidateIds: Set<String> = emptySet()
    ): List<CouponProcessingCandidate> {
        if (sessionStatus in setOf("COMPLETED", "FAILED")) return emptyList()
        return candidates.filter {
            it.status in setOf("SELECTED", "EXTRACTING", "VALIDATED") &&
                it.cropArtifactUri != null &&
                it.selectedCouponId == null &&
                it.candidateId !in liveLeasedCandidateIds
        }
    }
}
