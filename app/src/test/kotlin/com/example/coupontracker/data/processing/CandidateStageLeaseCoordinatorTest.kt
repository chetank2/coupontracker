package com.example.coupontracker.data.processing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.extraction.candidate.LayoutGemmaRequestKind
import com.example.coupontracker.extraction.candidate.LayoutGemmaRequestOutcome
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
        val exhausted = coordinator.claim(scope, "four", now = 100L, leaseDurationMs = 1L)
        assertEquals(CandidateStageClaimOutcome.ATTEMPTS_EXHAUSTED, exhausted.outcome)
        assertEquals(3, exhausted.attempt)
    }

    @Test
    fun `layout Gemma request kind is immutable and process death consumes one shot`() = runTest {
        insertStageState(
            SESSION,
            StageCase("LAYOUT", null, "AWAITING_LAYOUT", "SOURCE_NORMALIZED")
        )

        val first = coordinator.claimLayoutGemmaOneShot(
            SESSION,
            layoutRevision = 0,
            ownerId = "classification-owner",
            kind = LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION,
            now = 1L
        )
        val competing = coordinator.claimLayoutGemmaOneShot(
            SESSION,
            layoutRevision = 0,
            ownerId = "recovery-owner",
            kind = LayoutGemmaRequestKind.ROUGH_SEED_RECOVERY,
            now = 2L
        )
        val afterProcessDeath = coordinator.claimLayoutGemmaOneShot(
            SESSION,
            layoutRevision = 0,
            ownerId = "restarted-owner",
            kind = LayoutGemmaRequestKind.ROUGH_SEED_RECOVERY,
            now = CandidateStageLeaseCoordinator.DEFAULT_LEASE_DURATION_MS + 2L
        )

        assertEquals(CandidateStageClaimOutcome.ACQUIRED, first.outcome)
        assertEquals(CandidateStageClaimOutcome.BUSY_LIVE_LEASE, competing.outcome)
        assertEquals(CandidateStageClaimOutcome.ATTEMPTS_EXHAUSTED, afterProcessDeath.outcome)
        val event = database.couponProcessingStageEventDao()
            .getForStage(SESSION, 0, "LAYOUT_FULL_IMAGE_GEMMA")
            .single()
        assertEquals(LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION.name,
            event.inputArtifactIdentity)
        assertEquals("FAILED_TERMINAL", event.outcome)
    }

    @Test
    fun `settled layout Gemma request cannot switch to recovery kind`() = runTest {
        insertStageState(
            SESSION,
            StageCase("LAYOUT", null, "AWAITING_LAYOUT", "SOURCE_NORMALIZED")
        )
        assertEquals(
            CandidateStageClaimOutcome.ACQUIRED,
            coordinator.claimLayoutGemmaOneShot(
                SESSION, 0, "owner", LayoutGemmaRequestKind.ROUGH_SEED_RECOVERY, 1L
            ).outcome
        )
        assertEquals(
            true,
            coordinator.settleLayoutGemmaOneShot(
                SESSION, 0, "owner", LayoutGemmaRequestOutcome.SUCCEEDED, now = 2L
            )
        )
        assertEquals(
            CandidateStageClaimOutcome.TERMINAL,
            coordinator.claimLayoutGemmaOneShot(
                SESSION, 0, "other", LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION, 3L
            ).outcome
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
    fun `owned completion rolls back mutation when lease settlement loses ownership`() = runTest {
        val sessionId = "lease-settlement-rollback"
        insertStageState(sessionId, StageCase("SOURCE_PERSIST", null, "ACCEPTED", "ACCEPTED"))
        val scope = CandidateStageScope(sessionId, layoutRevision = 0, stage = "SOURCE_PERSIST")
        coordinator.claim(scope, "owner", now = 1L, leaseDurationMs = 100L)

        val completed = coordinator.completeOwned<Unit>(scope, "owner", now = 2L) {
            val current = requireNotNull(database.couponProcessingSessionDao().getById(sessionId))
            database.couponProcessingSessionDao().update(current.copy(metadataJson = "must-roll-back"))
            database.couponProcessingStageLeaseDao().settleOwned(
                scope.scopeKey, scope.layoutRevision, scope.stage, "owner",
                "FAILED", "TEST_INTERFERENCE", "TEST_INTERFERENCE", 2L
            )
            OwnedStageMutation(Unit, CandidateStageTerminalOutcome.SUCCEEDED)
        }

        assertEquals(null, completed)
        assertEquals("{}", database.couponProcessingSessionDao().getById(sessionId)?.metadataJson)
        assertEquals(
            "ACTIVE",
            database.couponProcessingStageLeaseDao()
                .get(scope.scopeKey, scope.layoutRevision, scope.stage)?.state
        )
    }

    @Test
    fun `owned completion rolls back mutation and lease when event is already settled`() = runTest {
        val sessionId = "event-settlement-rollback"
        insertStageState(sessionId, StageCase("SOURCE_PERSIST", null, "ACCEPTED", "ACCEPTED"))
        val scope = CandidateStageScope(sessionId, layoutRevision = 0, stage = "SOURCE_PERSIST")
        coordinator.claim(scope, "owner", now = 1L, leaseDurationMs = 100L)
        assertEquals(
            1,
            database.couponProcessingStageEventDao().complete(
                "$sessionId:0:SOURCE_PERSIST:1", "PRESET", null, 2L
            )
        )

        val completed = coordinator.completeOwned<Unit>(scope, "owner", now = 3L) {
            val current = requireNotNull(database.couponProcessingSessionDao().getById(sessionId))
            database.couponProcessingSessionDao().update(current.copy(metadataJson = "must-roll-back"))
            OwnedStageMutation(Unit, CandidateStageTerminalOutcome.SUCCEEDED)
        }

        assertEquals(null, completed)
        assertEquals("{}", database.couponProcessingSessionDao().getById(sessionId)?.metadataJson)
        assertEquals(
            "ACTIVE",
            database.couponProcessingStageLeaseDao()
                .get(scope.scopeKey, scope.layoutRevision, scope.stage)?.state
        )
    }

    @Test
    fun `direct settlement rolls back lease when event is already settled`() = runTest {
        val sessionId = "direct-event-settlement-rollback"
        insertStageState(sessionId, StageCase("SOURCE_PERSIST", null, "ACCEPTED", "ACCEPTED"))
        val scope = CandidateStageScope(sessionId, layoutRevision = 0, stage = "SOURCE_PERSIST")
        coordinator.claim(scope, "owner", now = 1L, leaseDurationMs = 100L)
        database.couponProcessingStageEventDao().complete(
            "$sessionId:0:SOURCE_PERSIST:1", "PRESET", null, 2L
        )

        assertEquals(
            false,
            coordinator.settle(scope, "owner", CandidateStageTerminalOutcome.SUCCEEDED, now = 3L)
        )
        assertEquals(
            "ACTIVE",
            database.couponProcessingStageLeaseDao()
                .get(scope.scopeKey, scope.layoutRevision, scope.stage)?.state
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

    @Test
    fun `candidate verification permit serializes one session but not different sessions`() = runTest {
        insertVerificationSession("one", listOf("a", "b"))
        insertVerificationSession("two", listOf("c"))
        val a = CandidateStageScope("one", "a", 0, "CANDIDATE_VERIFICATION")
        val b = CandidateStageScope("one", "b", 0, "CANDIDATE_VERIFICATION")
        val c = CandidateStageScope("two", "c", 0, "CANDIDATE_VERIFICATION")

        assertEquals(CandidateStageClaimOutcome.ACQUIRED, coordinator.claim(a, "a-owner", 1L).outcome)
        assertEquals(CandidateStageClaimOutcome.BUSY_LIVE_LEASE, coordinator.claim(b, "b-owner", 2L).outcome)
        assertEquals(CandidateStageClaimOutcome.ACQUIRED, coordinator.claim(c, "c-owner", 2L).outcome)
        assertEquals(Unit, coordinator.completeOwned(a, "a-owner", 3L) {
            OwnedStageMutation(Unit, CandidateStageTerminalOutcome.SUCCEEDED)
        })
        assertEquals(CandidateStageClaimOutcome.ACQUIRED, coordinator.claim(b, "b-owner", 4L).outcome)
    }

    @Test
    fun `attempt deadline is generation scoped and blocks a late owner mutation`() = runTest {
        insertVerificationSession("attempt-deadline", listOf("candidate"))
        val scope = CandidateStageScope(
            "attempt-deadline", "candidate", 0, "CANDIDATE_VERIFICATION"
        )
        val claim = coordinator.claim(scope, "owner", 1L)

        assertEquals(false, coordinator.expireStageAttemptAtDeadline(scope, 2, 2L).applied)
        assertEquals(true, coordinator.expireStageAttemptAtDeadline(scope, requireNotNull(claim.attempt), 3L).applied)
        var mutated = false
        assertEquals(null, coordinator.completeOwned(scope, "owner", 4L) {
            mutated = true
            OwnedStageMutation(Unit, CandidateStageTerminalOutcome.SUCCEEDED)
        })
        assertEquals(false, mutated)
        assertEquals("FAILED", database.couponProcessingCandidateDao()
            .get("attempt-deadline", "candidate")?.status)
        assertEquals("FAILED", database.couponProcessingSessionDao()
            .getById("attempt-deadline")?.status)
        assertEquals(false, coordinator.expireStageAttemptAtDeadline(
            scope, requireNotNull(claim.attempt), 5L
        ).applied)
        assertEquals("FAILED", database.couponProcessingSessionDao()
            .getById("attempt-deadline")?.status)
    }

    @Test
    fun `deadline in one session cannot settle another session or accept its late write`() = runTest {
        insertVerificationSession("deadline-a", listOf("candidate"))
        insertVerificationSession("deadline-b", listOf("candidate"))
        val a = CandidateStageScope("deadline-a", "candidate", 0, "CANDIDATE_VERIFICATION")
        val b = CandidateStageScope("deadline-b", "candidate", 0, "CANDIDATE_VERIFICATION")
        val aClaim = coordinator.claim(a, "owner-a", 1L)
        coordinator.claim(b, "owner-b", 1L)

        assertEquals(true, coordinator.expireStageAttemptAtDeadline(
            a, requireNotNull(aClaim.attempt), 2L
        ).applied)
        assertEquals("ACTIVE", database.couponProcessingStageLeaseDao()
            .get(b.scopeKey, 0, b.stage)?.state)
        assertEquals("SELECTED", database.couponProcessingCandidateDao()
            .get("deadline-b", "candidate")?.status)
        assertEquals(Unit, coordinator.completeOwned(b, "owner-b", 3L) {
            OwnedStageMutation(Unit, CandidateStageTerminalOutcome.SUCCEEDED)
        })
        assertEquals(null, coordinator.completeOwned(a, "owner-a", 3L) {
            error("expired owner must not execute")
        })
    }

    @Test
    fun `same count replacement makes the older sequence generation stale`() = runTest {
        insertVerificationSession("sequence", listOf("a", "b"))
        val first = requireNotNull(coordinator.nextVerificationSequenceGeneration(
            "sequence", 0, listOf("a", "b"), 1L
        ))
        assertEquals(first, coordinator.nextVerificationSequenceGeneration(
            "sequence", 0, listOf("a", "b"), 2L
        ))
        val candidateDao = database.couponProcessingCandidateDao()
        candidateDao.update(requireNotNull(candidateDao.get("sequence", "b")).copy(
            status = "REJECTED",
            updatedAt = 3L
        ))
        candidateDao.insertAll(listOf(
            CouponProcessingCandidate(
                sessionId = "sequence",
                candidateId = "c",
                status = "SELECTED",
                cropArtifactUri = "file:///crop-c.jpg",
                pixelTop = 10,
                pixelLeft = 10,
                layoutRevision = 0
            )
        ))
        val replacement = requireNotNull(
            coordinator.nextVerificationSequenceGeneration(
                "sequence", 0, listOf("a", "c"), 4L
            )
        )
        assertEquals(
            VerificationSequenceDeadlineResolution.STALE,
            coordinator.expireVerificationSequenceAtDeadline("sequence", 0, first, 5L).resolution
        )
        assertEquals(listOf("SELECTED", "REJECTED", "SELECTED"),
            candidateDao.getForRevision("sequence", 0).map { it.status })
        val expiry = coordinator.expireVerificationSequenceAtDeadline(
            "sequence", 0, replacement, 6L
        )
        assertEquals(VerificationSequenceDeadlineResolution.APPLIED, expiry.resolution)
        assertEquals(listOf("a", "c"), expiry.candidateIds)
        assertEquals("FAILED", database.couponProcessingSessionDao().getById("sequence")?.status)
        assertEquals(
            VerificationSequenceDeadlineResolution.STALE,
            coordinator.expireVerificationSequenceAtDeadline(
                "sequence", 0, replacement, 7L
            ).resolution
        )
    }

    @Test
    fun `sequence deadline defers without mutation while current candidate attempt is live`() =
        runTest {
            insertVerificationSession("sequence-live", listOf("a", "b"))
            val generation = requireNotNull(coordinator.nextVerificationSequenceGeneration(
                "sequence-live", 0, listOf("a", "b"), 1L
            ))
            val scope = CandidateStageScope(
                "sequence-live", "a", 0, "CANDIDATE_VERIFICATION"
            )
            val claim = coordinator.claim(
                scope,
                ownerId = "active-owner",
                now = 2L,
                leaseDurationMs = 100L
            )
            val eventsBefore = database.couponProcessingStageEventDao()
                .getForStage(scope.scopeKey, 0, scope.stage)

            val expiry = coordinator.expireVerificationSequenceAtDeadline(
                "sequence-live", 0, generation, 3L
            )

            assertEquals(
                VerificationSequenceDeadlineResolution.DEFERRED_ACTIVE_ATTEMPT,
                expiry.resolution
            )
            assertEquals(listOf("a"), expiry.candidateIds)
            assertEquals(
                "EXTRACTING",
                database.couponProcessingSessionDao().getById("sequence-live")?.status
            )
            assertEquals(
                listOf("SELECTED", "SELECTED"),
                database.couponProcessingCandidateDao().getForRevision("sequence-live", 0)
                    .map { it.status }
            )
            assertEquals(
                "ACTIVE",
                database.couponProcessingStageLeaseDao().get(scope.scopeKey, 0, scope.stage)?.state
            )
            assertEquals(eventsBefore, database.couponProcessingStageEventDao()
                .getForStage(scope.scopeKey, 0, scope.stage))
            assertEquals(1, claim.attempt)
        }

    @Test
    fun `sequence deadline reports no remaining candidates without mutation`() = runTest {
        insertVerificationSession("sequence-empty", listOf("a"))
        val generation = requireNotNull(coordinator.nextVerificationSequenceGeneration(
            "sequence-empty", 0, listOf("a"), 1L
        ))
        val candidateDao = database.couponProcessingCandidateDao()
        candidateDao.update(requireNotNull(candidateDao.get("sequence-empty", "a")).copy(
            status = "REJECTED",
            updatedAt = 2L
        ))

        val expiry = coordinator.expireVerificationSequenceAtDeadline(
            "sequence-empty", 0, generation, 3L
        )

        assertEquals(VerificationSequenceDeadlineResolution.NO_REMAINING, expiry.resolution)
        assertEquals(
            "EXTRACTING",
            database.couponProcessingSessionDao().getById("sequence-empty")?.status
        )
        assertEquals("REJECTED", candidateDao.get("sequence-empty", "a")?.status)
    }

    @Test
    fun `sequence deadline reports stale generation without mutation`() = runTest {
        insertVerificationSession("sequence-stale", listOf("a"))
        val generation = requireNotNull(coordinator.nextVerificationSequenceGeneration(
            "sequence-stale", 0, listOf("a"), 1L
        ))

        val expiry = coordinator.expireVerificationSequenceAtDeadline(
            "sequence-stale", 0, generation + 1, 2L
        )

        assertEquals(VerificationSequenceDeadlineResolution.STALE, expiry.resolution)
        assertEquals("SELECTED", database.couponProcessingCandidateDao()
            .get("sequence-stale", "a")?.status)
        assertEquals("EXTRACTING", database.couponProcessingSessionDao()
            .getById("sequence-stale")?.status)
    }

    private val field = CandidateStageScope(SESSION, layoutRevision = 0, stage = "HYBRID_FIELD_GEMMA")

    private suspend fun addMeasuredCandidates() {
        database.couponProcessingCandidateDao().insertAll(listOf("a", "b").map {
            CouponProcessingCandidate(SESSION, it, "EXTRACTING",
                ownershipSource = com.example.coupontracker.extraction.candidate.HybridCandidateAdapter.SOURCE,
                ownershipAmbiguous = false, boundaryValidated = true)
        })
    }

    private val first = field.copy(candidateId = "a")
    private val second = field.copy(candidateId = "b")
    private fun verification(crop: CandidateStageScope) = crop.copy(stage = "CANDIDATE_VERIFICATION")

    @Test
    fun fieldReservationsRequireCurrentVerificationAndSurviveRestartPerCrop() = runTest {
        database.couponProcessingSessionDao().insert(session().copy(status = "EXTRACTING"))
        addMeasuredCandidates()
        assertEquals(false, coordinator.claim(first, "a", now = 1).acquired)
        assertEquals(true, coordinator.claim(verification(first), "a", now = 1).acquired)
        for (other in listOf(field, second, first.copy(candidateId = "foreign"), first.copy(layoutRevision = 1))) {
            assertEquals(false, coordinator.claim(other, "a", now = 2).acquired)
        }
        assertEquals(false, coordinator.claim(first, "other", now = 2).acquired)
        assertEquals(false, coordinator.claim(verification(second), "b", now = 2).acquired)
        assertEquals(true, coordinator.claim(first, "a", now = 3, leaseDurationMs = 10).acquired)
        assertEquals(false, coordinator.claim(first, "a", now = 4).acquired)
        val restarted = CandidateStageLeaseCoordinator(database, database.couponProcessingSessionDao(),
            database.couponProcessingStageLeaseDao(), database.couponProcessingStageEventDao())
        assertEquals(false, restarted.claim(first, "a", now = 99).acquired)
        assertEquals(true, restarted.settle(verification(first), "a", CandidateStageTerminalOutcome.REVIEWED, now = 100))
        assertEquals(true, restarted.claim(verification(second), "b", now = 101).acquired)
        assertEquals(true, restarted.claim(second, "b", now = 102).acquired)
        assertEquals(true, restarted.settle(second, "b", CandidateStageTerminalOutcome.SUCCEEDED, now = 103))
        assertEquals(false, restarted.claim(second, "b", now = 104).acquired)
        for (scope in listOf(first, second)) {
            val events = database.couponProcessingStageEventDao().getForStage(scope.scopeKey, 0, field.stage)
            assertEquals(scope.candidateId, events.single().candidateId)
        }
    }

    @Test
    fun expiredOwnerAndLegacyReservationCannotRunABatch() = runTest {
        database.couponProcessingSessionDao().insert(session().copy(status = "EXTRACTING"))
        addMeasuredCandidates()
        assertEquals(true, coordinator.claim(verification(first), "a", now = 1, leaseDurationMs = 10).acquired)
        assertEquals(false, coordinator.claim(first, "a", now = 12).acquired)
        assertEquals(true, coordinator.claim(verification(second), "b", now = 13).acquired)
        database.couponProcessingStageLeaseDao().insert(com.example.coupontracker.data.local.CouponProcessingStageLease(
            SESSION, SESSION, null, 0, field.stage, "legacy", "FAILED", 1, 1, 2, updatedAt = 2
        ))
        assertEquals(false, coordinator.claim(second, "b", now = 14).acquired)
    }

    @Test
    fun failedLayoutInferenceConsumesTheOnlyReservation() = runTest {
        val initial = session().copy(status = "AWAITING_LAYOUT", lastCompletedStage = "SOURCE_NORMALIZED")
        database.couponProcessingSessionDao().insert(initial)
        val layout = field.copy(stage = "LAYOUT_FULL_IMAGE_GEMMA")
        assertEquals(true, coordinator.claim(layout, "layout").acquired)
        assertEquals(true, coordinator.settle(layout, "layout", CandidateStageTerminalOutcome.FAILED_TERMINAL))
        database.couponProcessingSessionDao().update(initial.copy(status = "EXTRACTING"))
        addMeasuredCandidates()
        assertEquals(true, coordinator.claim(verification(first), "a").acquired)
        assertEquals(false, coordinator.claim(first, "a").acquired)
    }

    @Test
    fun shadowCannotReserveFieldGemma() = runTest {
        database.couponProcessingSessionDao().insert(session().copy(status = "EXTRACTING", rolloutMode = "SHADOW"))
        addMeasuredCandidates()
        assertEquals(true, coordinator.claim(verification(first), "a").acquired)
        assertEquals(false, coordinator.claim(first, "a").acquired)
    }

    private suspend fun insertVerificationSession(sessionId: String, candidateIds: List<String>) {
        database.couponProcessingSessionDao().insert(
            session().copy(
                sessionId = sessionId,
                status = "EXTRACTING",
                lastCompletedStage = "LAYOUT_PERSISTED"
            )
        )
        database.couponProcessingCandidateDao().insertAll(candidateIds.mapIndexed { index, id ->
            CouponProcessingCandidate(
                sessionId = sessionId,
                candidateId = id,
                status = "SELECTED",
                cropArtifactUri = "file:///crop-$id.jpg",
                pixelTop = index * 10,
                pixelLeft = index * 10,
                layoutRevision = 0
            )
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
