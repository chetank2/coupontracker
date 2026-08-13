package com.example.coupontracker.domain.usecase

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.room.withTransaction
import androidx.work.ExistingWorkPolicy
import androidx.work.BackoffPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.processing.CandidateCropArtifactReconciler
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.extraction.candidate.PixelBounds
import com.example.coupontracker.worker.CandidateVerificationWorker
import com.example.coupontracker.worker.ProcessingWorkIdentity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class SubmitUserCropOutcome { CREATED, EXISTING, SUPERSEDED, INVALID, LEGACY_UNSUPPORTED }
data class SubmitUserCropResult(
    val candidateId: String?,
    val outcome: SubmitUserCropOutcome,
    val reason: String? = null
) {
    val created: Boolean get() = outcome == SubmitUserCropOutcome.CREATED
}

class SubmitUserCropUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: CouponDatabase,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao,
    private val workManager: WorkManager
) {
    suspend operator fun invoke(
        sessionId: String,
        expectedRevision: Int,
        requestedBounds: PixelBounds,
        parentCandidateId: String? = null
    ): SubmitUserCropResult {
        val session = sessionDao.getById(sessionId)
            ?: return invalid("Session was not found")
        if (!session.pipelineVersion.startsWith("candidate-")) {
            return SubmitUserCropResult(null, SubmitUserCropOutcome.LEGACY_UNSUPPORTED)
        }
        if (session.effectiveMode !in AUTHORITATIVE_MODES) {
            return invalid("Session is not authoritative")
        }
        if (session.layoutRevision != expectedRevision) return invalid("Stale layout revision")
        val sourceWidth = session.sourceWidth ?: return invalid("Source width is unavailable")
        val sourceHeight = session.sourceHeight ?: return invalid("Source height is unavailable")
        val bounds = requestedBounds.clamped(sourceWidth, sourceHeight)
        if (bounds.area.toDouble() / (sourceWidth.toLong() * sourceHeight) >= MAX_SOURCE_RATIO) {
            return invalid("User crop cannot cover the full source")
        }
        if (bounds.width < MIN_EDGE_PX || bounds.height < MIN_EDGE_PX) {
            return invalid("User crop is too small")
        }
        val candidateId = "r$expectedRevision-user-${bounds.left}-${bounds.top}-${bounds.right}-${bounds.bottom}"
        candidateDao.get(sessionId, candidateId)?.let { existing ->
            if (existing.layoutRevision != expectedRevision || existing.ownershipSource != USER_CROP) {
                return invalid("Candidate identity conflicts with a non-user crop", candidateId)
            }
            if (existing.supersededByCandidateId != null || existing.selectedCouponId != null) {
                return invalid("Existing user crop is no longer active", candidateId)
            }
            return SubmitUserCropResult(candidateId, SubmitUserCropOutcome.EXISTING)
        }
        if (session.status !in setOf("REVIEW_REQUIRED", "FAILED")) {
            return invalid("Session is not awaiting crop recovery", candidateId)
        }
        val sourceUri = session.sourceUri ?: return invalid("Source image is unavailable", candidateId)
        val cropUri = runCatching {
            persistCrop(sessionId, expectedRevision, candidateId, sourceUri, bounds)
        }.getOrElse { return invalid("Crop could not be persisted", candidateId) }
        val now = System.currentTimeMillis()
        val outcome = runCatching { database.withTransaction {
            val current = requireNotNull(sessionDao.getById(sessionId))
            if (current.layoutRevision != expectedRevision ||
                current.status !in setOf("REVIEW_REQUIRED", "FAILED") ||
                !current.pipelineVersion.startsWith("candidate-") ||
                current.effectiveMode !in AUTHORITATIVE_MODES
            ) {
                return@withTransaction SubmitUserCropOutcome.SUPERSEDED
            }
            candidateDao.get(sessionId, candidateId)?.let {
                return@withTransaction SubmitUserCropOutcome.EXISTING
            }
            val revisionCandidates = candidateDao.getForRevision(sessionId, expectedRevision)
            val parent = parentCandidateId?.let { parentId ->
                requireNotNull(revisionCandidates.singleOrNull { it.candidateId == parentId }) {
                    "Crop parent is missing from the active revision"
                }.also {
                    require(
                        it.selectedCouponId == null &&
                            (
                                it.supersededByCandidateId == null &&
                                    it.status in setOf("VALIDATED", "REVIEW_REQUIRED", "FAILED") ||
                                    it.rejectionReason == "SUPERSEDED_BY_USER_CROP"
                                )
                    ) { "Crop parent is not recoverable" }
                }
            }
            val previousChildren = revisionCandidates.filter {
                it.parentCandidateId == parentCandidateId &&
                    it.ownershipSource == USER_CROP &&
                    it.supersededByCandidateId == null &&
                    it.selectedCouponId == null
            }
            previousChildren.forEach { previous ->
                candidateDao.update(
                    previous.copy(
                        status = "REJECTED",
                        supersededByCandidateId = candidateId,
                        rejectionReason = "SUPERSEDED_BY_USER_CROP",
                        updatedAt = now
                    )
                )
            }
            parent?.let { previous ->
                candidateDao.update(
                    previous.copy(
                        status = "REJECTED",
                        supersededByCandidateId = candidateId,
                        rejectionReason = "SUPERSEDED_BY_USER_CROP",
                        autoSaveEligible = false,
                        updatedAt = now
                    )
                )
            }
            val normalized = bounds.normalized(sourceWidth, sourceHeight)
            candidateDao.insertAll(
                listOf(
                    CouponProcessingCandidate(
                        sessionId = sessionId,
                        candidateId = candidateId,
                        status = "SELECTED",
                        regionType = CandidateRegionType.CARD.name,
                        completeness = CandidateCompleteness.COMPLETE.name,
                        normalizedLeft = normalized.left,
                        normalizedTop = normalized.top,
                        normalizedRight = normalized.right,
                        normalizedBottom = normalized.bottom,
                        pixelLeft = bounds.left,
                        pixelTop = bounds.top,
                        pixelRight = bounds.right,
                        pixelBottom = bounds.bottom,
                        boundaryConfidence = 1.0,
                        ownershipSource = USER_CROP,
                        ownershipConfidence = 1.0,
                        ownershipAmbiguous = false,
                        boundaryValidated = true,
                        cropArtifactUri = cropUri,
                        cropPixelLeft = bounds.left,
                        cropPixelTop = bounds.top,
                        cropPixelRight = bounds.right,
                        cropPixelBottom = bounds.bottom,
                        autoSaveEligible = false,
                        idempotencyKey = "${session.sourceContentHash ?: sessionId}:$candidateId:${session.pipelineVersion}",
                        normalizedBoundsJson = """{"left":${normalized.left},"top":${normalized.top},"right":${normalized.right},"bottom":${normalized.bottom}}""",
                        ownershipProofJson = """{"source":"USER_CROP","boundaryValidated":true}""",
                        layoutRevision = expectedRevision,
                        parentCandidateId = parentCandidateId,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            )
            boundaryEvidenceDao.insert(
                CouponCandidateBoundaryEvidence(
                    evidenceId = "$sessionId:$candidateId:USER_CROP",
                    sessionId = sessionId,
                    candidateId = candidateId,
                    layoutRevision = expectedRevision,
                    source = USER_CROP,
                    normalizedLeft = normalized.left,
                    normalizedTop = normalized.top,
                    normalizedRight = normalized.right,
                    normalizedBottom = normalized.bottom,
                    pixelLeft = bounds.left,
                    pixelTop = bounds.top,
                    pixelRight = bounds.right,
                    pixelBottom = bounds.bottom,
                    confidence = 1.0,
                    status = "ACCEPTED",
                    reason = "USER_CONFIRMED_BOUNDARY",
                    createdAt = now,
                    updatedAt = now
                )
            )
            val active = candidateDao.getForRevision(sessionId, expectedRevision)
                .filter { it.supersededByCandidateId == null }
            sessionDao.update(
                current.copy(
                    status = "EXTRACTING",
                    detectedCandidateCount = active.size,
                    readyCandidateCount = active.count { it.status in setOf("READY", "SELECTED") },
                    reviewCandidateCount = active.count { it.status in setOf("VALIDATED", "REVIEW_REQUIRED") },
                    partialCandidateCount = active.count { it.status == "PARTIAL_ONLY" },
                    rejectedCandidateCount = active.count { it.status == "REJECTED" },
                    homeDismissedAt = null,
                    lastCompletedStage = "USER_CROP_PERSISTED",
                    updatedAt = now,
                    completedAt = null
                )
            )
            SubmitUserCropOutcome.CREATED
        } }.getOrElse {
            deleteCrop(cropUri)
            return invalid("Crop state changed before persistence", candidateId)
        }
        if (outcome == SubmitUserCropOutcome.CREATED) {
            enqueue(sessionId, candidateId, cropUri, session.pipelineVersion, expectedRevision)
        } else {
            deleteCrop(cropUri)
        }
        return SubmitUserCropResult(candidateId, outcome)
    }

    private suspend fun persistCrop(
        sessionId: String,
        layoutRevision: Int,
        candidateId: String,
        sourceUri: String,
        bounds: PixelBounds
    ): String = withContext(Dispatchers.IO) {
        val source = context.contentResolver.openInputStream(Uri.parse(sourceUri)).use {
            requireNotNull(BitmapFactory.decodeStream(requireNotNull(it)))
        }
        val directory = CandidateCropArtifactReconciler.revisionRoot(
            context.filesDir,
            sessionId,
            layoutRevision
        ).apply { mkdirs() }
        val target = File(directory, "$candidateId-${UUID.randomUUID()}.jpg")
        val crop = Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width, bounds.height)
        try {
            FileOutputStream(target).use { output ->
                check(crop.compress(Bitmap.CompressFormat.JPEG, 96, output))
            }
        } finally {
            crop.recycle()
            source.recycle()
        }
        Uri.fromFile(target).toString()
    }

    private fun deleteCrop(uri: String) {
        runCatching { Uri.parse(uri).path?.let(::File)?.delete() }
    }

    private fun invalid(reason: String, candidateId: String? = null) =
        SubmitUserCropResult(candidateId, SubmitUserCropOutcome.INVALID, reason)

    private fun enqueue(
        sessionId: String,
        candidateId: String,
        cropUri: String,
        pipelineVersion: String,
        revision: Int
    ) {
        val request = OneTimeWorkRequestBuilder<CandidateVerificationWorker>()
            .setInputData(
                workDataOf(
                    CandidateVerificationWorker.KEY_SESSION_ID to sessionId,
                    CandidateVerificationWorker.KEY_CANDIDATE_ID to candidateId,
                    CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI to cropUri
                )
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30L, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(
            ProcessingWorkIdentity.candidateVerification(
                sessionId,
                candidateId,
                pipelineVersion,
                revision
            ),
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    private fun PixelBounds.clamped(width: Int, height: Int): PixelBounds = PixelBounds(
        left.coerceIn(0, width - 1),
        top.coerceIn(0, height - 1),
        right.coerceIn(1, width),
        bottom.coerceIn(1, height)
    )

    private companion object {
        const val USER_CROP = "USER_CROP"
        const val MIN_EDGE_PX = 32
        const val MAX_SOURCE_RATIO = 0.92
        val AUTHORITATIVE_MODES = setOf(
            "AUTHORITATIVE_REVIEW_ONLY",
            "AUTHORITATIVE_SINGLE",
            "AUTHORITATIVE_MULTI"
        )
    }
}
