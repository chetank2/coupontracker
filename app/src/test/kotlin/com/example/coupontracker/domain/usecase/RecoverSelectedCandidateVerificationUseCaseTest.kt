package com.example.coupontracker.domain.usecase

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkContinuation
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingStageLease
import com.example.coupontracker.data.processing.CandidateCropArtifactReconciler
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.worker.CandidateVerificationWorker
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import com.google.common.util.concurrent.Futures
import java.io.File
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecoverSelectedCandidateVerificationUseCaseTest {
    private lateinit var context: Context
    private lateinit var database: CouponDatabase
    private val workManager = mockk<WorkManager>(relaxed = true)
    private val enqueuedNames = mutableListOf<String>()
    private val deadlinePolicies = mutableListOf<ExistingWorkPolicy>()
    private val laneNames = mutableListOf<String>()
    private val activeCandidateTags = mutableSetOf<String>()
    private val chainedRequests = mutableListOf<OneTimeWorkRequest>()

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries().build()
        every {
            workManager.enqueueUniqueWork(
                capture(enqueuedNames),
                capture(deadlinePolicies),
                any<OneTimeWorkRequest>()
            )
        } returns mockk(relaxed = true)
        every {
            workManager.beginUniqueWork(capture(laneNames), any(), capture(chainedRequests))
        } returns mockk<WorkContinuation> {
            every { then(capture(chainedRequests)) } returns this
            every { enqueue() } answers {
                chainedRequests.flatMapTo(activeCandidateTags) { it.tags }
                mockk<Operation> {
                    every { result } returns Futures.immediateFuture(Operation.SUCCESS)
                }
            }
        }
        every { workManager.getWorkInfosByTagFlow(any()) } answers {
            val tag = firstArg<String>()
            flowOf(
                if (tag in activeCandidateTags) {
                    listOf(mockk<WorkInfo> { every { state } returns WorkInfo.State.ENQUEUED })
                } else {
                    emptyList()
                }
            )
        }
    }
    @After fun tearDown() {
        database.close()
        File(context.filesDir, "candidate_crops/recovery-session").deleteRecursively()
    }

    @Test fun `restart reconstructs selected and stale extracting without a live lease`() = runTest {
        val now = System.currentTimeMillis()
        database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                "recovery-session", sourceType = "GALLERY", status = "EXTRACTING",
                pipelineVersion = "candidate-v2",
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
                lastCompletedStage = "LAYOUT_PERSISTED",
                layoutRevision = 2
            )
        )
        val selected = crop("selected")
        val stale = crop("stale")
        val live = crop("live")
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                candidate("selected", "SELECTED", selected, now),
                candidate(
                    "stale", "EXTRACTING", stale,
                    now - CandidateStageLeaseCoordinator.DEFAULT_LEASE_DURATION_MS - 1
                ),
                candidate(
                    "live", "EXTRACTING", live,
                    now - CandidateStageLeaseCoordinator.DEFAULT_LEASE_DURATION_MS - 1
                ),
                candidate("unreadable", "SELECTED", "file:///missing", now),
                candidate("old", "SELECTED", selected, now, revision = 1)
            )
        )
        database.couponProcessingStageLeaseDao().insert(
            CouponProcessingStageLease(
                scopeKey = "recovery-session:live",
                sessionId = "recovery-session",
                candidateId = "live",
                layoutRevision = 2,
                stage = "CANDIDATE_VERIFICATION",
                ownerId = "worker",
                state = "ACTIVE",
                attemptCount = 1,
                leaseStartedAt = now,
                leaseExpiresAt = now + 60_000,
                updatedAt = now
            )
        )

        assertEquals(2, useCase()("recovery-session"))
        // A newly constructed recovery object simulates process recreation over the same DB.
        assertEquals(0, useCase()("recovery-session"))

        assertEquals(2, chainedRequests.size)
        assertTrue(chainedRequests.all { it.workSpec.workerClassName == CandidateVerificationWorker::class.java.name })
        assertEquals(
            listOf("selected", "stale"),
            chainedRequests.map { it.workSpec.input.getString(CandidateVerificationWorker.KEY_CANDIDATE_ID) }
        )
        assertEquals(1, laneNames.size)
        assertEquals(1, laneNames.toSet().size)
        assertEquals(2, enqueuedNames.size)
        assertEquals(1, enqueuedNames.toSet().size)
        assertEquals(listOf(ExistingWorkPolicy.KEEP, ExistingWorkPolicy.KEEP), deadlinePolicies)
        verify(exactly = 1) {
            workManager.beginUniqueWork(
                any(), ExistingWorkPolicy.APPEND_OR_REPLACE, any<OneTimeWorkRequest>()
            )
        }
    }

    @Test fun `review and failed sessions reconcile orphans without enqueuing work`() = runTest {
        listOf("REVIEW_REQUIRED", "FAILED").forEachIndexed { index, status ->
            val sessionId = "reconcile-${status.lowercase()}"
            insertAuthoritativeSession(sessionId, status, revision = 3)
            val now = System.currentTimeMillis()
            val root = CandidateCropArtifactReconciler.revisionRoot(context.filesDir, sessionId, 3)
                .apply { mkdirs() }
            val referenced = File(root, "referenced-owner.jpg").apply { writeText("reference") }
            val orphan = File(root, "orphan-owner.jpg").apply {
                writeText("file-before-db")
                setLastModified(now - CandidateCropArtifactReconciler.DEFAULT_GRACE_MS - 1)
            }
            val young = File(root, "young-owner.jpg").apply { writeText("young") }
            val otherRevision = CandidateCropArtifactReconciler.revisionRoot(
                context.filesDir,
                sessionId,
                4
            ).apply { mkdirs() }.resolve("other-revision-owner.jpg").apply {
                writeText("other")
                setLastModified(now - CandidateCropArtifactReconciler.DEFAULT_GRACE_MS - 1)
            }
            val otherSession = CandidateCropArtifactReconciler.revisionRoot(
                context.filesDir,
                "other-session-$index",
                3
            ).apply { mkdirs() }.resolve("other-session-owner.jpg").apply {
                writeText("other")
                setLastModified(now - CandidateCropArtifactReconciler.DEFAULT_GRACE_MS - 1)
            }
            database.couponProcessingCandidateDao().insertAll(
                listOf(
                    CouponProcessingCandidate(
                        sessionId,
                        "referenced",
                        "REVIEW_REQUIRED",
                        cropArtifactUri = Uri.fromFile(referenced).toString(),
                        layoutRevision = 3
                    )
                )
            )

            assertEquals(0, useCase()(sessionId))

            assertFalse(orphan.exists())
            assertTrue(referenced.exists())
            assertTrue(young.exists())
            assertTrue(otherRevision.exists())
            assertTrue(otherSession.exists())
            File(context.filesDir, "candidate_crops/$sessionId").deleteRecursively()
            File(context.filesDir, "candidate_crops/other-session-$index").deleteRecursively()
        }
        assertTrue(enqueuedNames.isEmpty())
    }

    @Test fun `legacy and unsupported sessions do not scan crop roots`() = runTest {
        val now = System.currentTimeMillis()
        listOf(
            Triple("legacy-session", "legacy-v1", "AUTHORITATIVE_REVIEW_ONLY"),
            Triple("shadow-session", "candidate-v2", "SHADOW")
        ).forEach { (sessionId, version, mode) ->
            database.couponProcessingSessionDao().insert(
                CouponProcessingSession(
                    sessionId,
                    sourceType = "GALLERY",
                    status = "FAILED",
                    pipelineVersion = version,
                    effectiveMode = mode,
                    layoutRevision = 3
                )
            )
            val orphan = CandidateCropArtifactReconciler.revisionRoot(
                context.filesDir,
                sessionId,
                3
            ).apply { mkdirs() }.resolve("orphan-owner.jpg").apply {
                writeText("preserve")
                setLastModified(now - CandidateCropArtifactReconciler.DEFAULT_GRACE_MS - 1)
            }

            assertEquals(0, useCase()(sessionId))
            assertTrue(orphan.exists())
            File(context.filesDir, "candidate_crops/$sessionId").deleteRecursively()
        }
        assertTrue(enqueuedNames.isEmpty())
    }

    private fun useCase() = RecoverSelectedCandidateVerificationUseCase(
        context,
        database.couponProcessingSessionDao(),
        database.couponProcessingCandidateDao(),
        database.couponProcessingStageLeaseDao(),
        CandidateCropArtifactReconciler(context, database.couponProcessingCandidateDao()),
        com.example.coupontracker.worker.CandidateVerificationWorkScheduler(
            workManager,
            CandidateStageLeaseCoordinator(
                database,
                database.couponProcessingSessionDao(),
                database.couponProcessingStageLeaseDao(),
                database.couponProcessingStageEventDao()
            )
        )
    )

    private suspend fun insertAuthoritativeSession(
        sessionId: String,
        status: String,
        revision: Int
    ) {
        database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                sessionId,
                sourceType = "GALLERY",
                status = status,
                pipelineVersion = "candidate-v2",
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
                layoutRevision = revision
            )
        )
    }

    private fun crop(candidateId: String): String {
        val root = CandidateCropArtifactReconciler.revisionRoot(
            context.filesDir,
            "recovery-session",
            2
        ).apply { mkdirs() }
        return Uri.fromFile(File(root, "$candidateId-owner.jpg").apply { writeText("crop") })
            .toString()
    }

    private fun candidate(
        id: String,
        status: String,
        uri: String,
        updatedAt: Long,
        revision: Int = 2
    ) = CouponProcessingCandidate(
        "recovery-session",
        id,
        status,
        cropArtifactUri = uri,
        layoutRevision = revision,
        updatedAt = updatedAt
    )
}
