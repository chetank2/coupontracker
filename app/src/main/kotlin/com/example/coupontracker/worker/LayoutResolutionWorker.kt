package com.example.coupontracker.worker

import com.example.coupontracker.domain.processing.GalleryAutoSavePolicy
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.data.local.CouponProcessingSession
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingGlobalOcrSpan
import com.example.coupontracker.data.local.CouponProcessingGlobalOcrSpanDao
import com.example.coupontracker.data.local.CouponProcessingLayoutSnapshot
import com.example.coupontracker.data.local.CouponProcessingLayoutSnapshotDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponProcessingStageEvent
import com.example.coupontracker.data.local.CouponProcessingStageEventDao
import com.example.coupontracker.data.processing.CandidateStageClaimOutcome
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageScope
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.data.processing.OwnedStageMutation
import com.example.coupontracker.domain.processing.CandidateStatus
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import com.example.coupontracker.extraction.candidate.CandidateLayoutProposalEngine
import com.example.coupontracker.extraction.candidate.CandidateLayoutCancellationException
import com.example.coupontracker.extraction.candidate.CandidateSelectionPolicy
import com.example.coupontracker.extraction.candidate.CropPaddingPolicy
import com.example.coupontracker.extraction.candidate.REVIEW_PADDING_PX
import com.example.coupontracker.extraction.candidate.cropExclusionBounds
import com.example.coupontracker.extraction.candidate.VisualDiagnostic
import com.example.coupontracker.extraction.candidate.VisualDiagnosticOutcome
import com.example.coupontracker.extraction.candidate.LayoutGemmaOneShot
import com.example.coupontracker.extraction.candidate.LayoutGemmaRequestKind
import com.example.coupontracker.extraction.candidate.LayoutGemmaRequestOutcome
import com.example.coupontracker.ocr.OcrAttempt
import com.example.coupontracker.ocr.OcrAttemptCancellationException
import com.example.coupontracker.ocr.OcrAttemptException
import java.io.File
import java.io.FileOutputStream
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable

private fun CouponProcessingSession.isGalleryReview(): Boolean =
    sourceType == SourceType.GALLERY.name && persistedCouponCount == 0 &&
        configuredMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name &&
        effectiveMode == configuredMode && rolloutMode == configuredMode && !GalleryAutoSavePolicy.isGalleryAttempt(this)

