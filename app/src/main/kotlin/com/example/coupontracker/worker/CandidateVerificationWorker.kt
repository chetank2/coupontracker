package com.example.coupontracker.worker

import com.example.coupontracker.domain.processing.GalleryAutoSavePolicy
import android.content.Context
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponCandidateOcrSpan
import com.example.coupontracker.data.local.CouponCandidateOcrSpanDao
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponProcessingStageEvent
import com.example.coupontracker.data.local.CouponProcessingStageEventDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.data.processing.CandidateStageClaimOutcome
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageScope
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.data.processing.OwnedStageMutation
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.BundleValidationDecision
import com.example.coupontracker.domain.processing.CANDIDATE_BUNDLE_VALIDATION_VERSION
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.usecase.CommitProcessingCandidateUseCase
import com.example.coupontracker.extraction.candidate.CandidateAutoSavePolicy
import com.example.coupontracker.extraction.candidate.CandidateBundleValidationInput
import com.example.coupontracker.extraction.candidate.CandidateRepeatedSectionCounter
import com.example.coupontracker.extraction.candidate.CandidateVisualEvidenceMapper
import com.example.coupontracker.extraction.candidate.CandidateVisualVerification
import com.example.coupontracker.extraction.candidate.CandidateVisualDisposition
import com.example.coupontracker.extraction.candidate.OcrEvidenceId
import com.example.coupontracker.extraction.candidate.PixelBounds
import com.example.coupontracker.extraction.candidate.RegionProposalSource
import com.example.coupontracker.extraction.candidate.VisualDiagnostic
import com.example.coupontracker.extraction.candidate.VisualDiagnosticOutcome
import com.example.coupontracker.extraction.candidate.toDiagnostic
import com.example.coupontracker.ocr.OcrAttempt
import com.example.coupontracker.ocr.OcrAttemptCancellationException
import com.example.coupontracker.ocr.OcrAttemptException
import com.example.coupontracker.extraction.ownership.CouponOwnershipConfig
import com.example.coupontracker.util.RedeemCodeSanitizer
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.Date
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal fun CouponProcessingCandidate.hasReviewGridPeers(peers: List<CouponProcessingCandidate>): Boolean {
    if (this !in peers) return false
    val cells = peers.map { row ->
        if (row.sessionId != sessionId || row.layoutRevision != layoutRevision ||
            row.ownershipSource != RegionProposalSource.VISUAL_SURFACE.name ||
            row.regionType != CandidateRegionType.CARD.name || row.completeness != CandidateCompleteness.COMPLETE.name ||
            !row.boundaryValidated || row.ownershipAmbiguous || row.selectedCouponId != null ||
            row.cropArtifactUri == null || row.autoSaveEligible
        ) return false
        val left = row.pixelLeft ?: return false
        val top = row.pixelTop ?: return false
        val right = row.pixelRight ?: return false
        val bottom = row.pixelBottom ?: return false
        if (left < 0 || top < 0 || right <= left || bottom <= top) return false
        PixelBounds(left, top, right, bottom)
    }
    return cells.all { cell ->
        cells.none { it !== cell && it.intersection(cell) != null } &&
            cells.any { it !== cell && it.top < cell.bottom && it.bottom > cell.top } &&
            cells.any { it !== cell && it.left < cell.right && it.right > cell.left }
    }
}

private fun CouponProcessingCandidate.merchantCaptionBounds(
    cropLeft: Int,
    cropTop: Int,
    cropWidth: Int,
    cropHeight: Int
): PixelBounds? {
    val left = pixelLeft ?: return null
    val right = pixelRight ?: return null
    val top = pixelBottom ?: return null
    val bottom = runCatching {
        JSONObject(ownershipProofJson).optInt("merchantCaptionBottom", -1)
    }.getOrDefault(-1)
    if (left < cropLeft || right > cropLeft + cropWidth || right <= left ||
        top < cropTop || bottom <= top || bottom > cropTop + cropHeight
    ) return null
    return PixelBounds(left - cropLeft, top - cropTop, right - cropLeft, bottom - cropTop)
}

/**
 * Crop-only candidate extraction and commit orchestration. Exact fields come
 * from crop OCR; the injected transactional use case is the only Coupon writer.
 */
