package com.example.coupontracker.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.data.util.CouponDedupUtils
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.extraction.rules.CouponInfo
import com.example.coupontracker.util.CouponExtractionConfidenceScorer
import com.example.coupontracker.util.CouponInputManager
import com.example.coupontracker.util.CouponImageIntakeResult
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.domain.processing.CandidateStatus
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CouponProcessingOutcome
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.durableOutcome
import com.example.coupontracker.domain.usecase.FailCandidateSessionDeadlineUseCase
import com.example.coupontracker.domain.usecase.ResolveCandidateReviewUseCase
import com.example.coupontracker.util.ExtractionRecommendation
import com.example.coupontracker.worker.CouponVerificationScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date
import javax.inject.Inject

/**
 * ViewModel for the coupon form screen
 */
@HiltViewModel
class CouponFormViewModel @Inject constructor(
    application: Application,
    private val couponRepository: CouponRepository,
    private val couponInputManager: CouponInputManager,
    private val verificationScheduler: CouponVerificationScheduler,
    private val resolveCandidateReview: ResolveCandidateReviewUseCase,
    private val failCandidateSessionDeadline: FailCandidateSessionDeadlineUseCase
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(CouponFormUiState())
    val uiState: StateFlow<CouponFormUiState> = _uiState.asStateFlow()

    companion object {
        private const val TAG = "CouponFormViewModel"
    }

    private val imageIntakeOwner = ImageIntakeRequestOwner()
    private var editCouponId: Long? = null
    private var latestCandidateSnapshot: CouponProcessingSnapshot? = null

    /**
     * Process an image URI to extract coupon information
     * @param uri URI of the image to process
     */
    fun processImageUri(uri: Uri, sourceType: SourceType = SourceType.GALLERY) {
        val uriString = uri.toString()

        if (!imageIntakeOwner.claim(uriString)) {
            Log.d(TAG, "Skipping duplicate processing request for claimed URI: $uriString")
            return
        }

        updateState {
            it.copy(
                isProcessing = true,
                candidateStage = CandidateFormStage.PROCESSING,
                candidateReviewModels = emptyList(),
                error = null,
                saveResult = null
            )
        }

        viewModelScope.launch {
            try {
                val intake = couponInputManager.processImageIntake(
                    imageUri = uri,
                    sourceType = sourceType,
                    persistLegacyImage = true
                )
                if (intake is CouponImageIntakeResult.CandidateSession) {
                    val sessionId = intake.processing.sessionId
                    updateState { state ->
                        state.copy(candidateSessionId = sessionId)
                    }
                    val processingFlow = couponInputManager.observeCandidateProcessing(sessionId)
                    val foregroundSnapshot = withTimeoutOrNull(
                        CandidateForegroundPresentationPolicy.BLOCKING_THRESHOLD_MS
                    ) {
                        processingFlow.first {
                            it.durableOutcome() != CouponProcessingOutcome.PROCESSING
                        }
                    }
                    val snapshot = foregroundSnapshot ?: run {
                        updateState { state ->
                            state.copy(
                                isProcessing = false,
                                candidateStage = CandidateFormStage.PROCESSING_CONTINUES,
                                error = null
                            )
                        }
                        withTimeoutOrNull(
                            CandidateForegroundPresentationPolicy.FINAL_DEADLINE_MS -
                                CandidateForegroundPresentationPolicy.BLOCKING_THRESHOLD_MS
                        ) {
                            processingFlow.first {
                                it.durableOutcome() != CouponProcessingOutcome.PROCESSING
                            }
                        }
                    }
                    if (snapshot == null) {
                        failCandidateSessionDeadline(sessionId)
                        updateState { state ->
                            state.copy(
                                isProcessing = false,
                                candidateStage = CandidateFormStage.FAILED,
                                error = "Coupon extraction timed out. Please try another image."
                            )
                        }
                    } else {
                        applyCandidateSnapshot(snapshot)
                    }
                    return@launch
                }
                if (intake is CouponImageIntakeResult.NoCoupon) {
                    updateState {
                        it.copy(
                            isProcessing = false,
                            candidateStage = CandidateFormStage.FAILED,
                            error = "No trusted coupon could be extracted from this image"
                        )
                    }
                    return@launch
                }
                val coupon = (intake as CouponImageIntakeResult.LegacyCoupon).coupon

                val couponInfo = mapCouponToCouponInfo(coupon)
                updateState {
                    it.copy(
                        isProcessing = false,
                        couponInfo = couponInfo,
                        persistedImageUri = coupon.imageUri,
                        extractedCoupon = coupon
                    )
                }
            } catch (e: Exception) {
                handleError(e, "Error processing image")
            }
        }
    }

    fun loadPreviewCoupon(coupon: Coupon) {
        updateState {
            it.copy(
                isProcessing = false,
                error = null,
                saveResult = null,
                couponInfo = mapCouponToCouponInfo(coupon),
                persistedImageUri = coupon.imageUri,
                extractedCoupon = coupon
            )
        }
    }

    fun loadCouponForEdit(couponId: Long) {
        if (couponId <= 0L || editCouponId == couponId && _uiState.value.couponInfo != null) {
            return
        }

        editCouponId = couponId
        updateState {
            it.copy(
                isProcessing = true,
                error = null,
                saveResult = null
            )
        }

        viewModelScope.launch {
            try {
                val coupon = couponRepository.getCouponById(couponId)
                    ?: throw IllegalStateException("Coupon not found")
                updateState {
                    it.copy(
                        isProcessing = false,
                        couponInfo = mapCouponToCouponInfo(coupon),
                        persistedImageUri = coupon.imageUri,
                        editingCoupon = coupon,
                        extractedCoupon = null
                    )
                }
            } catch (e: Exception) {
                handleError(e, "Error loading coupon")
            }
        }
    }

    /**
     * Save the coupon
     * @param storeName Store name
     * @param description Description
     * @param code Redeem code
     * @param expiryDate Expiry date
     * @param category Category
     * @param imageUri Image URI
     */
    fun saveCoupon(
        storeName: String,
        description: String,
        code: String,
        expiryDate: Date?,
        category: String,
        imageUri: String?
    ) {
        viewModelScope.launch {
            try {
                // Validate input
                if (storeName.isBlank()) {
                    updateState { it.copy(error = "Store name is required") }
                    return@launch
                }

                updateState {
                    it.copy(
                        isSaving = true,
                        error = null,
                        saveResult = null,
                        isSaved = false
                    )
                }

                val editingCoupon = _uiState.value.editingCoupon
                if (editingCoupon != null) {
                    val updatedCoupon = editingCoupon.copy(
                        storeName = storeName,
                        description = description,
                        redeemCode = code.takeIf { it.isNotBlank() },
                        expiryDate = expiryDate,
                        category = category.takeIf { it.isNotBlank() },
                        imageUri = _uiState.value.persistedImageUri ?: imageUri ?: editingCoupon.imageUri,
                        normalizedDescription = CouponDedupUtils.normalizeDescription(description),
                        cleanupStatus = Coupon.CleanupStatus.NONE,
                        cleanupError = null,
                        extractionSource = Coupon.ExtractionSource.USER_EDITED,
                        needsAttention = false,
                        updatedAt = Date()
                    )
                    couponRepository.updateCoupon(updatedCoupon)
                    updateState {
                        it.copy(
                            isSaving = false,
                            isSaved = true,
                            saveResult = CouponSaveResult.UPDATED,
                            savedCoupon = updatedCoupon,
                            editingCoupon = updatedCoupon,
                            couponInfo = mapCouponToCouponInfo(updatedCoupon)
                        )
                    }
                    return@launch
                }

                // Create and save coupon object, preserving extraction metadata from scan.
                val persistedImageUri = _uiState.value.persistedImageUri ?: imageUri
                val coupon = createCoupon(
                    baseline = _uiState.value.extractedCoupon,
                    storeName = storeName,
                    description = description,
                    code = code,
                    expiryDate = expiryDate,
                    category = category,
                    imageUri = persistedImageUri
                )
                val reviewSessionId = _uiState.value.candidateSessionId
                val reviewCandidateId = _uiState.value.candidateId
                if (reviewSessionId != null && reviewCandidateId != null) {
                    val savedCouponId = resolveCandidateReview.accept(
                        sessionId = reviewSessionId,
                        candidateId = reviewCandidateId,
                        coupon = coupon
                    )
                    val savedCoupon = couponRepository.getCouponById(savedCouponId)
                        ?: coupon.copy(id = savedCouponId)
                    updateState {
                        it.copy(
                            isSaving = false,
                            isSaved = true,
                            saveResult = CouponSaveResult.SAVED,
                            savedCoupon = savedCoupon
                        )
                    }
                    return@launch
                }
                val normalizedDescription = CouponDedupUtils.normalizeDescription(coupon.description)
                val savedCouponId = couponRepository.saveOrMergeCoupon(
                    coupon = coupon,
                    normalizedDescription = normalizedDescription,
                    imagePhash = null,
                    imageSignature = null
                )

                val savedCoupon = couponRepository.getCouponById(savedCouponId) ?: coupon.copy(id = savedCouponId)
                val isDuplicate = savedCoupon.createdAt.before(coupon.createdAt)
                val result = if (isDuplicate) CouponSaveResult.ALREADY_SAVED else CouponSaveResult.SAVED
                if (result == CouponSaveResult.SAVED) {
                    maybeQueueAutomaticVerification(savedCoupon)
                }

                updateState {
                    it.copy(
                        isSaving = false,
                        isSaved = true,
                        saveResult = result,
                        savedCoupon = savedCoupon
                    )
                }
            } catch (e: Exception) {
                handleError(e, "Error saving coupon")
            }
        }
    }

    /**
     * Create a coupon object from the provided parameters
     */
    private fun createCoupon(
        baseline: Coupon?,
        storeName: String,
        description: String,
        code: String,
        expiryDate: Date?,
        category: String,
        imageUri: String?
    ): Coupon {
        return buildCouponForFormSave(
            baseline = baseline,
            storeName = storeName,
            description = description,
            code = code,
            expiryDate = expiryDate,
            category = category,
            imageUri = imageUri,
            now = Date()
        )
    }

    private suspend fun maybeQueueAutomaticVerification(coupon: Coupon) {
        val assessment = CouponExtractionConfidenceScorer.score(coupon, coupon.rawOcrText)
        if (assessment.recommendation != ExtractionRecommendation.VERIFY_WITH_VISION) {
            return
        }
        if (coupon.cleanupStatus == Coupon.CleanupStatus.PENDING ||
            coupon.cleanupStatus == Coupon.CleanupStatus.RUNNING ||
            coupon.hasTrustedCleanup()
        ) {
            return
        }

        val pendingCoupon = coupon.copy(
            cleanupStatus = Coupon.CleanupStatus.PENDING,
            cleanupError = null,
            cleanupStartedAt = null,
            cleanupFinishedAt = null,
            updatedAt = Date()
        )
        couponRepository.updateCoupon(pendingCoupon)
        verificationScheduler.enqueueAutomatic(coupon.id)
    }

    private fun Coupon.hasTrustedCleanup(): Boolean {
        return cleanupStatus == Coupon.CleanupStatus.CLEANED &&
            !needsAttention &&
            extractionSource in setOf(
                Coupon.ExtractionSource.VISION_VERIFIED,
                Coupon.ExtractionSource.QWEN_CLEANED,
                Coupon.ExtractionSource.OCR_VERIFIED
            )
    }

    /**
     * Map a Coupon object to CouponInfo
     */
    private fun mapCouponToCouponInfo(coupon: Coupon): CouponInfo {
        val cashbackDetail = DescriptionUtils.extractCashbackLine(coupon.description)
        val discountType = when {
            cashbackDetail?.contains("%") == true -> "PERCENTAGE"
            cashbackDetail?.any { it.isDigit() } == true -> "AMOUNT"
            else -> null
        }

        return CouponInfo(
            storeName = coupon.storeName,
            description = coupon.description,
            expiryDate = coupon.expiryDate,
            cashbackDetail = cashbackDetail,
            redeemCode = coupon.redeemCode,
            category = coupon.category,
            rating = coupon.rating,
            status = coupon.status,
            discountType = discountType,
            minimumPurchase = coupon.minimumPurchase,
            maximumDiscount = coupon.maximumDiscount,
            paymentMethod = coupon.paymentMethod,
            platformType = coupon.platformType,
            usageLimit = coupon.usageLimit
        )
    }

    private fun applyCandidateSnapshot(snapshot: CouponProcessingSnapshot) {
        latestCandidateSnapshot = snapshot
        when (val presentation = mapCandidateSnapshot(snapshot)) {
            is CandidateSnapshotPresentation.Editable -> updateState {
                it.copy(
                    isProcessing = false,
                    candidateStage = presentation.stage,
                    candidateSessionId = snapshot.session.sessionId,
                    candidateId = presentation.candidateId,
                    couponInfo = mapCouponToCouponInfo(presentation.coupon),
                    persistedImageUri = presentation.coupon.imageUri,
                    candidateReviewModels = emptyList(),
                    extractedCoupon = presentation.coupon,
                    error = presentation.reason
                )
            }
            is CandidateSnapshotPresentation.ReviewRequired -> updateState {
                it.copy(
                    isProcessing = false,
                    candidateStage = CandidateFormStage.REVIEW_REQUIRED,
                    candidateId = null,
                    couponInfo = null,
                    persistedImageUri = presentation.candidates.firstOrNull()?.imageUri,
                    candidateReviewModels = presentation.candidates,
                    extractedCoupon = null,
                    error = presentation.reason
                )
            }
            is CandidateSnapshotPresentation.Failed -> updateState {
                it.copy(
                    isProcessing = false,
                    candidateStage = CandidateFormStage.FAILED,
                    candidateId = null,
                    couponInfo = null,
                    candidateReviewModels = emptyList(),
                    extractedCoupon = null,
                    error = presentation.reason
                )
            }
        }
    }

    fun reviewCandidate(candidateId: String) {
        val snapshot = latestCandidateSnapshot
        val presentation = snapshot?.let { mapCandidateForEditing(it, candidateId) }
        if (snapshot == null || presentation == null) {
            updateState { it.copy(error = "This candidate does not have saveable crop evidence.") }
            return
        }
        updateState {
            it.copy(
                isProcessing = false,
                candidateStage = presentation.stage,
                candidateSessionId = snapshot.session.sessionId,
                candidateId = presentation.candidateId,
                couponInfo = mapCouponToCouponInfo(presentation.coupon),
                persistedImageUri = presentation.coupon.imageUri,
                candidateReviewModels = emptyList(),
                extractedCoupon = presentation.coupon,
                error = presentation.reason
            )
        }
    }

    /**
     * Update the UI state
     */
    private fun updateState(update: (CouponFormUiState) -> CouponFormUiState) {
        _uiState.value = update(_uiState.value)
    }

    /**
     * Handle errors in a consistent way
     */
    private fun handleError(e: Exception, message: String) {
        Log.e(TAG, message, e)
        updateState {
            it.copy(
                isProcessing = false,
                isSaving = false,
                candidateStage = CandidateFormStage.FAILED,
                error = "$message: ${e.message}",
                saveResult = null
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        couponInputManager.cleanup()
    }
}

internal class ImageIntakeRequestOwner {
    private val claimedUris = mutableSetOf<String>()

    fun claim(uri: String): Boolean = claimedUris.add(uri)
}

/**
 * UI state for the coupon form
 */
data class CouponFormUiState(
    val isProcessing: Boolean = false,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val couponInfo: CouponInfo? = null,
    val error: String? = null,
    val saveResult: CouponSaveResult? = null,
    val savedCoupon: Coupon? = null,
    val persistedImageUri: String? = null,
    val editingCoupon: Coupon? = null,
    val extractedCoupon: Coupon? = null,
    val candidateSessionId: String? = null,
    val candidateId: String? = null,
    val candidateReviewModels: List<CandidateReviewModel> = emptyList(),
    val candidateStage: CandidateFormStage = CandidateFormStage.IDLE
)

enum class CandidateFormStage {
    IDLE,
    PROCESSING,
    PROCESSING_CONTINUES,
    PREVIEW,
    REVIEW,
    REVIEW_REQUIRED,
    FAILED
}

internal object CandidateForegroundPresentationPolicy {
    const val BLOCKING_THRESHOLD_MS = 15_000L
    const val FINAL_DEADLINE_MS = FailCandidateSessionDeadlineUseCase.DEADLINE_MS
}

internal sealed interface CandidateSnapshotPresentation {
    data class Editable(
        val candidateId: String,
        val coupon: Coupon,
        val stage: CandidateFormStage,
        val reason: String?
    ) : CandidateSnapshotPresentation

    data class ReviewRequired(
        val candidates: List<CandidateReviewModel>,
        val reason: String
    ) : CandidateSnapshotPresentation

    data class Failed(val reason: String) : CandidateSnapshotPresentation
}

data class CandidateReviewModel(
    val candidateId: String,
    val imageUri: String?,
    val completeness: String,
    val status: String,
    val acceptedFields: Map<String, String>,
    val reason: String?,
    val canReview: Boolean
)

internal fun mapCandidateSnapshot(
    snapshot: CouponProcessingSnapshot
): CandidateSnapshotPresentation {
    val outcome = snapshot.durableOutcome()
    if (outcome == CouponProcessingOutcome.COMPLETED) {
        return CandidateSnapshotPresentation.Failed(
            snapshot.session.failureReason ?: "No reviewable coupon was found in this image"
        )
    }
    val diagnosticSurfaces = snapshot.candidates.filter { candidate ->
        candidate.regionType != CandidateRegionType.FULL_IMAGE_SENTINEL.name
    }
    if (outcome == CouponProcessingOutcome.FAILED && diagnosticSurfaces.isEmpty()) {
        return CandidateSnapshotPresentation.Failed(
            snapshot.session.failureReason ?: "No reviewable coupon was found in this image"
        )
    }
    val ownershipCandidates = diagnosticSurfaces.filter(CouponProcessingCandidate::isReviewOwnershipCandidate)
    if (ownershipCandidates.size != 1) {
        return CandidateSnapshotPresentation.ReviewRequired(
            candidates = diagnosticSurfaces.map { candidate -> candidate.toReviewModel(snapshot) },
            reason = if (ownershipCandidates.isEmpty()) {
                "No single coupon surface has sufficient ownership evidence."
            } else {
                "Multiple complete coupons were detected. Review one coupon at a time."
            }
        )
    }
    val candidate = ownershipCandidates.single()
    mapCandidateForEditing(snapshot, candidate.candidateId)?.let { return it }
    val missing = candidate.missingRequiredFields(snapshot).joinToString(" and ")
        .ifBlank { "required" }
    return CandidateSnapshotPresentation.ReviewRequired(
        candidates = diagnosticSurfaces.map { surface -> surface.toReviewModel(snapshot) },
        reason = "Candidate-scoped $missing evidence is missing. No extracted coupon can be saved."
    )
}

internal fun mapCandidateForEditing(
    snapshot: CouponProcessingSnapshot,
    candidateId: String
): CandidateSnapshotPresentation.Editable? {
    val candidate = snapshot.candidates.singleOrNull { it.candidateId == candidateId }
        ?.takeIf(CouponProcessingCandidate::isReviewOwnershipCandidate)
        ?: return null
    val evidence = snapshot.fieldEvidence.filter {
        it.candidateId == candidate.candidateId && it.status == "ACCEPTED"
    }
    fun value(fieldType: String): String? = evidence
        .lastOrNull {
            it.fieldType == fieldType &&
                it.source == "OCR" &&
                !it.proposedValue.isNullOrBlank()
        }
        ?.proposedValue
    val store = value("STORE")
    val offer = value("OFFER")
    if (store == null || offer == null) return null
    val code = value("CODE")
    val codeAbsence = evidence.lastOrNull {
        it.fieldType == "CODE" && it.absenceState in setOf(
            Coupon.CodeState.NO_CODE_NEEDED,
            Coupon.CodeState.NOT_VISIBLE
        ) && (
            it.source == "VLM_VISUAL_STATE" ||
                it.absenceState == Coupon.CodeState.NO_CODE_NEEDED && it.source == "OCR"
            )
    }?.absenceState
    val expiry = value("EXPIRY")?.toLongOrNull()?.let(::Date)
    val expiryAbsence = evidence.lastOrNull {
        it.fieldType == "EXPIRY" &&
            it.source == "VLM_VISUAL_STATE" &&
            it.absenceState == Coupon.ExpiryState.NOT_VISIBLE
    }?.absenceState
    val cropUri = candidate.cropArtifactUri ?: snapshot.session.sourceUri
    val coupon = Coupon(
        storeName = store,
        description = offer,
        redeemCode = code,
        expiryDate = expiry,
        imageUri = cropUri,
        rawOcrText = candidate.cropOcrText,
        extractionSource = Coupon.ExtractionSource.OCR_FAST,
        extractionStage = "candidate_review",
        codeState = when {
            code != null -> Coupon.CodeState.PRESENT
            codeAbsence != null -> codeAbsence
            else -> Coupon.CodeState.UNKNOWN
        },
        expiryState = when {
            expiry != null -> Coupon.ExpiryState.PRESENT
            expiryAbsence != null -> expiryAbsence
            else -> Coupon.ExpiryState.UNKNOWN
        }
    )
    return CandidateSnapshotPresentation.Editable(
        candidateId = candidate.candidateId,
        coupon = coupon,
        stage = if (snapshot.durableOutcome() == CouponProcessingOutcome.PREVIEW) {
            CandidateFormStage.PREVIEW
        } else {
            CandidateFormStage.REVIEW
        },
        reason = candidate.rejectionReason
            ?.takeUnless { it == "AWAITING_USER_CONFIRMATION" }
    )
}

private fun CouponProcessingCandidate.isReviewOwnershipCandidate(): Boolean =
    regionType in setOf(CandidateRegionType.CARD.name, CandidateRegionType.MODAL.name) &&
        completeness == "COMPLETE" &&
        boundaryValidated &&
        !ownershipAmbiguous &&
        status in setOf(CandidateStatus.VALIDATED.name, CandidateStatus.REVIEW_REQUIRED.name)

private fun CouponProcessingCandidate.acceptedDisplayFields(
    snapshot: CouponProcessingSnapshot
): Map<String, String> = snapshot.fieldEvidence
    .filter { evidence ->
        evidence.candidateId == candidateId &&
            evidence.status == "ACCEPTED" &&
            evidence.fieldType in DISPLAY_FIELD_TYPES
    }
    .mapNotNull { evidence ->
        val value = evidence.proposedValue ?: evidence.absenceState
        value?.takeIf(String::isNotBlank)?.let { evidence.fieldType to it }
    }
    .toMap()

private fun CouponProcessingCandidate.missingRequiredFields(
    snapshot: CouponProcessingSnapshot
): List<String> {
    val fields = snapshot.fieldEvidence
        .filter { evidence ->
            evidence.candidateId == candidateId &&
                evidence.status == "ACCEPTED" &&
                evidence.source == "OCR" &&
                evidence.fieldType in setOf("STORE", "OFFER") &&
                !evidence.proposedValue.isNullOrBlank()
        }
        .associate { it.fieldType to requireNotNull(it.proposedValue) }
    return buildList {
        if (fields["STORE"].isNullOrBlank()) add("store")
        if (fields["OFFER"].isNullOrBlank()) add("offer")
    }
}

private fun CouponProcessingCandidate.toReviewModel(
    snapshot: CouponProcessingSnapshot
): CandidateReviewModel = CandidateReviewModel(
    candidateId = candidateId,
    imageUri = cropArtifactUri ?: snapshot.session.sourceUri,
    completeness = completeness,
    status = status,
    acceptedFields = acceptedDisplayFields(snapshot),
    reason = rejectionReason,
    canReview = isReviewOwnershipCandidate() && missingRequiredFields(snapshot).isEmpty()
)

private val DISPLAY_FIELD_TYPES = setOf("STORE", "OFFER", "CODE", "EXPIRY")

internal fun buildCouponForFormSave(
    baseline: Coupon?,
    storeName: String,
    description: String,
    code: String,
    expiryDate: Date?,
    category: String,
    imageUri: String?,
    now: Date = Date()
): Coupon {
    val redeemCode = code.takeIf { it.isNotBlank() }
    val normalizedCategory = category.takeIf { it.isNotBlank() }
    val base = baseline ?: Coupon(
        storeName = storeName,
        description = description,
        redeemCode = redeemCode,
        expiryDate = expiryDate,
        category = normalizedCategory,
        imageUri = imageUri,
        createdAt = now,
        updatedAt = now
    )
    val fieldsChanged = baseline != null && (
        baseline.storeName != storeName ||
            baseline.description != description ||
            baseline.redeemCode != redeemCode ||
            baseline.expiryDate != expiryDate ||
            baseline.category != normalizedCategory
        )
    val extractionSource = when {
        baseline == null -> Coupon.ExtractionSource.USER_EDITED
        baseline.extractionSource == Coupon.ExtractionSource.USER_EDITED -> Coupon.ExtractionSource.USER_EDITED
        fieldsChanged -> Coupon.ExtractionSource.USER_EDITED
        else -> baseline.extractionSource
    }

    return base.copy(
        id = 0,
        storeName = storeName,
        description = description,
        redeemCode = redeemCode,
        expiryDate = expiryDate,
        category = normalizedCategory,
        imageUri = imageUri ?: baseline?.imageUri,
        normalizedDescription = CouponDedupUtils.normalizeDescription(description),
        extractionSource = extractionSource,
        createdAt = now,
        updatedAt = now
    )
}

enum class CouponSaveResult {
    SAVED,
    UPDATED,
    ALREADY_SAVED
}
