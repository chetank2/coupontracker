package com.example.coupontracker.data.processing

import androidx.work.ExistingWorkPolicy
import androidx.work.Constraints
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import android.util.Log
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CandidatePipelineReleasePolicy
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.processing.CouponProcessingRequest
import com.example.coupontracker.domain.processing.CouponProcessingResult
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SessionStatus
import com.example.coupontracker.worker.CandidatePipelineWorker
import com.example.coupontracker.worker.CandidateSessionDeadlineWorker
import com.example.coupontracker.worker.ProcessingWorkIdentity
import com.example.coupontracker.domain.usecase.FailCandidateSessionDeadlineUseCase
import java.util.concurrent.TimeUnit
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull

interface CandidateProcessingScheduler {
    fun enqueue(sessionId: String, mode: CandidatePipelineMode)
}

internal fun shouldDeferCandidateWorkUntilIdle(mode: CandidatePipelineMode): Boolean =
    mode == CandidatePipelineMode.SHADOW

internal fun shouldScheduleCandidateDeadline(mode: CandidatePipelineMode): Boolean =
    mode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY

private fun candidateWorkConstraints(mode: CandidatePipelineMode): Constraints =
    if (shouldDeferCandidateWorkUntilIdle(mode)) {
        Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .setRequiresDeviceIdle(true)
            .build()
    } else {
        Constraints.NONE
    }

@Singleton
class WorkManagerCandidateProcessingScheduler @Inject constructor(
    private val workManager: WorkManager
) : CandidateProcessingScheduler {
    override fun enqueue(sessionId: String, mode: CandidatePipelineMode) {
        val requestBuilder = OneTimeWorkRequestBuilder<CandidatePipelineWorker>()
            .setInputData(workDataOf(CandidatePipelineWorker.KEY_SESSION_ID to sessionId))
            .setConstraints(candidateWorkConstraints(mode))
        val request = requestBuilder.build()
        workManager.enqueueUniqueWork(
            ProcessingWorkIdentity.candidatePipeline(sessionId, CANDIDATE_PIPELINE_VERSION),
            ExistingWorkPolicy.KEEP,
            request
        )
        if (shouldScheduleCandidateDeadline(mode)) {
            val deadline = OneTimeWorkRequestBuilder<CandidateSessionDeadlineWorker>()
                .setInitialDelay(
                    FailCandidateSessionDeadlineUseCase.DEADLINE_MS,
                    TimeUnit.MILLISECONDS
                )
                .setInputData(
                    workDataOf(CandidateSessionDeadlineWorker.KEY_SESSION_ID to sessionId)
                )
                .build()
            workManager.enqueueUniqueWork(
                ProcessingWorkIdentity.candidateDeadline(
                    sessionId,
                    CANDIDATE_PIPELINE_VERSION
                ),
                ExistingWorkPolicy.KEEP,
                deadline
            )
        }
    }
}

@Singleton
class RoomCouponProcessingCoordinator @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val evidenceDao: CouponCandidateFieldEvidenceDao,
    private val modeProvider: CandidatePipelineModeProvider,
    private val scheduler: CandidateProcessingScheduler
) : CouponProcessingCoordinator {
    override suspend fun start(request: CouponProcessingRequest): CouponProcessingResult {
        // The installed flag is authoritative; an intake caller cannot escalate
        // itself from SHADOW/OFF into a writing mode.
        val resolution = CandidatePipelineReleasePolicy.resolve(
            configuredMode = modeProvider.current(),
            requestedMode = request.requestedMode
        )
        val effectiveMode = resolution.effectiveMode
        val sessionId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val status = if (effectiveMode == CandidatePipelineMode.OFF) {
            SessionStatus.COMPLETED
        } else {
            SessionStatus.ACCEPTED
        }
        sessionDao.insert(
            CouponProcessingSession(
                sessionId = sessionId,
                sourceUri = request.sourceUri.toString(),
                sourceType = request.sourceType.name,
                status = status.name,
                pipelineVersion = CANDIDATE_PIPELINE_VERSION,
                configuredMode = resolution.configuredMode.name,
                effectiveMode = effectiveMode.name,
                modeDowngradeReason = resolution.downgradeReason,
                rolloutMode = effectiveMode.name,
                totalItems = 1,
                processedItems = if (effectiveMode == CandidatePipelineMode.OFF) 1 else 0,
                lastCompletedStage = if (effectiveMode == CandidatePipelineMode.OFF) {
                    "DISABLED"
                } else {
                    SessionStatus.ACCEPTED.name
                },
                metadataJson = """{"intake":"candidate_coordinator"}""",
                createdAt = now,
                updatedAt = now,
                completedAt = if (effectiveMode == CandidatePipelineMode.OFF) now else null
            )
        )
        Log.i(
            TAG,
            "CANDIDATE_ROUTE sessionId=$sessionId sourceType=${request.sourceType.name} " +
                "configuredMode=${resolution.configuredMode.name} " +
                "effectiveMode=${effectiveMode.name} " +
                "pipelineVersion=$CANDIDATE_PIPELINE_VERSION " +
                "downgradeReason=${resolution.downgradeReason ?: "NONE"}"
        )
        if (effectiveMode != CandidatePipelineMode.OFF) {
            scheduler.enqueue(sessionId, effectiveMode)
        }
        return CouponProcessingResult(
            sessionId = sessionId,
            status = status,
            effectiveMode = effectiveMode,
            detectedCandidateCount = 0,
            committedCouponIds = emptyList(),
            reviewCandidateCount = 0
        )
    }

    override fun observe(sessionId: String): Flow<CouponProcessingSnapshot> =
        combine(
            sessionDao.observeById(sessionId).filterNotNull(),
            candidateDao.observeForSession(sessionId),
            evidenceDao.observeForSession(sessionId)
        ) { session, candidates, evidence ->
            CouponProcessingSnapshot(
                session = session,
                candidates = candidates,
                fieldEvidence = evidence
            )
        }

    private companion object {
        const val TAG = "CandidateCoordinator"
    }
}
