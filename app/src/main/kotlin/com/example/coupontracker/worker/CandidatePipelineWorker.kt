package com.example.coupontracker.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.processing.CandidateSourceArtifact
import com.example.coupontracker.data.processing.CandidateSourceArtifactStore
import com.example.coupontracker.data.processing.CandidateStageClaimOutcome
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageScope
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.data.processing.OwnedStageMutation
import com.example.coupontracker.util.ImageMetadataExtractor
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Intake-only worker. It makes the original source durable before any OCR or
 * model runs, records its stable identity, then delegates topology resolution.
 */
@HiltWorker
class CandidatePipelineWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val sessionDao: CouponProcessingSessionDao,
    private val stageLeaseCoordinator: CandidateStageLeaseCoordinator,
    private val sourceArtifactStore: CandidateSourceArtifactStore
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        var session = sessionDao.getById(sessionId) ?: return Result.success()
        if (session.status in TERMINAL_STATUSES) return Result.success()
        if (session.status == "AWAITING_LAYOUT" && session.lastCompletedStage == "SOURCE_NORMALIZED") {
            enqueueLayout(sessionId, session.pipelineVersion, session.layoutRevision)
            return Result.success()
        }
        val scope = CandidateStageScope(sessionId, layoutRevision = session.layoutRevision, stage = STAGE)
        val ownerId = id.toString()
        val claim = stageLeaseCoordinator.claim(scope, ownerId)
        when (claim.outcome) {
            CandidateStageClaimOutcome.ACQUIRED,
            CandidateStageClaimOutcome.RECOVERED_STALE_LEASE -> Unit
            CandidateStageClaimOutcome.BUSY_LIVE_LEASE -> return Result.retry()
            CandidateStageClaimOutcome.TERMINAL,
            CandidateStageClaimOutcome.INVALID_STATE -> return Result.success()
            CandidateStageClaimOutcome.ATTEMPTS_EXHAUSTED -> {
                sessionDao.update(session.copy(status = "FAILED", failureCode = "SOURCE_ATTEMPTS_EXHAUSTED", lastCompletedStage = "SOURCE_FAILED", completedAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis()))
                return Result.success()
            }
        }

        return runCatching {
            val artifact = CandidateSourceArtifact(
                originalUri = requireNotNull(session.originalSourceUri),
                normalizedUri = requireNotNull(session.normalizedSourceUri),
                width = requireNotNull(session.sourceWidth),
                height = requireNotNull(session.sourceHeight),
                orientationDegrees = requireNotNull(session.sourceOrientation),
                contentHash = requireNotNull(session.sourceContentHash),
                captureTimestamp = requireNotNull(session.captureTimestamp),
                timestampSource = session.timestampSource,
                timestampConfidence = session.timestampConfidence
            )
            check(sourceArtifactStore.isValid(artifact)) { "Durable source validation failed" }
            val now = System.currentTimeMillis()
            stageLeaseCoordinator.completeOwned(scope, ownerId, now) {
                sessionDao.update(session.copy(
                    status = "AWAITING_LAYOUT",
                    lastCompletedStage = "SOURCE_NORMALIZED",
                    updatedAt = now
                ))
                OwnedStageMutation(Unit, CandidateStageTerminalOutcome.SUCCEEDED)
            } ?: return@runCatching Result.success()
            enqueueLayout(sessionId, session.pipelineVersion, session.layoutRevision)
            Result.success()
        }.getOrElse { error ->
            val now = System.currentTimeMillis()
            when (CandidateWorkerFailurePolicy.afterFailure(requireNotNull(claim.attempt))) {
                CandidateWorkerFailureAction.RETRY -> {
                    stageLeaseCoordinator.completeOwned(scope, ownerId, now) {
                        sessionDao.update(session.copy(
                            status = "ACCEPTED",
                            failureCode = "SOURCE_PERSIST_RETRY_PENDING",
                            failureReason = error.message?.take(500),
                            lastCompletedStage = "SOURCE_RETRY_PENDING",
                            updatedAt = now
                        ))
                        OwnedStageMutation(Unit, CandidateStageTerminalOutcome.RETRYABLE_FAILURE,
                            "SOURCE_PERSIST_RETRY_PENDING")
                    }
                    Result.retry()
                }
                CandidateWorkerFailureAction.FAIL -> {
                    stageLeaseCoordinator.completeOwned(scope, ownerId, now) {
                        sessionDao.update(session.copy(
                            status = "FAILED",
                            failureCode = "SOURCE_PERSIST_FAILED",
                            failureReason = error.message?.take(500),
                            lastCompletedStage = "SOURCE_FAILED",
                            processedItems = session.totalItems,
                            updatedAt = now,
                            completedAt = now
                        ))
                        OwnedStageMutation(Unit, CandidateStageTerminalOutcome.FAILED_TERMINAL,
                            "SOURCE_PERSIST_FAILED")
                    }
                    Result.failure()
                }
            }
        }
    }

    private fun enqueueLayout(sessionId: String, pipelineVersion: String, layoutRevision: Int) {
        val request = OneTimeWorkRequestBuilder<LayoutResolutionWorker>()
            .setInputData(
                workDataOf(
                    LayoutResolutionWorker.KEY_SESSION_ID to sessionId,
                    LayoutResolutionWorker.KEY_LAYOUT_REVISION to layoutRevision
                )
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30L, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            ProcessingWorkIdentity.candidateLayout(sessionId, pipelineVersion, layoutRevision),
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    companion object {
        const val KEY_SESSION_ID = "session_id"
        private const val STAGE = "SOURCE_PERSIST"
        private val TERMINAL_STATUSES = setOf("COMPLETED", "FAILED")
    }
}

internal object CandidateIntakeTimestampPolicy {
    data class Resolved(val timestamp: Long, val source: String, val confidence: Double)

    fun resolve(
        session: CouponProcessingSession,
        evidence: ImageMetadataExtractor.CaptureTimestampEvidence?
    ): Resolved {
        session.captureTimestamp?.let {
            return Resolved(it, session.timestampSource, session.timestampConfidence)
        }
        evidence?.let { return Resolved(it.timestamp.time, it.source, it.confidence) }
        return Resolved(session.createdAt, "IMPORT_TIME_LOW", 0.1)
    }
}
