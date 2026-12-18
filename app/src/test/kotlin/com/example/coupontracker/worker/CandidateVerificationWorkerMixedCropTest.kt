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
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponCandidateOcrSpan
import com.example.coupontracker.data.local.CouponCandidateOcrSpanDao
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.processing.CandidateStageScope
import com.example.coupontracker.data.processing.CandidateStageClaim
import com.example.coupontracker.data.processing.CandidateStageClaimOutcome
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.usecase.CommitProcessingCandidateUseCase
import com.example.coupontracker.extraction.candidate.CandidateCropBoundaryDecision
import com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority
import com.example.coupontracker.extraction.candidate.CandidateCropVisualStateVerifier
import com.example.coupontracker.extraction.candidate.CandidateVisualDisposition
import com.example.coupontracker.extraction.candidate.CandidateVisualState
import com.example.coupontracker.extraction.candidate.CandidateVisualVerification
import com.example.coupontracker.extraction.vision.VisionRoleSpanIds
import com.example.coupontracker.extraction.rules.CouponInfo
import com.example.coupontracker.ocr.BoxedOcrResult
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeHealth
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.ui.intake.IntakePresentation
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateVerificationWorkerMixedCropTest {
    @Test fun reviewHintOnlyWithKnownSeparatedActiveCrops() {
        val target = CouponProcessingCandidate("s", "a", "PENDING", regionType = "CARD",
            completeness = "COMPLETE", boundaryValidated = true, ownershipAmbiguous = false,
            cropPixelLeft = 20, cropPixelTop = 200, cropPixelRight = 280, cropPixelBottom = 520)
        val peer = target.copy(candidateId = "b", cropPixelTop = 10, cropPixelBottom = 189)
        fun isolated(other: CouponProcessingCandidate) =
            com.example.coupontracker.extraction.candidate.ReviewIdentityEvidence.separated(target, listOf(target, other))
        org.junit.Assert.assertTrue(isolated(peer))
        org.junit.Assert.assertFalse(isolated(peer.copy(cropPixelBottom = 200)))
        org.junit.Assert.assertFalse(isolated(peer.copy(cropPixelBottom = 202)))
        org.junit.Assert.assertFalse(isolated(peer.copy(layoutRevision = 1)))
        org.junit.Assert.assertFalse(isolated(peer.copy(cropPixelBottom = null)))
    }


    @Test fun onlyCurrentReviewOnlyGalleryGridCanDefer() = runTest {
        val sessions = io.mockk.mockk<com.example.coupontracker.data.local.CouponProcessingSessionDao>()
        val review = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name
        val session = CouponProcessingSession(
            sessionId = "s", status = "EXTRACTING", sourceType = "GALLERY",
            configuredMode = review, effectiveMode = review, rolloutMode = review
        )
        assertTrue(session.allowsReviewGrid(sessions))
        val retry = session.copy(layoutRevision = 1, sourceUri = "file:///source",
            normalizedSourceUri = "file:///source", sourceContentHash = "hash")
        io.mockk.coEvery { sessions.hasUnownedGridBeforeRetry("s", 1, "file:///source", "hash") } returnsMany
            listOf(false, true)
        assertTrue(!retry.allowsReviewGrid(sessions))
        assertTrue(retry.allowsReviewGrid(sessions))
        listOf(
            session.copy(sourceType = "SCANNER"), session.copy(layoutRevision = 1),
            session.copy(persistedCouponCount = 1), session.copy(rolloutMode = "SHADOW"),
            session.copy(configuredMode = "OFF"), session.copy(effectiveMode = "AUTHORITATIVE_SINGLE")
        ).forEach { assertTrue(!it.allowsReviewGrid(sessions)) }
        val cells = List(4) { index ->
            val x = index % 2 * 100
            val y = index / 2 * 100
            CouponProcessingCandidate(
                sessionId = "s", candidateId = "c$index", status = "READY",
                regionType = "CARD", completeness = "COMPLETE", ownershipSource = "VISUAL_SURFACE",
                boundaryValidated = true, ownershipAmbiguous = false, cropArtifactUri = "file:///c$index.jpg",
                pixelLeft = x, pixelTop = y, pixelRight = x + 90, pixelBottom = y + 90
            )
        }
        val cell = cells.first()
        assertTrue(cell.hasReviewGridPeers(cells))
        val peer = cells.last()
        listOf(
            peer.copy(layoutRevision = 1), peer.copy(ownershipSource = "USER_CROP"),
            peer.copy(ownershipSource = "HYBRID"), peer.copy(completeness = "OCCLUDED"),
            peer.copy(selectedCouponId = 1), peer.copy(boundaryValidated = false),
            peer.copy(pixelLeft = 10), peer.copy(regionType = "MODAL"), peer.copy(ownershipAmbiguous = true)
        ).forEach { assertTrue(!cell.hasReviewGridPeers(cells.dropLast(1) + it)) }
        assertTrue(!cell.hasReviewGridPeers(cells.take(2)))
    }

    @Test
    fun `exhausted review-only claim becomes durable review with zero Coupon writes`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val sessionId = "review-exhausted"
            val candidateId = "candidate"
            val cropUri = "file:///owned-candidate.png"
            database.couponProcessingSessionDao().insert(
                CouponProcessingSession(
                    sessionId = sessionId,
                    sourceUri = "file:///source.png",
                    sourceType = "GALLERY",
                    status = "EXTRACTING",
                    rolloutMode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name,
                    effectiveMode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name,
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
                        rejectionReason = "VLM_MALFORMED_RESPONSE:JSON_OBJECT_INVALID"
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
            repeat(CandidateWorkerFailurePolicy.MAX_ATTEMPTS) { index ->
                val owner = "prior-$index"
                val claim = coordinator.claim(scope, owner, now = index * 10L + 1L)
                assertEquals(index + 1, claim.attempt)
                assertTrue(
                    coordinator.settle(
                        scope,
                        owner,
                        CandidateStageTerminalOutcome.RETRYABLE_FAILURE,
                        "VLM_MALFORMED_RESPONSE:JSON_OBJECT_INVALID",
                        now = index * 10L + 2L
                    )
                )
            }
            val parameters = mockk<WorkerParameters>(relaxed = true)
            every { parameters.id } returns UUID.randomUUID()
            every { parameters.inputData } returns Data.Builder()
                .putString(CandidateVerificationWorker.KEY_SESSION_ID, sessionId)
                .putString(CandidateVerificationWorker.KEY_CANDIDATE_ID, candidateId)
                .putString(CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI, cropUri)
                .build()
            val commit = mockk<CommitProcessingCandidateUseCase>(relaxed = true)
            val worker = CandidateVerificationWorker(
                context,
                parameters,
                database.couponProcessingSessionDao(),
                database.couponProcessingCandidateDao(),
                database.couponCandidateFieldEvidenceDao(),
                database.couponCandidateOcrSpanDao(),
                database.couponCandidateBoundaryEvidenceDao(),
                mockk(relaxed = true),
                CandidateSessionFinalizer(
                    database,
                    database.couponProcessingSessionDao(),
                    database.couponProcessingCandidateDao(),
                    database.couponProcessingStageLeaseDao()
                ),
                commit,
                coordinator,
                database.couponProcessingStageEventDao(),
                mockk(relaxed = true),
                mockk()
            )

            assertTrue(worker.doWork() is androidx.work.ListenableWorker.Result.Success)
            assertEquals("REVIEW_REQUIRED", database.couponProcessingCandidateDao()
                .get(sessionId, candidateId)?.status)
            assertEquals("REVIEW_REQUIRED", database.couponProcessingSessionDao()
                .getById(sessionId)?.status)
            assertEquals(
                CandidateWorkerFailurePolicy.MAX_ATTEMPTS,
                database.couponProcessingStageLeaseDao()
                    .get(scope.scopeKey, 0, scope.stage)?.attemptCount
            )
            coVerify(exactly = 0) { commit.invoke(any(), any(), any(), any()) }
        } finally {
            database.close()
        }
    }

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
            coEvery {
                extraction.analyze(
                    bitmap = any(),
                    baseDate = any(),
                    boundaryValidated = any(),
                    ownershipAmbiguous = any(),
                    timestampSource = any(),
                    timestampConfidence = any(),
                    spanIdPrefix = any(),
                    beforeVisualVerification = any(), onVisualInferenceAdmitted = any()
                )
            } throws IllegalStateException("forced analysis failure")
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
                    database,
                    database.couponProcessingSessionDao(),
                    database.couponProcessingCandidateDao(),
                    database.couponProcessingStageLeaseDao()
                ),
                mockk(relaxed = true),
                coordinator,
                database.couponProcessingStageEventDao(),
                mockk(relaxed = true),
                mockk()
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
            assertTrue(
                database.couponCandidateOcrSpanDao()
                    .getForCandidate(sessionId, candidateId)
                    .isEmpty()
            )
            assertTrue(
                database.couponCandidateFieldEvidenceDao()
                    .getForCandidate(sessionId, candidateId)
                    .isEmpty()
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

    @Test fun `final retryable visual failure settles authoritative review with zero Coupon writes`() =
        checkVisualSettlement(VerificationCase.EXHAUSTED)

    @Test fun `retryable visual failure retains the pending sequence`() =
        checkVisualSettlement(VerificationCase.VISUAL_RETRY)

    @Test fun `invalid crop evidence retries without refreshing the sequence`() =
        checkVisualSettlement(VerificationCase.EMPTY_OCR)

    @Test fun `cancelled verification does not finalize or refresh`() =
        checkVisualSettlement(VerificationCase.CANCELLED)

    @Test fun `lost ownership prevents verification settlement and refresh`() =
        checkVisualSettlement(VerificationCase.LOST)

    private enum class VerificationCase { EXHAUSTED, VISUAL_RETRY, EMPTY_OCR, CANCELLED, LOST }

    private fun checkVisualSettlement(case: VerificationCase) = runTest {
        val priorAttempts = if (case == VerificationCase.EXHAUSTED) 2 else 0
        val emptyOcr = case == VerificationCase.EMPTY_OCR
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val sessionId = "authoritative-final-visual-review"
            val candidateId = "candidate"
            val cropFile = File(context.cacheDir, "visual-review-candidate.png")
            val bitmap = Bitmap.createBitmap(120, 180, Bitmap.Config.ARGB_8888)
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
                        cropPixelTop = 0,
                        cropPixelRight = 120,
                        cropPixelBottom = 180,
                        boundaryValidated = true,
                        ownershipAmbiguous = false
                    )
                )
            )
            val spans = listOf(
                OcrTextSpan("Example Store", Rect(10, 10, 110, 30), 0.95f),
                OcrTextSpan("Save 20 percent", Rect(10, 40, 110, 60), 0.95f),
                OcrTextSpan("Code SAVE20", Rect(10, 70, 110, 90), 0.95f)
            )
            val analysis = CandidateCropReadyAnalysis(
                spans = spans,
                cropOcr = if (emptyOcr) "" else spans.joinToString("\n") { it.text },
                boundaryDecision = CandidateCropBoundaryDecision.Clean("bundle"),
                info = CouponInfo(storeName = "Example Store", description = "Save 20 percent"),
                noCodeGrounded = false,
                code = "SAVE20",
                codeSupported = true,
                storeSupported = true,
                offerText = "Save 20 percent",
                offerSupported = true,
                relativeExpiry = false,
                expirySupported = false,
                visualStateRequired = true,
                visualVerification = CandidateVisualVerification.ReviewRequired(
                    reason = "VLM_MALFORMED_RESPONSE:JSON_OBJECT_INVALID",
                    blockReason = GemmaVisionBlockReason.RECOVERY_REQUIRED,
                    disposition = CandidateVisualDisposition.RETRYABLE_FAILURE
                )
            )
            val coordinator = CandidateStageLeaseCoordinator(
                database,
                database.couponProcessingSessionDao(),
                database.couponProcessingStageLeaseDao(),
                database.couponProcessingStageEventDao()
            )
            val scope = CandidateStageScope(
                sessionId,
                candidateId,
                0,
                "CANDIDATE_VERIFICATION"
            )
            repeat(priorAttempts) { index ->
                val owner = "prior-visual-$index"
                assertTrue(coordinator.claim(scope, owner, now = index * 10L + 1L).acquired)
                assertTrue(
                    coordinator.settle(
                        scope,
                        owner,
                        CandidateStageTerminalOutcome.RETRYABLE_FAILURE,
                        "VLM_MALFORMED_RESPONSE:JSON_OBJECT_INVALID",
                        now = index * 10L + 2L
                    )
                )
            }
            val commit = mockk<CommitProcessingCandidateUseCase>(relaxed = true)
            val parameters = mockk<WorkerParameters>(relaxed = true)
            every { parameters.id } returns UUID.randomUUID()
            every { parameters.inputData } returns Data.Builder()
                .putString(CandidateVerificationWorker.KEY_SESSION_ID, sessionId)
                .putString(CandidateVerificationWorker.KEY_CANDIDATE_ID, candidateId)
                .putString(CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI, cropUri)
                .build()
            val extraction = mockk<CandidateCropExtractionService>(relaxed = true)
            coEvery {
                extraction.analyze(
                    bitmap = any(),
                    baseDate = any(),
                    boundaryValidated = any(),
                    ownershipAmbiguous = any(),
                    timestampSource = any(),
                    timestampConfidence = any(),
                    spanIdPrefix = any(),
                    beforeVisualVerification = any(), onVisualInferenceAdmitted = any()
                )
            } coAnswers {
                if (case == VerificationCase.CANCELLED) throw CancellationException("cancelled")
                if (case == VerificationCase.LOST) {
                    check(coordinator.settle(
                        scope, parameters.id.toString(), CandidateStageTerminalOutcome.RETRYABLE_FAILURE,
                        "LEASE_REVOKED"
                    ))
                }
                analysis
            }
            val scheduler = mockk<CandidateVerificationWorkScheduler>(relaxed = true)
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
                    database,
                    database.couponProcessingSessionDao(),
                    database.couponProcessingCandidateDao(),
                    database.couponProcessingStageLeaseDao()
                ),
                commit,
                coordinator,
                database.couponProcessingStageEventDao(),
                scheduler,
                mockk()
            )

            if (case == VerificationCase.CANCELLED || case == VerificationCase.LOST) {
                if (case == VerificationCase.CANCELLED) {
                    val failure = runCatching { worker.doWork() }.exceptionOrNull()
                    assertTrue(failure is CancellationException)
                } else {
                    assertEquals(androidx.work.ListenableWorker.Result.success(), worker.doWork())
                    assertEquals("LEASE_REVOKED", database.couponProcessingStageEventDao()
                        .getForStage(scope.scopeKey, 0, scope.stage).single().failureCode)
                }
                verify(exactly = 0) { scheduler.cancelCandidateAttemptDeadline(any(), any(), any(), any()) }
                coVerify(exactly = 0) { scheduler.refreshVerificationSequence(any(), any(), any(), any()) }
                coVerify(exactly = 0) { commit.invoke(any(), any(), any(), any()) }
                return@runTest
            }
            val result = worker.doWork()
            verify(exactly = 1) { scheduler.cancelCandidateAttemptDeadline(sessionId, candidateId, any(), 0) }
            if (priorAttempts == 0) {
                assertEquals(androidx.work.ListenableWorker.Result.retry(), result)
                assertEquals("SELECTED", database.couponProcessingCandidateDao().get(sessionId, candidateId)?.status)
                val lease = database.couponProcessingStageLeaseDao().get(scope.scopeKey, 0, scope.stage)
                assertEquals(CandidateStageTerminalOutcome.RETRYABLE_FAILURE.persisted, lease?.lastOutcome)
                val reason = if (emptyOcr) "CANDIDATE_EXTRACTION_FAILED:Candidate crop OCR is empty"
                    else "VLM_MALFORMED_RESPONSE:JSON_OBJECT_INVALID"
                assertEquals(reason, database.couponProcessingStageEventDao()
                    .getForStage(scope.scopeKey, 0, scope.stage).last().failureCode)
                coVerify(exactly = 0) { scheduler.refreshVerificationSequence(any(), any(), any(), any()) }
                coVerify(exactly = 0) { commit.invoke(any(), any(), any(), any()) }
                return@runTest
            }
            assertEquals(androidx.work.ListenableWorker.Result.success(), result)
            coVerify(exactly = 1) { scheduler.refreshVerificationSequence(sessionId, any(), 0, any()) }
            assertEquals(
                "REVIEW_REQUIRED",
                database.couponProcessingCandidateDao().get(sessionId, candidateId)?.status
            )
            assertEquals(
                "REVIEW_REQUIRED",
                database.couponProcessingSessionDao().getById(sessionId)?.status
            )
            val lease = database.couponProcessingStageLeaseDao()
                .get(scope.scopeKey, 0, scope.stage)
            assertEquals(
                "SUCCEEDED",
                lease?.state
            )
            assertEquals(CandidateStageTerminalOutcome.REVIEWED.persisted, lease?.lastOutcome)
            coVerify(exactly = 0) { commit.invoke(any(), any(), any(), any()) }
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
        coEvery { candidateDao.getForRevision("session", 0) } returns listOf(candidate)
        coEvery { candidateDao.claimExtraction(any(), any(), any(), any()) } returns 1
        coEvery { candidateDao.update(any()) } returns Unit
        coEvery { spanDao.getForCandidate("session", "candidate") } returns emptyList()
        coEvery { spanDao.deleteForCandidate("session", "candidate") } returns 0
        coEvery { spanDao.insertAll(any()) } returns Unit
        coEvery { evidenceDao.getForCandidate("session", "candidate") } returns emptyList()
        coEvery {
            evidenceDao.deleteForCandidateAndSources("session", "candidate", any())
        } returns 0
        coEvery { evidenceDao.insertAll(any()) } returns Unit
        coEvery {
            extraction.analyze(
                bitmap = any(),
                baseDate = any(),
                boundaryValidated = any(),
                ownershipAmbiguous = any(),
                timestampSource = any(),
                timestampConfidence = any(),
                spanIdPrefix = any(),
                reviewContext = context,
                beforeVisualVerification = any(), onVisualInferenceAdmitted = any()
            )
        } returns analysis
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
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk()
        ).doWork()

        assertTrue(result is androidx.work.ListenableWorker.Result.Success)
        coVerify { spanDao.insertAll(capture(capturedSpans)) }
        coVerify { evidenceDao.insertAll(capture(capturedEvidence)) }
        assertEquals(spans.size, capturedSpans.captured.size)
        assertEquals("RAW_CROP_OCR", capturedEvidence.captured.single().fieldType)
        assertEquals("OBSERVED", capturedEvidence.captured.single().status)
        coVerify(exactly = 0) { commit.invoke(any(), any(), any(), any()) }
    }

    @Test
    fun `unresolved expiry persists normal evidence and settles review with zero Coupon writes`() = runTest {
        listOf(
            ExpiryReviewCase(
                id = "primary-hours",
                primaryExpiryText = "Expires in 01 hour",
                expectedReason = "RELATIVE_EXPIRY_TIMESTAMP_WEAK"
            ),
            ExpiryReviewCase(
                id = "primary-weak-days",
                primaryExpiryText = "Expires in 06 days",
                expectedReason = "RELATIVE_EXPIRY_TIMESTAMP_WEAK"
            ),
            ExpiryReviewCase(
                id = "alternate-hours",
                alternateExpiryText = "Expires in 01 hour",
                expectedReason = "RELATIVE_EXPIRY_TIMESTAMP_WEAK"
            ),
            ExpiryReviewCase(
                id = "alternate-weak-days",
                alternateExpiryText = "Expires in 06 days",
                expectedReason = "RELATIVE_EXPIRY_TIMESTAMP_WEAK"
            )
        ).forEach { case ->
            val context = ApplicationProvider.getApplicationContext<Context>()
            val database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
                .allowMainThreadQueries().build()
            try {
            val expiryText = case.primaryExpiryText ?: requireNotNull(case.alternateExpiryText)
            val sessionId = "expiry-review-${case.id}"
            val candidateId = "candidate"
            val cropFile = File(context.cacheDir, "expiry-review-${case.id}.png")
            val bitmap = Bitmap.createBitmap(300, 150, Bitmap.Config.ARGB_8888)
            FileOutputStream(cropFile).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            val cropUri = Uri.fromFile(cropFile).toString()
            database.couponProcessingSessionDao().insert(
                CouponProcessingSession(
                    sessionId = sessionId,
                    sourceUri = "file:///source.jpg",
                    sourceType = "GALLERY",
                    status = "EXTRACTING",
                    rolloutMode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name,
                    effectiveMode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name,
                    totalItems = 1,
                    sourceWidth = 300,
                    sourceHeight = 150,
                    timestampSource = "IMPORT_TIME_LOW",
                    timestampConfidence = 0.1,
                    lastCompletedStage = "CROPS_PERSISTED"
                )
            )
            database.couponProcessingCandidateDao().insertAll(
                listOf(
                    CouponProcessingCandidate(
                        sessionId = sessionId,
                        candidateId = candidateId,
                        status = "SELECTED",
                        regionType = "CARD",
                        completeness = "COMPLETE",
                        cropArtifactUri = cropUri,
                        cropPixelLeft = 0,
                        cropPixelTop = 0,
                        cropPixelRight = 300,
                        cropPixelBottom = 150,
                        pixelLeft = 0,
                        pixelTop = 0,
                        pixelRight = 300,
                        pixelBottom = 150,
                        boundaryValidated = true,
                        ownershipAmbiguous = false,
                        ownershipConfidence = 0.95
                    )
                )
            )
            database.couponCandidateBoundaryEvidenceDao().insert(
                CouponCandidateBoundaryEvidence(
                    evidenceId = "$sessionId-boundary",
                    sessionId = sessionId,
                    candidateId = candidateId,
                    layoutRevision = 0,
                    source = "USER_CROP",
                    normalizedLeft = 0.0,
                    normalizedTop = 0.0,
                    normalizedRight = 1.0,
                    normalizedBottom = 1.0,
                    pixelLeft = 0,
                    pixelTop = 0,
                    pixelRight = 300,
                    pixelBottom = 150,
                    confidence = 1.0,
                    status = "ACCEPTED"
                )
            )
            val baseSpans = listOf(
                OcrTextSpan("Merchant", Rect(10, 10, 150, 35), 0.95f),
                OcrTextSpan("Save twenty percent", Rect(10, 45, 240, 70), 0.95f)
            )
            val primarySpans = baseSpans + listOfNotNull(
                case.primaryExpiryText?.let {
                    OcrTextSpan(it, Rect(10, 80, 230, 105), 0.95f)
                }
            )
            val alternateSpans = baseSpans + listOfNotNull(
                case.alternateExpiryText?.let {
                    OcrTextSpan(it, Rect(10, 80, 230, 105), 0.95f)
                }
            )
            val ocrEngine = mockk<OcrEngine>()
            val ocrResults = listOf(
                BoxedOcrResult(
                    primarySpans.joinToString("\n") { it.text },
                    primarySpans,
                    "PRIMARY"
                )
            ) + if (case.alternateExpiryText != null) {
                listOf(
                    BoxedOcrResult(
                        alternateSpans.joinToString("\n") { it.text },
                        alternateSpans,
                        "ALTERNATE"
                    )
                )
            } else {
                emptyList()
            }
            coEvery { ocrEngine.recognizeBoxed(any()) } returnsMany ocrResults
            val visualVerifier = mockk<CandidateCropVisualStateVerifier>()
            coEvery {
                visualVerifier.verify(crop = any(), ocr = any(), onAdmitted = any())
            } coAnswers {
                thirdArg<suspend () -> Unit>().invoke()
                val authority = secondArg<CandidateCropOcrAuthority>()
                val expirySpanIds = authority.spanRefs
                    .filter { it.text == expiryText }
                    .map { it.id }
                CandidateVisualVerification.Verified(
                    CandidateVisualState(
                        layoutState = Coupon.LayoutState.COMPLETE,
                        storeVisible = true,
                        offerVisible = true,
                        codeState = Coupon.CodeState.NOT_VISIBLE,
                        codeVisible = false,
                        expiryState = Coupon.ExpiryState.PRESENT,
                        expiryVisible = true,
                        confidence = 0.9,
                        contradictionReasons = emptyList(),
                        roleSpanIds = VisionRoleSpanIds(
                            store = listOf(authority.spanRefs[0].id),
                            offer = listOf(authority.spanRefs[1].id),
                            expiry = expirySpanIds
                        )
                    )
                )
            }
            val extraction = CandidateCropExtractionService(ocrEngine, visualVerifier)
            val coordinator = CandidateStageLeaseCoordinator(
                database,
                database.couponProcessingSessionDao(),
                database.couponProcessingStageLeaseDao(),
                database.couponProcessingStageEventDao()
            )
            val commit = mockk<CommitProcessingCandidateUseCase>(relaxed = true)
            val parameters = mockk<WorkerParameters>(relaxed = true)
            every { parameters.id } returns UUID.randomUUID()
            every { parameters.inputData } returns Data.Builder()
                .putString(CandidateVerificationWorker.KEY_SESSION_ID, sessionId)
                .putString(CandidateVerificationWorker.KEY_CANDIDATE_ID, candidateId)
                .putString(CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI, cropUri)
                .build()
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
                    database,
                    database.couponProcessingSessionDao(),
                    database.couponProcessingCandidateDao(),
                    database.couponProcessingStageLeaseDao()
                ),
                commit,
                coordinator,
                database.couponProcessingStageEventDao(),
                mockk(relaxed = true),
                CandidateFieldPreflight(mockk {
                    coEvery { prepareSessionInference() } returns GemmaVisionGateDecision(true, true)
                }, coordinator)
            )

            assertTrue(worker.doWork() is androidx.work.ListenableWorker.Result.Success)
            val persistedCandidate = requireNotNull(
                database.couponProcessingCandidateDao().get(sessionId, candidateId)
            )
            val persistedSession = requireNotNull(
                database.couponProcessingSessionDao().getById(sessionId)
            )
            assertEquals("REVIEW_REQUIRED", persistedCandidate.status)
            assertEquals("REVIEW_REQUIRED", persistedSession.status)
            assertNull(persistedCandidate.selectedCouponId)
            val evidence = database.couponCandidateFieldEvidenceDao()
                .getForCandidate(sessionId, candidateId)
            assertEquals("ACCEPTED", evidence.single { it.fieldType == "STORE" }.status)
            assertEquals("ACCEPTED", evidence.single { it.fieldType == "OFFER" }.status)
            assertEquals("ACCEPTED", evidence.single { it.fieldType == "RAW_CROP_OCR" }.status)
            assertTrue(evidence.any {
                it.fieldType == "CODE" && it.source == "VLM_VISUAL_STATE" &&
                    it.absenceState == Coupon.CodeState.NOT_VISIBLE && it.status == "ACCEPTED"
            })
            val expiry = evidence.single {
                it.fieldType == "EXPIRY" && it.source == "OCR"
            }
            assertEquals("REJECTED", expiry.status)
            assertEquals(case.expectedReason, expiry.reason)
            val persistedExpirySpan = database.couponCandidateOcrSpanDao()
                .getForCandidate(sessionId, candidateId)
                .single { it.text == expiryText }
            assertTrue(expiry.ocrSpanIdsJson.contains(persistedExpirySpan.spanId))
            val mappedPresentation = IntakePresentationAdapter().map(
                CouponProcessingSnapshot(
                    session = persistedSession,
                    candidates = listOf(persistedCandidate),
                    fieldEvidence = evidence,
                    boundaryEvidence = database.couponCandidateBoundaryEvidenceDao()
                        .getForCandidate(sessionId, candidateId)
                )
            )
            assertTrue(
                mappedPresentation.toString(),
                mappedPresentation is IntakePresentation.SinglePreview
            )
            val presentation = mappedPresentation as IntakePresentation.SinglePreview
            assertTrue(presentation.candidate.selectable)
            assertEquals(Coupon.CodeState.NOT_VISIBLE, presentation.candidate.coupon?.codeState)
            assertNull(presentation.candidate.coupon?.expiryDate)
            assertEquals(Coupon.ExpiryState.UNKNOWN, presentation.candidate.coupon?.expiryState)
            assertTrue(database.couponDao().getAllCoupons().first().isEmpty())
            coVerify(exactly = 0) { commit.invoke(any(), any(), any(), any()) }
            } finally {
                database.close()
            }
        }
    }

    @Test fun deterministicGridLeavesColdRuntimeUntouched() = verifyGrid(emptySet())

    @Test fun laterGridCropsNeedingVisualEvidenceShareOneColdProbe() = verifyGrid(setOf(2, 3))

    @Test fun losingCandidateLeaseDuringProbeStopsBeforeFieldInference() =
        verifyGrid(setOf(0), expireDuringProbe = true)

    private fun verifyGrid(needsCheck: Set<Int>, expireDuringProbe: Boolean = false) = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries().build()
        val session = "demand"
        val review = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name
        val sessions = db.couponProcessingSessionDao()
        val candidates = db.couponProcessingCandidateDao()
        val events = db.couponProcessingStageEventDao()
        val leases = db.couponProcessingStageLeaseDao()
        val coordinator = CandidateStageLeaseCoordinator(db, sessions, leases, events)
        val requestIds = List(4) { UUID.randomUUID() }
        val runtime = mockk<GemmaVisionRuntime>()
        var health = GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.NOT_TESTED, "cold")
        every { runtime.currentHealth() } answers { health }
        coEvery { runtime.ensureCurrentProcessReady() } coAnswers {
            if (expireDuringProbe) {
                val scope = CandidateStageScope(session, "c0", 0, "CANDIDATE_VERIFICATION")
                check(coordinator.renewOwned(scope, requestIds.first().toString(), 1, now = 0))
            }
            health = GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.READY, "ready")
            health
        }
        val control = GemmaVisionControl(runtime, mockk { every { isGemmaVisionVerifierEnabled() } returns true })
        val verifier = mockk<CandidateCropVisualStateVerifier>()
        coEvery { verifier.verify(any(), any(), any()) } coAnswers {
            check(control.gate().allowed)
            thirdArg<suspend () -> Unit>().invoke()
            CandidateVisualVerification.ReviewRequired("UNRESOLVED")
        }
        val scheduler = mockk<CandidateVerificationWorkScheduler>(relaxed = true)
        val commit = mockk<CommitProcessingCandidateUseCase>()
        val image = Bitmap.createBitmap(300, 210, Bitmap.Config.ARGB_8888)
        try {
            sessions.insert(CouponProcessingSession(
                sessionId = session, sourceType = "GALLERY", sourceUri = "file:///source.jpg",
                status = "EXTRACTING", totalItems = 4, lastCompletedStage = "CROPS_PERSISTED",
                configuredMode = review, effectiveMode = review, rolloutMode = review
            ))
            val grid = List(4) { i ->
                val path = File(context.cacheDir, "grid-$i.png")
                path.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val x = i % 2 * 320
                val y = i / 2 * 230
                CouponProcessingCandidate(
                    sessionId = session, candidateId = "c$i", status = "SELECTED",
                    regionType = "CARD", completeness = "COMPLETE", ownershipSource = "VISUAL_SURFACE",
                    boundaryValidated = true, ownershipAmbiguous = false, ownershipConfidence = 0.95,
                    cropArtifactUri = Uri.fromFile(path).toString(),
                    cropPixelLeft = x, cropPixelTop = y, cropPixelRight = x + 300, cropPixelBottom = y + 210,
                    pixelLeft = x, pixelTop = y, pixelRight = x + 300, pixelBottom = y + 210
                )
            }
            candidates.insertAll(grid)
            grid.forEachIndexed { i, cell ->
                val spans = listOf(
                    OcrTextSpan("PUMA", Rect(20, 10, 140, 30), 1f),
                    OcrTextSpan("Get 30% off", Rect(20, 45, 220, 65), 1f),
                    OcrTextSpan("XYZ2468", Rect(20, 80, 180, 100), 1f),
                    OcrTextSpan("Claim Now", Rect(20, 115, 180, 135), 1f)
                ).filterIndexed { row, _ -> row != 2 || i !in needsCheck }
                val ocr = mockk<OcrEngine>()
                coEvery { ocr.recognizeBoxed(any()) } returns
                    BoxedOcrResult(spans.joinToString("\n") { it.text }, spans, "PRIMARY")
                val parameters = mockk<WorkerParameters>(relaxed = true)
                every { parameters.id } returns requestIds[i]
                every { parameters.inputData } returns Data.Builder()
                    .putString(CandidateVerificationWorker.KEY_SESSION_ID, session)
                    .putString(CandidateVerificationWorker.KEY_CANDIDATE_ID, cell.candidateId)
                    .putString(CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI, cell.cropArtifactUri)
                    .putBoolean(CandidateVerificationWorker.KEY_ALLOW_RECOVERY, i > 0)
                    .build()
                val worker = CandidateVerificationWorker(
                    context, parameters, sessions, candidates, db.couponCandidateFieldEvidenceDao(),
                    db.couponCandidateOcrSpanDao(), db.couponCandidateBoundaryEvidenceDao(),
                    CandidateCropExtractionService(ocr, verifier),
                    CandidateSessionFinalizer(db, sessions, candidates, leases), commit, coordinator,
                    events, scheduler, CandidateFieldPreflight(control, coordinator)
                )
                val result = worker.doWork()
                if (expireDuringProbe) {
                    assertTrue(result is androidx.work.ListenableWorker.Result.Retry)
                    coVerify(exactly = 1) { runtime.ensureCurrentProcessReady() }
                    coVerify(exactly = 0) { verifier.verify(any(), any(), any()) }
                    assertTrue(db.couponDao().getAllCoupons().first().isEmpty())
                    return@runTest
                }
                assertTrue(result is androidx.work.ListenableWorker.Result.Success)
                val count = needsCheck.count { it <= i }
                coVerify(exactly = minOf(1, count)) { runtime.ensureCurrentProcessReady() }
                coVerify(exactly = count) { verifier.verify(any(), any(), any()) }
                val diagnostic = events.getForStage("$session:${cell.candidateId}", 0, "GEMMA_FIELD_DIAGNOSTIC").single()
                if (i !in needsCheck) assertEquals("NOT_NEEDED", diagnostic.outcome)
                val savedOcr = candidates.get(session, cell.candidateId)?.cropOcrText.orEmpty()
                assertTrue(spans.all { it.text in savedOcr })
            }
            assertEquals(minOf(1, needsCheck.size),
                events.getForStage(session, 0, CandidateGemmaPreflightWorker.STAGE).size)
            assertTrue(events.getForStage(session, 0, CandidateGemmaPreflightWorker.RECOVERY_STAGE).isEmpty())
            verify(exactly = needsCheck.size) { scheduler.refreshCandidatePreflightDeadline(any(), any(), any(), any(), 1) }
            verify(exactly = needsCheck.size) { scheduler.refreshCandidateInferenceDeadline(any(), any(), any(), any(), 1) }
            coVerify(exactly = 0) { commit.invoke(any(), any(), any(), any()) }
            assertTrue(db.couponDao().getAllCoupons().first().isEmpty())
        } finally {
            image.recycle()
            db.close()
        }
    }

    private data class ExpiryReviewCase(
        val id: String,
        val primaryExpiryText: String? = null,
        val alternateExpiryText: String? = null,
        val expectedReason: String
    )
}