@HiltWorker
class CandidateVerificationWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val evidenceDao: CouponCandidateFieldEvidenceDao,
    private val candidateOcrSpanDao: CouponCandidateOcrSpanDao,
    private val boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao,
    private val cropExtractionService: CandidateCropExtractionService,
    private val sessionFinalizer: CandidateSessionFinalizer,
    private val commitCandidate: CommitProcessingCandidateUseCase,
    private val stageLeaseCoordinator: CandidateStageLeaseCoordinator,
    private val stageEventDao: CouponProcessingStageEventDao,
    private val verificationScheduler: CandidateVerificationWorkScheduler,
    private val fieldPreflight: CandidateFieldPreflight
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val candidateId = inputData.getString(KEY_CANDIDATE_ID) ?: return Result.failure()
        val cropUri = inputData.getString(KEY_CROP_ARTIFACT_URI) ?: return Result.failure()
        var candidate = candidateDao.get(sessionId, candidateId) ?: return Result.success()
        val session = sessionDao.getById(sessionId) ?: return Result.success()
        if (candidate.layoutRevision != session.layoutRevision) return Result.success()
        val rolloutMode = CandidatePipelineMode.valueOf(session.rolloutMode)
        val galleryAttempt = GalleryAutoSavePolicy.isGalleryAttempt(session)
        val requiresCorrection = rolloutMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY ||
            candidate.ownershipSource == "USER_CROP"
        if (requiresCorrection && candidate.status in setOf("VALIDATED", "REVIEW_REQUIRED")) {
            return Result.success()
        }
        when (
            CandidateVerificationExecutionPolicy.evaluate(
                sessionStatus = session.status,
                candidateStatus = candidate.status,
                persistedCropUri = candidate.cropArtifactUri,
                requestedCropUri = cropUri,
                sourceUri = session.sourceUri
            )
        ) {
            CandidateVerificationExecutionAction.NO_OP -> return Result.success()
            CandidateVerificationExecutionAction.FAIL_CROP_IDENTITY -> {
                sessionFinalizer.failCandidate(sessionId, candidateId, "CROP_IDENTITY_MISMATCH")
                return Result.success()
            }
            CandidateVerificationExecutionAction.PROCEED -> Unit
        }

        val scope = CandidateStageScope(sessionId, candidateId, candidate.layoutRevision, STAGE)
        val ownerId = id.toString()
        val claim = stageLeaseCoordinator.claim(scope, ownerId)
        when (claim.outcome) {
            CandidateStageClaimOutcome.ACQUIRED,
            CandidateStageClaimOutcome.RECOVERED_STALE_LEASE -> logWorkCorrelation(
                ownerId, sessionId, candidateId, candidate.layoutRevision, claim.attempt,
                claim.outcome, "CLAIM_ACCEPTED", "RUNNING"
            )
            CandidateStageClaimOutcome.BUSY_LIVE_LEASE -> {
                logWorkCorrelation(
                    ownerId, sessionId, candidateId, candidate.layoutRevision, claim.attempt,
                    claim.outcome, "CLAIM_DEFERRED", "RETRY"
                )
                return Result.retry()
            }
            CandidateStageClaimOutcome.TERMINAL -> {
                logWorkCorrelation(
                    ownerId, sessionId, candidateId, candidate.layoutRevision, claim.attempt,
                    claim.outcome, "ALREADY_SETTLED", "SUCCESS"
                )
                return Result.success()
            }
            CandidateStageClaimOutcome.ATTEMPTS_EXHAUSTED -> {
                val settlement = sessionFinalizer.settleAttemptsExhausted(sessionId, candidateId)
                logWorkCorrelation(
                    ownerId, sessionId, candidateId, candidate.layoutRevision, claim.attempt,
                    claim.outcome, settlement.name, "SUCCESS"
                )
                return Result.success()
            }
            CandidateStageClaimOutcome.INVALID_STATE -> {
                logWorkCorrelation(
                    ownerId, sessionId, candidateId, candidate.layoutRevision, claim.attempt,
                    claim.outcome, "INVALID_STATE", "SUCCESS"
                )
                return Result.success()
            }
        }
        verificationScheduler.scheduleCandidateAttemptDeadline(
            sessionId,
            candidateId,
            session.pipelineVersion,
            candidate.layoutRevision,
            requireNotNull(claim.attempt)
        )

        val prepared = runCatching {
            val bitmap = applicationContext.contentResolver.openInputStream(Uri.parse(cropUri)).use { input ->
                requireNotNull(input) { "Candidate crop is unavailable" }
                requireNotNull(BitmapFactory.decodeStream(input)) { "Candidate crop cannot be decoded" }
            }
            val cropWidth = bitmap.width
            val cropHeight = bitmap.height
            val cropLeft = requireNotNull(candidate.cropPixelLeft)
            val cropTop = requireNotNull(candidate.cropPixelTop)
            val cropSpanIdPrefix = OcrEvidenceId.candidateCropPrefix(
                sessionId = sessionId,
                candidateId = candidateId,
                layoutRevision = candidate.layoutRevision,
                cropLeft = cropLeft,
                cropTop = cropTop,
                cropRight = candidate.cropPixelRight ?: cropLeft + cropWidth,
                cropBottom = candidate.cropPixelBottom ?: cropTop + cropHeight
            )
            val captionBounds = candidate.merchantCaptionBounds(cropLeft, cropTop, cropWidth, cropHeight)
            val onAdmitted: suspend () -> Unit = {
                check(
                    stageLeaseCoordinator.renewOwned(
                        scope = scope,
                        ownerId = ownerId,
                        leaseDurationMs = CandidateStageDeadlinePolicy
                            .candidateInferenceBudgetMs()
                    )
                ) { "Candidate verification ownership expired before Gemma admission" }
                verificationScheduler.refreshCandidateInferenceDeadline(
                    sessionId,
                    candidateId,
                    session.pipelineVersion,
                    candidate.layoutRevision,
                    requireNotNull(claim.attempt)
                )
            }
            val analysis = try {
                if (candidate.ownershipSource == HybridCandidateAdapter.SOURCE) {
                    require(rolloutMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY || galleryAttempt)
                    val edge = boundaryEvidenceDao.getForCandidate(sessionId, candidateId).single {
                        it.layoutRevision == candidate.layoutRevision && it.status == "ACCEPTED"
                    }
                    val file = CandidateCropArtifactPaths.resolveOwned(
                        applicationContext.filesDir, sessionId, candidate.layoutRevision, cropUri
                    )
                    require(file != null && file.extension == "png" && file.name.startsWith("$candidateId-"))
                    val active = candidateDao.getForRevision(sessionId, candidate.layoutRevision)
                        .filter { it.supersededByCandidateId == null }
                    cropExtractionService.hybrid.analyze(
                        bitmap, candidate, session, edge, cropSpanIdPrefix, ownerId, onAdmitted,
                        singleCard = candidate.regionType == CandidateRegionType.CARD.name &&
                            active.singleOrNull() == candidate,
                        separatePeers = com.example.coupontracker.extraction.candidate.ReviewIdentityEvidence
                            .separated(candidate, active)
                    )
                } else {
                    cropExtractionService.analyze(
                        bitmap = bitmap,
                        baseDate = session.captureTimestamp?.let(::Date),
                        timestampSource = session.timestampSource,
                        timestampConfidence = session.timestampConfidence,
                        boundaryValidated = candidate.boundaryValidated,
                        ownershipAmbiguous = candidate.ownershipAmbiguous,
                        spanIdPrefix = cropSpanIdPrefix,
                        merchantCaptionBounds = captionBounds,
                        reviewContext = applicationContext.takeIf {
                            rolloutMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
                        },
                        reviewGrid = session.allowsReviewGrid(sessionDao) &&
                            candidate.hasReviewGridPeers(candidateDao.getForRevision(sessionId, candidate.layoutRevision)),
                        mixedReviewGrid = runCatching { JSONObject(candidate.ownershipProofJson).optBoolean("mixedReviewGrid") }.getOrDefault(false),
                        beforeVisualVerification = {
                            // The DAO renewal itself only checks the active owner. Never revive an expired lease.
                            check(stageLeaseCoordinator.stillOwns(scope, ownerId))
                            check(candidateDao.get(sessionId, candidateId) == candidate)
                            check(
                                stageLeaseCoordinator.renewOwned(
                                    scope, ownerId, CandidateStageDeadlinePolicy.gemmaPreflightBudgetMs()
                                )
                            )
                            verificationScheduler.refreshCandidatePreflightDeadline(
                                sessionId, candidateId, session.pipelineVersion, candidate.layoutRevision, claim.attempt
                            )
                            val refusal = fieldPreflight.prepare(
                                sessionId, candidate.layoutRevision, ownerId,
                                allowRecovery = claim.attempt == 1 && inputData.getBoolean(KEY_ALLOW_RECOVERY, false)
                            )
                            check(stageLeaseCoordinator.stillOwns(scope, ownerId))
                            check(candidateDao.get(sessionId, candidateId) == candidate)
                            refusal
                        },
                        onVisualInferenceAdmitted = onAdmitted
                    )
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            PreparedVerificationAnalysis(cropWidth, cropHeight, cropSpanIdPrefix, analysis)
        }.getOrElse { error ->
            val ocrAttempt = when (error) {
                is CandidateCropCancellationException -> error.ocrAttempt
                is CandidateCropAttemptException -> error.ocrAttempt
                is OcrAttemptCancellationException -> error.ocrAttempt
                is OcrAttemptException -> error.attempt
                else -> null
            }
            if (error is CancellationException) throw error
            val errorVisualDiagnostic = if (error is CandidateCropCancellationException) {
                VisualDiagnostic(VisualDiagnosticOutcome.CANCELLED, failureCode = "VLM_CANCELLED")
            } else {
                VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED, failureCode = "GEMMA_NOT_INVOKED")
            }
            val reason = "CANDIDATE_ANALYSIS_FAILED:${error.message?.take(200)}"
            val retry = CandidateWorkerFailurePolicy.afterFailure(requireNotNull(claim.attempt)) ==
                CandidateWorkerFailureAction.RETRY
            val completed = stageLeaseCoordinator.completeOwned(
                scope, ownerId, System.currentTimeMillis()
            ) {
                recordDiagnostics(sessionId, candidateId, candidate.layoutRevision,
                    requireNotNull(claim.attempt), candidate.cropArtifactUri, ocrAttempt,
                    errorVisualDiagnostic)
                if (!retry) sessionFinalizer.failCandidateWhileOwned(sessionId, candidateId, reason)
                OwnedStageMutation(
                    Unit,
                    if (retry) CandidateStageTerminalOutcome.RETRYABLE_FAILURE
                    else CandidateStageTerminalOutcome.FAILED_TERMINAL,
                    reason
                )
            }
            if (completed != null) {
                verificationScheduler.cancelCandidateAttemptDeadline(
                    sessionId, candidateId, session.pipelineVersion, candidate.layoutRevision
                )
                if (!retry) verificationScheduler.refreshVerificationSequence(
                    sessionId,
                    session.pipelineVersion,
                    candidate.layoutRevision,
                    candidateDao.getForRevision(sessionId, candidate.layoutRevision)
                )
            }
            logWorkCorrelation(
                ownerId,
                sessionId,
                candidateId,
                candidate.layoutRevision,
                claim.attempt,
                claim.outcome,
                if (retry) CandidateStageTerminalOutcome.RETRYABLE_FAILURE.persisted
                else CandidateStageTerminalOutcome.FAILED_TERMINAL.persisted,
                if (retry) "RETRY" else "SUCCESS"
            )
            return if (retry) Result.retry() else Result.success()
        }

        val preparedVisualDiagnostic = if (prepared.analysis is CandidateCropReadyAnalysis) {
            val diagnostic = prepared.analysis.visualVerification?.toDiagnostic()
                ?: VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED)
            if (prepared.analysis.customVision) diagnostic.copy(modelIdentity = "LITERT_VISION") else diagnostic
        } else {
            VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED)
        }
        var completedOutcome: CandidateStageTerminalOutcome? = null
        val workResult = stageLeaseCoordinator.completeOwned(
            scope,
            ownerId,
            System.currentTimeMillis()
        ) stage@{
            recordDiagnostics(
                sessionId,
                candidateId,
                candidate.layoutRevision,
                requireNotNull(claim.attempt),
                candidate.cropArtifactUri,
                prepared.analysis.ocrAttempt,
                preparedVisualDiagnostic
            )
            var retrying = false
            val result = runCatching {
            val cropWidth = prepared.cropWidth
            val cropHeight = prepared.cropHeight
            val analysis = prepared.analysis
            val cropSpans = analysis.spans
            val cropOcr = analysis.cropOcr
            val repeatedSectionCount = CandidateRepeatedSectionCounter.count(
                spans = cropSpans,
                cropWidth = cropWidth,
                cropHeight = cropHeight
            )
            require(cropOcr.isNotBlank()) { "Candidate crop OCR is empty" }
            require(cropSpans.isNotEmpty()) { "Candidate crop OCR bounds are unavailable" }
            if (analysis is CandidateCropReviewAnalysis) {
                val now = System.currentTimeMillis()
                val reason = analysis.boundaryDecision.reason
                replaceCurrentExtractionEvidence(
                    sessionId,
                    candidateId,
                    candidate,
                    analysis.currentSpanRefs(prepared.cropSpanIdPrefix),
                    listOf(
                        cropExtractionService.buildRawCropEvidence(
                            sessionId = sessionId,
                            candidateId = candidateId,
                            cropOcr = cropOcr,
                            spans = cropSpans,
                            cropWidth = cropWidth,
                            cropHeight = cropHeight,
                            now = now,
                            diagnosticReason = reason
                        )
                    )
                )
                candidateDao.update(
                    candidate.copy(
                        status = "REVIEW_REQUIRED",
                        cropOcrText = cropOcr,
                        repeatedSectionCount = analysis.boundaryDecision.bundleCount,
                        autoSaveEligible = false,
                        rejectionReason = reason,
                        bundleValidationDecision = BundleValidationDecision.REVIEW.name,
                        bundleValidationReason = reason,
                        bundleValidationVersion = CANDIDATE_BUNDLE_VALIDATION_VERSION,
                        updatedAt = now
                    )
                )
                sessionFinalizer.requireReview(sessionId)
                return@runCatching Result.success()
            }
            analysis as CandidateCropReadyAnalysis

            val info = analysis.info
            val noCodeGrounded = analysis.noCodeGrounded
            val code = analysis.code
            val codeSupported = analysis.codeSupported
            val visualState = when (val verification = analysis.visualVerification) {
                is CandidateVisualVerification.Verified -> verification.state
                is CandidateVisualVerification.ReviewRequired -> verification.state
                null -> null
            }
            val fieldOwnership = analysis.recheckOwnership(
                prepared.cropSpanIdPrefix, cropWidth, cropHeight,
                candidate.ownershipSource == HybridCandidateAdapter.SOURCE && candidate.boundaryValidated &&
                    !candidate.ownershipAmbiguous && candidate.layoutRevision == 0 && session.layoutRevision == 0 &&
                    session.sourceType == com.example.coupontracker.domain.processing.SourceType.GALLERY.name &&
                    rolloutMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY && !galleryAttempt
            )
            val cropOwnedCode = codeSupported && fieldOwnership.codeOwned
            val codeState = when {
                cropOwnedCode -> Coupon.CodeState.PRESENT
                analysis.visualVerification is CandidateVisualVerification.Verified &&
                    visualState?.codeState == Coupon.CodeState.NO_CODE_NEEDED &&
                    visualState.codeVisible ->
                    Coupon.CodeState.NO_CODE_NEEDED
                visualState?.codeState == Coupon.CodeState.NOT_VISIBLE -> Coupon.CodeState.NOT_VISIBLE
                else -> Coupon.CodeState.UNKNOWN
            }
            val cropOwnedExpiry = analysis.expirySupported && fieldOwnership.expiryOwned
            val expiryState = when {
                cropOwnedExpiry -> Coupon.ExpiryState.PRESENT
                analysis.visualVerification is CandidateVisualVerification.Verified &&
                    visualState?.expiryState == Coupon.ExpiryState.NOT_VISIBLE &&
                    !visualState.expiryVisible -> Coupon.ExpiryState.NOT_VISIBLE
                else -> Coupon.ExpiryState.UNKNOWN
            }
            val storeSupported = analysis.storeSupported
            val offerText = analysis.offerText
            val offerSupported = analysis.offerSupported
            val relativeExpiry = analysis.relativeExpiry
            val expirySupported = cropOwnedExpiry
            val now = System.currentTimeMillis()
            val fieldEvidence = cropExtractionService.buildEvidence(
                sessionId = sessionId,
                candidateId = candidateId,
                cropOcr = cropOcr,
                store = info.storeName.takeIf { storeSupported },
                offer = offerText.takeIf { offerSupported },
                code = code.takeIf { cropOwnedCode },
                codeState = when {
                    cropOwnedCode -> Coupon.CodeState.PRESENT
                    noCodeGrounded -> Coupon.CodeState.NO_CODE_NEEDED
                    else -> Coupon.CodeState.UNKNOWN
                },
                expiry = info.expiryDate?.time?.toString().takeIf { expirySupported },
                timestampSource = session.timestampSource,
                timestampConfidence = session.timestampConfidence,
                spans = cropSpans,
                cropWidth = cropWidth,
                cropHeight = cropHeight,
                now = now,
                fieldProposals = analysis.fieldProposals,
                ocrSpanIdPrefix = analysis.ocrSpanIdPrefix,
                acceptedSpanIdsByField = analysis.acceptedSpanIdsByField,
                ocrSpanIds = analysis.ocrSpanIds,
                expiryReviewReason = analysis.expiryReviewReason,
                reviewReadings = analysis.reviewReadings
            )
            val visualEvidence = analysis.visualVerification?.let {
                CandidateVisualEvidenceMapper.toEvidence(
                    sessionId = sessionId,
                    candidateId = candidateId,
                    verification = it,
                    now = now
                )
            }.orEmpty()

            val visualReview = analysis.visualVerification as? CandidateVisualVerification.ReviewRequired
            val hasVisualContradiction = visualReview?.state
                ?.contradictionReasons
                ?.isNotEmpty() == true
            if (visualReview != null && (analysis.visualStateRequired || hasVisualContradiction)) {
                val settlement = CandidateVisualFailureSettlementPolicy.evaluate(
                    disposition = visualReview.disposition,
                    durableAttempt = requireNotNull(claim.attempt),
                    reason = visualReview.reason
                )
                if (settlement.action == CandidateVisualFailureSettlementAction.REVIEW) {
                    replaceCurrentExtractionEvidence(
                        sessionId, candidateId, candidate,
                        analysis.currentSpanRefs(prepared.cropSpanIdPrefix),
                        fieldEvidence + visualEvidence
                    )
                }
                candidateDao.update(
                    candidate.copy(
                        status = settlement.candidateStatus,
                        cropOcrText = cropOcr,
                        autoSaveEligible = false,
                        rejectionReason = settlement.reason,
                        bundleValidationDecision = settlement.bundleDecision,
                        bundleValidationReason = settlement.reason,
                        bundleValidationVersion = CANDIDATE_BUNDLE_VALIDATION_VERSION,
                        updatedAt = now
                    )
                )
                return@runCatching when (settlement.action) {
                    CandidateVisualFailureSettlementAction.RETRY -> {
                        retrying = true
                        Result.retry()
                    }
                    CandidateVisualFailureSettlementAction.REVIEW -> {
                        sessionFinalizer.requireReview(sessionId)
                        Result.success()
                    }
                }
            }

            val peers = candidateDao.getForRevision(sessionId, session.layoutRevision)
            val completePeerCount = peers.count {
                it.completeness == CandidateCompleteness.COMPLETE.name &&
                    it.regionType in setOf(CandidateRegionType.CARD.name, CandidateRegionType.MODAL.name) &&
                    it.boundaryValidated &&
                    !it.ownershipAmbiguous
            }
            val validationMode = if (
                rolloutMode == CandidatePipelineMode.SHADOW || requiresCorrection
            ) {
                if (completePeerCount == 1) {
                    CandidatePipelineMode.AUTHORITATIVE_SINGLE
                } else {
                    CandidatePipelineMode.AUTHORITATIVE_MULTI
                }
            } else {
                rolloutMode
            }
            val validation = CandidateBundleValidationInput(
                mode = validationMode,
                regionType = CandidateRegionType.valueOf(candidate.regionType),
                completeness = CandidateCompleteness.valueOf(candidate.completeness),
                boundaryValidated = candidate.boundaryValidated,
                ownershipAmbiguous = candidate.ownershipAmbiguous,
                ownershipConfidence = candidate.ownershipConfidence,
                configuredOwnershipThreshold =
                    CouponOwnershipConfig.MIN_PROOF_CONFIDENCE.toDouble(),
                repeatedSectionCount = repeatedSectionCount,
                spatiallyConsistent =
                    repeatedSectionCount <= 1 &&
                    cropExtractionService.labeledCodeCandidates(cropOcr).size <= 1 &&
                        cropExtractionService.expirySignalCount(cropOcr) <= 1 &&
                        fieldOwnership.primaryFieldsOwned &&
                        fieldOwnership.codeOwned && fieldOwnership.expiryOwned,
                fieldOwnershipConflictReason = analysis.fieldConflictReasons.firstOrNull()
                    ?: fieldOwnership.reason,
                storeSupportedByCrop = storeSupported,
                offerSupportedByCrop = offerSupported,
                codeState = codeState,
                codeHasSingleCropOwnedOcrEvidence = cropOwnedCode,
                noCodeStateGroundedInCrop = noCodeGrounded ||
                    (
                        analysis.visualVerification is CandidateVisualVerification.Verified &&
                            visualState?.codeState == Coupon.CodeState.NO_CODE_NEEDED &&
                            visualState.codeVisible
                        ),
                expiryState = expiryState,
                expiryGroundedInCrop = expirySupported ||
                    expiryState == Coupon.ExpiryState.NOT_VISIBLE,
                relativeExpiry = relativeExpiry,
                timestampConfidence = session.timestampConfidence,
                repositoryWouldDowngradeAcceptedField = cropOwnedCode &&
                    RedeemCodeSanitizer.sanitizePreserve(code) == null,
                completePeerCandidateCount = completePeerCount,
                visualStateRequired = analysis.visualStateRequired,
                visualStateVerified = analysis.visualVerification is CandidateVisualVerification.Verified,
                visualStateContradiction = hasVisualContradiction
            )
            val reviewOnly = requiresCorrection || analysis.customVision || galleryAttempt && !(
                GalleryAutoSavePolicy.enabled && GalleryAutoSavePolicy.inScope(session) &&
                    candidate.ownershipSource == HybridCandidateAdapter.SOURCE &&
                    GalleryAutoSavePolicy.eligible(validation, peers.size == 1, analysis.completeMeasuredFields) &&
                    commitCandidate.galleryCanInsert(session, info.storeName, offerText, code)
                )
            val decision = if (reviewOnly) {
                CandidateAutoSavePolicy.evaluateReview(
                    validation,
                    codeAbsenceGroundedInCrop = code == null && !noCodeGrounded &&
                        visualState?.codeVisible == false && "CODE" in visualState.verifiedFields
                )
            } else {
                CandidateAutoSavePolicy.evaluate(validation)
            }
            val retainsCurrentEvidence = reviewOnly ||
                session.rolloutMode == CandidatePipelineMode.SHADOW.name ||
                decision.eligible
            if (retainsCurrentEvidence) {
                replaceCurrentExtractionEvidence(
                    sessionId, candidateId, candidate,
                    analysis.currentSpanRefs(prepared.cropSpanIdPrefix),
                    fieldEvidence + visualEvidence
                )
            }
            val persistedStatus = when {
                reviewOnly && decision.eligible -> "VALIDATED"
                reviewOnly -> "REVIEW_REQUIRED"
                decision.eligible -> "VALIDATED"
                else -> "FAILED"
            }
            candidateDao.update(
                candidate.copy(
                    status = persistedStatus,
                    cropOcrText = cropOcr,
                    repeatedSectionCount = repeatedSectionCount,
                    autoSaveEligible = decision.eligible && !reviewOnly,
                    rejectionReason = if (reviewOnly && decision.eligible) {
                        "AWAITING_USER_CONFIRMATION"
                    } else {
                        decision.rejectionReason
                    },
                    bundleValidationDecision = if (reviewOnly) {
                        if (decision.eligible) {
                            BundleValidationDecision.ACCEPT.name
                        } else {
                            BundleValidationDecision.REVIEW.name
                        }
                    } else if (decision.eligible) {
                        BundleValidationDecision.ACCEPT.name
                    } else {
                        BundleValidationDecision.REJECT.name
                    },
                    bundleValidationReason = decision.rejectionReason,
                    bundleValidationVersion = CANDIDATE_BUNDLE_VALIDATION_VERSION,
                    updatedAt = now
                )
            )

            if (reviewOnly) {
                sessionFinalizer.requireReview(sessionId)
                return@runCatching Result.success()
            }
            if (session.rolloutMode == CandidatePipelineMode.SHADOW.name) {
                sessionFinalizer.completeShadowSession(sessionId)
                return@runCatching Result.success()
            }
            if (!decision.eligible) {
                sessionFinalizer.failCandidate(
                    sessionId,
                    candidateId,
                    requireNotNull(decision.rejectionReason)
                )
                return@runCatching Result.success()
            }
            val coupon = Coupon(
                storeName = info.storeName,
                description = offerText,
                expiryDate = info.expiryDate.takeIf { expirySupported },
                redeemCode = code.takeIf { cropOwnedCode },
                imageUri = cropUri,
                category = info.category,
                status = info.status ?: Coupon.Status.ACTIVE,
                minimumPurchase = info.minimumPurchase,
                maximumDiscount = info.maximumDiscount,
                paymentMethod = info.paymentMethod,
                usageLimit = info.usageLimit,
                platformType = info.platformType,
                rating = info.rating,
                needsAttention = false,
                storeNameSource = "CANDIDATE_CROP_OCR",
                storeNameEvidence = listOf("candidate:$candidateId"),
                rawOcrText = cropOcr,
                ocrConfidence = candidate.ownershipConfidence.toFloat(),
                extractionSource = Coupon.ExtractionSource.OCR_FAST,
                extractionStage = "owned_ocr_candidate_field_extraction",
                extractionRunPath = "owned_ocr_candidate_v1",
                extractionTimestamp = Date(now),
                fieldTrustJson = FieldTrustSnapshot.ownedCropOcr(
                    storePresent = storeSupported,
                    descriptionPresent = offerSupported,
                    codePresent = cropOwnedCode,
                    expiryPresent = expirySupported && info.expiryDate != null
                ),
                codeState = codeState,
                expiryState = expiryState,
                layoutState = if (candidate.regionType == CandidateRegionType.MODAL.name) {
                    Coupon.LayoutState.MODAL_FOREGROUND
                } else {
                    Coupon.LayoutState.COMPLETE
                },
                debugVisionEvidence =
                    """{"candidateId":"$candidateId","sessionId":"$sessionId","cropOnly":true}"""
            )
            commitCandidate(
                sessionId = sessionId,
                candidateId = candidateId,
                coupon = coupon,
                validation = validation
            )
            Result.success()
        }.getOrElse { error ->
            if (error is CancellationException) {
                throw error
            }
            if (sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")) {
                return@getOrElse Result.success()
            }
            val reason = "CANDIDATE_EXTRACTION_FAILED:${error.message?.take(200)}"
            when (CandidateWorkerFailurePolicy.afterFailure(requireNotNull(claim.attempt))) {
                CandidateWorkerFailureAction.RETRY -> {
                    candidateDao.get(sessionId, candidateId)?.let { latest ->
                        candidateDao.update(latest.copy(rejectionReason = reason))
                    }
                    releaseExtractionClaim(sessionId, candidateId)
                    retrying = true
                    Result.retry()
                }
                CandidateWorkerFailureAction.FAIL -> {
                    sessionFinalizer.failCandidate(sessionId, candidateId, reason)
                    Result.success()
                }
            }
            }
            val latestCandidate = candidateDao.get(sessionId, candidateId)
            val terminalOutcome = when {
                retrying -> CandidateStageTerminalOutcome.RETRYABLE_FAILURE
                latestCandidate?.status == "FAILED" -> CandidateStageTerminalOutcome.FAILED_TERMINAL
                latestCandidate?.status == "REVIEW_REQUIRED" -> CandidateStageTerminalOutcome.REVIEWED
                latestCandidate?.status == "REJECTED" -> CandidateStageTerminalOutcome.REJECTED
                else -> CandidateStageTerminalOutcome.SUCCEEDED
            }
            completedOutcome = terminalOutcome
            if (!retrying) sessionFinalizer.reconcileCandidateWhileOwned(sessionId, candidateId)
            OwnedStageMutation(
                result,
                terminalOutcome,
                if (retrying) {
                    latestCandidate?.rejectionReason ?: "CANDIDATE_RETRY_PENDING"
                } else {
                    null
                }
            )
        }
        if (workResult == null) {
            logWorkCorrelation(
                ownerId, sessionId, candidateId, candidate.layoutRevision, claim.attempt,
                claim.outcome, "OWNERSHIP_LOST", "SUCCESS"
            )
            return Result.success()
        }
        verificationScheduler.cancelCandidateAttemptDeadline(
            sessionId, candidateId, session.pipelineVersion, candidate.layoutRevision
        )
        val retrying = completedOutcome == CandidateStageTerminalOutcome.RETRYABLE_FAILURE
        if (!retrying) verificationScheduler.refreshVerificationSequence(
            sessionId,
            session.pipelineVersion,
            candidate.layoutRevision,
            candidateDao.getForRevision(sessionId, candidate.layoutRevision)
        )
        logWorkCorrelation(
            ownerId,
            sessionId,
            candidateId,
            candidate.layoutRevision,
            claim.attempt,
            claim.outcome,
            completedOutcome?.persisted ?: "UNKNOWN",
            if (retrying) "RETRY" else "SUCCESS"
        )
        return workResult
    }

    private fun logWorkCorrelation(
        workId: String,
        sessionId: String,
        candidateId: String,
        revision: Int,
        durableAttempt: Int?,
        claim: CandidateStageClaimOutcome,
        outcome: String,
        result: String
    ) {
        Log.i(
            TAG,
            CandidateWorkCorrelationLog.format(
                workId = workId,
                sessionId = sessionId,
                candidateId = candidateId,
                revision = revision,
                durableAttempt = durableAttempt,
                claim = claim.name,
                outcome = outcome,
                result = result
            )
        )
    }

    private suspend fun releaseExtractionClaim(sessionId: String, candidateId: String) {
        candidateDao.transitionStatuses(
            sessionId = sessionId,
            candidateIds = listOf(candidateId),
            allowedStatuses = listOf("EXTRACTING"),
            newStatus = "SELECTED",
            updatedAt = System.currentTimeMillis()
        )
    }

    private suspend fun replaceCurrentExtractionEvidence(
        sessionId: String,
        candidateId: String,
        candidate: com.example.coupontracker.data.local.CouponProcessingCandidate,
        spanRefs: List<com.example.coupontracker.extraction.candidate.CandidateOcrSpanRef>,
        fieldEvidence: List<com.example.coupontracker.data.local.CouponCandidateFieldEvidence>
    ) {
        val cropOriginLeft = requireNotNull(candidate.cropPixelLeft) {
            "Candidate crop source bounds are missing"
        }
        val cropOriginTop = requireNotNull(candidate.cropPixelTop) {
            "Candidate crop source bounds are missing"
        }
        val currentSpans = spanRefs.map { span ->
            CouponCandidateOcrSpan(
                spanId = span.id,
                sessionId = sessionId,
                candidateId = candidateId,
                text = span.text,
                cropLeft = span.left,
                cropTop = span.top,
                cropRight = span.right,
                cropBottom = span.bottom,
                sourceLeft = cropOriginLeft + span.left,
                sourceTop = cropOriginTop + span.top,
                sourceRight = cropOriginLeft + span.right,
                sourceBottom = cropOriginTop + span.bottom,
                confidence = span.confidence
            )
        }
        candidateOcrSpanDao.deleteForCandidate(sessionId, candidateId)
        if (currentSpans.isNotEmpty()) candidateOcrSpanDao.insertAll(currentSpans)
        evidenceDao.deleteForCandidateAndSources(
            sessionId,
            candidateId,
            listOf("OCR", CandidateVisualEvidenceMapper.SOURCE)
        )
        if (fieldEvidence.isNotEmpty()) evidenceDao.insertAll(fieldEvidence)
    }

    private fun CandidateCropAnalysis.currentSpanRefs(
        fallbackPrefix: String
    ): List<com.example.coupontracker.extraction.candidate.CandidateOcrSpanRef> =
        spanRefs.takeIf { it.size == spans.size }
            ?: com.example.coupontracker.extraction.candidate.CandidateOcrSpanRefFactory.create(
                fallbackPrefix,
                "primary",
                spans
            )

    private data class PreparedVerificationAnalysis(
        val cropWidth: Int,
        val cropHeight: Int,
        val cropSpanIdPrefix: String,
        val analysis: CandidateCropAnalysis
    )

    private suspend fun recordDiagnostics(
        sessionId: String,
        candidateId: String,
        revision: Int,
        stageAttempt: Int,
        artifactIdentity: String?,
        ocrAttempt: OcrAttempt?,
        gemma: VisualDiagnostic
    ) {
        val now = System.currentTimeMillis()
        stageEventDao.insertDiagnostic(
            CouponProcessingStageEvent(
                eventId = "$sessionId:$candidateId:$revision:$stageAttempt:CROP_OCR_DIAGNOSTIC",
                scopeKey = "$sessionId:$candidateId",
                sessionId = sessionId,
                candidateId = candidateId,
                layoutRevision = revision,
                stage = "CROP_OCR_DIAGNOSTIC",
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
                eventId = "$sessionId:$candidateId:$revision:$stageAttempt:GEMMA_FIELD_DIAGNOSTIC",
                scopeKey = "$sessionId:$candidateId",
                sessionId = sessionId,
                candidateId = candidateId,
                layoutRevision = revision,
                stage = "GEMMA_FIELD_DIAGNOSTIC",
                attempt = stageAttempt,
                engineIdentity = gemma.modelIdentity,
                outcome = gemma.outcome.name,
                inputArtifactIdentity = artifactIdentity,
                startedAt = now - gemma.latencyMs,
                completedAt = now,
                latencyMs = gemma.latencyMs,
                failureCode = gemma.failureCode
            )
        )
        Log.i(
            TAG,
            "GEMMA_DIAGNOSTIC stage=FIELD session=$sessionId candidate=$candidateId " +
                "outcome=${gemma.outcome} failureCode=${gemma.failureCode ?: "NONE"} " +
                "latencyMs=${gemma.latencyMs}"
        )
    }

    companion object {
        private const val TAG = "CandidateVerification"
        const val KEY_SESSION_ID = "session_id"
        const val KEY_CANDIDATE_ID = "candidate_id"
        const val KEY_CROP_ARTIFACT_URI = "crop_artifact_uri"
        const val KEY_ALLOW_RECOVERY = "allow_field_recovery"
        private const val STAGE = "CANDIDATE_VERIFICATION"
        private val TERMINAL_CANDIDATE_STATUSES = setOf(
            "AUTO_SAVED",
            "COMMITTED",
            "REVIEW_REQUIRED",
            "PARTIAL_ONLY",
            "REJECTED",
            "FAILED"
        )
        const val KEY_COUPON_ID = "coupon_id"
    }
}
