package com.example.coupontracker.data.processing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingCandidate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateStageLeaseCoordinatorTest {
    private lateinit var database: CouponDatabase
    private lateinit var coordinator: CandidateStageLeaseCoordinator

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            CouponDatabase::class.java
        ).allowMainThreadQueries().build()
        coordinator = CandidateStageLeaseCoordinator(
            database,
            database.couponProcessingSessionDao(),
            database.couponProcessingStageLeaseDao(),
            database.couponProcessingStageEventDao()
        )
    }

    @After fun tearDown() = database.close()

    @Test
    fun `claim distinguishes live contention and stale recovery`() = runTest {
        database.couponProcessingSessionDao().insert(session())
        val scope = CandidateStageScope(SESSION, layoutRevision = 0, stage = "SOURCE_PERSIST")

        assertEquals(CandidateStageClaimOutcome.ACQUIRED, coordinator.claim(scope, "one", now = 1L, leaseDurationMs = 10L).outcome)
        assertEquals(CandidateStageClaimOutcome.BUSY_LIVE_LEASE, coordinator.claim(scope, "two", now = 5L, leaseDurationMs = 10L).outcome)
        val recovered = coordinator.claim(scope, "two", now = 11L, leaseDurationMs = 10L)
        assertEquals(CandidateStageClaimOutcome.RECOVERED_STALE_LEASE, recovered.outcome)
        assertEquals(2, recovered.attempt)
    }

    @Test
    fun `same owner redelivery is busy until stale recovery advances attempt`() = runTest {
        database.couponProcessingSessionDao().insert(session())
        val scope = CandidateStageScope(SESSION, layoutRevision = 0, stage = "SOURCE_PERSIST")

        val first = coordinator.claim(scope, "same-owner", now = 1L, leaseDurationMs = 10L)
        val redelivery = coordinator.claim(scope, "same-owner", now = 5L, leaseDurationMs = 10L)
        val recovered = coordinator.claim(scope, "same-owner", now = 11L, leaseDurationMs = 10L)

        assertEquals(1, first.attempt)
        assertEquals(CandidateStageClaimOutcome.BUSY_LIVE_LEASE, redelivery.outcome)
        assertEquals(null, redelivery.attempt)
        assertEquals(CandidateStageClaimOutcome.RECOVERED_STALE_LEASE, recovered.outcome)
        assertEquals(2, recovered.attempt)
        val events = database.couponProcessingStageEventDao()
            .getForStage(SESSION, 0, "SOURCE_PERSIST")
        assertEquals(listOf(1, 2), events.map { it.attempt })
    }

    @Test
    fun `durable attempts stop at configured ceiling`() = runTest {
        database.couponProcessingSessionDao().insert(session())
        val scope = CandidateStageScope(SESSION, layoutRevision = 0, stage = "SOURCE_PERSIST")
        repeat(3) { index ->
            val claim = coordinator.claim(scope, "owner-$index", now = index * 20L + 1L, leaseDurationMs = 1L)
            assertEquals(index + 1, claim.attempt)
        }
        assertEquals(
            CandidateStageClaimOutcome.ATTEMPTS_EXHAUSTED,
            coordinator.claim(scope, "four", now = 100L, leaseDurationMs = 1L).outcome
        )
    }

    @Test
    fun `deadline waits for live lease then prevents late stage mutations after expiry`() = runTest {
        stageCases().forEachIndexed { index, case ->
            val sessionId = "deadline-$index"
            insertStageState(sessionId, case)
            val scope = CandidateStageScope(sessionId, case.candidateId, 0, case.stage)
            assertEquals(CandidateStageClaimOutcome.ACQUIRED,
                coordinator.claim(scope, "owner", now = 1L, leaseDurationMs = 100L).outcome)
            assertEquals(false, coordinator.expireSessionAtDeadline(sessionId, 0, 2L))
            assertEquals(true, coordinator.expireSessionAtDeadline(sessionId, 0, 101L))
            var mutated = false
            val result = coordinator.completeOwned(scope, "owner", now = 102L) {
                mutated = true
                OwnedStageMutation(Unit, CandidateStageTerminalOutcome.SUCCEEDED)
            }
            assertEquals(null, result)
            assertEquals(false, mutated)
            assertEquals("FAILED", database.couponProcessingSessionDao().getById(sessionId)?.status)
        }
    }

    @Test
    fun `owned completion transaction wins before deadline without resurrection`() = runTest {
        stageCases().forEachIndexed { index, case ->
            val sessionId = "completion-$index"
            insertStageState(sessionId, case)
            val scope = CandidateStageScope(sessionId, case.candidateId, 0, case.stage)
            coordinator.claim(scope, "owner", now = 1L, leaseDurationMs = 100L)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val completion = async {
                coordinator.completeOwned<Unit>(scope, "owner", now = 2L) {
                    entered.complete(Unit)
                    release.await()
                    val current = requireNotNull(database.couponProcessingSessionDao().getById(sessionId))
                    database.couponProcessingSessionDao().update(
                        current.copy(status = "COMPLETED", completedAt = 2L, updatedAt = 2L)
                    )
                    OwnedStageMutation(Unit, CandidateStageTerminalOutcome.SUCCEEDED)
                }
            }
            entered.await()
            release.complete(Unit)
            completion.await()
            assertEquals(false, coordinator.expireSessionAtDeadline(sessionId, 0, 3L))
            assertEquals("COMPLETED", database.couponProcessingSessionDao().getById(sessionId)?.status)
        }
    }

    @Test
    fun `absolute deadline revokes a continuously live lease and late owner is harmless`() = runTest {
        insertStageState(SESSION, StageCase("LAYOUT", null, "AWAITING_LAYOUT", "SOURCE_NORMALIZED"))
        val scope = CandidateStageScope(SESSION, layoutRevision = 0, stage = "LAYOUT")
        coordinator.claim(scope, "owner", now = 1L, leaseDurationMs = 10_000L)

        assertEquals(
            true,
            coordinator.expireSessionAtDeadline(
                SESSION, 0, 2L, revokeLiveLeases = true
            )
        )
        var mutated = false
        assertEquals(null, coordinator.completeOwned(scope, "owner", now = 3L) {
            mutated = true
            OwnedStageMutation(Unit, CandidateStageTerminalOutcome.SUCCEEDED)
        })
        assertEquals(false, mutated)
        assertEquals("FAILED", database.couponProcessingSessionDao().getById(SESSION)?.status)
    }

    @Test
    fun `completion mutation and terminal event roll back together when reconciliation fails`() = runTest {
        val sessionId = "atomic-reconciliation"
        insertStageState(sessionId, StageCase("SOURCE_PERSIST", null, "ACCEPTED", "ACCEPTED"))
        val scope = CandidateStageScope(sessionId, layoutRevision = 0, stage = "SOURCE_PERSIST")
        coordinator.claim(scope, "owner", now = 1L, leaseDurationMs = 100L)

        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking {
                coordinator.completeOwned<Unit>(scope, "owner", now = 2L) {
                    val current = requireNotNull(database.couponProcessingSessionDao().getById(sessionId))
                    database.couponProcessingSessionDao().update(current.copy(metadataJson = "mutated"))
                    error("reconciliation failed")
                }
            }
        }

        assertEquals("{}", database.couponProcessingSessionDao().getById(sessionId)?.metadataJson)
        assertEquals(
            "ACTIVE",
            database.couponProcessingStageLeaseDao().get(sessionId, 0, "SOURCE_PERSIST")?.state
        )
        assertEquals(
            "RUNNING",
            database.couponProcessingStageEventDao().getForStage(sessionId, 0, "SOURCE_PERSIST")
                .single().outcome
        )
    }

    @Test
    fun `final analysis failure settles candidate session lease and event and replay is harmless`() = runTest {
        val sessionId = "terminal-analysis"
        val case = StageCase("CANDIDATE_VERIFICATION", "candidate", "EXTRACTING", "CROPS_PERSISTED")
        insertStageState(sessionId, case)
        val scope = CandidateStageScope(sessionId, "candidate", 0, "CANDIDATE_VERIFICATION")
        repeat(3) { index ->
            coordinator.claim(scope, "owner-$index", now = index * 20L + 1L, leaseDurationMs = 2L)
        }
        val completed = coordinator.completeOwned(scope, "owner-2", now = 42L) {
            val candidate = requireNotNull(database.couponProcessingCandidateDao().get(sessionId, "candidate"))
            database.couponProcessingCandidateDao().update(
                candidate.copy(status = "FAILED", rejectionReason = "OCR_FAILED")
            )
            val session = requireNotNull(database.couponProcessingSessionDao().getById(sessionId))
            database.couponProcessingSessionDao().settleActiveSessionCas(
                sessionId, 0, "FAILED", 0, 0, session.totalItems,
                "NO_TRUSTED_CANDIDATE", "NO_TRUSTED_CANDIDATE", "OCR_FAILED", 42L, 42L
            )
            OwnedStageMutation(Unit, CandidateStageTerminalOutcome.FAILED_TERMINAL, "OCR_FAILED")
        }
        assertEquals(Unit, completed)
        assertEquals("FAILED", database.couponProcessingCandidateDao().get(sessionId, "candidate")?.status)
        assertEquals("FAILED", database.couponProcessingSessionDao().getById(sessionId)?.status)
        assertEquals("FAILED", database.couponProcessingStageLeaseDao().get(scope.scopeKey, 0, scope.stage)?.state)
        val events = database.couponProcessingStageEventDao().getForStage(scope.scopeKey, 0, scope.stage)
        assertEquals(3, events.size)
        assertEquals("FAILED_TERMINAL", events.last().outcome)
        assertEquals(null, coordinator.completeOwned(scope, "owner-2", now = 43L) {
            error("terminal replay must not execute")
        })
    }

    private suspend fun insertStageState(sessionId: String, case: StageCase) {
        database.couponProcessingSessionDao().insert(
            session().copy(
                sessionId = sessionId,
                status = case.sessionStatus,
                lastCompletedStage = case.lastCompletedStage
            )
        )
        case.candidateId?.let { candidateId ->
            database.couponProcessingCandidateDao().insertAll(
                listOf(CouponProcessingCandidate(sessionId, candidateId, "SELECTED"))
            )
        }
    }

    private fun stageCases() = listOf(
        StageCase("SOURCE_PERSIST", null, "ACCEPTED", "ACCEPTED"),
        StageCase("LAYOUT", null, "AWAITING_LAYOUT", "SOURCE_NORMALIZED"),
        StageCase("CANDIDATE_VERIFICATION", "candidate", "EXTRACTING", "CROPS_PERSISTED")
    )

    private data class StageCase(
        val stage: String,
        val candidateId: String?,
        val sessionStatus: String,
        val lastCompletedStage: String
    )

    private fun session() = CouponProcessingSession(
        sessionId = SESSION,
        sourceType = "GALLERY",
        status = "ACCEPTED",
        pipelineVersion = "candidate-v2",
        configuredMode = "AUTHORITATIVE_REVIEW_ONLY",
        effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
        rolloutMode = "AUTHORITATIVE_REVIEW_ONLY"
    )

    private companion object { const val SESSION = "lease-session" }
}
