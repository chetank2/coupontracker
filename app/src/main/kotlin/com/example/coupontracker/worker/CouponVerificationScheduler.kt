package com.example.coupontracker.worker

import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CouponVerificationScheduler @Inject constructor(
    private val workManager: WorkManager
) {
    suspend fun enqueueAutomatic(couponId: Long) {
        workManager.enqueueUniqueWork(
            uniqueWorkName(couponId),
            ExistingWorkPolicy.KEEP,
            buildRequest(couponId = couponId, userRequested = false)
        )
    }

    suspend fun enqueueUserRequested(couponId: Long) {
        workManager.enqueueUniqueWork(
            uniqueWorkName(couponId),
            ExistingWorkPolicy.KEEP,
            buildRequest(couponId = couponId, userRequested = true)
        )
    }

    fun observeCouponVerificationState(couponId: Long): LiveData<CouponVerificationQueueState> {
        return CouponVerificationStateLiveData(
            workManager.getWorkInfosForUniqueWorkLiveData(uniqueWorkName(couponId))
        )
    }

    private fun buildRequest(couponId: Long, userRequested: Boolean): OneTimeWorkRequest {
        return OneTimeWorkRequestBuilder<VerifyCouponWorker>()
            .setInputData(
                workDataOf(
                    KEY_COUPON_ID to couponId,
                    KEY_USER_REQUESTED to userRequested,
                    KEY_AUTOMATIC_VERIFICATION to !userRequested
                )
            )
            .setConstraints(VERIFICATION_CONSTRAINTS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_DELAY_SECONDS, TimeUnit.SECONDS)
            .addTag(GLOBAL_TAG)
            .addTag(couponTag(couponId))
            .addTag(ProcessingWorkIdentity.couponVerificationVersionTag(couponId))
            .build()
    }

    companion object {
        const val GLOBAL_TAG = "coupon_gemma_verification"
        private const val KEY_COUPON_ID = "coupon_id"
        private const val KEY_USER_REQUESTED = "user_requested"
        private const val KEY_AUTOMATIC_VERIFICATION = "automatic_verification"
        private const val BACKOFF_DELAY_SECONDS = 30L
        private val VERIFICATION_CONSTRAINTS = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .setRequiresStorageNotLow(true)
            .build()

        fun couponTag(couponId: Long): String =
            ProcessingWorkIdentity.couponVerificationTag(couponId)

        fun uniqueWorkName(couponId: Long): String =
            ProcessingWorkIdentity.couponVerification(couponId)

        internal fun mapWorkStatesToQueueState(states: List<WorkInfo.State>): CouponVerificationQueueState {
            return when {
                states.any { it == WorkInfo.State.RUNNING } -> CouponVerificationQueueState.RUNNING
                states.any { it == WorkInfo.State.ENQUEUED } -> CouponVerificationQueueState.QUEUED
                states.any { it == WorkInfo.State.BLOCKED } -> CouponVerificationQueueState.BLOCKED
                states.any { it == WorkInfo.State.FAILED } -> CouponVerificationQueueState.FAILED
                states.any { it == WorkInfo.State.CANCELLED } -> CouponVerificationQueueState.CANCELLED
                states.any { it == WorkInfo.State.SUCCEEDED } -> CouponVerificationQueueState.SUCCEEDED
                else -> CouponVerificationQueueState.IDLE
            }
        }
    }
}

enum class CouponVerificationQueueState {
    IDLE,
    QUEUED,
    RUNNING,
    BLOCKED,
    SUCCEEDED,
    FAILED,
    CANCELLED
}

private class CouponVerificationStateLiveData(
    private val source: LiveData<List<WorkInfo>>
) : LiveData<CouponVerificationQueueState>() {
    private val observer = Observer<List<WorkInfo>> { workInfos ->
        value = CouponVerificationScheduler.mapWorkStatesToQueueState(workInfos.map { it.state })
    }

    override fun onActive() {
        source.observeForever(observer)
    }

    override fun onInactive() {
        source.removeObserver(observer)
    }
}
