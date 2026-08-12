package com.example.coupontracker.worker

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingGlobalOcrSpan
import com.example.coupontracker.data.local.CouponProcessingGlobalOcrSpanDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.processing.CandidateStatus
import com.example.coupontracker.extraction.candidate.CandidateLayoutProposalEngine
import com.example.coupontracker.extraction.candidate.CandidateSelectionPolicy
import com.example.coupontracker.extraction.candidate.CropPaddingPolicy
import java.io.File
import java.io.FileOutputStream
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Layout work is intentionally Coupon-write-free. It persists owned crops for
 * extraction; unresolved topology terminates internally without a Coupon write.
 */
@HiltWorker
class LayoutResolutionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val globalOcrSpanDao: CouponProcessingGlobalOcrSpanDao,
    private val proposalEngine: CandidateLayoutProposalEngine
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        var session = sessionDao.getById(sessionId) ?: return Result.success()
        if (session.status in setOf("COMPLETED", "FAILED")) return Result.success()

        val existing = candidateDao.getForSession(sessionId)
        if (existing.isNotEmpty()) {
            resumePersistedCandidates(session, existing)
            return Result.success()
        }

        val claimTime = System.currentTimeMillis()
        val claimed = sessionDao.claimStage(
            sessionId = sessionId,
            readyStatus = "AWAITING_LAYOUT",
            readyStages = listOf("SOURCE_NORMALIZED", "LAYOUT_RETRY_PENDING"),
            runningStatus = "AWAITING_LAYOUT",
            runningStage = "LAYOUT_RUNNING",
            now = claimTime,
            staleBefore = CandidateStageLeasePolicy.staleBefore(claimTime)
        )
        if (claimed != 1) {
            val latestCandidates = candidateDao.getForSession(sessionId)
            if (latestCandidates.isNotEmpty()) {
                resumePersistedCandidates(session, latestCandidates)
                return Result.success()
            }
            return Result.retry()
        }
        session = sessionDao.getById(sessionId) ?: return Result.success()

        return runCatching {
            val resolution = proposalEngine.resolve(
                sessionId = sessionId,
                sourceUri = requireNotNull(session.sourceUri)
            )
            try {
                if (sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")) {
                    return@runCatching Result.success()
                }
                if (globalOcrSpanDao.getForSession(sessionId).isEmpty()) {
                    globalOcrSpanDao.insertAll(
                        resolution.globalOcrSpans.mapIndexed { index, span ->
                            CouponProcessingGlobalOcrSpan(
                                spanId = "$sessionId-global-$index",
                                sessionId = sessionId,
                                text = span.text,
                                pixelLeft = span.boundingBox.left,
                                pixelTop = span.boundingBox.top,
                                pixelRight = span.boundingBox.right,
                                pixelBottom = span.boundingBox.bottom,
                                confidence = span.confidence.toDouble(),
                                engine = "GLOBAL_OCR"
                            )
                        }
                    )
                }
                val decisions = CandidateSelectionPolicy.decide(resolution.regions)
                    .associateBy { it.candidateId }
                val exclusionZones = resolution.regions.map { it.bounds }
                val now = System.currentTimeMillis()
                val candidates = resolution.regions.map { region ->
                    val decision = requireNotNull(decisions[region.candidateId])
                    val ownedSpanIdsJson = region.ocrSpanIds.joinToString(
                        prefix = "[",
                        postfix = "]"
                    ) { spanId -> "\"$sessionId-$spanId\"" }
                    val cropArtifact = if (decision.selected) {
                        val exclusions = exclusionZones.filter { it != region.bounds }
                        val padded = CropPaddingPolicy.padded(
                            owned = region.bounds,
                            sourceWidth = resolution.bitmap.width,
                            sourceHeight = resolution.bitmap.height,
                            exclusionZones = exclusions,
                            requestedPaddingPx = DEFAULT_PADDING_PX
                        )
                        persistCrop(sessionId, region.candidateId, resolution.bitmap, padded)
                    } else {
                        null
                    }
                    val normalized = region.bounds.normalized(
                        resolution.bitmap.width,
                        resolution.bitmap.height
                    )
                    CouponProcessingCandidate(
                        sessionId = sessionId,
                        candidateId = region.candidateId,
                        status = if (decision.status == CandidateStatus.REVIEW_REQUIRED) {
                            CandidateStatus.FAILED.name
                        } else {
                            decision.status.name
                        },
                        regionType = region.regionType.name,
                        completeness = region.completeness.name,
                        normalizedLeft = normalized.left,
                        normalizedTop = normalized.top,
                        normalizedRight = normalized.right,
                        normalizedBottom = normalized.bottom,
                        pixelLeft = region.bounds.left,
                        pixelTop = region.bounds.top,
                        pixelRight = region.bounds.right,
                        pixelBottom = region.bounds.bottom,
                        foregroundRank = region.foregroundRank,
                        boundaryConfidence = region.boundaryConfidence,
                        ownershipSource = region.sources.joinToString("+") { it.name },
                        ownershipConfidence = region.boundaryConfidence,
                        ownershipAmbiguous = region.ownershipAmbiguous,
                        boundaryValidated = region.boundaryValidated,
                        cropArtifactUri = cropArtifact?.uri,
                        cropPixelLeft = cropArtifact?.bounds?.left,
                        cropPixelTop = cropArtifact?.bounds?.top,
                        cropPixelRight = cropArtifact?.bounds?.right,
                        cropPixelBottom = cropArtifact?.bounds?.bottom,
                        autoSaveEligible = false,
                        rejectionReason = decision.reason,
                        idempotencyKey =
                            "${session.sourceContentHash ?: sessionId}:${region.candidateId}:${session.pipelineVersion}",
                        normalizedBoundsJson =
                            """{"left":${normalized.left},"top":${normalized.top},"right":${normalized.right},"bottom":${normalized.bottom}}""",
                        ownershipProofJson =
                            """{"sources":"${region.sources.joinToString("+")}","surfaceComposition":"${region.surfaceComposition.name}","ambiguous":${region.ownershipAmbiguous},"boundaryValidated":${region.boundaryValidated},"ocrSpanIds":$ownedSpanIdsJson}""",
                        createdAt = now,
                        updatedAt = now
                    )
                }
                candidateDao.insertAll(candidates)
                candidates.forEach { candidate ->
                    Log.i(
                        TAG,
                        "CANDIDATE_GEOMETRY sessionId=$sessionId candidateId=${candidate.candidateId} " +
                            "type=${candidate.regionType} completeness=${candidate.completeness} " +
                            "bounds=${candidate.normalizedBoundsJson} source=${candidate.ownershipSource} " +
                            "boundaryValidated=${candidate.boundaryValidated} " +
                            "ownershipAmbiguous=${candidate.ownershipAmbiguous} " +
                            "status=${candidate.status}"
                    )
                }
                val selectedIds = decisions.values.filter { it.selected }.map { it.candidateId }
                if (selectedIds.isNotEmpty()) {
                    candidateDao.select(sessionId, selectedIds, System.currentTimeMillis())
                }
                val persisted = candidateDao.getForSession(sessionId)
                val ready = persisted.filter { it.status == "SELECTED" && it.cropArtifactUri != null }
                val partialCount = persisted.count { it.status == CandidateStatus.PARTIAL_ONLY.name }
                val rejectedCount = persisted.count { it.status == CandidateStatus.REJECTED.name }
                val updatedAt = System.currentTimeMillis()
                sessionDao.update(
                    session.copy(
                        status = if (ready.isNotEmpty()) "EXTRACTING" else "FAILED",
                        detectedCandidateCount = persisted.size,
                        readyCandidateCount = ready.size,
                        reviewCandidateCount = 0,
                        partialCandidateCount = partialCount,
                        rejectedCandidateCount = rejectedCount,
                        lastCompletedStage = if (ready.isNotEmpty()) {
                            "CROPS_PERSISTED"
                        } else {
                            "LAYOUT_UNRESOLVED"
                        },
                        processedItems = if (ready.isEmpty()) session.totalItems else 0,
                        failureCode = if (ready.isEmpty()) "NO_TRUSTED_CANDIDATE" else null,
                        failureReason = if (ready.isEmpty()) {
                            "No complete candidate had sufficient boundary and ownership proof"
                        } else {
                            null
                        },
                        metadataJson =
                            """{"intake":"candidate_coordinator","globalOcrLength":${resolution.globalOcrText.length},"gemmaAttempted":${resolution.gemmaAttempted},"diagnostics":"${resolution.diagnostics.joinToString(";")}"}""",
                        updatedAt = updatedAt,
                        completedAt = if (ready.isEmpty()) updatedAt else null
                    )
                )
                enqueueVerification(ready, session.pipelineVersion)
                Result.success()
            } finally {
                if (!resolution.bitmap.isRecycled) resolution.bitmap.recycle()
            }
        }.getOrElse { error ->
            if (sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")) {
                return@getOrElse Result.success()
            }
            val now = System.currentTimeMillis()
            when (CandidateWorkerFailurePolicy.afterFailure(runAttemptCount)) {
                CandidateWorkerFailureAction.RETRY -> {
                    sessionDao.update(
                        session.copy(
                            failureCode = "LAYOUT_RETRY_PENDING",
                            failureReason = error.message?.take(500),
                            lastCompletedStage = "LAYOUT_RETRY_PENDING",
                            updatedAt = now
                        )
                    )
                    Result.retry()
                }
                CandidateWorkerFailureAction.FAIL -> {
                    sessionDao.update(
                        session.copy(
                            status = "FAILED",
                            reviewCandidateCount = 0,
                            failureCode = "LAYOUT_RESOLUTION_FAILED",
                            failureReason = error.message?.take(500),
                            lastCompletedStage = "LAYOUT_FAILED",
                            processedItems = session.totalItems,
                            updatedAt = now,
                            completedAt = now
                        )
                    )
                    Result.failure()
                }
            }
        }
    }

    private suspend fun resumePersistedCandidates(
        session: com.example.coupontracker.data.local.CouponProcessingSession,
        persisted: List<CouponProcessingCandidate>
    ) {
        val readyWithCrop = persisted
            .filter { it.status == "READY" && it.cropArtifactUri != null }
            .map { it.candidateId }
        if (readyWithCrop.isNotEmpty()) {
            candidateDao.select(session.sessionId, readyWithCrop, System.currentTimeMillis())
        }
        enqueueVerification(
            CandidateWorkerRecoveryPolicy.verificationCandidates(
            session.status,
            candidateDao.getForSession(session.sessionId)
            ),
            session.pipelineVersion
        )
    }

    private suspend fun persistCrop(
        sessionId: String,
        candidateId: String,
        source: Bitmap,
        bounds: com.example.coupontracker.extraction.candidate.PixelBounds
    ): PersistedCrop = withContext(Dispatchers.IO) {
        val directory = File(applicationContext.filesDir, "candidate_crops/$sessionId").apply { mkdirs() }
        val target = File(directory, "$candidateId.jpg")
        val crop = Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width, bounds.height)
        try {
            FileOutputStream(target).use { output ->
                check(crop.compress(Bitmap.CompressFormat.JPEG, 96, output)) {
                    "Candidate crop could not be persisted"
                }
            }
        } finally {
            if (crop !== source && !crop.isRecycled) crop.recycle()
        }
        PersistedCrop(Uri.fromFile(target).toString(), bounds)
    }

    private fun enqueueVerification(
        candidates: List<CouponProcessingCandidate>,
        pipelineVersion: String
    ) {
        val ordered = candidates
            .filter { it.cropArtifactUri != null }
            .sortedWith(compareBy<CouponProcessingCandidate> { it.pixelTop }.thenBy { it.pixelLeft })
        if (ordered.isEmpty()) return
        val requests = ordered.map { candidate ->
            OneTimeWorkRequestBuilder<CandidateVerificationWorker>()
                .setInputData(
                    workDataOf(
                        CandidateVerificationWorker.KEY_SESSION_ID to candidate.sessionId,
                        CandidateVerificationWorker.KEY_CANDIDATE_ID to candidate.candidateId,
                        CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI to candidate.cropArtifactUri
                    )
                )
                .addTag(
                    ProcessingWorkIdentity.candidateVerification(
                        candidate.sessionId,
                        candidate.candidateId,
                        pipelineVersion
                    )
                )
                .build()
        }
        val workManager = WorkManager.getInstance(applicationContext)
        var continuation = workManager.beginUniqueWork(
            ProcessingWorkIdentity.candidateVerificationLane(
                ordered.first().sessionId,
                pipelineVersion
            ),
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            requests.first()
        )
        requests.drop(1).forEach { request -> continuation = continuation.then(request) }
        continuation.enqueue()
    }

    private data class PersistedCrop(
        val uri: String,
        val bounds: com.example.coupontracker.extraction.candidate.PixelBounds
    )

    companion object {
        private const val TAG = "LayoutResolutionWorker"
        const val KEY_SESSION_ID = "session_id"
        private const val DEFAULT_PADDING_PX = 8
    }
}