internal suspend fun CouponProcessingSession.allowsReviewGrid(dao: CouponProcessingSessionDao): Boolean {
    if (!isGalleryReview()) return false
    if (layoutRevision == 0) return true
    val source = sourceUri?.takeIf { it.isNotBlank() && it == normalizedSourceUri } ?: return false
    val hash = sourceContentHash?.takeIf(String::isNotBlank) ?: return false
    return dao.hasUnownedGridBeforeRetry(sessionId, layoutRevision, source, hash)
}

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
    private val boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao,
    private val layoutSnapshotDao: CouponProcessingLayoutSnapshotDao,
    private val stageEventDao: CouponProcessingStageEventDao,
    private val proposalEngine: CandidateLayoutProposalEngine,
    private val stageLeaseCoordinator: CandidateStageLeaseCoordinator,
    private val verificationScheduler: CandidateVerificationWorkScheduler
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val requestedRevision = inputData.getInt(KEY_LAYOUT_REVISION, 0)
        var session = sessionDao.getById(sessionId) ?: return Result.success()
        if (session.layoutRevision != requestedRevision) return Result.success()
        if (session.status in setOf("COMPLETED", "FAILED")) return Result.success()
        if (session.lastCompletedStage.startsWith("CANDIDATE_")) return Result.success()

        val existing = candidateDao.getForRevision(sessionId, requestedRevision)
        val existingBoundaryEvidence = boundaryEvidenceDao.getForRevision(sessionId, requestedRevision)
        val existingGlobalSpans = globalOcrSpanDao.getForRevision(sessionId, requestedRevision)
        val existingManifest = layoutSnapshotDao.get(sessionId, requestedRevision)
        if (LayoutSnapshotIntegrity.isComplete(
                session,
                existing,
                existingBoundaryEvidence,
                existingGlobalSpans,
                existingManifest,
                applicationContext.filesDir
            )
        ) {
            resumePersistedCandidates(session, existing)
            return Result.success()
        }
        if (existing.any { it.selectedCouponId != null }) return Result.success()
        if (existing.isNotEmpty() || existingBoundaryEvidence.isNotEmpty() ||
            existingGlobalSpans.isNotEmpty() || existingManifest != null ||
            session.lastCompletedStage in LayoutSnapshotIntegrity.COMPLETE_MARKERS
        ) {
            val staleCropUris = sessionDao.discardIncompleteLayoutSnapshot(
                sessionId,
                requestedRevision,
                discardGlobalSpans = true
            )
            deleteArtifacts(sessionId, requestedRevision, staleCropUris)
            session = sessionDao.getById(sessionId) ?: return Result.success()
        }

        val scope = CandidateStageScope(sessionId, layoutRevision = requestedRevision, stage = STAGE)
        val ownerId = id.toString()
        val claim = stageLeaseCoordinator.claim(scope, ownerId)
        if (!claim.acquired) {
            val latestCandidates = candidateDao.getForRevision(sessionId, requestedRevision)
            val latestBoundaryEvidence = boundaryEvidenceDao.getForRevision(sessionId, requestedRevision)
            val latestGlobalSpans = globalOcrSpanDao.getForRevision(sessionId, requestedRevision)
            val latestManifest = layoutSnapshotDao.get(sessionId, requestedRevision)
            val latestSession = sessionDao.getById(sessionId) ?: return Result.success()
            if (LayoutSnapshotIntegrity.isComplete(
                    latestSession,
                    latestCandidates,
                    latestBoundaryEvidence,
                    latestGlobalSpans,
                    latestManifest,
                    applicationContext.filesDir
                )
            ) {
                resumePersistedCandidates(session, latestCandidates)
                return Result.success()
            }
            return when (claim.outcome) {
                CandidateStageClaimOutcome.BUSY_LIVE_LEASE -> Result.retry()
                CandidateStageClaimOutcome.TERMINAL,
                CandidateStageClaimOutcome.INVALID_STATE -> Result.success()
                CandidateStageClaimOutcome.ATTEMPTS_EXHAUSTED -> {
                    sessionDao.update(session.copy(status = "FAILED", failureCode = "LAYOUT_ATTEMPTS_EXHAUSTED", lastCompletedStage = "LAYOUT_FAILED", completedAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis()))
                    Result.success()
                }
                else -> Result.success()
            }
        }
        verificationScheduler.scheduleLayoutDeadline(
            sessionId,
            session.pipelineVersion,
            requestedRevision,
            requireNotNull(claim.attempt)
        )

        val stagedCrops = mutableListOf<PersistedCrop>()
        var snapshotCommitted = false
        return runCatching {
            if (!stageLeaseCoordinator.stillOwns(scope, ownerId)) return@runCatching Result.success()
            val resolution = proposalEngine.resolve(
                sessionId = sessionId,
                sourceUri = requireNotNull(session.sourceUri),
                layoutRevision = requestedRevision,
                hybridReview = session.rolloutMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name ||
                    GalleryAutoSavePolicy.isGalleryAttempt(session),
                allowUnownedRecovery = session.rolloutMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name,
                allowReviewGrid = session.allowsReviewGrid(sessionDao),
                gemmaOneShot = object : LayoutGemmaOneShot {
                    override suspend fun reserve(kind: LayoutGemmaRequestKind): Boolean =
                        stageLeaseCoordinator.claimLayoutGemmaOneShot(
                            sessionId = sessionId,
                            layoutRevision = requestedRevision,
                            ownerId = ownerId,
                            kind = kind
                        ).acquired

                    override suspend fun settle(
                        kind: LayoutGemmaRequestKind,
                        outcome: LayoutGemmaRequestOutcome,
                        failureCode: String?
                    ) {
                        stageLeaseCoordinator.settleLayoutGemmaOneShot(
                            sessionId = sessionId,
                            layoutRevision = requestedRevision,
                            ownerId = ownerId,
                            outcome = outcome,
                            failureCode = failureCode
                        )
                    }
                },
                onGemmaInferenceAdmitted = {
                    val inferenceBudgetMs = CandidateStageDeadlinePolicy.layoutInferenceBudgetMs()
                    check(
                        stageLeaseCoordinator.renewOwned(
                            scope = scope,
                            ownerId = ownerId,
                            leaseDurationMs = inferenceBudgetMs
                        )
                    ) { "Layout lease was lost before Gemma inference admission" }
                    verificationScheduler.refreshLayoutInferenceDeadline(
                        sessionId = sessionId,
                        pipelineVersion = session.pipelineVersion,
                        revision = requestedRevision,
                        attempt = requireNotNull(claim.attempt)
                    )
                }
            )
            try {
                val decisions = CandidateSelectionPolicy.decide(resolution.regions)
                    .associateBy { it.candidateId }
                val merchantCaptions = resolution.regions.mapNotNull { region ->
                    val caption = resolution.gridMerchantCaptions[region.bounds]
                        ?: return@mapNotNull null
                    val expanded = region.bounds.copy(bottom = caption.bottom)
                    if (region.cropExclusionBounds(resolution.regions).any { expanded.intersection(it) != null }) {
                        return@mapNotNull null
                    }
                    region.candidateId to caption
                }.toMap()
                val preparedCrops = resolution.regions.associate { region ->
                    val revisedCandidateId = "r$requestedRevision-${region.candidateId}"
                    val artifact = if (decisions[region.candidateId]?.selected == true) {
                        val padded = CropPaddingPolicy.paddedOrNull(
                            owned = merchantCaptions[region.candidateId]?.let {
                                region.bounds.copy(bottom = it.bottom)
                            } ?: region.bounds,
                            sourceWidth = resolution.bitmap.width,
                            sourceHeight = resolution.bitmap.height,
                            exclusionZones = region.cropExclusionBounds(resolution.regions),
                            requestedPaddingPx = if (region.measuredClosure != null) 0 else REVIEW_PADDING_PX
                        )
                        padded?.let { isolatedBounds ->
                            persistCrop(
                                sessionId = sessionId,
                                layoutRevision = requestedRevision,
                                ownerId = ownerId,
                                candidateId = revisedCandidateId,
                                source = resolution.bitmap,
                                bounds = isolatedBounds,
                                lossless = region.measuredClosure != null
                            ).also(stagedCrops::add)
                        }
                    } else null
                    region.candidateId to artifact
                }
                val effectiveDecisions = decisions.mapValues { (candidateId, decision) ->
                    val region = resolution.regions.single { it.candidateId == candidateId }
                    if (decision.selected && preparedCrops[candidateId] == null) {
                        decision.copy(
                            status = CandidateStatus.REVIEW_REQUIRED,
                            selected = false,
                            reason = region.ownershipRejectionReason ?: "CROP_ISOLATION_FAILED"
                        )
                    } else {
                        decision
                    }
                }
                val ready = stageLeaseCoordinator.completeOwned(scope, ownerId) {
                recordDiagnostics(
                    sessionId,
                    requestedRevision,
                    requireNotNull(claim.attempt),
                    session.sourceContentHash,
                    resolution.ocrAttempt,
                    resolution.gemmaDiagnostic,
                    resolution.gemmaRequested,
                    resolution.gemmaInferenceStarted
                )
                globalOcrSpanDao.insertAll(
                    resolution.globalOcrSpans.mapIndexed { index, span ->
                        CouponProcessingGlobalOcrSpan(
                            spanId = com.example.coupontracker.extraction.candidate.OcrEvidenceId.global(
                                sessionId, requestedRevision, index
                            ),
                            sessionId = sessionId,
                            layoutRevision = requestedRevision,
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
                val persistedOcrIds = globalOcrSpanDao
                    .getForRevision(sessionId, requestedRevision)
                    .mapTo(hashSetOf()) { it.spanId }
                com.example.coupontracker.extraction.candidate.OcrEvidenceJoinValidator
                    .requireAllPresent(
                        resolution.regions.flatMapTo(linkedSetOf()) { it.ocrSpanIds },
                        persistedOcrIds
                    )
                val now = System.currentTimeMillis()
                val candidates = resolution.regions.map { region ->
                    val decision = requireNotNull(effectiveDecisions[region.candidateId])
                    val revisedCandidateId = "r$requestedRevision-${region.candidateId}"
                    val ownedSpanIdsJson = region.ocrSpanIds.joinToString(
                        prefix = "[",
                        postfix = "]"
                    ) { spanId -> "\"$spanId\"" }
                    val cropArtifact = preparedCrops[region.candidateId]
                    val captionBottom = merchantCaptions[region.candidateId]?.bottom.takeIf { cropArtifact != null }
                    val normalized = region.bounds.normalized(
                        resolution.bitmap.width,
                        resolution.bitmap.height
                    )
                    CouponProcessingCandidate(
                        sessionId = sessionId,
                        candidateId = revisedCandidateId,
                        status = decision.status.name,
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
                        ownershipSource = if (region.measuredClosure != null) HybridCandidateAdapter.SOURCE
                            else region.sources.joinToString("+") { it.name },
                        ownershipConfidence = region.boundaryConfidence,
                        ownershipAmbiguous = region.ownershipAmbiguous,
                        boundaryValidated = region.boundaryValidated,
                        cropArtifactUri = cropArtifact?.uri,
                        cropPixelLeft = cropArtifact?.bounds?.left,
                        cropPixelTop = cropArtifact?.bounds?.top,
                        cropPixelRight = cropArtifact?.bounds?.right,
                        cropPixelBottom = cropArtifact?.bounds?.bottom,
                        autoSaveEligible = false,
                        rejectionReason = region.ownershipRejectionReason ?: decision.reason,
                        layoutRevision = requestedRevision,
                        idempotencyKey =
                            "${session.sourceContentHash ?: sessionId}:$revisedCandidateId:${session.pipelineVersion}",
                        normalizedBoundsJson =
                            """{"left":${normalized.left},"top":${normalized.top},"right":${normalized.right},"bottom":${normalized.bottom}}""",
                        ownershipProofJson =
                            """{"sources":"${region.sources.joinToString("+")}","surfaceComposition":"${region.surfaceComposition.name}","compositeGridSupported":${region.compositeGridSupported},"ambiguous":${region.ownershipAmbiguous},"boundaryValidated":${region.boundaryValidated},"ocrSpanIds":$ownedSpanIdsJson,"merchantCaptionBottom":$captionBottom,"mixedReviewGrid":${resolution.mixedReviewGrid},"measurement":${region.measuredClosure?.json()}}""",
                        createdAt = now,
                        updatedAt = now
                    )
                }
                candidateDao.insertAll(candidates)
                resolution.regions.zip(candidates).forEach { (region, candidate) ->
                    val normalized = region.bounds.normalized(
                        resolution.bitmap.width,
                        resolution.bitmap.height
                    )
                    region.boundaryOrigins.sortedBy { it.name }.forEach { source ->
                        boundaryEvidenceDao.insert(
                            CouponCandidateBoundaryEvidence(
                                evidenceId = "$sessionId:${candidate.candidateId}:${source.name}",
                                sessionId = sessionId,
                                candidateId = candidate.candidateId,
                                layoutRevision = requestedRevision,
                                source = source.name,
                                normalizedLeft = normalized.left,
                                normalizedTop = normalized.top,
                                normalizedRight = normalized.right,
                                normalizedBottom = normalized.bottom,
                                pixelLeft = region.bounds.left,
                                pixelTop = region.bounds.top,
                                pixelRight = region.bounds.right,
                                pixelBottom = region.bounds.bottom,
                                confidence = region.boundaryConfidence,
                                status = if (region.boundaryValidated && !region.ownershipAmbiguous) {
                                    "ACCEPTED"
                                } else {
                                    "OBSERVED"
                                },
                                reason = if (region.boundaryValidated) {
                                    null
                                } else {
                                    region.ownershipRejectionReason ?: "UNRESOLVED_BOUNDARY"
                                }
                            )
                        )
                    }
                }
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
                val selectedIds = candidates.filter { candidate ->
                    val originalId = candidate.candidateId.removePrefix("r$requestedRevision-")
                    effectiveDecisions[originalId]?.selected == true
                }.map { it.candidateId }
                if (selectedIds.isNotEmpty()) {
                    candidateDao.select(sessionId, selectedIds, System.currentTimeMillis())
                }
                val persisted = candidateDao.getForRevision(sessionId, requestedRevision)
                val persistedBoundary = boundaryEvidenceDao.getForRevision(sessionId, requestedRevision)
                val persistedGlobalSpans = globalOcrSpanDao.getForRevision(sessionId, requestedRevision)
                val ready = persisted.filter { it.status == "SELECTED" && it.cropArtifactUri != null }
                val partialCount = persisted.count { it.status == CandidateStatus.PARTIAL_ONLY.name }
                val rejectedCount = persisted.count { it.status == CandidateStatus.REJECTED.name }
                val updatedAt = System.currentTimeMillis()
                layoutSnapshotDao.insert(
                    CouponProcessingLayoutSnapshot(
                        sessionId = sessionId,
                        layoutRevision = requestedRevision,
                        state = "COMPLETE",
                        candidateCount = persisted.size,
                        boundaryEvidenceCount = persistedBoundary.size,
                        cropArtifactCount = ready.size,
                        globalOcrSpanCount = persistedGlobalSpans.size,
                        createdAt = updatedAt
                    )
                )
                sessionDao.update(
                    session.copy(
                        status = if (ready.isNotEmpty()) "EXTRACTING" else "REVIEW_REQUIRED",
                        detectedCandidateCount = persisted.size,
                        readyCandidateCount = ready.size,
                        reviewCandidateCount = persisted.count {
                            it.status == CandidateStatus.REVIEW_REQUIRED.name
                        },
                        partialCandidateCount = partialCount,
                        rejectedCandidateCount = rejectedCount,
                        lastCompletedStage = if (ready.isNotEmpty()) {
                            "LAYOUT_PERSISTED"
                        } else {
                            "LAYOUT_UNRESOLVED"
                        },
                        processedItems = if (ready.isEmpty()) session.totalItems else 0,
                        failureCode = null,
                        failureReason = if (ready.isEmpty()) {
                            "No complete candidate had sufficient boundary and ownership proof"
                        } else {
                            null
                        },
                        metadataJson =
                            """{"intake":"candidate_coordinator","globalOcrLength":${resolution.globalOcrText.length},"gemmaRequested":${resolution.gemmaRequested},"gemmaInferenceStarted":${resolution.gemmaInferenceStarted},"diagnostics":"${resolution.diagnostics.joinToString(";")}"}""",
                        updatedAt = updatedAt,
                        completedAt = null
                    )
                )
                OwnedStageMutation(ready, CandidateStageTerminalOutcome.SUCCEEDED)
                } ?: run {
                    deleteArtifacts(sessionId, requestedRevision, stagedCrops.map { it.uri })
                    return@runCatching Result.success()
                }
                snapshotCommitted = true
                verificationScheduler.enqueueChain(ready, session.pipelineVersion)
                Result.success()
            } finally {
                if (!resolution.bitmap.isRecycled) resolution.bitmap.recycle()
            }
        }.getOrElse { error ->
            val ocrAttempt = when (error) {
                is CandidateLayoutCancellationException -> error.ocrAttempt
                is OcrAttemptCancellationException -> error.ocrAttempt
                is OcrAttemptException -> error.attempt
                else -> null
            }
            val visualDiagnostic = when (error) {
                is CandidateLayoutCancellationException -> error.gemmaDiagnostic
                else -> VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED, failureCode = "GEMMA_NOT_INVOKED")
            }
            if (error is kotlinx.coroutines.CancellationException) {
                withContext(NonCancellable) {
                    if (!snapshotCommitted) {
                        deleteArtifacts(sessionId, requestedRevision, stagedCrops.map { it.uri })
                    }
                    val now = System.currentTimeMillis()
                    stageLeaseCoordinator.completeOwned(scope, ownerId, now) {
                        recordDiagnostics(sessionId, requestedRevision, requireNotNull(claim.attempt),
                            session.sourceContentHash, ocrAttempt, visualDiagnostic,
                            (error as? CandidateLayoutCancellationException)?.gemmaRequested ?: false,
                            (error as? CandidateLayoutCancellationException)?.gemmaInferenceStarted ?: false)
                        val latest = sessionDao.getById(sessionId) ?: session
                        sessionDao.update(LayoutCancellationStatePolicy.apply(latest, now))
                        OwnedStageMutation(
                            Unit,
                            CandidateStageTerminalOutcome.REVIEWED,
                            LayoutCancellationStatePolicy.FAILURE_CODE
                        )
                    }
                }
                throw error
            }
            if (!snapshotCommitted) {
                deleteArtifacts(sessionId, requestedRevision, stagedCrops.map { it.uri })
            }
            if (sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")) {
                return@getOrElse Result.success()
            }
            val now = System.currentTimeMillis()
            when (CandidateWorkerFailurePolicy.afterFailure(requireNotNull(claim.attempt))) {
                CandidateWorkerFailureAction.RETRY -> {
                    stageLeaseCoordinator.completeOwned(scope, ownerId, now) {
                        recordDiagnostics(sessionId, requestedRevision, requireNotNull(claim.attempt),
                            session.sourceContentHash, ocrAttempt, visualDiagnostic,
                            (error as? CandidateLayoutCancellationException)?.gemmaRequested ?: false,
                            (error as? CandidateLayoutCancellationException)?.gemmaInferenceStarted ?: false)
                        sessionDao.update(session.copy(
                            failureCode = "LAYOUT_RETRY_PENDING",
                            failureReason = error.message?.take(500),
                            lastCompletedStage = "LAYOUT_RETRY_PENDING",
                            updatedAt = now
                        ))
                        OwnedStageMutation(Unit, CandidateStageTerminalOutcome.RETRYABLE_FAILURE,
                            "LAYOUT_RETRY_PENDING")
                    }
                    Result.retry()
                }
                CandidateWorkerFailureAction.FAIL -> {
                    stageLeaseCoordinator.completeOwned(scope, ownerId, now) {
                        recordDiagnostics(sessionId, requestedRevision, requireNotNull(claim.attempt),
                            session.sourceContentHash, ocrAttempt, visualDiagnostic,
                            (error as? CandidateLayoutCancellationException)?.gemmaRequested ?: false,
                            (error as? CandidateLayoutCancellationException)?.gemmaInferenceStarted ?: false)
                        sessionDao.update(session.copy(
                            status = "FAILED",
                            reviewCandidateCount = 0,
                            failureCode = "LAYOUT_RESOLUTION_FAILED",
                            failureReason = error.message?.take(500),
                            lastCompletedStage = "LAYOUT_FAILED",
                            processedItems = session.totalItems,
                            updatedAt = now,
                            completedAt = now
                        ))
                        OwnedStageMutation(Unit, CandidateStageTerminalOutcome.FAILED_TERMINAL,
                            "LAYOUT_RESOLUTION_FAILED")
                    }
                    Result.failure()
                }
            }
        }
    }

    private suspend fun recordDiagnostics(
        sessionId: String,
        revision: Int,
        stageAttempt: Int,
        artifactIdentity: String?,
        ocrAttempt: OcrAttempt?,
        gemma: VisualDiagnostic,
        gemmaRequested: Boolean,
        gemmaInferenceStarted: Boolean
    ) {
        val now = System.currentTimeMillis()
        val telemetry = GemmaStageTelemetryPolicy.resolve(
            gemmaRequested, gemmaInferenceStarted, gemma
        )
        stageEventDao.insertDiagnostic(
            CouponProcessingStageEvent(
                eventId = "$sessionId:$revision:$stageAttempt:GEMMA_LAYOUT_GATE",
                scopeKey = sessionId,
                sessionId = sessionId,
                layoutRevision = revision,
                stage = "GEMMA_LAYOUT_GATE",
                attempt = stageAttempt,
                engineIdentity = gemma.modelIdentity,
                outcome = telemetry.gateOutcome,
                inputArtifactIdentity = artifactIdentity,
                startedAt = now,
                completedAt = now,
                latencyMs = 0L,
                failureCode = telemetry.gateFailureCode
            )
        )
        stageEventDao.insertDiagnostic(
            CouponProcessingStageEvent(
                eventId = "$sessionId:$revision:$stageAttempt:GLOBAL_OCR_DIAGNOSTIC",
                scopeKey = sessionId,
                sessionId = sessionId,
                layoutRevision = revision,
                stage = "GLOBAL_OCR_DIAGNOSTIC",
                attempt = stageAttempt,
                engineIdentity = ocrAttempt?.engineIdentity ?: "OCR",
                outcome = ocrAttempt?.outcome?.name ?: "FAILED",
                inputArtifactIdentity = artifactIdentity,
                startedAt = ocrAttempt?.startedAt ?: now,
                completedAt = ocrAttempt?.completedAt ?: now,
                latencyMs = ocrAttempt?.latencyMs ?: 0L,
                failureCode = ocrAttempt?.failureCode ?: if (ocrAttempt == null) "OCR_NOT_INVOKED" else null
            )
        )
        stageEventDao.insertDiagnostic(
            CouponProcessingStageEvent(
                eventId = "$sessionId:$revision:$stageAttempt:GEMMA_LAYOUT_DIAGNOSTIC",
                scopeKey = sessionId,
                sessionId = sessionId,
                layoutRevision = revision,
                stage = "GEMMA_LAYOUT_DIAGNOSTIC",
                attempt = stageAttempt,
                engineIdentity = gemma.modelIdentity,
                outcome = telemetry.inferenceOutcome,
                inputArtifactIdentity = artifactIdentity,
                startedAt = now - gemma.latencyMs,
                completedAt = now,
                latencyMs = telemetry.inferenceLatencyMs,
                failureCode = telemetry.inferenceFailureCode
            )
        )
        Log.i(TAG, "GEMMA_DIAGNOSTIC stage=LAYOUT sessionId=$sessionId revision=$revision outcome=${gemma.outcome} latencyMs=${gemma.latencyMs}")
    }

    private suspend fun resumePersistedCandidates(
        session: com.example.coupontracker.data.local.CouponProcessingSession,
        persisted: List<CouponProcessingCandidate>
    ) {
        val liveLeasedCandidates = stageLeaseCoordinator.liveCandidateIds(
            session.sessionId,
            session.layoutRevision
        )
        verificationScheduler.enqueueChain(
            CandidateWorkerRecoveryPolicy.verificationCandidates(
                session.status,
                persisted,
                liveLeasedCandidates
            ),
            session.pipelineVersion
        )
    }

    private suspend fun persistCrop(
        sessionId: String,
        layoutRevision: Int,
        ownerId: String,
        candidateId: String,
        source: Bitmap,
        bounds: com.example.coupontracker.extraction.candidate.PixelBounds,
        lossless: Boolean
    ): PersistedCrop = withContext(Dispatchers.IO) {
        require(sessionId.matches(SAFE_ID) && candidateId.matches(SAFE_ID))
        val directory = CandidateCropArtifactPaths.revisionRoot(
            applicationContext.filesDir,
            sessionId,
            layoutRevision
        ).apply {
            check(exists() || mkdirs())
        }
        val target = CandidateCropArtifactPaths.ownerFile(
            applicationContext.filesDir,
            sessionId,
            layoutRevision,
            candidateId,
            ownerId,
            lossless
        )
        val temp = File(directory, ".${target.name}-${java.util.UUID.randomUUID()}.tmp")
        val crop = Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width, bounds.height)
        try {
            FileOutputStream(temp).use { output ->
                check(crop.compress(if (lossless) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 96, output)) {
                    "Candidate crop could not be persisted"
                }
                output.fd.sync()
            }
            if (!target.exists()) {
                check(temp.renameTo(target)) { "Candidate crop could not be finalized" }
            } else {
                check(target.isFile && target.length() > 0L) {
                    "Existing owned candidate crop is invalid"
                }
            }
        } finally {
            temp.delete()
            if (crop !== source && !crop.isRecycled) crop.recycle()
        }
        PersistedCrop(Uri.fromFile(target).toString(), bounds)
    }

    private fun deleteArtifacts(sessionId: String, layoutRevision: Int, uris: List<String>) {
        uris.forEach {
            CandidateCropArtifactPaths.deleteIfContained(
                applicationContext.filesDir,
                sessionId,
                layoutRevision,
                it
            )
        }
    }

    private data class PersistedCrop(
        val uri: String,
        val bounds: com.example.coupontracker.extraction.candidate.PixelBounds
    )

    companion object {
        private const val TAG = "LayoutResolutionWorker"
        const val KEY_SESSION_ID = "session_id"
        const val KEY_LAYOUT_REVISION = "layout_revision"
        private const val STAGE = "LAYOUT"
        private val SAFE_ID = Regex("[A-Za-z0-9._-]+")
    }
}

