package com.example.coupontracker.extraction.capture

import android.content.Intent
import android.net.Uri
import com.example.coupontracker.data.processing.CouponIntakeSubmission
import com.example.coupontracker.data.processing.CouponMediaInput
import com.example.coupontracker.data.processing.CouponMediaIntakeOrchestrator
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingResult
import com.example.coupontracker.domain.processing.SessionStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifySequence
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class CouponExternalIntentOwnerTest {
    private val mediaIntake = mockk<CouponMediaIntakeOrchestrator>()
    private val modeProvider = mockk<CandidatePipelineModeProvider>()

    @Test
    fun `cold then two warm deliveries stay distinct and repeated warm intent reuses its session`() = runTest {
        val owner = owner(StandardTestDispatcher(testScheduler))
        val preparedInputs = mutableListOf<List<CouponMediaInput>>()
        coEvery { mediaIntake.prepare(capture(preparedInputs)) } returnsMany listOf(
            submission("batch-a"),
            submission("batch-b-1"),
            submission("batch-c-1"),
            submission("batch-c-2")
        )
        coEvery { mediaIntake.processClaimed("batch-a") } returns listOf(result("session-a"))
        coEvery { mediaIntake.processClaimed("batch-b-1") } returns listOf(result("session-b"))
        coEvery { mediaIntake.processClaimed("batch-c-1") } returns listOf(result("session-c"))
        coEvery { mediaIntake.processClaimed("batch-c-2") } returns listOf(result("session-c"))

        val acceptedA = owner.submit(sharedImage("content://fixtures/a.png")).await() as ExternalCouponIntent.MediaBatch
        val acceptedB = owner.submit(sharedImage("content://fixtures/b.png")).await() as ExternalCouponIntent.MediaBatch
        val acceptedC = owner.submit(sharedImage("content://fixtures/c.png")).await() as ExternalCouponIntent.MediaBatch
        val replayedC = owner.submit(sharedImage("content://fixtures/c.png")).await() as ExternalCouponIntent.MediaBatch

        assertEquals("session-a", acceptedA.processingSessionId)
        assertEquals("session-b", acceptedB.processingSessionId)
        assertEquals("session-c", acceptedC.processingSessionId)
        assertEquals("session-c", replayedC.processingSessionId)
        assertEquals(
            listOf(
                "content://fixtures/a.png",
                "content://fixtures/b.png",
                "content://fixtures/c.png",
                "content://fixtures/c.png"
            ),
            preparedInputs.map { it.single().uri.toString() }
        )
        coVerifySequence {
            mediaIntake.prepare(any())
            mediaIntake.processClaimed("batch-a")
            mediaIntake.prepare(any())
            mediaIntake.processClaimed("batch-b-1")
            mediaIntake.prepare(any())
            mediaIntake.processClaimed("batch-c-1")
            mediaIntake.prepare(any())
            mediaIntake.processClaimed("batch-c-2")
        }
    }

    @Test
    fun `non-authoritative submission remains a scanner fallback`() = runTest {
        val owner = owner(
            StandardTestDispatcher(testScheduler),
            CandidatePipelineMode.SHADOW
        )
        coEvery { mediaIntake.prepare(any()) } returns submission("batch-shadow")

        val accepted = owner.submit(
            sharedImage("content://fixtures/shadow.png")
        ).await() as ExternalCouponIntent.MediaBatch

        assertNull(accepted.processingSessionId)
        assertEquals("batch-shadow", accepted.batchId)
        coVerify(exactly = 0) { mediaIntake.processClaimed(any()) }
    }

    @Test
    fun `multi item delivery retains the existing batch presentation boundary`() = runTest {
        val owner = owner(StandardTestDispatcher(testScheduler))
        coEvery { mediaIntake.prepare(any()) } returns CouponIntakeSubmission("batch", 2, 2, 0)

        val accepted = owner.submit(
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/png"
                putParcelableArrayListExtra(
                    Intent.EXTRA_STREAM,
                    arrayListOf(
                        Uri.parse("content://fixtures/a.png"),
                        Uri.parse("content://fixtures/b.png")
                    )
                )
            }
        ).await() as ExternalCouponIntent.MediaBatch

        assertEquals(2, accepted.itemCount)
        assertNull(accepted.processingSessionId)
        coVerify(exactly = 0) { mediaIntake.processClaimed(any()) }
    }

    @Test
    fun `presentation cancellation and recreation replay retain one durable session`() = runTest {
        val owner = owner(StandardTestDispatcher(testScheduler))
        coEvery { mediaIntake.prepare(any()) } returnsMany listOf(
            submission("batch-first"),
            submission("batch-recreated")
        )
        coEvery { mediaIntake.processClaimed("batch-first") } returns listOf(result("session"))
        coEvery { mediaIntake.processClaimed("batch-recreated") } returns listOf(result("session"))

        val durableSubmission = owner.submit(sharedImage("content://fixtures/coupon.png"))
        val presentation = launch { durableSubmission.await() }
        presentation.cancel()
        val replayAfterRecreation = owner.submit(sharedImage("content://fixtures/coupon.png"))
        advanceUntilIdle()

        assertTrue(durableSubmission.isCompleted)
        assertEquals(
            "session",
            (durableSubmission.await() as ExternalCouponIntent.MediaBatch).processingSessionId
        )
        assertEquals(
            "session",
            (replayAfterRecreation.await() as ExternalCouponIntent.MediaBatch).processingSessionId
        )
        coVerify(exactly = 1) { mediaIntake.processClaimed("batch-first") }
        coVerify(exactly = 1) { mediaIntake.processClaimed("batch-recreated") }
    }

    @Test
    fun `staging failure becomes a typed result`() = runTest {
        val owner = owner(StandardTestDispatcher(testScheduler))
        coEvery { mediaIntake.prepare(any()) } throws IllegalStateException("STAGING_FAILED")

        val result = owner.submit(sharedImage("content://fixtures/broken.png")).await()

        assertEquals(ExternalCouponIntent.Failed("STAGING_FAILED"), result)
    }

    private fun owner(
        dispatcher: CoroutineDispatcher,
        mode: CandidatePipelineMode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
    ): CouponExternalIntentOwner {
        every { modeProvider.effectiveCurrent() } returns mode
        return CouponExternalIntentOwner(mediaIntake, modeProvider, dispatcher)
    }

    private fun sharedImage(uri: String) = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
    }

    private fun submission(batchId: String) = CouponIntakeSubmission(batchId, 1, 1, 0)

    private fun result(
        sessionId: String,
        mode: CandidatePipelineMode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
    ) = CouponProcessingResult(sessionId, SessionStatus.ACCEPTED, mode, 0, emptyList(), 0)
}
