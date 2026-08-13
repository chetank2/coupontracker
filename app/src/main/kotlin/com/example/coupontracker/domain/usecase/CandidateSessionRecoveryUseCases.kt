package com.example.coupontracker.domain.usecase

import androidx.work.ExistingWorkPolicy
import androidx.work.BackoffPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.worker.LayoutResolutionWorker
import com.example.coupontracker.worker.ProcessingWorkIdentity
import javax.inject.Inject
import java.util.concurrent.TimeUnit

class RetryCandidateLayoutUseCase @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao,
    private val workManager: WorkManager
) {
    suspend operator fun invoke(sessionId: String, expectedRevision: Int): Boolean {
        val now = System.currentTimeMillis()
        if (sessionDao.retryLayoutCas(sessionId, expectedRevision, now) != 1) return false
        val session = requireNotNull(sessionDao.getById(sessionId))
        val revision = session.layoutRevision
        val request = OneTimeWorkRequestBuilder<LayoutResolutionWorker>()
            .setInputData(
                workDataOf(
                    LayoutResolutionWorker.KEY_SESSION_ID to sessionId,
                    LayoutResolutionWorker.KEY_LAYOUT_REVISION to revision
                )
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30L, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(
            ProcessingWorkIdentity.candidateLayout(sessionId, session.pipelineVersion, revision),
            ExistingWorkPolicy.KEEP,
            request
        )
        return true
    }
}

class DismissCandidateSessionUseCase @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao
) {
    suspend operator fun invoke(sessionId: String): Boolean =
        sessionDao.dismissFromHome(sessionId, System.currentTimeMillis()) == 1
}
