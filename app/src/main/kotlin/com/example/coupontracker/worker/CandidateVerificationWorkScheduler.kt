package com.example.coupontracker.worker

import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object CandidateStageDeadlinePolicy {
    private const val STAGE_HANDOFF_AND_PERSISTENCE_GRACE_MS = 30_000L
    // Matches the bounded 15s primary plus 20s fallback OCR stages.
    private const val BOUNDED_OCR_BUDGET_MS = 35_000L

    fun layoutBudgetMs(policy: VisionRuntimePolicy = VisionRuntimePolicy.default()): Long =
        BOUNDED_OCR_BUDGET_MS + policy.layoutDetectorTimeoutMs +
            STAGE_HANDOFF_AND_PERSISTENCE_GRACE_MS

    fun layoutInferenceBudgetMs(policy: VisionRuntimePolicy = VisionRuntimePolicy.default()): Long =
        policy.layoutResponseTimeoutMs + STAGE_HANDOFF_AND_PERSISTENCE_GRACE_MS

    fun candidatePreparationAndQueueBudgetMs(
        policy: VisionRuntimePolicy = VisionRuntimePolicy.default()
    ): Long = BOUNDED_OCR_BUDGET_MS + policy.fieldLabelTimeoutMs +
        STAGE_HANDOFF_AND_PERSISTENCE_GRACE_MS

    fun candidateInferenceBudgetMs(policy: VisionRuntimePolicy = VisionRuntimePolicy.default()): Long =
        policy.fieldLabelTimeoutMs + STAGE_HANDOFF_AND_PERSISTENCE_GRACE_MS

    fun candidateAnalysisBudgetMs(policy: VisionRuntimePolicy = VisionRuntimePolicy.default()): Long =
        // Each field pass, including the bounded alternate OCR path, can ask for code area and expiry.
        candidatePreparationAndQueueBudgetMs(policy) + candidateInferenceBudgetMs(policy) +
            4 * policy.fieldLabelTimeoutMs

    fun verificationSequenceBudgetMs(
        remainingCandidateCount: Int,
        policy: VisionRuntimePolicy = VisionRuntimePolicy.default()
    ): Long {
        require(remainingCandidateCount > 0)
        val recoveryBudget = if (remainingCandidateCount > 1) gemmaPreflightBudgetMs(policy) else 0L
        return gemmaPreflightBudgetMs(policy) + recoveryBudget +
            remainingCandidateCount * candidateAnalysisBudgetMs(policy) +
            STAGE_HANDOFF_AND_PERSISTENCE_GRACE_MS
    }

    fun gemmaPreflightBudgetMs(
        policy: VisionRuntimePolicy = VisionRuntimePolicy.default()
    ): Long =
        GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS +
            policy.fieldLabelResponseTimeoutMs +
            STAGE_HANDOFF_AND_PERSISTENCE_GRACE_MS
}

internal object CandidateVerificationSequencePolicy {
    private val remainingStatuses = setOf("SELECTED", "EXTRACTING")

    fun remaining(candidates: List<CouponProcessingCandidate>) = candidates
        .filter {
            it.status in remainingStatuses && it.cropArtifactUri != null &&
                it.selectedCouponId == null && it.supersededByCandidateId == null
        }
        .sortedWith(
            compareBy<CouponProcessingCandidate> { it.pixelTop }
                .thenBy { it.pixelLeft }
                .thenBy { it.candidateId }
        )
}

