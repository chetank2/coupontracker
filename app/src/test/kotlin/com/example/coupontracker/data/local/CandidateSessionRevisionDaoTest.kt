package com.example.coupontracker.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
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
        assertEquals(1, dao.observeVisibleCandidateSessions().first().size)

        assertEquals(1, dao.dismissFromHome(SESSION, 30L))

        assertEquals(0, dao.observeVisibleCandidateSessions().first().size)
        assertEquals(SESSION, dao.getById(SESSION)?.sessionId)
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
