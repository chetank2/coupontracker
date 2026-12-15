package com.example.coupontracker.domain.usecase

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkContinuation
import androidx.work.WorkManager
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.extraction.candidate.PixelBounds
import com.google.common.util.concurrent.Futures
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SubmitUserCropUseCaseTest {
    private lateinit var context: Context
    private lateinit var database: CouponDatabase
    private lateinit var workManager: WorkManager
    private lateinit var sourceFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        workManager = mockk(relaxed = true)
        every { workManager.getWorkInfosByTagFlow(any()) } returns
            flowOf(emptyList())
        every {
            workManager.beginUniqueWork(
                any<String>(),
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                any<OneTimeWorkRequest>()
            )
        } returns mockk<WorkContinuation> {
            every { then(any<OneTimeWorkRequest>()) } returns this
            every { enqueue() } answers {
                mockk<Operation> {
                    every { result } returns Futures.immediateFuture(Operation.SUCCESS)
                }
            }
        }
        sourceFile = File(context.cacheDir, "submit-user-crop-source.png")
        Bitmap.createBitmap(SOURCE_WIDTH, SOURCE_HEIGHT, Bitmap.Config.ARGB_8888).also { bitmap ->
            bitmap.eraseColor(Color.WHITE)
            FileOutputStream(sourceFile).use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            }
            bitmap.recycle()
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `identical canonical bounds return one child evidence artifact and enqueue`() = runBlocking {
        insertSession(SESSION_ID)
        val useCase = useCase()

        val first = useCase(
            SESSION_ID,
            REVISION,
            PixelBounds(100, 20, 220, 120)
        )
        val duplicate = useCase(
            SESSION_ID,
            REVISION,
            PixelBounds(100, 20, 200, 120)
        )

        assertTrue(first.created)
        assertFalse(duplicate.created)
        assertEquals(first.candidateId, duplicate.candidateId)
        assertEquals(1, database.couponProcessingCandidateDao().getForSession(SESSION_ID).size)
        assertEquals(
            1,
            database.couponCandidateBoundaryEvidenceDao()
                .getForCandidate(SESSION_ID, requireNotNull(first.candidateId))
                .size
        )
        val artifacts = File(context.filesDir, "candidate_crops/$SESSION_ID/r$REVISION")
            .listFiles()
            .orEmpty()
            .filter(File::isFile)
        assertEquals(1, artifacts.size)
        verify(exactly = 1) {
            workManager.beginUniqueWork(
                any<String>(),
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                any<OneTimeWorkRequest>()
            )
        }
    }

    @Test
    fun `changed bounds create deterministic active child and supersede prior child once`() =
        runBlocking {
            insertSession(SESSION_CHANGED)
            insertParent(SESSION_CHANGED)
            val useCase = useCase()
            val first = useCase(
                SESSION_CHANGED,
                REVISION,
                PixelBounds(20, 20, 120, 120),
                PARENT_ID
            )
            restoreReviewStatus(SESSION_CHANGED)

            val second = useCase(
                SESSION_CHANGED,
                REVISION,
                PixelBounds(30, 30, 130, 130),
                PARENT_ID
            )
            val duplicateSecond = useCase(
                SESSION_CHANGED,
                REVISION,
                PixelBounds(30, 30, 130, 130),
                PARENT_ID
            )

            assertEquals("r$REVISION-user-20-20-120-120", first.candidateId)
            assertEquals("r$REVISION-user-30-30-130-130", second.candidateId)
            assertFalse(duplicateSecond.created)
            val candidateDao = database.couponProcessingCandidateDao()
            val prior = requireNotNull(candidateDao.get(SESSION_CHANGED, requireNotNull(first.candidateId)))
            val active = requireNotNull(candidateDao.get(SESSION_CHANGED, requireNotNull(second.candidateId)))
            val parent = requireNotNull(candidateDao.get(SESSION_CHANGED, PARENT_ID))
            assertEquals("REJECTED", prior.status)
            assertEquals(second.candidateId, prior.supersededByCandidateId)
            assertEquals("SELECTED", active.status)
            assertEquals(PARENT_ID, active.parentCandidateId)
            assertEquals(null, active.supersededByCandidateId)
            assertEquals(second.candidateId, parent.supersededByCandidateId)
            assertEquals("REJECTED", parent.status)
            assertEquals(
                1,
                candidateDao.getForRevision(SESSION_CHANGED, REVISION).count {
                    it.ownershipSource == "USER_CROP" && it.supersededByCandidateId == null
                }
            )
            val session = requireNotNull(database.couponProcessingSessionDao().getById(SESSION_CHANGED))
            assertEquals("EXTRACTING", session.status)
            assertEquals(1, session.detectedCandidateCount)
            assertEquals(1, session.readyCandidateCount)
            assertEquals(0, session.reviewCandidateCount)
            assertEquals(
                1,
                database.couponCandidateBoundaryEvidenceDao()
                    .getForCandidate(SESSION_CHANGED, requireNotNull(first.candidateId)).size
            )
            assertEquals(
                1,
                database.couponCandidateBoundaryEvidenceDao()
                    .getForCandidate(SESSION_CHANGED, requireNotNull(second.candidateId)).size
            )
            verify(exactly = 2) {
                workManager.beginUniqueWork(
                    any<String>(),
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    any<OneTimeWorkRequest>()
                )
            }
        }

    @Test
    fun `stale revision full source and degenerate bounds are rejected`() = runBlocking {
        insertSession(SESSION_INVALID)
        val useCase = useCase()

        assertInvalid {
            useCase(SESSION_INVALID, REVISION - 1, PixelBounds(20, 20, 120, 120))
        }
        assertInvalid {
            useCase(SESSION_INVALID, REVISION, PixelBounds(0, 0, SOURCE_WIDTH, SOURCE_HEIGHT))
        }
        assertInvalid {
            useCase(SESSION_INVALID, REVISION, PixelBounds(190, 50, 220, 120))
        }

        assertTrue(database.couponProcessingCandidateDao().getForSession(SESSION_INVALID).isEmpty())
        verify(exactly = 0) {
            workManager.beginUniqueWork(
                any<String>(),
                any<ExistingWorkPolicy>(),
                any<OneTimeWorkRequest>()
            )
        }
    }

    @Test
    fun `user crop child is never auto save eligible`() = runBlocking {
        insertSession(SESSION_AUTOSAVE)

        val result = useCase()(
            SESSION_AUTOSAVE,
            REVISION,
            PixelBounds(20, 20, 120, 120)
        )

        val candidate = database.couponProcessingCandidateDao()
            .get(SESSION_AUTOSAVE, requireNotNull(result.candidateId))
        assertNotNull(candidate)
        assertFalse(requireNotNull(candidate).autoSaveEligible)
    }

    @Test
    fun `legacy crop request is a typed no-op and leaves rows unchanged`() = runBlocking {
        insertSession("legacy-crop")
        val sessionDao = database.couponProcessingSessionDao()
        val before = requireNotNull(sessionDao.getById("legacy-crop"))
        sessionDao.update(before.copy(pipelineVersion = "legacy-v1"))

        val result = useCase()(
            "legacy-crop",
            REVISION,
            PixelBounds(20, 20, 120, 120)
        )

        assertEquals(SubmitUserCropOutcome.LEGACY_UNSUPPORTED, result.outcome)
        assertTrue(database.couponProcessingCandidateDao().getForSession("legacy-crop").isEmpty())
        assertEquals("legacy-v1", sessionDao.getById("legacy-crop")?.pipelineVersion)
    }

    @Test
    fun `pre durability session cannot create a user crop`() = runBlocking {
        insertSession("pre-durable")
        val sessionDao = database.couponProcessingSessionDao()
        val session = requireNotNull(sessionDao.getById("pre-durable"))
        sessionDao.update(
            session.copy(
                originalSourceUri = null,
                normalizedSourceUri = null,
                sourceContentHash = null
            )
        )

        val result = useCase()(
            "pre-durable",
            REVISION,
            PixelBounds(20, 20, 120, 120)
        )

        assertEquals(SubmitUserCropOutcome.INVALID, result.outcome)
        assertEquals("Source lifecycle is not durable", result.reason)
        assertTrue(database.couponProcessingCandidateDao().getForSession("pre-durable").isEmpty())
    }

    @Test
    fun `concurrent different crops have one active winner`() = runBlocking {
        insertSession("concurrent")
        val useCase = useCase()
        val results = listOf(
            async { useCase("concurrent", REVISION, PixelBounds(20, 20, 120, 120)) },
            async { useCase("concurrent", REVISION, PixelBounds(30, 30, 130, 130)) }
        ).awaitAll()

        assertEquals(1, results.count { it.outcome == SubmitUserCropOutcome.CREATED })
        assertEquals(1, results.count { it.outcome == SubmitUserCropOutcome.SUPERSEDED })
        assertEquals(
            1,
            database.couponProcessingCandidateDao().getForRevision("concurrent", REVISION)
                .count { it.supersededByCandidateId == null }
        )
    }

    @Test
    fun `committed parent cannot be superseded and temporary crop is cleaned`() = runBlocking {
        insertSession("committed-parent")
        insertParent("committed-parent")
        val dao = database.couponProcessingCandidateDao()
        dao.update(requireNotNull(dao.get("committed-parent", PARENT_ID)).copy(selectedCouponId = 9L))
        val root = File(context.filesDir, "candidate_crops/committed-parent/r$REVISION")
        val before = root.listFiles().orEmpty().size

        assertInvalid {
            useCase()("committed-parent", REVISION, PixelBounds(20, 20, 120, 120), PARENT_ID)
        }

        assertEquals(before, root.listFiles().orEmpty().size)
        assertEquals(9L, dao.get("committed-parent", PARENT_ID)?.selectedCouponId)
        assertEquals(null, dao.get("committed-parent", PARENT_ID)?.supersededByCandidateId)
    }

    private fun useCase() = SubmitUserCropUseCase(
        context = context,
        database = database,
        sessionDao = database.couponProcessingSessionDao(),
        candidateDao = database.couponProcessingCandidateDao(),
        boundaryEvidenceDao = database.couponCandidateBoundaryEvidenceDao(),
        verificationScheduler = com.example.coupontracker.worker.CandidateVerificationWorkScheduler(
            workManager,
            com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator(
                database,
                database.couponProcessingSessionDao(),
                database.couponProcessingStageLeaseDao(),
                database.couponProcessingStageEventDao()
            )
        )
    )

    private suspend fun insertSession(sessionId: String) {
        database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                sessionId = sessionId,
                sourceUri = Uri.fromFile(sourceFile).toString(),
                originalSourceUri = Uri.fromFile(sourceFile).toString(),
                normalizedSourceUri = Uri.fromFile(sourceFile).toString(),
                sourceType = "GALLERY",
                status = "REVIEW_REQUIRED",
                pipelineVersion = "candidate-v2",
                configuredMode = "AUTHORITATIVE_REVIEW_ONLY",
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
                rolloutMode = "AUTHORITATIVE_REVIEW_ONLY",
                sourceWidth = SOURCE_WIDTH,
                sourceHeight = SOURCE_HEIGHT,
                sourceContentHash = "source-hash",
                layoutRevision = REVISION
            )
        )
    }

    private suspend fun insertParent(sessionId: String) {
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                CouponProcessingCandidate(
                    sessionId = sessionId,
                    candidateId = PARENT_ID,
                    status = "REVIEW_REQUIRED",
                    regionType = "CARD",
                    completeness = "COMPLETE",
                    ownershipSource = "CONTOUR",
                    layoutRevision = REVISION
                )
            )
        )
    }

    private suspend fun restoreReviewStatus(sessionId: String) {
        val sessionDao = database.couponProcessingSessionDao()
        val session = requireNotNull(sessionDao.getById(sessionId))
        sessionDao.update(session.copy(status = "REVIEW_REQUIRED"))
    }

    private suspend fun assertInvalid(block: suspend () -> SubmitUserCropResult) {
        assertEquals(SubmitUserCropOutcome.INVALID, block().outcome)
    }

    private companion object {
        const val SOURCE_WIDTH = 200
        const val SOURCE_HEIGHT = 200
        const val REVISION = 3
        const val PARENT_ID = "parent"
        const val SESSION_ID = "user-crop-idempotent"
        const val SESSION_CHANGED = "user-crop-changed"
        const val SESSION_INVALID = "user-crop-invalid"
        const val SESSION_AUTOSAVE = "user-crop-autosave"
    }
}
