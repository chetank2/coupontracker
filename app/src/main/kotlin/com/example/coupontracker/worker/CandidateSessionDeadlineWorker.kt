package com.example.coupontracker.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Durable fail-safe for a review session whose foreground observer has left. */
@HiltWorker
class CandidateSessionDeadlineWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val sessionDao: CouponProcessingSessionDao,
    private val stageLeaseCoordinator: CandidateStageLeaseCoordinator
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val session = sessionDao.getById(sessionId) ?: return Result.success()
        val now = System.currentTimeMillis()
        val settled = sessionDao.settleTerminalIfNoLiveLease(
            sessionId = sessionId,
            layoutRevision = session.layoutRevision,
            terminalStatus = "FAILED",
            failureCode = "CANDIDATE_SESSION_DEADLINE_EXCEEDED",
            failureReason = "Candidate processing exceeded the foreground review deadline",
            completedStage = "SESSION_DEADLINE",
            now = now
        )
        val completed = sessionDao.getById(sessionId)?.completedAt != null
        return if (settled == 1 || completed) {
            Result.success()
        } else if (
            stageLeaseCoordinator.hasLiveLease(sessionId, session.layoutRevision, now) &&
            now < session.createdAt + ABSOLUTE_DEADLINE_MS
        ) {
            Result.retry()
        } else if (CandidateDeadlinePolicy.shouldRetry(false, completed, now, session.createdAt)) {
            Result.retry()
        } else {
            stageLeaseCoordinator.expireSessionAtDeadline(
                sessionId,
                session.layoutRevision,
                now,
                revokeLiveLeases = true
            )
            Result.success()
        }
    }

    companion object {
        const val KEY_SESSION_ID = "session_id"
        internal const val ABSOLUTE_DEADLINE_MS = 30 * 60 * 1000L
    }
}
