package com.example.coupontracker.worker

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponCandidateOcrSpan
import com.example.coupontracker.data.local.CouponCandidateOcrSpanDao
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.BundleValidationDecision
import com.example.coupontracker.domain.processing.CANDIDATE_BUNDLE_VALIDATION_VERSION
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.usecase.CommitProcessingCandidateUseCase
import com.example.coupontracker.extraction.candidate.CandidateAutoSavePolicy
import com.example.coupontracker.extraction.candidate.CandidateBundleValidationInput
import com.example.coupontracker.extraction.candidate.CandidateFieldOwnershipPolicy
import com.example.coupontracker.extraction.candidate.CandidateRepeatedSectionCounter
import com.example.coupontracker.extraction.candidate.CandidateVisualEvidenceMapper
import com.example.coupontracker.extraction.candidate.CandidateVisualVerification
import com.example.coupontracker.extraction.ownership.CouponOwnershipConfig
import com.example.coupontracker.extraction.ownership.RedeemCodeOwnershipGate
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.Date
import kotlinx.coroutines.CancellationException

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
    private val cropExtractionService: CandidateCropExtractionService,
    private val sessionFinalizer: CandidateSessionFinalizer,
    private val commitCandidate: CommitProcessingCandidateUseCase
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        val candidateId = inputData.getString(KEY_CANDIDATE_ID) ?: return Result.failure()
        val cropUri = inputData.getString(KEY_CROP_ARTIFACT_URI) ?: return Result.failure()
        var candidate = candidateDao.get(sessionId, candidateId) ?: return Result.success()
        val session = sessionDao.getById(sessionId) ?: return Result.success()
        val rolloutMode = CandidatePipelineMode.valueOf(session.rolloutMode)
        val reviewOnly = rolloutMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
        if (reviewOnly && candidate.status in setOf("VALIDATED", "REVIEW_REQUIRED")) {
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

        val claimTime = System.currentTimeMillis()
        if (
            candidateDao.claimExtraction(
                sessionId = sessionId,
                candidateId = candidateId,
                now = claimTime,
                staleBefore = CandidateStageLeasePolicy.staleBefore(claimTime)
            ) != 1
        ) {
            val latest = candidateDao.get(sessionId, candidateId) ?: return Result.success()
            if (latest.status in TERMINAL_CANDIDATE_STATUSES) return Result.success()
            return Result.retry()
        }
        candidate = candidateDao.get(sessionId, candidateId) ?: return Result.success()

        return runCatching {
            val bitmap = applicationContext.contentResolver.openInputStream(Uri.parse(cropUri)).use { input ->
                requireNotNull(input) { "Candidate crop is unavailable" }
                requireNotNull(BitmapFactory.decodeStream(input)) { "Candidate crop cannot be decoded" }
            }
            val cropWidth = bitmap.width
            val cropHeight = bitmap.height
            val analysis = try {
                cropExtractionService.analyze(
                    bitmap = bitmap,
                    baseDate = session.captureTimestamp?.let(::Date),
                    boundaryValidated = candidate.boundaryValidated,
                    ownershipAmbiguous = candidate.ownershipAmbiguous
                )
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            if (sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")) {
                return@runCatching Result.success()
            }
            val cropSpans = analysis.spans
            val cropOcr = analysis.cropOcr
            val repeatedSectionCount = CandidateRepeatedSectionCounter.count(
                spans = cropSpans,
                cropWidth = cropWidth,
                cropHeight = cropHeight
            )
            require(cropOcr.isNotBlank()) { "Candidate crop OCR is empty" }
            require(cropSpans.isNotEmpty()) { "Candidate crop OCR bounds are unavailable" }
            val cropOriginLeft = requireNotNull(candidate.cropPixelLeft) {
                "Candidate crop source bounds are missing"
            }
            val cropOriginTop = requireNotNull(candidate.cropPixelTop) {
                "Candidate crop source bounds are missing"
            }
            if (candidateOcrSpanDao.getForCandidate(sessionId, candidateId).isEmpty()) {
                candidateOcrSpanDao.insertAll(
                    cropSpans.mapIndexed { index, span ->
                        CouponCandidateOcrSpan(
                            spanId = "$sessionId-$candidateId-crop-$index",
                            sessionId = sessionId,
                            candidateId = candidateId,
                            text = span.text,
                            cropLeft = span.boundingBox.left,
                            cropTop = span.boundingBox.top,
                            cropRight = span.boundingBox.right,
                            cropBottom = span.boundingBox.bottom,
                            sourceLeft = cropOriginLeft + span.boundingBox.left,
                            sourceTop = cropOriginTop + span.boundingBox.top,
                            sourceRight = cropOriginLeft + span.boundingBox.right,
                            sourceBottom = cropOriginTop + span.boundingBox.bottom,
                            confidence = span.confidence.toDouble()
                        )
                    }
                )
            }

            val info = analysis.info
            val noCodeGrounded = analysis.noCodeGrounded
            val code = analysis.code
            val codeSupported = analysis.codeSupported
            val visualState = when (val verification = analysis.visualVerification) {
                is CandidateVisualVerification.Verified -> verification.state
                is CandidateVisualVerification.ReviewRequired -> verification.state
                null -> null
            }
            val fieldOwnership = CandidateFieldOwnershipPolicy.evaluate(
                spans = cropSpans,
                anchorValues = listOfNotNull(
                    info.storeName.takeIf { it.isNotBlank() },
                    analysis.offerText.takeIf { it.isNotBlank() }
                ),
                code = analysis.code.takeIf { analysis.codeSupported },
                expiryPresent = analysis.expirySupported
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
                visualState?.expiryState == Coupon.ExpiryState.NOT_VISIBLE &&
                    visualState.expiryVisible.not() -> Coupon.ExpiryState.NOT_VISIBLE
                else -> Coupon.ExpiryState.UNKNOWN
            }
            val storeSupported = analysis.storeSupported
            val offerText = analysis.offerText
            val offerSupported = analysis.offerSupported
            val relativeExpiry = analysis.relativeExpiry
            val expirySupported = cropOwnedExpiry || expiryState == Coupon.ExpiryState.NOT_VISIBLE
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
                fieldProposals = analysis.fieldProposals
            )
            val existingEvidence = evidenceDao.getForCandidate(sessionId, candidateId)
            if (existingEvidence.none { it.source == "OCR" }) {
                evidenceDao.insertAll(fieldEvidence)
            }
            if (analysis.visualVerification != null &&
                existingEvidence.none { it.source == CandidateVisualEvidenceMapper.SOURCE }
            ) {
                evidenceDao.insertAll(
                    CandidateVisualEvidenceMapper.toEvidence(
                        sessionId = sessionId,
                        candidateId = candidateId,
                        verification = analysis.visualVerification,
                        now = now
                    )
                )
            }

            val visualReview = analysis.visualVerification as? CandidateVisualVerification.ReviewRequired
            val hasVisualContradiction = visualReview?.state
                ?.contradictionReasons
                ?.isNotEmpty() == true
            if (visualReview != null && (analysis.visualStateRequired || hasVisualContradiction)) {
                if (reviewOnly) {
                    candidateDao.update(
                        candidate.copy(
                            status = "REVIEW_REQUIRED",
                            cropOcrText = cropOcr,
                            autoSaveEligible = false,
                            rejectionReason = visualReview.reason,
                            bundleValidationDecision = BundleValidationDecision.REVIEW.name,
                            bundleValidationReason = visualReview.reason,
                            bundleValidationVersion = CANDIDATE_BUNDLE_VALIDATION_VERSION,
                            updatedAt = now
                        )
                    )
                    sessionFinalizer.requireReview(sessionId)
                    return@runCatching Result.success()
                }
                candidateDao.update(candidate.copy(cropOcrText = cropOcr, updatedAt = now))
                return@runCatching when (
                    CandidateWorkerFailurePolicy.afterVisualFailure(
                        visualReview.reason,
                        runAttemptCount
                    )
                ) {
                    CandidateWorkerFailureAction.RETRY -> {
                        releaseExtractionClaim(sessionId, candidateId)
                        Result.retry()
                    }
                    CandidateWorkerFailureAction.FAIL -> {
                        sessionFinalizer.failCandidate(sessionId, candidateId, visualReview.reason)
                        Result.success()
                    }
                }
            }

            val description = offerText.ifBlank { "Coupon offer" }
            val coupon = Coupon(
                storeName = info.storeName.ifBlank { Coupon.Defaults.UNKNOWN_STORE },
                description = description,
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
                    storePresent = info.storeName.isNotBlank() &&
                        info.storeName != Coupon.Defaults.UNKNOWN_STORE,
                    descriptionPresent = description.isNotBlank(),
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
            val sanitized = RedeemCodeOwnershipGate().sanitizeForPersistence(coupon)
            val peers = candidateDao.getForSession(sessionId)
            val completePeerCount = peers.count {
                it.completeness == CandidateCompleteness.COMPLETE.name &&
                    it.regionType in setOf(CandidateRegionType.CARD.name, CandidateRegionType.MODAL.name) &&
                    it.boundaryValidated &&
                    !it.ownershipAmbiguous
            }
            val validationMode = if (
                rolloutMode == CandidatePipelineMode.SHADOW || reviewOnly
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
                expiryGroundedInCrop = expirySupported,
                relativeExpiry = relativeExpiry,
                timestampConfidence = session.timestampConfidence,
                repositoryWouldDowngradeAcceptedField =
                    sanitized.redeemCode != coupon.redeemCode ||
                        sanitized.codeState != coupon.codeState,
                completePeerCandidateCount = completePeerCount,
                visualStateRequired = analysis.visualStateRequired,
                visualStateVerified = analysis.visualVerification is CandidateVisualVerification.Verified,
                visualStateContradiction = hasVisualContradiction
            )
            val decision = CandidateAutoSavePolicy.evaluate(validation)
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
            commitCandidate(
                sessionId = sessionId,
                candidateId = candidateId,
                coupon = coupon,
                validation = validation
            )
            Result.success()
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            if (sessionDao.getById(sessionId)?.status in setOf("COMPLETED", "FAILED")) {
                return@getOrElse Result.success()
            }
            val reason = "CANDIDATE_EXTRACTION_FAILED:${error.message?.take(200)}"
            when (CandidateWorkerFailurePolicy.afterFailure(runAttemptCount)) {
                CandidateWorkerFailureAction.RETRY -> {
                    candidateDao.get(sessionId, candidateId)?.let { latest ->
                        candidateDao.update(latest.copy(rejectionReason = reason))
                    }
                    releaseExtractionClaim(sessionId, candidateId)
                    Result.retry()
                }
                CandidateWorkerFailureAction.FAIL -> {
                    sessionFinalizer.failCandidate(sessionId, candidateId, reason)
                    Result.success()
                }
            }
        }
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

    companion object {
        const val KEY_SESSION_ID = "session_id"
        const val KEY_CANDIDATE_ID = "candidate_id"
        const val KEY_CROP_ARTIFACT_URI = "crop_artifact_uri"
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
