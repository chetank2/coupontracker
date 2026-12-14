package com.example.coupontracker.data.processing

import com.example.coupontracker.domain.processing.GalleryAutoSavePolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.Constraints
import androidx.work.BackoffPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import android.util.Log
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.processing.CouponProcessingRequest
import com.example.coupontracker.domain.processing.CouponProcessingResult
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SessionStatus
import com.example.coupontracker.worker.CandidatePipelineWorker
import com.example.coupontracker.worker.ProcessingWorkIdentity
import java.util.concurrent.TimeUnit
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest

interface CandidateProcessingScheduler {
    fun enqueue(sessionId: String, mode: CandidatePipelineMode)
}

internal fun shouldDeferCandidateWorkUntilIdle(mode: CandidatePipelineMode): Boolean =
    mode == CandidatePipelineMode.SHADOW

private fun candidateWorkConstraints(mode: CandidatePipelineMode): Constraints =
    if (shouldDeferCandidateWorkUntilIdle(mode)) {
        Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .setRequiresDeviceIdle(true)
            .build()
    } else {
        Constraints.NONE
    }

@Singleton
class WorkManagerCandidateProcessingScheduler @Inject constructor(
    private val workManager: WorkManager
) : CandidateProcessingScheduler {
    override fun enqueue(sessionId: String, mode: CandidatePipelineMode) {
        val requestBuilder = OneTimeWorkRequestBuilder<CandidatePipelineWorker>()
            .setInputData(workDataOf(CandidatePipelineWorker.KEY_SESSION_ID to sessionId))
            .setConstraints(candidateWorkConstraints(mode))
        if (!shouldDeferCandidateWorkUntilIdle(mode)) {
            requestBuilder.setBackoffCriteria(BackoffPolicy.LINEAR, 30L, TimeUnit.SECONDS)
        }
        val request = requestBuilder.build()
        workManager.enqueueUniqueWork(
            ProcessingWorkIdentity.candidatePipeline(sessionId, CANDIDATE_PIPELINE_VERSION),
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}

@Singleton
class RoomCouponProcessingCoordinator @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val evidenceDao: CouponCandidateFieldEvidenceDao,
    private val boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao,
    private val modeProvider: CandidatePipelineModeProvider,
    private val scheduler: CandidateProcessingScheduler,
    private val sourceArtifactStore: CandidateSourceArtifactStore
) : CouponProcessingCoordinator {
    override suspend fun start(request: CouponProcessingRequest): CouponProcessingResult {
        request.intakeItemKey?.let { key ->
            sessionDao.getByIntakeItemKey(key)?.let { return resumeIntake(it) }
        }
        // The installed flag is authoritative; an intake caller cannot escalate
        // itself from SHADOW/OFF into a writing mode.
        val resolution = GalleryAutoSavePolicy.resolve(
            modeProvider.current(), request.requestedMode, request.sourceType,
            freshGalleryClaim = GalleryAutoSavePolicy.enabled && request.sourceType == SourceType.GALLERY &&
                request.intakeItemKey?.let { key ->
                    sessionDao.isClaimedGalleryImage(key, request.sourceUri.toString(), System.currentTimeMillis())
                } == true
        )
        val effectiveMode = resolution.effectiveMode
        val sessionId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        // Do not publish ACCEPTED until source bytes are independent from the
        // caller's temporary URI grant.
        val sourceArtifact = sourceArtifactStore.stage(sessionId, request.sourceUri, now)
        val status = if (effectiveMode == CandidatePipelineMode.OFF) {
            SessionStatus.COMPLETED
        } else {
            SessionStatus.ACCEPTED
        }
        val session =
            CouponProcessingSession(
                sessionId = sessionId,
                sourceUri = sourceArtifact.normalizedUri,
                originalSourceUri = sourceArtifact.originalUri,
                normalizedSourceUri = sourceArtifact.normalizedUri,
                intakeItemKey = request.intakeItemKey,
                sourceType = request.sourceType.name,
                status = status.name,
                pipelineVersion = CANDIDATE_PIPELINE_VERSION,
                configuredMode = resolution.configuredMode.name,
                effectiveMode = effectiveMode.name,
                modeDowngradeReason = resolution.downgradeReason,
                rolloutMode = effectiveMode.name,
                sourceWidth = sourceArtifact.width,
                sourceHeight = sourceArtifact.height,
                sourceOrientation = sourceArtifact.orientationDegrees,
                sourceContentHash = sourceArtifact.contentHash,
                captureTimestamp = sourceArtifact.captureTimestamp,
                timestampSource = sourceArtifact.timestampSource,
                timestampConfidence = sourceArtifact.timestampConfidence,
                totalItems = 1,
                processedItems = if (effectiveMode == CandidatePipelineMode.OFF) 1 else 0,
                lastCompletedStage = if (effectiveMode == CandidatePipelineMode.OFF) {
                    "DISABLED"
                } else {
                    SessionStatus.ACCEPTED.name
                },
                metadataJson = """{"intake":"candidate_coordinator"}""",
                createdAt = now,
                updatedAt = now,
                completedAt = if (effectiveMode == CandidatePipelineMode.OFF) now else null
            )
        val insertion = try {
            sessionDao.insertOrReuseUnresolved(session)
        } catch (error: Throwable) {
            sourceArtifactStore.release(sessionId)
            request.intakeItemKey?.let { key ->
                sessionDao.getByIntakeItemKey(key)?.let { return resumeIntake(it) }
            }
            throw error
        }
        if (!insertion.inserted) {
            sourceArtifactStore.release(sessionId)
            Log.i(
                TAG,
                "CANDIDATE_ROUTE_REUSED sessionId=${insertion.session.sessionId} " +
                    "sourceContentHash=${sourceArtifact.contentHash} " +
                    "pipelineVersion=$CANDIDATE_PIPELINE_VERSION effectiveMode=${effectiveMode.name}"
            )
            return resumeIntake(insertion.session)
        }
        Log.i(
            TAG,
            "CANDIDATE_ROUTE sessionId=$sessionId sourceType=${request.sourceType.name} " +
                "configuredMode=${resolution.configuredMode.name} " +
                "effectiveMode=${effectiveMode.name} " +
                "pipelineVersion=$CANDIDATE_PIPELINE_VERSION " +
                "downgradeReason=${resolution.downgradeReason ?: "NONE"}"
        )
        if (effectiveMode != CandidatePipelineMode.OFF) {
            scheduler.enqueue(sessionId, effectiveMode)
        }
        return CouponProcessingResult(
            sessionId = sessionId,
            status = status,
            effectiveMode = effectiveMode,
            detectedCandidateCount = 0,
            committedCouponIds = emptyList(),
            reviewCandidateCount = 0
        )
    }

    private suspend fun resumeIntake(session: CouponProcessingSession): CouponProcessingResult {
        val mode = CandidatePipelineMode.valueOf(session.effectiveMode)
        if (mode != CandidatePipelineMode.OFF &&
            (session.status == SessionStatus.ACCEPTED.name ||
                session.status == SessionStatus.AWAITING_LAYOUT.name &&
                    session.lastCompletedStage == "SOURCE_NORMALIZED")
        ) {
            // KEEP repairs a missed handoff and leaves already-enqueued work alone.
            scheduler.enqueue(session.sessionId, mode)
        }
        return session.toProcessingResult()
    }

    private suspend fun CouponProcessingSession.toProcessingResult() = CouponProcessingResult(
        sessionId = sessionId,
        status = SessionStatus.valueOf(status),
        effectiveMode = CandidatePipelineMode.valueOf(effectiveMode),
        detectedCandidateCount = detectedCandidateCount,
        committedCouponIds = if (status == SessionStatus.COMPLETED.name && persistedCouponCount > 0) {
            candidateDao.getForRevision(sessionId, layoutRevision).mapNotNull { it.selectedCouponId }.distinct()
        } else {
            emptyList()
        },
        reviewCandidateCount = reviewCandidateCount
    )

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun observe(sessionId: String): Flow<CouponProcessingSnapshot> =
        sessionDao.observeById(sessionId).filterNotNull().flatMapLatest { session ->
            combine(
                candidateDao.observeForRevision(sessionId, session.layoutRevision),
                evidenceDao.observeForSession(sessionId),
                boundaryEvidenceDao.observeForSession(sessionId)
            ) { candidates, evidence, boundaryEvidence ->
                val activeIds = candidates.mapTo(hashSetOf()) { it.candidateId }
                CouponProcessingSnapshot(
                    session = session,
                    candidates = candidates,
                    fieldEvidence = evidence.filter { it.candidateId in activeIds },
                    boundaryEvidence = boundaryEvidence.filter { it.candidateId in activeIds }
                )
            }
        }

    private companion object {
        const val TAG = "CandidateCoordinator"
    }
}