internal object CandidateCropArtifactPaths {
    private val SAFE_ID = Regex("[A-Za-z0-9._-]+")
    private val OWNER_FILE = Regex("[A-Za-z0-9._-]+-[A-Za-z0-9._-]+\\.(?:jpg|png)")

    fun revisionRoot(filesDir: File, sessionId: String, layoutRevision: Int): File {
        require(sessionId.matches(SAFE_ID) && layoutRevision >= 0)
        return File(filesDir, "candidate_crops/$sessionId/r$layoutRevision")
    }

    fun ownerFile(
        filesDir: File,
        sessionId: String,
        layoutRevision: Int,
        candidateId: String,
        ownerId: String,
        lossless: Boolean = false
    ): File {
        require(candidateId.matches(SAFE_ID))
        val safeOwner = ownerId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        require(safeOwner.isNotBlank())
        return File(
            revisionRoot(filesDir, sessionId, layoutRevision),
            "$candidateId-$safeOwner." + if (lossless) "png" else "jpg"
        )
    }

    fun resolveOwned(
        filesDir: File,
        expectedSessionId: String,
        expectedRevision: Int,
        uri: String
    ): File? = runCatching {
        if (!expectedSessionId.matches(SAFE_ID) || expectedRevision < 0) return@runCatching null
        val parsed = Uri.parse(uri)
        val file: File = (
            if (parsed.scheme == "file") parsed.path?.let(::File)?.canonicalFile else null
        ) ?: return@runCatching null
        val expectedRoot = revisionRoot(
            filesDir.canonicalFile,
            expectedSessionId,
            expectedRevision
        ).canonicalFile
        file.takeIf {
            it.parentFile?.canonicalFile == expectedRoot && it.name.matches(OWNER_FILE)
        }
    }.getOrNull()

