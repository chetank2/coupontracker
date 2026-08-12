package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSessionDao
import javax.inject.Inject

class ReconcileStaleLegacySessionsUseCase @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao
) {
    suspend operator fun invoke(
        now: Long = System.currentTimeMillis(),
        staleAfterMs: Long = DEFAULT_STALE_AFTER_MS
    ): Int {
        require(staleAfterMs in MIN_STALE_AFTER_MS..MAX_STALE_AFTER_MS) {
            "Legacy session deadline must be between $MIN_STALE_AFTER_MS and $MAX_STALE_AFTER_MS ms"
        }
        return sessionDao.failStaleLegacySessions(
            legacyPipelineVersion = LEGACY_PIPELINE_VERSION,
            runningStatus = RUNNING_STATUS,
            failedStatus = FAILED_STATUS,
            failureCode = FAILURE_CODE,
            failureReason = FAILURE_REASON,
            reconciledStage = RECONCILED_STAGE,
            staleBefore = now - staleAfterMs,
            now = now
        )
    }

    companion object {
        const val DEFAULT_STALE_AFTER_MS = 10 * 60 * 1_000L
        const val MIN_STALE_AFTER_MS = 60 * 1_000L
        const val MAX_STALE_AFTER_MS = 24 * 60 * 60 * 1_000L
        const val LEGACY_PIPELINE_VERSION = "legacy-v1"
        const val RUNNING_STATUS = "RUNNING"
        const val FAILED_STATUS = "FAILED"
        const val FAILURE_CODE = "LEGACY_SESSION_TIMEOUT"
        const val FAILURE_REASON = "Legacy foreground extraction did not reach a terminal state before the startup deadline"
        const val RECONCILED_STAGE = "LEGACY_STALE_RECONCILED"
    }
}
