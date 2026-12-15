package com.example.coupontracker.extraction

import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import com.example.coupontracker.worker.ProcessingWorkIdentity
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit

internal object CandidatePipelineInstrumentationSupport {
    fun ensureWorkManagerInitialized(context: Context, workerFactory: HiltWorkerFactory) {
        if (runCatching { WorkManager.getInstance(context) }.isSuccess) return
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setWorkerFactory(workerFactory).build()
        )
    }

    suspend fun releaseShadowConstraintsOnce(context: Context, sessionId: String): WorkInfo.State {
        val driver = requireNotNull(WorkManagerTestInitHelper.getTestDriver(context)) {
            "WorkManager TestDriver is required for shadow constraint diagnostic"
        }
        val manager = WorkManager.getInstance(context)
        val name = ProcessingWorkIdentity.candidatePipeline(sessionId, CANDIDATE_PIPELINE_VERSION)
        suspend fun uniqueInfo(): WorkInfo? {
            val infos = manager.getWorkInfosForUniqueWork(name).get(5, TimeUnit.SECONDS)
            require(infos.size <= 1) { "Expected exactly one candidate WorkInfo" }
            return infos.singleOrNull()
        }
        val before = withTimeout(10_000L) {
            var info = uniqueInfo()
            while (info == null) {
                delay(100L)
                info = uniqueInfo()
            }
            info
        }
        require(before.state == WorkInfo.State.ENQUEUED) {
            "Candidate work was not ENQUEUED before constraint release"
        }
        driver.setAllConstraintsMet(before.id)
        return withTimeout(120_000L) {
            var info = requireNotNull(uniqueInfo())
            while (info.state == WorkInfo.State.ENQUEUED) {
                delay(100L)
                info = requireNotNull(uniqueInfo())
            }
            info.state
        }
    }

    suspend fun awaitSettledSession(
        sessionId: String,
        sessionDao: CouponProcessingSessionDao,
        candidateDao: CouponProcessingCandidateDao
    ): Pair<CouponProcessingSession, List<CouponProcessingCandidate>> = withTimeout(600_000L) {
        var settled: Pair<CouponProcessingSession, List<CouponProcessingCandidate>>? = null
        while (settled == null) {
            val session = requireNotNull(sessionDao.getById(sessionId))
            val candidates = candidateDao.getForSession(sessionId)
            if (isSettled(session.status, candidates.map { it.status })) {
                settled = session to candidates
            } else {
                delay(250L)
            }
        }
        settled
    }

    internal fun isSettled(sessionStatus: String, candidateStatuses: List<String>): Boolean =
        sessionStatus in TERMINAL_SESSION_STATUSES &&
            candidateStatuses.none { it in ACTIVE_CANDIDATE_STATUSES }

    private val TERMINAL_SESSION_STATUSES = setOf("REVIEW_REQUIRED", "COMPLETED", "FAILED")
    private val ACTIVE_CANDIDATE_STATUSES = setOf("PROPOSED", "READY", "SELECTED", "EXTRACTING")
}
