package com.example.coupontracker.extraction

import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

internal object CandidatePipelineInstrumentationSupport {
    fun ensureWorkManagerInitialized(context: Context, workerFactory: HiltWorkerFactory) {
        if (runCatching { WorkManager.getInstance(context) }.isSuccess) return
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setWorkerFactory(workerFactory).build()
        )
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
            val workersSettled = candidates.none {
                it.status in setOf("PROPOSED", "READY", "SELECTED", "EXTRACTING")
            } && (candidates.isNotEmpty() || session.status == "FAILED")
            if (session.status in TERMINAL_SESSION_STATUSES && workersSettled) {
                settled = session to candidates
            } else {
                delay(250L)
            }
        }
        settled
    }

    private val TERMINAL_SESSION_STATUSES = setOf("REVIEW_REQUIRED", "COMPLETED", "FAILED")
}
