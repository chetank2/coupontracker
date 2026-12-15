package com.example.coupontracker.data.processing

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkManager
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import com.example.coupontracker.domain.processing.CandidatePipelineMode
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

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 23)
class WorkManagerCandidateProcessingSchedulerInstrumentedTest {
    @Test
    fun idleShadowRequestBuildsWithoutSchedulingAWorker() {
        val request = captureRequest(CandidatePipelineMode.SHADOW)

        assertTrue(request.workSpec.constraints.requiresDeviceIdle())
        assertTrue(request.workSpec.constraints.requiresBatteryNotLow())
    }

    @Test
    fun authoritativeRequestKeepsLinearBackoff() {
        val request = captureRequest(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY)

        assertFalse(request.workSpec.constraints.requiresDeviceIdle())
        assertEquals(BackoffPolicy.LINEAR, request.workSpec.backoffPolicy)
        assertEquals(30_000L, request.workSpec.backoffDelayDuration)
    }

    private fun captureRequest(mode: CandidatePipelineMode): OneTimeWorkRequest {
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
