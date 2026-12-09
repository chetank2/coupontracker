package com.example.coupontracker.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.data.processing.CandidateStageClaimOutcome
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageScope
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.data.processing.OwnedStageMutation
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Prepares the field lane and allows one recovery before an unstarted sibling. */
@HiltWorker
class CandidateGemmaPreflightWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val gemmaVisionControl: GemmaVisionControl,
    private val stageLeaseCoordinator: CandidateStageLeaseCoordinator
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val revision = inputData.getInt(KEY_LAYOUT_REVISION, INVALID_REVISION)
        if (revision < 0) return Result.failure()
        val recovery = inputData.getBoolean(KEY_RECOVERY, false)
        if (recovery && gemmaVisionControl.gate().blockReason !=
            GemmaVisionBlockReason.RECOVERY_REQUIRED
        ) return Result.success()
        val scope = CandidateStageScope(
            sessionId = sessionId,
            layoutRevision = revision,
            stage = if (recovery) RECOVERY_STAGE else STAGE
        )
        val ownerId = id.toString()
        val claim = stageLeaseCoordinator.claim(
            scope = scope,
            ownerId = ownerId,
            leaseDurationMs = CandidateStageDeadlinePolicy.gemmaPreflightBudgetMs(),
            maxAttempts = 1
        )
        when (claim.outcome) {
            CandidateStageClaimOutcome.ACQUIRED -> Unit
            CandidateStageClaimOutcome.BUSY_LIVE_LEASE -> return Result.retry()
            CandidateStageClaimOutcome.RECOVERED_STALE_LEASE,
            CandidateStageClaimOutcome.TERMINAL,
            CandidateStageClaimOutcome.INVALID_STATE,
            CandidateStageClaimOutcome.ATTEMPTS_EXHAUSTED -> return Result.success()
        }

        val outcome = runCatching {
            if (recovery) gemmaVisionControl.gateForInference()
            else gemmaVisionControl.prepareSessionInference()
        }
            .fold(
                onSuccess = CandidateGemmaPreflightOutcome::fromDecision,
                onFailure = CandidateGemmaPreflightOutcome::fromFailure
            )
        stageLeaseCoordinator.completeOwned(scope, ownerId) {
            OwnedStageMutation(
                value = Unit,
                outcome = outcome.terminalOutcome,
                failureCode = outcome.failureCode
            )
        }
        return Result.success()
    }

    companion object {
        const val KEY_SESSION_ID = "session_id"
        const val KEY_LAYOUT_REVISION = "layout_revision"
        const val KEY_RECOVERY = "recovery"
        const val STAGE = "GEMMA_FIELD_PREFLIGHT"
        const val RECOVERY_STAGE = "GEMMA_FIELD_RECOVERY"
        private const val INVALID_REVISION = -1
    }
}

internal data class CandidateGemmaPreflightOutcome(
    val terminalOutcome: CandidateStageTerminalOutcome,
    val failureCode: String?
) {
    companion object {
        fun fromDecision(decision: GemmaVisionGateDecision): CandidateGemmaPreflightOutcome =
            if (decision.allowed) {
                CandidateGemmaPreflightOutcome(
                    CandidateStageTerminalOutcome.PREFLIGHT_ALLOWED,
                    null
                )
            } else {
                CandidateGemmaPreflightOutcome(
                    CandidateStageTerminalOutcome.PREFLIGHT_BLOCKED,
                    "GEMMA_PREFLIGHT_${requireNotNull(decision.blockReason).name}"
                )
            }

        fun fromFailure(error: Throwable): CandidateGemmaPreflightOutcome =
            CandidateGemmaPreflightOutcome(
                CandidateStageTerminalOutcome.PREFLIGHT_FAILED_SAFE,
                "GEMMA_PREFLIGHT_EXCEPTION_${error.javaClass.simpleName.take(80)}"
            )
    }
}
