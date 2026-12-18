package com.example.coupontracker.worker

import com.example.coupontracker.extraction.model.SelectedCouponVision
import com.example.coupontracker.model.VisionCapability
import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.data.processing.CandidateStageClaimOutcome
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageScope
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.data.processing.OwnedStageMutation
import com.example.coupontracker.extraction.candidate.CandidateVisualVerification
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/** Kept for chains persisted before field preparation moved behind crop OCR. */
@HiltWorker
class CandidateGemmaPreflightWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val preflight: CandidateFieldPreflight
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val revision = inputData.getInt(KEY_LAYOUT_REVISION, INVALID_REVISION)
        if (revision < 0) return Result.failure()
        val recovery = inputData.getBoolean(KEY_RECOVERY, false)
        val result = preflight.runStage(sessionId, revision, id.toString(), recovery)
        return if (result.claim == CandidateStageClaimOutcome.BUSY_LIVE_LEASE) Result.retry()
        else Result.success()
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

/** The session claims are shared by new candidates and older queued workers. */
class CandidateFieldPreflight @Inject constructor(
    private val control: GemmaVisionControl,
    private val leases: CandidateStageLeaseCoordinator,
    private val vision: SelectedCouponVision? = null
) {
    internal data class Attempt(
        val claim: CandidateStageClaimOutcome,
        val blocked: GemmaVisionBlockReason? = null
    )

    internal suspend fun prepare(
        sessionId: String,
        revision: Int,
        ownerId: String,
        allowRecovery: Boolean
    ): CandidateVisualVerification.ReviewRequired? {
        var result = runStage(sessionId, revision, ownerId, recovery = false)
        // Never recover on the same candidate that spent the initial preparation.
        if (allowRecovery && result.claim == CandidateStageClaimOutcome.TERMINAL) {
            result = runStage(sessionId, revision, ownerId, recovery = true)
        }
        // The verifier still checks live availability before any inference.
        return result.blocked?.let { CandidateVisualVerification.ReviewRequired("GEMMA_GATE_${it.name}", it) }
    }

    internal suspend fun runStage(
        sessionId: String,
        revision: Int,
        ownerId: String,
        recovery: Boolean
    ): Attempt {
        val choice = vision?.selection
        if (recovery && (choice?.custom == true || control.gate().blockReason != GemmaVisionBlockReason.RECOVERY_REQUIRED)) {
            return Attempt(CandidateStageClaimOutcome.TERMINAL)
        }
        val scope = CandidateStageScope(
            sessionId = sessionId,
            layoutRevision = revision,
            stage = if (recovery) CandidateGemmaPreflightWorker.RECOVERY_STAGE else CandidateGemmaPreflightWorker.STAGE
        )
        val claim = leases.claim(
            scope = scope,
            ownerId = ownerId,
            leaseDurationMs = CandidateStageDeadlinePolicy.gemmaPreflightBudgetMs(),
            maxAttempts = 1
        )
        val unavailable = GemmaVisionBlockReason.RUNTIME_NOT_READY
        if (claim.outcome == CandidateStageClaimOutcome.TERMINAL) return Attempt(claim.outcome)
        if (claim.outcome != CandidateStageClaimOutcome.ACQUIRED) return Attempt(claim.outcome, unavailable)

        val outcome = try {
            CandidateGemmaPreflightOutcome.fromDecision(
                when {
                    choice?.custom == true -> requireNotNull(vision).gate(choice, VisionCapability.FIELDS)
                    recovery -> control.gateForInference()
                    else -> control.prepareSessionInference()
                }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            CandidateGemmaPreflightOutcome.fromFailure(error)
        }
        val settled = leases.completeOwned(scope, ownerId) {
            OwnedStageMutation(Unit, outcome.terminalOutcome, outcome.failureCode)
        }
        return Attempt(claim.outcome, if (settled == null) unavailable else outcome.blockReason)
    }
}

internal data class CandidateGemmaPreflightOutcome(
    val terminalOutcome: CandidateStageTerminalOutcome,
    val failureCode: String?,
    val blockReason: GemmaVisionBlockReason? = null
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
                    "GEMMA_PREFLIGHT_${requireNotNull(decision.blockReason).name}",
                    decision.blockReason
                )
            }

        fun fromFailure(error: Throwable): CandidateGemmaPreflightOutcome =
            CandidateGemmaPreflightOutcome(
                CandidateStageTerminalOutcome.PREFLIGHT_FAILED_SAFE,
                "GEMMA_PREFLIGHT_EXCEPTION_${error.javaClass.simpleName.take(80)}",
                GemmaVisionBlockReason.RUNTIME_NOT_READY
            )
    }
}
