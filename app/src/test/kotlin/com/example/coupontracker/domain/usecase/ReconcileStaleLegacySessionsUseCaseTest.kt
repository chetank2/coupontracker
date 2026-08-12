package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSessionDao
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconcileStaleLegacySessionsUseCaseTest {
    private val dao = mockk<CouponProcessingSessionDao>()
    private val useCase = ReconcileStaleLegacySessionsUseCase(dao)

    @Test
    fun `default deadline delegates one typed legacy-only reconciliation`() = runTest {
        coEvery { dao.failStaleLegacySessions(any(), any(), any(), any(), any(), any(), any(), any()) } returns 2
        val now = 2_000_000L

        assertEquals(2, useCase(now = now))

        coVerify(exactly = 1) {
            dao.failStaleLegacySessions(
                legacyPipelineVersion = "legacy-v1",
                runningStatus = "RUNNING",
                failedStatus = "FAILED",
                failureCode = "LEGACY_SESSION_TIMEOUT",
                failureReason = ReconcileStaleLegacySessionsUseCase.FAILURE_REASON,
                reconciledStage = "LEGACY_STALE_RECONCILED",
                staleBefore = now - ReconcileStaleLegacySessionsUseCase.DEFAULT_STALE_AFTER_MS,
                now = now
            )
        }
    }

    @Test
    fun `deadline is bounded before database mutation`() = runTest {
        var rejected = false
        try {
            useCase(now = 1_000L, staleAfterMs = ReconcileStaleLegacySessionsUseCase.MIN_STALE_AFTER_MS - 1L)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }

        assertTrue(rejected)
        coVerify(exactly = 0) { dao.failStaleLegacySessions(any(), any(), any(), any(), any(), any(), any(), any()) }
    }
}
