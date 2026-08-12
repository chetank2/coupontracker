package com.example.coupontracker.worker

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CouponVerificationSchedulerTest {

    @Test
    fun `running state wins over queued terminal states`() {
        val state = CouponVerificationScheduler.mapWorkStatesToQueueState(
            listOf(
                WorkInfo.State.SUCCEEDED,
                WorkInfo.State.ENQUEUED,
                WorkInfo.State.RUNNING
            )
        )

        assertEquals(CouponVerificationQueueState.RUNNING, state)
    }

    @Test
    fun `queued state is exposed for enqueued work`() {
        val state = CouponVerificationScheduler.mapWorkStatesToQueueState(
            listOf(WorkInfo.State.ENQUEUED)
        )

        assertEquals(CouponVerificationQueueState.QUEUED, state)
    }

    @Test
    fun `terminal failures remain visible when no live work exists`() {
        val state = CouponVerificationScheduler.mapWorkStatesToQueueState(
            listOf(WorkInfo.State.FAILED)
        )

        assertEquals(CouponVerificationQueueState.FAILED, state)
    }

    @Test
    fun `empty work list is idle`() {
        val state = CouponVerificationScheduler.mapWorkStatesToQueueState(emptyList())

        assertEquals(CouponVerificationQueueState.IDLE, state)
    }

    @Test
    fun `automatic requests atomically converge on coupon and version identity`() = runTest {
        val workManager = mockk<WorkManager>(relaxed = true)
        val scheduler = CouponVerificationScheduler(workManager)

        scheduler.enqueueAutomatic(42L)
        scheduler.enqueueAutomatic(42L)

        verify(exactly = 2) {
            workManager.enqueueUniqueWork(
                CouponVerificationScheduler.uniqueWorkName(42L),
                ExistingWorkPolicy.KEEP,
                any<OneTimeWorkRequest>()
            )
        }
    }

    @Test
    fun `user request joins the same live identity without cancelling it`() = runTest {
        val workManager = mockk<WorkManager>(relaxed = true)
        val scheduler = CouponVerificationScheduler(workManager)

        scheduler.enqueueUserRequested(42L)

        verify(exactly = 1) {
            workManager.enqueueUniqueWork(
                CouponVerificationScheduler.uniqueWorkName(42L),
                ExistingWorkPolicy.KEEP,
                any<OneTimeWorkRequest>()
            )
        }
    }

    @Test
    fun `pipeline version changes every processing work identity`() {
        assertNotEquals(
            ProcessingWorkIdentity.couponVerification(42L, "verify-v1"),
            ProcessingWorkIdentity.couponVerification(42L, "verify-v2")
        )
        assertNotEquals(
            ProcessingWorkIdentity.candidatePipeline("session-1", "candidate-v1"),
            ProcessingWorkIdentity.candidatePipeline("session-1", "candidate-v2")
        )
        assertNotEquals(
            ProcessingWorkIdentity.candidateDeadline("session-1", "candidate-v1"),
            ProcessingWorkIdentity.candidateDeadline("session-1", "candidate-v2")
        )
        assertNotEquals(
            ProcessingWorkIdentity.candidateLayout("session-1", "candidate-v1"),
            ProcessingWorkIdentity.candidateLayout("session-1", "candidate-v2")
        )
        assertNotEquals(
            ProcessingWorkIdentity.candidateVerification("session-1", "candidate-1", "candidate-v1"),
            ProcessingWorkIdentity.candidateVerification("session-1", "candidate-1", "candidate-v2")
        )
        assertNotEquals(
            ProcessingWorkIdentity.candidateVerificationLane("session-1", "candidate-v1"),
            ProcessingWorkIdentity.candidateVerificationLane("session-1", "candidate-v2")
        )
    }

    @Test
    fun `work identities reject unsafe unbounded components`() {
        assertThrows(IllegalArgumentException::class.java) {
            ProcessingWorkIdentity.candidateLayout("session/../../other", "candidate-v2")
        }
    }
}