    fun deleteIfContained(
        filesDir: File,
        expectedSessionId: String,
        expectedRevision: Int,
        uri: String
    ): Boolean = resolveOwned(filesDir, expectedSessionId, expectedRevision, uri)?.delete() == true
}

internal object LayoutSnapshotIntegrity {
    val COMPLETE_MARKERS = setOf("LAYOUT_PERSISTED", "LAYOUT_UNRESOLVED")

    fun isComplete(
        session: com.example.coupontracker.data.local.CouponProcessingSession,
        candidates: List<CouponProcessingCandidate>,
        boundaryEvidence: List<CouponCandidateBoundaryEvidence>,
        globalOcrSpans: List<CouponProcessingGlobalOcrSpan>,
        manifest: CouponProcessingLayoutSnapshot?,
        filesDir: File
    ): Boolean {
        if (manifest?.state != "COMPLETE" || manifest.layoutRevision != session.layoutRevision) return false
        if (manifest.candidateCount != candidates.size ||
            manifest.boundaryEvidenceCount != boundaryEvidence.size ||
            manifest.cropArtifactCount != candidates.count { it.cropArtifactUri != null } ||
            manifest.globalOcrSpanCount != globalOcrSpans.size ||
            globalOcrSpans.any { it.layoutRevision != session.layoutRevision }
        ) return false
        if (session.lastCompletedStage !in COMPLETE_MARKERS) return false
        if (candidates.size != session.detectedCandidateCount) return false
        val cropCandidates = candidates.filter { it.cropArtifactUri != null }
        if (cropCandidates.size != session.readyCandidateCount) return false
        if (candidates.count { it.status == CandidateStatus.PARTIAL_ONLY.name } !=
            session.partialCandidateCount
        ) return false
        if (candidates.count { it.status == CandidateStatus.REJECTED.name } !=
            session.rejectedCandidateCount
        ) return false
        if (candidates.count { it.status == CandidateStatus.REVIEW_REQUIRED.name } !=
            session.reviewCandidateCount
        ) return false
        val evidenceByCandidate = boundaryEvidence.groupBy { it.candidateId }
        if (boundaryEvidence.any { evidence ->
                candidates.none { it.candidateId == evidence.candidateId }
            }
        ) return false
        if (candidates.any { candidate ->
                candidate.boundaryValidated && evidenceByCandidate[candidate.candidateId]
                    .orEmpty().none { it.status == "ACCEPTED" }
            }
        ) return false
        if (cropCandidates.any {
                CandidateCropArtifactPaths.resolveOwned(
                    filesDir,
                    session.sessionId,
                    session.layoutRevision,
                    it.cropArtifactUri ?: return@any true
                )?.let { file -> file.isFile && file.length() > 0L } != true
            }
        ) return false
        return if (cropCandidates.isNotEmpty()) {
            session.lastCompletedStage == "LAYOUT_PERSISTED" && session.status == "EXTRACTING"
        } else {
            session.lastCompletedStage == "LAYOUT_UNRESOLVED" &&
                session.status == "REVIEW_REQUIRED"
        }
    }

}
