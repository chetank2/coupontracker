package com.example.coupontracker.data.processing

import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkManager
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.worker.CandidatePipelineWorker
import com.example.coupontracker.worker.ProcessingWorkIdentity
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WorkManagerCandidateProcessingSchedulerTest {
    @Test
    fun `shadow request keeps idle and battery constraints without invalid backoff`() {
        val request = enqueue(CandidatePipelineMode.SHADOW)

        assertTrue(request.workSpec.constraints.requiresDeviceIdle())
        assertTrue(request.workSpec.constraints.requiresBatteryNotLow())
        assertEquals("session", request.workSpec.input.getString(CandidatePipelineWorker.KEY_SESSION_ID))
    }

    @Test
    fun `authoritative request retains linear thirty second backoff`() {
        val request = enqueue(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY)

        assertFalse(request.workSpec.constraints.requiresDeviceIdle())
        assertEquals(BackoffPolicy.LINEAR, request.workSpec.backoffPolicy)
        assertEquals(30_000L, request.workSpec.backoffDelayDuration)
    }

    private fun enqueue(mode: CandidatePipelineMode): OneTimeWorkRequest {
        val workManager = mockk<WorkManager>()
        val request = slot<OneTimeWorkRequest>()
        every {
            workManager.enqueueUniqueWork(
                ProcessingWorkIdentity.candidatePipeline("session", CANDIDATE_PIPELINE_VERSION),
                ExistingWorkPolicy.KEEP,
                capture(request)
            )
        } returns mockk<Operation>(relaxed = true)
        if (mode.isAuthoritative) {
            every {
                workManager.enqueueUniqueWork(
                    ProcessingWorkIdentity.candidateDeadline("session", CANDIDATE_PIPELINE_VERSION),
                    ExistingWorkPolicy.KEEP,
                    any<OneTimeWorkRequest>()
                )
            } returns mockk<Operation>(relaxed = true)
        }

        WorkManagerCandidateProcessingScheduler(workManager).enqueue("session", mode)
        verify(exactly = 1) {
            workManager.enqueueUniqueWork(
                ProcessingWorkIdentity.candidatePipeline("session", CANDIDATE_PIPELINE_VERSION),
                ExistingWorkPolicy.KEEP,
                any<OneTimeWorkRequest>()
            )
        }
        verify(exactly = if (mode.isAuthoritative) 1 else 0) {
            workManager.enqueueUniqueWork(
                ProcessingWorkIdentity.candidateDeadline("session", CANDIDATE_PIPELINE_VERSION),
                ExistingWorkPolicy.KEEP,
                any<OneTimeWorkRequest>()
            )
        }
        return request.captured
    }
}
