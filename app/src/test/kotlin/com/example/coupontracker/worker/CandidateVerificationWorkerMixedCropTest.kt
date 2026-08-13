package com.example.coupontracker.worker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import androidx.work.Data
import androidx.work.WorkerParameters
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponCandidateOcrSpan
import com.example.coupontracker.data.local.CouponCandidateOcrSpanDao
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.processing.CandidateStageScope
import com.example.coupontracker.data.processing.CandidateStageClaim
import com.example.coupontracker.data.processing.CandidateStageClaimOutcome
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.usecase.CommitProcessingCandidateUseCase
import com.example.coupontracker.extraction.candidate.CandidateCropBoundaryDecision
import com.example.coupontracker.ocr.OcrTextSpan
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateVerificationWorkerMixedCropTest {
    @Test
    fun `final production analysis failure settles durable state and terminal replay is harmless`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val sessionId = "production-terminal"
            val candidateId = "candidate"
            val cropFile = File(context.cacheDir, "final-attempt-analysis.png")
            val bitmap = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
            FileOutputStream(cropFile).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            val cropUri = Uri.fromFile(cropFile).toString()
            database.couponProcessingSessionDao().insert(
                CouponProcessingSession(
                    sessionId = sessionId,
                    sourceUri = "file:///source.jpg",
                    sourceType = "GALLERY",
                    status = "EXTRACTING",
                    rolloutMode = CandidatePipelineMode.AUTHORITATIVE_SINGLE.name,
                    effectiveMode = CandidatePipelineMode.AUTHORITATIVE_SINGLE.name,
                    totalItems = 1,
                    lastCompletedStage = "CROPS_PERSISTED"
                )
            )
            database.couponProcessingCandidateDao().insertAll(
                listOf(
                    CouponProcessingCandidate(
                        sessionId = sessionId,
                        candidateId = candidateId,
                        status = "SELECTED",
                        cropArtifactUri = cropUri,
                        cropPixelLeft = 0,
                        cropPixelTop = 0
                    )
                )
            )
            val coordinator = CandidateStageLeaseCoordinator(
                database,
                database.couponProcessingSessionDao(),
                database.couponProcessingStageLeaseDao(),
                database.couponProcessingStageEventDao()
            )
            val scope = CandidateStageScope(sessionId, candidateId, 0, "CANDIDATE_VERIFICATION")
            repeat(2) { index ->
                val owner = "prior-$index"
                assertTrue(coordinator.claim(scope, owner, now = index * 10L + 1L).acquired)
                assertTrue(
                    coordinator.settle(
                        scope,
                        owner,
                        CandidateStageTerminalOutcome.RETRYABLE_FAILURE,
                        "ANALYSIS_RETRY",
                        now = index * 10L + 2L
                    )
                )
            }
            val workerId = UUID.randomUUID()
            val parameters = mockk<WorkerParameters>(relaxed = true)
            every { parameters.id } returns workerId
            every { parameters.inputData } returns Data.Builder()
                .putString(CandidateVerificationWorker.KEY_SESSION_ID, sessionId)
                .putString(CandidateVerificationWorker.KEY_CANDIDATE_ID, candidateId)
                .putString(CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI, cropUri)
                .build()
            val extraction = mockk<CandidateCropExtractionService>()
            coEvery { extraction.analyze(any(), any(), any(), any()) } throws
                IllegalStateException("forced analysis failure")
            val worker = CandidateVerificationWorker(
                context,
                parameters,
                database.couponProcessingSessionDao(),
                database.couponProcessingCandidateDao(),
                database.couponCandidateFieldEvidenceDao(),
                database.couponCandidateOcrSpanDao(),
                database.couponCandidateBoundaryEvidenceDao(),
                extraction,
                CandidateSessionFinalizer(
                    database.couponProcessingSessionDao(),
                    database.couponProcessingCandidateDao(),
                    database.couponProcessingStageLeaseDao()
                ),
                mockk(relaxed = true),
                coordinator,
                database.couponProcessingStageEventDao()
            )

            assertTrue(worker.doWork() is androidx.work.ListenableWorker.Result.Success)
            assertEquals("FAILED", database.couponProcessingCandidateDao().get(sessionId, candidateId)?.status)
            assertEquals("FAILED", database.couponProcessingSessionDao().getById(sessionId)?.status)
            assertEquals("FAILED", database.couponProcessingStageLeaseDao().get(scope.scopeKey, 0, scope.stage)?.state)
            val beforeReplay = database.couponProcessingStageEventDao()
                .getForStage(scope.scopeKey, 0, scope.stage)
            assertEquals(3, beforeReplay.size)
            assertEquals("FAILED_TERMINAL", beforeReplay.last().outcome)
            assertEquals(
                "CANDIDATE_ANALYSIS_FAILED:forced analysis failure",
                beforeReplay.last().failureCode
            )

            assertTrue(worker.doWork() is androidx.work.ListenableWorker.Result.Success)
            assertEquals(
                beforeReplay,
                database.couponProcessingStageEventDao().getForStage(scope.scopeKey, 0, scope.stage)
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun `mixed crop persists bounded spans and raw diagnostic before review`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cropFile = File(context.cacheDir, "mixed-candidate-worker-test.png")
        val bitmap = Bitmap.createBitmap(300, 450, Bitmap.Config.ARGB_8888)
        FileOutputStream(cropFile).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val cropUri = Uri.fromFile(cropFile).toString()
        val input = Data.Builder()
            .putString(CandidateVerificationWorker.KEY_SESSION_ID, "session")
            .putString(CandidateVerificationWorker.KEY_CANDIDATE_ID, "candidate")
            .putString(CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI, cropUri)
            .build()
        val parameters = mockk<WorkerParameters>(relaxed = true)
        every { parameters.inputData } returns input
        val sessionDao = mockk<CouponProcessingSessionDao>()
        val candidateDao = mockk<CouponProcessingCandidateDao>()
        val evidenceDao = mockk<CouponCandidateFieldEvidenceDao>()
        val spanDao = mockk<CouponCandidateOcrSpanDao>()
        val boundaryEvidenceDao = mockk<CouponCandidateBoundaryEvidenceDao>()
        val extraction = mockk<CandidateCropExtractionService>()
        val finalizer = mockk<CandidateSessionFinalizer>()
        val commit = mockk<CommitProcessingCandidateUseCase>()
        val session = CouponProcessingSession(
            sessionId = "session",
            sourceUri = "file:///persisted/source.png",
            sourceType = "GALLERY",
            status = "EXTRACTING",
            rolloutMode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name
        )
        val candidate = CouponProcessingCandidate(
            sessionId = "session",
            candidateId = "candidate",
            status = "READY",
            cropArtifactUri = cropUri,
            cropPixelLeft = 10,
            cropPixelTop = 20
        )
        val spans = listOf(
            OcrTextSpan("Save 20% today", Rect(20, 30, 260, 55), 0.95f),
            OcrTextSpan("Code: FIRST20", Rect(20, 70, 260, 95), 0.95f),
            OcrTextSpan("Free delivery offer", Rect(20, 330, 260, 355), 0.95f),
            OcrTextSpan("Code: SECOND22", Rect(20, 370, 260, 395), 0.95f)
        )
        val analysis = CandidateCropReviewAnalysis(
            spans = spans,
            cropOcr = spans.joinToString("\n") { it.text },
            boundaryDecision = CandidateCropBoundaryDecision.ReviewRequired(
                reason = "MIXED_CANDIDATE_CROP",
                bundleCount = 2
            )
        )
        val rawEvidence = CandidateCropExtractionService(
            mockk(relaxed = true),
            mockk(relaxed = true)
        ).buildRawCropEvidence(
            sessionId = "session",
            candidateId = "candidate",
            cropOcr = analysis.cropOcr,
            spans = spans,
            cropWidth = 300,
            cropHeight = 450,
            now = 123L,
            diagnosticReason = "MIXED_CANDIDATE_CROP"
        )
        coEvery { sessionDao.getById("session") } returns session
        coEvery { candidateDao.get("session", "candidate") } returns candidate
        coEvery { candidateDao.claimExtraction(any(), any(), any(), any()) } returns 1
        coEvery { candidateDao.update(any()) } returns Unit
        coEvery { spanDao.getForCandidate("session", "candidate") } returns emptyList()
        coEvery { spanDao.insertAll(any()) } returns Unit
        coEvery { evidenceDao.getForCandidate("session", "candidate") } returns emptyList()
        coEvery { evidenceDao.insertAll(any()) } returns Unit
        coEvery { extraction.analyze(any(), any(), any(), any()) } returns analysis
        every {
            extraction.buildRawCropEvidence(any(), any(), any(), any(), any(), any(), any(), any())
        } returns rawEvidence
        coEvery { finalizer.requireReview("session") } returns Unit
        coEvery { finalizer.reconcileCandidate("session", "candidate") } returns Unit
        coEvery { finalizer.reconcileCandidateWhileOwned("session", "candidate") } returns Unit
        val capturedSpans = slot<List<CouponCandidateOcrSpan>>()
        val capturedEvidence = slot<List<CouponCandidateFieldEvidence>>()
        val stageLeaseCoordinator = mockk<CandidateStageLeaseCoordinator>()
        coEvery { stageLeaseCoordinator.claim(any(), any(), any(), any(), any()) } returns
            CandidateStageClaim(CandidateStageClaimOutcome.ACQUIRED, 1)
        coEvery { stageLeaseCoordinator.stillOwns(any(), any(), any()) } returns true
        coEvery {
            stageLeaseCoordinator.completeOwned<androidx.work.ListenableWorker.Result>(
                any(), any(), any(), any()
            )
        } coAnswers {
            arg<suspend () -> com.example.coupontracker.data.processing.OwnedStageMutation<androidx.work.ListenableWorker.Result>>(3)
                .invoke().value
        }
        coEvery {
            stageLeaseCoordinator.settle(
                any(), any(), any<CandidateStageTerminalOutcome>(), any(), any()
            )
        } returns true
        coEvery { candidateDao.transitionStatuses(any(), any(), any(), any(), any()) } returns 1

        val result = CandidateVerificationWorker(
            context,
            parameters,
            sessionDao,
            candidateDao,
            evidenceDao,
            spanDao,
            boundaryEvidenceDao,
            extraction,
            finalizer,
            commit,
            stageLeaseCoordinator,
            mockk(relaxed = true)
        ).doWork()

        assertTrue(result is androidx.work.ListenableWorker.Result.Success)
        coVerify { spanDao.insertAll(capture(capturedSpans)) }
        coVerify { evidenceDao.insertAll(capture(capturedEvidence)) }
        assertEquals(spans.size, capturedSpans.captured.size)
        assertEquals("RAW_CROP_OCR", capturedEvidence.captured.single().fieldType)
        assertEquals("OBSERVED", capturedEvidence.captured.single().status)
        coVerify(exactly = 0) { commit.invoke(any(), any(), any(), any()) }
    }
}
