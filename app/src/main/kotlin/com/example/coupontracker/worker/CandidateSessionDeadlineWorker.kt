package com.example.coupontracker.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Stage-scoped watchdog. Stale generations are deliberately no-ops. */
@HiltWorker
class CandidateSessionDeadlineWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val stageLeaseCoordinator: CandidateStageLeaseCoordinator,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val verificationScheduler: CandidateVerificationWorkScheduler
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val candidateId = inputData.getString(KEY_CANDIDATE_ID)
        val expectedRevision = inputData.getInt(KEY_LAYOUT_REVISION, -1)
        val expectedStage = inputData.getString(KEY_EXPECTED_STAGE) ?: return Result.failure()
        val generation = inputData.getInt(KEY_GENERATION, -1)
        if (expectedRevision < 0 || generation < 1) return Result.failure()
        val now = System.currentTimeMillis()
        when (expectedStage) {
            STAGE_LAYOUT -> stageLeaseCoordinator.expireStageAttemptAtDeadline(
                CandidateStageScope(sessionId, layoutRevision = expectedRevision, stage = STAGE_LAYOUT),
                generation,
                now
            )
            STAGE_CANDIDATE_VERIFICATION -> {
                val ownedCandidateId = candidateId ?: return Result.failure()
                val expiry = stageLeaseCoordinator.expireStageAttemptAtDeadline(
                    CandidateStageScope(
                        sessionId,
                        ownedCandidateId,
                        expectedRevision,
                        STAGE_CANDIDATE_VERIFICATION
                    ),
                    generation,
                    now
                )
                if (expiry.applied) refreshSequence(sessionId, expectedRevision)
            }
            STAGE_VERIFICATION_SEQUENCE -> {
                val expiry = stageLeaseCoordinator.expireVerificationSequenceAtDeadline(
                    sessionId,
                    expectedRevision,
                    generation,
                    now
                )
                Log.i(
                    TAG,
                    "CANDIDATE_SEQUENCE_DEADLINE session=$sessionId revision=$expectedRevision " +
                        "generation=$generation resolution=${expiry.resolution} " +
                        "candidateIds=${expiry.candidateIds.joinToString(",")}"
                )
                if (expiry.applied) refreshSequence(sessionId, expectedRevision)
            }
            else -> return Result.failure()
        }
        return Result.success()
    }

    private suspend fun refreshSequence(
        sessionId: String,
        revision: Int
    ) {
        val session = sessionDao.getById(sessionId) ?: return
        verificationScheduler.refreshVerificationSequence(
            sessionId,
            session.pipelineVersion,
            revision,
            candidateDao.getForRevision(sessionId, revision)
        )
    }

    companion object {
        private const val TAG = "CandidateDeadline"
        const val KEY_SESSION_ID = "session_id"
        const val KEY_CANDIDATE_ID = "candidate_id"
        const val KEY_LAYOUT_REVISION = "layout_revision"
        const val KEY_EXPECTED_STAGE = "expected_stage"
        const val KEY_GENERATION = "generation"
        const val STAGE_LAYOUT = "LAYOUT"
        const val STAGE_CANDIDATE_VERIFICATION = "CANDIDATE_VERIFICATION"
        const val STAGE_VERIFICATION_SEQUENCE = "VERIFICATION_SEQUENCE"
    }
}