@Singleton
class CandidateVerificationWorkScheduler @Inject constructor(
    private val workManager: WorkManager,
    private val stageLeaseCoordinator: CandidateStageLeaseCoordinator
) {
    private val enqueueMutex = Mutex()

    suspend fun enqueueChain(
        candidates: List<CouponProcessingCandidate>,
        pipelineVersion: String
    ): Int = enqueueMutex.withLock {
        val ordered = CandidateVerificationSequencePolicy.remaining(candidates)
        if (ordered.isEmpty()) return@withLock 0
        val sessionId = ordered.first().sessionId
        val revision = ordered.first().layoutRevision
        require(ordered.all { it.sessionId == sessionId && it.layoutRevision == revision })
        val missing = ordered.filter { candidate ->
            val tag = ProcessingWorkIdentity.candidateVerification(
                sessionId,
                candidate.candidateId,
                pipelineVersion,
                revision
            )
            workManager.getWorkInfosByTagFlow(tag).first().none(::isActive)
        }
        if (missing.isNotEmpty()) {
            val lane = ProcessingWorkIdentity.candidateVerificationLane(
                sessionId,
                pipelineVersion,
                revision
            )
            val requests = missing.map { request(it, pipelineVersion) }
            val measured = missing.all { it.ownershipSource == HybridCandidateAdapter.SOURCE }
            var continuation = workManager.beginUniqueWork(
                lane,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                if (measured) requests.first() else preflightRequest(sessionId, pipelineVersion, revision)
            )
            if (!measured) continuation = continuation.then(requests.first())
            requests.drop(1).forEach { request ->
                if (!measured) {
                    continuation = continuation.then(preflightRequest(sessionId, pipelineVersion, revision, recovery = true))
                }
                continuation = continuation.then(request)
            }
            continuation.enqueue().await()
        }
        scheduleVerificationSequenceDeadline(
            sessionId,
            pipelineVersion,
            revision,
            ordered.map { it.candidateId }
        )
        missing.size
    }

    private fun isActive(info: WorkInfo): Boolean = !info.state.isFinished

    fun scheduleLayoutDeadline(
        sessionId: String,
        pipelineVersion: String,
        revision: Int,
        attempt: Int
    ) = scheduleDeadline(
        sessionId = sessionId,
        pipelineVersion = pipelineVersion,
        revision = revision,
        expectedStage = CandidateSessionDeadlineWorker.STAGE_LAYOUT,
        generation = attempt,
        delayMs = CandidateStageDeadlinePolicy.layoutBudgetMs()
    )

    fun refreshLayoutInferenceDeadline(
        sessionId: String,
        pipelineVersion: String,
        revision: Int,
        attempt: Int
    ) = scheduleDeadline(
        sessionId = sessionId,
        pipelineVersion = pipelineVersion,
        revision = revision,
        expectedStage = CandidateSessionDeadlineWorker.STAGE_LAYOUT,
        generation = attempt,
        delayMs = CandidateStageDeadlinePolicy.layoutInferenceBudgetMs()
    )

    fun scheduleCandidateAttemptDeadline(
        sessionId: String,
        candidateId: String,
        pipelineVersion: String,
        revision: Int,
        attempt: Int
    ) = scheduleDeadline(
        sessionId = sessionId,
        candidateId = candidateId,
        pipelineVersion = pipelineVersion,
        revision = revision,
        expectedStage = CandidateSessionDeadlineWorker.STAGE_CANDIDATE_VERIFICATION,
        generation = attempt,
        delayMs = CandidateStageDeadlinePolicy.candidatePreparationAndQueueBudgetMs()
    )

    fun refreshCandidateInferenceDeadline(
        sessionId: String,
        candidateId: String,
        pipelineVersion: String,
        revision: Int,
        attempt: Int
    ) = scheduleDeadline(
        sessionId = sessionId,
        candidateId = candidateId,
        pipelineVersion = pipelineVersion,
        revision = revision,
        expectedStage = CandidateSessionDeadlineWorker.STAGE_CANDIDATE_VERIFICATION,
        generation = attempt,
        delayMs = CandidateStageDeadlinePolicy.candidateInferenceBudgetMs()
    )

    suspend fun refreshVerificationSequence(
        sessionId: String,
        pipelineVersion: String,
        revision: Int,
        candidates: List<CouponProcessingCandidate>
    ) {
        val remaining = CandidateVerificationSequencePolicy.remaining(candidates).filter {
            it.sessionId == sessionId && it.layoutRevision == revision
        }
        if (remaining.isEmpty()) {
            workManager.cancelAllWorkByTag(
                ProcessingWorkIdentity.candidateDeadlineTag(
                    sessionId, pipelineVersion, revision
                )
            )
            return
        }
        scheduleVerificationSequenceDeadline(
            sessionId,
            pipelineVersion,
            revision,
            remaining.map { it.candidateId }
        )
    }

    fun cancelCandidateAttemptDeadline(
        sessionId: String,
        candidateId: String,
        pipelineVersion: String,
        revision: Int
    ) {
        workManager.cancelUniqueWork(
            ProcessingWorkIdentity.candidateStageDeadline(
                sessionId,
                pipelineVersion,
                revision,
                CandidateSessionDeadlineWorker.STAGE_CANDIDATE_VERIFICATION,
                candidateId
            )
        )
    }

    private suspend fun scheduleVerificationSequenceDeadline(
        sessionId: String,
        pipelineVersion: String,
        revision: Int,
        orderedCandidateIds: List<String>
    ) {
        val generation = stageLeaseCoordinator.nextVerificationSequenceGeneration(
            sessionId,
            revision,
            orderedCandidateIds
        ) ?: return
        scheduleDeadline(
            sessionId = sessionId,
            pipelineVersion = pipelineVersion,
            revision = revision,
            expectedStage = CandidateSessionDeadlineWorker.STAGE_VERIFICATION_SEQUENCE,
            generation = generation,
            delayMs = CandidateStageDeadlinePolicy.verificationSequenceBudgetMs(
                orderedCandidateIds.size
            )
        )
    }

    private fun scheduleDeadline(
        sessionId: String,
        pipelineVersion: String,
        revision: Int,
        expectedStage: String,
        generation: Int,
        delayMs: Long,
        candidateId: String? = null
    ) {
        val request = OneTimeWorkRequestBuilder<CandidateSessionDeadlineWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    CandidateSessionDeadlineWorker.KEY_SESSION_ID to sessionId,
                    CandidateSessionDeadlineWorker.KEY_CANDIDATE_ID to candidateId,
                    CandidateSessionDeadlineWorker.KEY_LAYOUT_REVISION to revision,
                    CandidateSessionDeadlineWorker.KEY_EXPECTED_STAGE to expectedStage,
                    CandidateSessionDeadlineWorker.KEY_GENERATION to generation
                )
            )
            .addTag(
                ProcessingWorkIdentity.candidateDeadlineTag(
                    sessionId,
                    pipelineVersion,
                    revision
                )
            )
            .build()
        val baseIdentity = ProcessingWorkIdentity.candidateStageDeadline(
            sessionId,
            pipelineVersion,
            revision,
            expectedStage,
            candidateId
        )
        val isSequence = expectedStage == CandidateSessionDeadlineWorker.STAGE_VERIFICATION_SEQUENCE
        workManager.enqueueUniqueWork(
            if (isSequence) "$baseIdentity-g$generation" else baseIdentity,
            if (isSequence) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun request(
        candidate: CouponProcessingCandidate,
        pipelineVersion: String
    ): OneTimeWorkRequest {
        val identity = ProcessingWorkIdentity.candidateVerification(
            candidate.sessionId,
            candidate.candidateId,
            pipelineVersion,
            candidate.layoutRevision
        )
        return OneTimeWorkRequestBuilder<CandidateVerificationWorker>()
            .setInputData(
                workDataOf(
                    CandidateVerificationWorker.KEY_SESSION_ID to candidate.sessionId,
                    CandidateVerificationWorker.KEY_CANDIDATE_ID to candidate.candidateId,
                    CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI to candidate.cropArtifactUri
                )
            )
            .addTag(identity)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30L, TimeUnit.SECONDS)
            .build()
    }

    private fun preflightRequest(
        sessionId: String,
        pipelineVersion: String,
        revision: Int,
        recovery: Boolean = false
    ): OneTimeWorkRequest = OneTimeWorkRequestBuilder<CandidateGemmaPreflightWorker>()
        .setInputData(
            workDataOf(
                CandidateGemmaPreflightWorker.KEY_SESSION_ID to sessionId,
                CandidateGemmaPreflightWorker.KEY_LAYOUT_REVISION to revision,
                CandidateGemmaPreflightWorker.KEY_RECOVERY to recovery
            )
        )
        .addTag(
            ProcessingWorkIdentity.candidateGemmaPreflight(
                sessionId,
                pipelineVersion,
                revision
            )
        )
        .build()

}
