package com.example.coupontracker.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateSessionRevisionDaoTest {
    private lateinit var database: CouponDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            CouponDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `retry compare and set advances once and clears dismissal`() = runBlocking {
        val dao = database.couponProcessingSessionDao()
        dao.insert(session().copy(homeDismissedAt = 10L))

        assertEquals(1, dao.retryLayoutCas(SESSION, 0, 20L))
        assertEquals(0, dao.retryLayoutCas(SESSION, 0, 21L))
        val updated = requireNotNull(dao.getById(SESSION))
        assertEquals(1, updated.layoutRevision)
        assertEquals("AWAITING_LAYOUT", updated.status)
        assertNull(updated.homeDismissedAt)
    }

    @Test
    fun `dismiss hides presentation without deleting session`() = runBlocking {
        val dao = database.couponProcessingSessionDao()
        dao.insert(session())
        assertEquals(1, dao.observeAuthoritativeActionRequiredSessions().first().size)

        assertEquals(1, dao.dismissFromHome(SESSION, 30L))

        assertEquals(0, dao.observeAuthoritativeActionRequiredSessions().first().size)
        assertEquals(SESSION, dao.getById(SESSION)?.sessionId)
    }

    @Test
    fun `home flows separate live action required and shadow sessions`() = runBlocking {
        val dao = database.couponProcessingSessionDao()
        dao.insert(session().copy(sessionId = "live", status = "EXTRACTING"))
        dao.insert(session().copy(sessionId = "action", status = "FAILED"))
        dao.insert(session().copy(sessionId = "shadow", status = "EXTRACTING", effectiveMode = "SHADOW"))

        assertEquals(listOf("live"), dao.observeAuthoritativeLiveSessions().first().map { it.sessionId })
        assertEquals(listOf("action"), dao.observeAuthoritativeActionRequiredSessions().first().map { it.sessionId })
    }

    @Test
    fun `concurrent identical source starts transactionally reuse one unresolved session`() = runBlocking {
        val dao = database.couponProcessingSessionDao()
        val outcomes = coroutineScope {
            listOf("source-a", "source-b").map { id ->
                async(Dispatchers.IO) {
                    dao.insertOrReuseUnresolved(
                        session().copy(
                            sessionId = id,
                            status = "ACCEPTED",
                            sourceContentHash = "same-hash"
                        )
                    )
                }
            }.awaitAll()
        }

        assertEquals(1, outcomes.count { it.inserted })
        assertEquals(1, outcomes.map { it.session.sessionId }.distinct().size)
    }

    @Test
    fun `stale pre durability reconciliation is idempotent and preserves session evidence`() = runBlocking {
        val dao = database.couponProcessingSessionDao()
        dao.insert(
            session().copy(
                status = "ACCEPTED",
                originalSourceUri = null,
                normalizedSourceUri = null,
                sourceContentHash = null,
                metadataJson = "{\"diagnostic\":true}",
                effectiveMode = "SHADOW",
                updatedAt = 100L
            )
        )
        database.couponProcessingCandidateDao().insertAll(
            listOf(CouponProcessingCandidate(SESSION, "evidence-owner", "PROPOSED"))
        )

        assertEquals(1, dao.reconcileStalePreDurabilitySessions(staleBefore = 500L, now = 1_000L))
        assertEquals(0, dao.reconcileStalePreDurabilitySessions(staleBefore = 500L, now = 1_001L))
        val reconciled = requireNotNull(dao.getById(SESSION))
        assertEquals("FAILED", reconciled.status)
        assertEquals("PRE_DURABILITY_SESSION_TIMEOUT", reconciled.failureCode)
        assertEquals("{\"diagnostic\":true}", reconciled.metadataJson)
        assertEquals("evidence-owner", database.couponProcessingCandidateDao().get(SESSION, "evidence-owner")?.candidateId)
    }

    @Test
    fun `stale pre durability reconciliation preserves durable shadow session`() = runBlocking {
        val dao = database.couponProcessingSessionDao()
        dao.insert(
            session().copy(
                status = "AWAITING_LAYOUT",
                effectiveMode = "SHADOW",
                originalSourceUri = "file:///original.png",
                normalizedSourceUri = "file:///normalized.png",
                sourceContentHash = "sha256",
                updatedAt = 100L
            )
        )

        assertEquals(0, dao.reconcileStalePreDurabilitySessions(staleBefore = 500L, now = 1_000L))
        assertEquals("AWAITING_LAYOUT", dao.getById(SESSION)?.status)
        assertNull(dao.getById(SESSION)?.failureCode)
    }

    @Test
    fun `stale pre durability reconciliation preserves session with live current revision lease`() = runBlocking {
        val sessionDao = database.couponProcessingSessionDao()
        sessionDao.insert(
            session().copy(
                status = "ACCEPTED",
                originalSourceUri = null,
                normalizedSourceUri = null,
                sourceContentHash = null,
                updatedAt = 100L
            )
        )
        database.couponProcessingStageLeaseDao().insert(
            CouponProcessingStageLease(
                scopeKey = SESSION,
                sessionId = SESSION,
                layoutRevision = 0,
                stage = "SOURCE_PERSIST",
                ownerId = "active-worker",
                state = "ACTIVE",
                attemptCount = 1,
                leaseStartedAt = 900L,
                leaseExpiresAt = 1_100L,
                updatedAt = 900L
            )
        )

        assertEquals(
            0,
            sessionDao.reconcileStalePreDurabilitySessions(staleBefore = 500L, now = 1_000L)
        )
        val preserved = requireNotNull(sessionDao.getById(SESSION))
        assertEquals("ACCEPTED", preserved.status)
        assertNull(preserved.failureCode)
    }

    @Test
    fun `incomplete layout cleanup removes only current uncommitted snapshot`() = runBlocking {
        val sessionDao = database.couponProcessingSessionDao()
        val candidateDao = database.couponProcessingCandidateDao()
        val boundaryDao = database.couponCandidateBoundaryEvidenceDao()
        sessionDao.insert(session().copy(layoutRevision = 2))
        candidateDao.insertAll(
            listOf(
                CouponProcessingCandidate(SESSION, "partial", "READY", cropArtifactUri = "file:///partial.jpg", layoutRevision = 2),
                CouponProcessingCandidate(SESSION, "committed", "COMMITTED", cropArtifactUri = "file:///committed.jpg", selectedCouponId = 9L, layoutRevision = 2),
                CouponProcessingCandidate(SESSION, "legacy", "READY", cropArtifactUri = "file:///legacy.jpg", layoutRevision = 1)
            )
        )
        listOf("partial", "committed").forEach { candidateId ->
            boundaryDao.insert(boundary(SESSION, candidateId, 2))
        }

        val removedUris = sessionDao.discardIncompleteLayoutSnapshot(SESSION, 2, false)

        assertEquals(listOf("file:///partial.jpg"), removedUris)
        assertNull(candidateDao.get(SESSION, "partial"))
        assertEquals(9L, candidateDao.get(SESSION, "committed")?.selectedCouponId)
        assertEquals("legacy", candidateDao.get(SESSION, "legacy")?.candidateId)
        assertTrue(boundaryDao.getForCandidate(SESSION, "partial").isEmpty())
        assertEquals(1, boundaryDao.getForCandidate(SESSION, "committed").size)
        assertEquals("AWAITING_LAYOUT", sessionDao.getById(SESSION)?.status)
        assertEquals("LAYOUT_RETRY_PENDING", sessionDao.getById(SESSION)?.lastCompletedStage)
    }

    @Test
    fun savedScreenshotReplayReusesSessionUntilCouponIsDeleted() = runBlocking {
        val sessionDao = database.couponProcessingSessionDao()
        val saved = com.example.coupontracker.data.model.Coupon(
            storeName = "Test store", description = "Offer", redeemCode = null, imageUri = null
        )
        val couponId = database.couponDao().insertCoupon(saved)
        val first = session().copy(sourceContentHash = "same-source", status = "COMPLETED")
        sessionDao.insert(first)
        database.couponProcessingCandidateDao().insertAll(
            listOf(CouponProcessingCandidate(SESSION, "saved", "COMMITTED", selectedCouponId = couponId))
        )
        val replay = first.copy(
            sessionId = "replay",
            status = "ACCEPTED",
            pipelineVersion = "candidate-v4"
        )

        assertEquals(CandidateSessionInsertOutcome(first, false), sessionDao.insertOrReuseUnresolved(replay))
        database.couponDao().deleteCoupon(saved.copy(id = couponId))
        assertEquals(CandidateSessionInsertOutcome(replay, true), sessionDao.insertOrReuseUnresolved(replay))
    }

    @Test
    fun `saved source lookup binds exact coupon and crop and exposes ambiguous sessions`() = runBlocking {
        val sessionDao = database.couponProcessingSessionDao()
        val candidateDao = database.couponProcessingCandidateDao()
        val savedCrop = "file:///saved-crop.jpg"
        sessionDao.insert(session().copy(originalSourceUri = "file:///original.source"))
        sessionDao.insert(session().copy(sessionId = "other-session"))
        candidateDao.insertAll(
            listOf(
                CouponProcessingCandidate(
                    SESSION, "matched", "COMMITTED", cropArtifactUri = savedCrop, selectedCouponId = 9L
                ),
                CouponProcessingCandidate(
                    "other-session", "different-crop", "AUTO_SAVED",
                    cropArtifactUri = "file:///another.jpg", selectedCouponId = 9L
                ),
                CouponProcessingCandidate(
                    "other-session", "different-coupon", "COMMITTED",
                    cropArtifactUri = savedCrop, selectedCouponId = 10L
                ),
                CouponProcessingCandidate(
                    "other-session", "uncommitted", "REVIEW_REQUIRED",
                    cropArtifactUri = savedCrop, selectedCouponId = 9L
                )
            )
        )

        val selected = sessionDao.observeSavedCouponSources(9L, savedCrop).first().single()
        assertEquals(SESSION, selected.sessionId)
        assertEquals("file:///original.source", selected.originalSourceUri)
        assertTrue(sessionDao.observeSavedCouponSources(99L, savedCrop).first().isEmpty())

        candidateDao.insertAll(
            listOf(
                CouponProcessingCandidate(
                    "other-session", "ambiguous", "AUTO_SAVED",
                    cropArtifactUri = savedCrop, selectedCouponId = 9L
                )
            )
        )
        assertEquals(2, sessionDao.observeSavedCouponSources(9L, savedCrop).first().size)
    }

    @Test fun retryNeedsEveryPreviousUnownedMeasurementOfThisSource() = runBlocking {
        val sessions = database.couponProcessingSessionDao()
        val candidates = database.couponProcessingCandidateDao()
        val source = "file:///source"
        val hash = "same"
        sessions.insert(session().copy(sourceUri = source, normalizedSourceUri = source, sourceContentHash = hash))
        assertEquals(1, sessions.retryLayoutCas(SESSION, 0, 42))
        suspend fun eligible() = sessions.hasUnownedGridBeforeRetry(SESSION, 1, source, hash)
        database.couponProcessingLayoutSnapshotDao().insert(
            CouponProcessingLayoutSnapshot(SESSION, 0, "COMPLETE", 4, 4, 0, 24))
        val cells = List(4) { i ->
            CouponProcessingCandidate(SESSION, "r0-$i", "REVIEW_REQUIRED", regionType = "CARD",
                ownershipSource = "VISUAL_SURFACE", rejectionReason = "MEASURE_ONLY",
                idempotencyKey = "$hash:r0-$i:candidate-v2")
        }
        candidates.insertAll(cells)
        assertTrue(!eligible())
        cells.forEach { cell ->
            database.couponCandidateBoundaryEvidenceDao().insert(boundary(SESSION, cell.candidateId, 0).copy(
                source = "VISUAL_SURFACE", status = "OBSERVED", reason = "MEASURE_ONLY"))
        }
        assertTrue(eligible())
        assertTrue(!sessions.hasUnownedGridBeforeRetry(SESSION, 2, source, hash))
        assertTrue(!sessions.hasUnownedGridBeforeRetry(SESSION, 1, source, "different"))
        val cell = cells.first()
        for (changed in listOf(cell.copy(status = "USER_REJECTED"), cell.copy(selectedCouponId = 3),
            cell.copy(boundaryValidated = true), cell.copy(cropArtifactUri = "file:///crop"),
            cell.copy(rejectionReason = "OTHER"), cell.copy(idempotencyKey = "foreign"))) {
            candidates.update(changed)
            assertTrue(!eligible())
        }
        candidates.update(cell)
        assertTrue(eligible())
        database.couponProcessingStageLeaseDao().insert(CouponProcessingStageLease(
            SESSION, SESSION, null, 0, "LAYOUT", "owner", "ACTIVE", 1, 1, 100, updatedAt = 1))
        assertTrue(!eligible())
    }

    private fun session() = CouponProcessingSession(
        sessionId = SESSION,
        sourceType = "GALLERY",
        status = "REVIEW_REQUIRED",
        pipelineVersion = "candidate-v2",
        configuredMode = "AUTHORITATIVE_REVIEW_ONLY",
        effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
        rolloutMode = "AUTHORITATIVE_REVIEW_ONLY"
    )

    private fun boundary(sessionId: String, candidateId: String, revision: Int) =
        CouponCandidateBoundaryEvidence(
            evidenceId = "$sessionId:$candidateId",
            sessionId = sessionId,
            candidateId = candidateId,
            layoutRevision = revision,
            source = "CONTOUR",
            normalizedLeft = 0.0,
            normalizedTop = 0.0,
            normalizedRight = 1.0,
            normalizedBottom = 1.0,
            pixelLeft = 0,
            pixelTop = 0,
            pixelRight = 10,
            pixelBottom = 10,
            confidence = 0.9,
            status = "ACCEPTED"
        )

    private companion object { const val SESSION = "revision-session" }
}
