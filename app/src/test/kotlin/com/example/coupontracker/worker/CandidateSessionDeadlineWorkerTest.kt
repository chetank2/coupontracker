package com.example.coupontracker.worker

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.VerificationSequenceDeadlineExpiry
import com.example.coupontracker.data.processing.VerificationSequenceDeadlineResolution
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateSessionDeadlineWorkerTest {
    @Test
    fun `deferred live candidate attempt is handled successfully without sequence refresh`() =
        runTest {
            val coordinator = mockk<CandidateStageLeaseCoordinator>()
            val sessionDao = mockk<CouponProcessingSessionDao>()
            val candidateDao = mockk<CouponProcessingCandidateDao>()
            val scheduler = mockk<CandidateVerificationWorkScheduler>()
            val parameters = mockk<WorkerParameters>(relaxed = true)
            every { parameters.inputData } returns Data.Builder()
                .putString(CandidateSessionDeadlineWorker.KEY_SESSION_ID, "session")
                .putInt(CandidateSessionDeadlineWorker.KEY_LAYOUT_REVISION, 2)
                .putString(
                    CandidateSessionDeadlineWorker.KEY_EXPECTED_STAGE,
                    CandidateSessionDeadlineWorker.STAGE_VERIFICATION_SEQUENCE
                )
                .putInt(CandidateSessionDeadlineWorker.KEY_GENERATION, 3)
                .build()
            coEvery {
                coordinator.expireVerificationSequenceAtDeadline(
                    "session", 2, 3, any()
                )
            } returns VerificationSequenceDeadlineExpiry(
                VerificationSequenceDeadlineResolution.DEFERRED_ACTIVE_ATTEMPT,
                listOf("candidate")
            )
            val worker = CandidateSessionDeadlineWorker(
                ApplicationProvider.getApplicationContext<Context>(),
                parameters,
                coordinator,
                sessionDao,
                candidateDao,
                scheduler
            )

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            coVerify(exactly = 0) { sessionDao.getById(any()) }
            coVerify(exactly = 0) { candidateDao.getForRevision(any(), any()) }
            coVerify(exactly = 0) {
                scheduler.refreshVerificationSequence(any(), any(), any(), any())
            }
        }
}
