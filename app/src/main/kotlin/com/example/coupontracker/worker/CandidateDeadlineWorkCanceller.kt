package com.example.coupontracker.worker

import androidx.work.WorkManager
import javax.inject.Inject

class CandidateDeadlineWorkCanceller @Inject constructor(
    private val workManager: WorkManager
) {
    fun cancel(sessionId: String, pipelineVersion: String, layoutRevision: Int) {
        workManager.cancelAllWorkByTag(
            ProcessingWorkIdentity.candidateDeadlineTag(
                sessionId,
                pipelineVersion,
                layoutRevision
            )
        )
    }
}
