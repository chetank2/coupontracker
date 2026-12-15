package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.domain.usecase.PickedExpiryCorrection
import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.processing.CandidateSourceArtifactStore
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
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.ui.review.editableOptions
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.usecase.FailCandidateSessionDeadlineUseCase
import com.example.coupontracker.domain.usecase.ResolveCandidateReviewUseCase
import com.example.coupontracker.domain.usecase.CandidateReviewResult
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.domain.usecase.CandidateReviewSaveCommand
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.CandidateReviewFields
import com.example.coupontracker.util.ExtractionRecommendation
import com.example.coupontracker.worker.CouponVerificationScheduler
import com.example.coupontracker.ui.components.ReviewSourceImage
import com.example.coupontracker.ui.intake.IntakePresentation
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import com.example.coupontracker.ui.intake.PersistedCandidatePresentation
import com.example.coupontracker.ui.intake.UserCropRecoveryTarget
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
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
    private val failCandidateSessionDeadline: FailCandidateSessionDeadlineUseCase,
    private val processingCoordinator: CouponProcessingCoordinator,
    private val presentationAdapter: IntakePresentationAdapter,
    private val sourceArtifactStore: CandidateSourceArtifactStore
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
                editableCandidateIds = emptyList(),
                userCropTarget = null,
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
                    applyDeadlineResult(observeSessionWithDeadline(sessionId))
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

    fun loadCouponForEdit(couponId: Long, savedFromUpload: Boolean = false) {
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
                        candidateStage = if (savedFromUpload) CandidateFormStage.PREVIEW else CandidateFormStage.IDLE,
                        isSaved = savedFromUpload,
                        savedCoupon = coupon.takeIf { savedFromUpload },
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
        imageUri: String?,
        expiryPicked: Boolean = false
    ) {
        viewModelScope.launch {
            try {
                val form = _uiState.value
                // An empty recovery form has no authority to fall through to the manual writer.
                if (form.isProcessing || form.isSaving || form.candidateStage in setOf(
                        CandidateFormStage.FAILED, CandidateFormStage.REVIEW_REQUIRED,
                        CandidateFormStage.PROCESSING_CONTINUES
                    ) || (form.candidateSessionId != null && form.candidateId == null && form.editingCoupon == null)
                ) return@launch
                form.editingCoupon?.takeIf { form.candidateSessionId != null }?.let { saved ->
                    if (saved.storeName == storeName && saved.description == description &&
                        saved.redeemCode.orEmpty() == code && saved.category.orEmpty() == category &&
                        saved.expiryDate == preserveUneditedExpiryInstant(saved.expiryDate, expiryDate)
                    ) return@launch
                    updateState { it.copy(isSaving = true) }
                    if (couponRepository.getCouponById(saved.id) != saved) {
                        updateState { it.copy(isSaving = false, error = "This coupon changed. Reopen it to edit the latest details.") }
                        return@launch
                    }
                }
                // Validate input
                if (storeName.isBlank()) {
                    updateState { it.copy(isSaving = false, error = "Store name is required") }
                    return@launch
                }

                updateState {
                    it.copy(
                        isSaving = true,
                        error = null,
                        reviewSaveError = null,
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
                        expiryDate = preserveUneditedExpiryInstant(editingCoupon.expiryDate, expiryDate),
                        codeState = if (code.isNotBlank()) Coupon.CodeState.PRESENT
                            else if (editingCoupon.redeemCode == null) editingCoupon.codeState else Coupon.CodeState.UNKNOWN,
                        expiryState = if (expiryDate != null) Coupon.ExpiryState.PRESENT
                            else if (editingCoupon.expiryDate == null) editingCoupon.expiryState else Coupon.ExpiryState.UNKNOWN,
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
                    // Persistence can normalize fields and their trust metadata.
                    val persisted = couponRepository.getCouponById(editingCoupon.id)
                    if (persisted == null || persisted.id != editingCoupon.id) {
                        updateState {
                            it.copy(
                                isSaving = false,
                                savedCoupon = null,
                                error = "Couldn’t reload the edited coupon. Check your wallet."
                            )
                        }
                        return@launch
                    }
                    updateState {
                        it.copy(
                            isSaving = false,
                            isSaved = true,
                            saveResult = CouponSaveResult.UPDATED,
                            savedCoupon = persisted,
                            editingCoupon = persisted,
                            couponInfo = mapCouponToCouponInfo(persisted)
                        )
                    }
                    return@launch
                }

                // Create and save coupon object, preserving extraction metadata from scan.
                val persistedImageUri = _uiState.value.persistedImageUri ?: imageUri
                val formExpiryDate = if (_uiState.value.candidateId != null) {
                    // The form field is date-only; keep the persisted crop instant when the
                    // reviewed calendar day is unchanged so the exact-ms crop gate can match it.
                    preserveUneditedExpiryInstant(_uiState.value.extractedCoupon?.expiryDate, expiryDate)
                } else {
                    expiryDate
                }
                val coupon = createCoupon(
                    baseline = _uiState.value.extractedCoupon,
                    storeName = storeName,
                    description = description,
                    code = code,
                    expiryDate = formExpiryDate,
                    category = category,
                    imageUri = persistedImageUri
                )
                val reviewSessionId = _uiState.value.candidateSessionId
                val reviewCandidateId = _uiState.value.candidateId
                if (reviewSessionId != null && reviewCandidateId != null) {
                    val reviewResult = resolveCandidateReview.accept(
                        sessionId = reviewSessionId,
                        candidateId = reviewCandidateId,
                        command = CandidateReviewSaveCommand(
                            coupon = coupon,
                            codeAbsence = form.reviewCodeAbsence,
                            expiryCorrection = if (expiryPicked && formExpiryDate != null &&
                                formExpiryDate != form.extractedCoupon?.expiryDate
                            ) {
                                PickedExpiryCorrection(
                                    reviewSessionId, reviewCandidateId,
                                    requireNotNull(latestCandidateSnapshot).session.layoutRevision, formExpiryDate.time
                                )
                            } else null
                        )
                    )
                    val savedCouponId = (reviewResult as? CandidateReviewResult.Accepted)?.couponId
                    if (savedCouponId == null) {
                        updateState { it.withReviewSaveFailure(reviewResult) }
                        return@launch
                    }
                    // Room settles the peer list in the same transaction as this reviewed save.
                    val previous = latestCandidateSnapshot
                    if (previous != null && previous.candidates.size > 1) {
                        val fresh = processingCoordinator.observe(reviewSessionId).first()
                        if (_uiState.value.candidateSessionId != reviewSessionId ||
                            _uiState.value.candidateId != reviewCandidateId
                        ) return@launch
                        if (fresh.session.sessionId == reviewSessionId &&
                            fresh.session.layoutRevision == previous.session.layoutRevision &&
                            fresh.session.status == "REVIEW_REQUIRED" &&
                            fresh.candidates.any { row ->
                                row.candidateId == reviewCandidateId && row.selectedCouponId == savedCouponId &&
                                    row.layoutRevision == fresh.session.layoutRevision && row.status == "COMMITTED"
                            } && presentationAdapter.editableCount(fresh) > 0
                        ) {
                            applyCandidateSnapshot(fresh)
                            return@launch
                        }
                    }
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
        when (val presentation = presentationAdapter.map(snapshot)) {
            is IntakePresentation.Saved -> loadCouponForEdit(presentation.couponId, savedFromUpload = true)
            is IntakePresentation.SavedGroup -> updateState {
                CouponFormUiState(
                    candidateSessionId = presentation.sessionId,
                    isSaved = true,
                    saveResult = CouponSaveResult.ALREADY_SAVED
                )
            }
            is IntakePresentation.Processing -> updateState {
                it.copy(
                    isProcessing = true,
                    candidateStage = CandidateFormStage.PROCESSING,
                    userCropTarget = null
                )
            }
            is IntakePresentation.SinglePreview -> applyCandidate(presentation.candidate, snapshot.session.sessionId)
            is IntakePresentation.MultiPreview -> {
                val options = presentation.editableOptions()
                applyCandidate(options.first(), presentation.sessionId, options.map { it.candidateId })
            }
            is IntakePresentation.ReviewRequired -> updateState {
                it.copy(
                    isProcessing = false,
                    candidateStage = CandidateFormStage.REVIEW_REQUIRED,
                    candidateSessionId = snapshot.session.sessionId,
                    candidateId = null,
                    couponInfo = null,
                    persistedImageUri = presentation.candidates.firstOrNull()?.cropUri,
                    editableCandidateIds = emptyList(),
                    userCropTarget = presentation.userCropTarget,
                    extractedCoupon = null,
                    error = presentation.reason
                )
            }
            is IntakePresentation.Failed -> updateState {
                it.copy(
                    isProcessing = false,
                    candidateStage = CandidateFormStage.FAILED,
                    candidateId = null,
                    couponInfo = null,
                    editableCandidateIds = emptyList(),
                    userCropTarget = null,
                    extractedCoupon = null,
                    error = presentation.reason
                )
            }
        }
    }

    fun reviewCandidate(candidateId: String) {
        if (_uiState.value.isSaving || candidateId !in _uiState.value.editableCandidateIds) return
        val snapshot = latestCandidateSnapshot
        val presentation = snapshot?.let { presentationAdapter.candidate(it, candidateId) }
        if (snapshot == null || presentation?.coupon == null) {
            updateState { it.copy(error = "This candidate does not have safe crop evidence to edit.") }
            return
        }
        applyCandidate(presentation, snapshot.session.sessionId, _uiState.value.editableCandidateIds)
    }

    fun setReviewCodeAbsence(absence: CandidateReviewCodeAbsence?) {
        updateState { it.withReviewCodeAbsence(absence) }
    }

    /** Draft-only selection of a persisted crop-OCR code reading; nothing is saved here. */
    fun selectReviewCodeAlternative(value: String?) {
        updateState { it.withSelectedCodeAlternative(value) }
    }

    fun observeCandidateSession(sessionId: String, candidateId: String? = null) {
        updateState { it.copy(isProcessing = true, candidateSessionId = sessionId) }
        viewModelScope.launch {
            try {
                when (val result = observeSessionWithDeadline(sessionId)) {
                    is CandidateSessionDeadlineResult.Terminal -> {
                        val snapshot = result.snapshot
                        latestCandidateSnapshot = snapshot
                        if (candidateId == null || snapshot.session.status == "COMPLETED") {
                            applyCandidateSnapshot(snapshot)
                        } else {
                            val selected = presentationAdapter.candidate(snapshot, candidateId)
                            if (selected?.coupon != null) applyCandidate(selected, sessionId)
                            else updateState {
                                it.copy(
                                    isProcessing = false,
                                    candidateStage = CandidateFormStage.REVIEW_REQUIRED,
                                    error = "This candidate does not have safe crop evidence to edit."
                                )
                            }
                        }
                    }
                    CandidateSessionDeadlineResult.DeadlineUnconfirmed -> showCandidateDeadlineFailure()
                }
            } catch (error: Exception) {
                handleError(error, "Error loading coupon extraction")
            }
        }
    }

    private suspend fun observeSessionWithDeadline(sessionId: String): CandidateSessionDeadlineResult =
        awaitCandidateSessionWithDeadline(
            snapshots = processingCoordinator.observe(sessionId),
            onForegroundDeadline = {
                updateState { state ->
                    state.copy(
                        isProcessing = false,
                        candidateStage = CandidateFormStage.PROCESSING_CONTINUES,
                        error = null
                    )
                }
            },
            failAndReadPersisted = {
                failCandidateSessionDeadline(sessionId)
                processingCoordinator.observe(sessionId).first()
            }
        )

    private fun applyDeadlineResult(result: CandidateSessionDeadlineResult) {
        when (result) {
            is CandidateSessionDeadlineResult.Terminal -> applyCandidateSnapshot(result.snapshot)
            CandidateSessionDeadlineResult.DeadlineUnconfirmed -> showCandidateDeadlineFailure()
        }
    }

    private fun showCandidateDeadlineFailure() {
        updateState { state ->
            state.copy(
                isProcessing = false,
                candidateStage = CandidateFormStage.FAILED,
                error = "Coupon extraction timed out. Please try another image."
            )
        }
    }

    suspend fun resolveReviewSource(source: ReviewSourceImage): ReviewSourceImage? {
        val uri = sourceArtifactStore.readableSourceUri(source.sessionId, source.uri) ?: return null
        val selection = source.selection?.takeIf {
            sourceArtifactStore.canAlignCrop(uri, it.sourceWidth, it.sourceHeight)
        }
        return source.copy(uri = uri, selection = selection)
    }

    private fun applyCandidate(
        candidate: PersistedCandidatePresentation,
        sessionId: String,
        options: List<String> = emptyList()
    ) {
        val coupon = candidate.coupon ?: return
        updateState {
            CouponFormUiState(
                candidateStage = CandidateFormStage.REVIEW,
                candidateSessionId = sessionId,
                candidateId = candidate.candidateId,
                reviewSourceImage = candidate.reviewSourceImage,
                couponInfo = mapCouponToCouponInfo(coupon),
                persistedImageUri = coupon.imageUri,
                editableCandidateIds = options,
                userCropTarget = null,
                extractedCoupon = coupon,
                error = null,
                reviewCodeAbsence = initialReviewCodeAbsence(coupon, candidate.reviewFields),
                reviewFields = candidate.reviewFields,
                selectedCodeAlternative = null,
                reviewSaveError = null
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
                candidateStage = if (it.couponInfo == null) CandidateFormStage.FAILED else it.candidateStage,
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
    val editableCandidateIds: List<String> = emptyList(),
    val userCropTarget: UserCropRecoveryTarget? = null,
    val candidateStage: CandidateFormStage = CandidateFormStage.IDLE,
    val reviewCodeAbsence: CandidateReviewCodeAbsence? = null,
    val reviewSaveError: String? = null,
    val reviewFields: CandidateReviewFields? = null,
    val selectedCodeAlternative: String? = null,
    val reviewSourceImage: ReviewSourceImage? = null
)

/** Preselects only a positively persisted code absence; disputed or unreadable codes preselect nothing. */
internal fun initialReviewCodeAbsence(
    coupon: Coupon,
    reviewFields: CandidateReviewFields?
): CandidateReviewCodeAbsence? {
    if (coupon.redeemCode != null) return null
    if (reviewFields != null) {
        return when (reviewFields.codeClass) {
            CandidateCodeReviewClass.ConfirmedNoCode -> CandidateReviewCodeAbsence.NO_CODE_NEEDED
            CandidateCodeReviewClass.HiddenNotVisible -> CandidateReviewCodeAbsence.NOT_VISIBLE
            else -> null
        }
    }
    return when (coupon.codeState) {
        Coupon.CodeState.NO_CODE_NEEDED -> CandidateReviewCodeAbsence.NO_CODE_NEEDED
        Coupon.CodeState.NOT_VISIBLE -> CandidateReviewCodeAbsence.NOT_VISIBLE
        else -> null
    }
}

/** Accepts only a persisted disputed reading (exact string) or null, and only in REVIEW. */
internal fun CouponFormUiState.withSelectedCodeAlternative(value: String?): CouponFormUiState {
    if (candidateStage != CandidateFormStage.REVIEW) return this
    if (value == null) return copy(selectedCodeAlternative = null)
    val alternatives = (reviewFields?.codeClass as? CandidateCodeReviewClass.Disputed)
        ?.alternatives
        ?.map { it.value }
        .orEmpty()
    if (value !in alternatives) return this
    return copy(selectedCodeAlternative = value, reviewCodeAbsence = null, reviewSaveError = null)
}

internal fun CouponFormUiState.withReviewCodeAbsence(
    absence: CandidateReviewCodeAbsence?
): CouponFormUiState = if (candidateStage == CandidateFormStage.REVIEW) {
    copy(reviewCodeAbsence = absence, reviewSaveError = null)
} else {
    this
}

internal fun CouponFormUiState.withReviewSaveFailure(
    result: CandidateReviewResult
): CouponFormUiState = copy(
    isSaving = false,
    isSaved = false,
    saveResult = null,
    candidateStage = CandidateFormStage.REVIEW,
    reviewSaveError = when (result) {
        is CandidateReviewResult.Invalid -> when {
            result.reason.contains("EXPIRY_NOT_CROP_SUPPORTED") ->
                "Expiry can only be saved when it is supported by this coupon crop."
            result.reason.contains("CODE_STATE_REQUIRED") ->
                "Enter a redeem code or confirm why no code is available."
            else -> result.reason
        }
        CandidateReviewResult.AlreadyResolved -> "This candidate was already resolved."
        CandidateReviewResult.LegacyUnsupported -> "This legacy result cannot be saved here."
        CandidateReviewResult.Rejected -> "This candidate was rejected."
        is CandidateReviewResult.Accepted -> null
    }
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

internal sealed interface CandidateSessionDeadlineResult {
    data class Terminal(val snapshot: CouponProcessingSnapshot) : CandidateSessionDeadlineResult
    data object DeadlineUnconfirmed : CandidateSessionDeadlineResult
}

internal suspend fun awaitCandidateSessionWithDeadline(
    snapshots: kotlinx.coroutines.flow.Flow<CouponProcessingSnapshot>,
    blockingThresholdMs: Long = CandidateForegroundPresentationPolicy.BLOCKING_THRESHOLD_MS,
    finalDeadlineMs: Long = CandidateForegroundPresentationPolicy.FINAL_DEADLINE_MS,
    onForegroundDeadline: () -> Unit,
    failAndReadPersisted: suspend () -> CouponProcessingSnapshot
): CandidateSessionDeadlineResult {
    require(blockingThresholdMs in 1 until finalDeadlineMs)
    val foreground = withTimeoutOrNull(blockingThresholdMs) {
        snapshots.first(CouponProcessingSnapshot::isTerminalForPresentation)
    }
    if (foreground != null) return CandidateSessionDeadlineResult.Terminal(foreground)

    onForegroundDeadline()
    val terminal = withTimeoutOrNull(finalDeadlineMs - blockingThresholdMs) {
        snapshots.first(CouponProcessingSnapshot::isTerminalForPresentation)
    }
    if (terminal != null) return CandidateSessionDeadlineResult.Terminal(terminal)

    val persisted = failAndReadPersisted()
    return if (persisted.isTerminalForPresentation()) {
        CandidateSessionDeadlineResult.Terminal(persisted)
    } else {
        CandidateSessionDeadlineResult.DeadlineUnconfirmed
    }
}

private fun CouponProcessingSnapshot.isTerminalForPresentation(): Boolean =
    session.status in setOf(
        com.example.coupontracker.domain.processing.SessionStatus.REVIEW_REQUIRED.name,
        com.example.coupontracker.domain.processing.SessionStatus.COMPLETED.name,
        com.example.coupontracker.domain.processing.SessionStatus.FAILED.name
    )

/**
 * Returns [prefilled] when [submitted] is the same local calendar day, otherwise [submitted].
 * The review form shows expiry as MM/dd/yyyy, so an untouched date re-parses to local midnight.
 */
internal fun preserveUneditedExpiryInstant(
    prefilled: Date?,
    submitted: Date?,
    zone: ZoneId = ZoneId.systemDefault()
): Date? = if (prefilled != null && submitted != null &&
    prefilled.toInstant().atZone(zone).toLocalDate() ==
        submitted.toInstant().atZone(zone).toLocalDate()
) prefilled else submitted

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
