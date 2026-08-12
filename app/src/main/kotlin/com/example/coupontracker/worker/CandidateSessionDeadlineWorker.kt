package com.example.coupontracker.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.domain.usecase.FailCandidateSessionDeadlineUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Durable fail-safe for a review session whose foreground observer has left. */
@HiltWorker
class CandidateSessionDeadlineWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val failSessionAtDeadline: FailCandidateSessionDeadlineUseCase
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        failSessionAtDeadline(sessionId)
        return Result.success()
    }

    companion object {
        const val KEY_SESSION_ID = "session_id"
    }
}
