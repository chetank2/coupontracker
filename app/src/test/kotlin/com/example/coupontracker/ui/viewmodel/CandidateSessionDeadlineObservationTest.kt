package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SessionStatus
import com.example.coupontracker.domain.processing.SourceType
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CandidateSessionDeadlineObservationTest {
    @Test
    fun `terminal snapshot before deadline returns without durable failure`() = runTest {
        val snapshots = MutableStateFlow(snapshot(SessionStatus.ACCEPTED))
        var foregroundDeadlineShown = false
        var deadlineInvoked = false

        val result = async {
            awaitCandidateSessionWithDeadline(
                snapshots = snapshots,
                blockingThresholdMs = 10,
                finalDeadlineMs = 100,
                onForegroundDeadline = { foregroundDeadlineShown = true },
                failAndReadPersisted = {
                    deadlineInvoked = true
                    snapshot(SessionStatus.FAILED)
                }
            )
        }

        advanceTimeBy(5)
        snapshots.value = snapshot(SessionStatus.REVIEW_REQUIRED)
        runCurrent()

        val terminal = result.await() as CandidateSessionDeadlineResult.Terminal
        assertEquals(SessionStatus.REVIEW_REQUIRED.name, terminal.snapshot.session.status)
        assertFalse(foregroundDeadlineShown)
        assertFalse(deadlineInvoked)
    }

    @Test
    fun `stuck session invokes durable deadline and maps persisted failure`() = runTest {
        val snapshots = MutableStateFlow(snapshot(SessionStatus.ACCEPTED))
        var foregroundDeadlineShown = false
        var deadlineInvoked = false
        val persistedFailure = snapshot(SessionStatus.FAILED)

        val result = async {
            awaitCandidateSessionWithDeadline(
                snapshots = snapshots,
                blockingThresholdMs = 10,
                finalDeadlineMs = 100,
                onForegroundDeadline = { foregroundDeadlineShown = true },
                failAndReadPersisted = {
                    deadlineInvoked = true
                    persistedFailure
                }
            )
        }

        advanceTimeBy(101)
        runCurrent()

        val terminal = result.await() as CandidateSessionDeadlineResult.Terminal
        assertTrue(foregroundDeadlineShown)
        assertTrue(deadlineInvoked)
        assertEquals(SessionStatus.FAILED.name, terminal.snapshot.session.status)
    }

    private fun snapshot(status: SessionStatus) = CouponProcessingSnapshot(
        session = CouponProcessingSession(
            sessionId = "session",
            sourceType = SourceType.GALLERY.name,
            status = status.name,
            failureReason = if (status == SessionStatus.FAILED) "Deadline reached" else null
        ),
        candidates = emptyList()
    )
}
