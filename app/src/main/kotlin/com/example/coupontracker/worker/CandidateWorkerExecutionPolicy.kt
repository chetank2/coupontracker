package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.domain.processing.BundleValidationDecision
import com.example.coupontracker.extraction.candidate.CandidateVisualDisposition

internal enum class CandidateVerificationExecutionAction {
    PROCEED,
    NO_OP,
    FAIL_CROP_IDENTITY
}

internal enum class CandidateWorkerFailureAction { RETRY, FAIL }

internal enum class CandidateVisualFailureSettlementAction { RETRY, REVIEW }

internal object CandidateWorkCorrelationLog {
    fun format(
        workId: String,
        sessionId: String,
        candidateId: String,
        revision: Int,
        durableAttempt: Int?,
        claim: String,
        outcome: String,
        result: String
    ): String =
        "CANDIDATE_WORK workId=$workId session=$sessionId candidate=$candidateId " +
            "revision=$revision durableAttempt=${durableAttempt ?: 0} claim=$claim " +
            "outcome=$outcome result=$result"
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

}

internal data class CandidateVisualFailureSettlement(
    val action: CandidateVisualFailureSettlementAction,
    val candidateStatus: String,
    val bundleDecision: String,
    val reason: String,
    val couponWriteAllowed: Boolean = false
)

/** Keeps one typed visual failure reason across retry, bundle, and terminal session state. */
internal object CandidateVisualFailureSettlementPolicy {
    fun evaluate(
        disposition: CandidateVisualDisposition,
        durableAttempt: Int,
        reason: String
    ): CandidateVisualFailureSettlement {
        require(reason.isNotBlank())
        if (disposition == CandidateVisualDisposition.REVIEW) {
            return CandidateVisualFailureSettlement(
                action = CandidateVisualFailureSettlementAction.REVIEW,
                candidateStatus = "REVIEW_REQUIRED",
                bundleDecision = BundleValidationDecision.REVIEW.name,
                reason = reason
            )
        }
        return when (CandidateWorkerFailurePolicy.afterFailure(durableAttempt)) {
            CandidateWorkerFailureAction.RETRY -> CandidateVisualFailureSettlement(
                action = CandidateVisualFailureSettlementAction.RETRY,
                candidateStatus = "SELECTED",
                bundleDecision = BundleValidationDecision.REVIEW.name,
                reason = reason
            )
            CandidateWorkerFailureAction.FAIL -> CandidateVisualFailureSettlement(
                action = CandidateVisualFailureSettlementAction.REVIEW,
                candidateStatus = "REVIEW_REQUIRED",
                bundleDecision = BundleValidationDecision.REVIEW.name,
                reason = reason
            )
        }
    }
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
