package com.example.coupontracker.ui.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.BuildConfig
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.data.util.CouponDedupUtils
import com.example.coupontracker.domain.usecase.ExtractCouponUseCase
import com.example.coupontracker.domain.usecase.SaveScannedCouponUseCase
import com.example.coupontracker.domain.usecase.GuardedFullImageFallbackUseCase
import com.example.coupontracker.extraction.capture.DetectedCropCouponBuilder
import com.example.coupontracker.extraction.capture.DetectedCropFieldExtractor
import com.example.coupontracker.extraction.capture.LlmProgress
import com.example.coupontracker.universal.UniversalExtractionService
import com.example.coupontracker.util.ExtractionPerformanceMonitor
import com.example.coupontracker.ml.MultiCouponDetectorDisabledException
import com.example.coupontracker.ml.TwoStageDetector
import com.example.coupontracker.ml.CouponInstance
import com.example.coupontracker.util.AnalyticsTracker
import com.example.coupontracker.util.CouponFixContext
import com.example.coupontracker.util.CouponExtractionConfidenceScorer
import com.example.coupontracker.util.CouponPostProcessor
import com.example.coupontracker.util.ExtractResult
import com.example.coupontracker.util.ExtractionRecommendation
import com.example.coupontracker.util.ExtractionStage
import com.example.coupontracker.util.ExtractionTelemetryService
import com.example.coupontracker.feedback.ValidatorFeedbackRecorder
import com.example.coupontracker.util.ImageMetadataExtractor
import com.example.coupontracker.util.MultiCouponDetectorState
import com.example.coupontracker.util.MultiEngineOCR
import com.example.coupontracker.util.RunPath
import com.example.coupontracker.util.UriPersistenceManager
import com.example.coupontracker.util.LlmProgressUpdate
import com.example.coupontracker.util.normalizeExpiryDate
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class ScannerViewModel @Inject constructor(
    application: Application,
    @ApplicationContext private val context: Context,
    private val couponRepository: CouponRepository,
    private val ocrEngine: com.example.coupontracker.ocr.OcrEngine,  // Tesseract OCR engine
    private val telemetryService: ExtractionTelemetryService,
    private val universalExtractionService: UniversalExtractionService,
    private val performanceMonitor: ExtractionPerformanceMonitor,
    private val analyticsTracker: AnalyticsTracker,
    private val bitmapManager: com.example.coupontracker.util.BitmapManager,  // V2: Injected bitmap memory management
    private val validatorFeedbackRecorder: ValidatorFeedbackRecorder,
    private val extractCouponUseCase: ExtractCouponUseCase,
    private val saveScannedCouponUseCase: SaveScannedCouponUseCase,
    private val guardedFullImageFallbackUseCase: GuardedFullImageFallbackUseCase,
    private val detectedCropFieldExtractor: DetectedCropFieldExtractor
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow<ScannerUiState>(ScannerUiState.Initial)
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    private val multiEngineOCR: MultiEngineOCR = MultiEngineOCR(context, ocrEngine)
    private val detectorInitializationResult = initializeTwoStageDetector()
    private val twoStageDetector: TwoStageDetector? = detectorInitializationResult.detector
    private val detectorInitErrorMessage: String? = detectorInitializationResult.errorMessage
    private val uriPersistenceManager = UriPersistenceManager(context)
    private val detectedCropCouponBuilder = DetectedCropCouponBuilder()
    private var pendingPreview: PendingPreview? = null
    private var pendingMultiCouponPreview: List<CouponProcessingSummary> = emptyList()
    private val multiCouponBatchCoordinator by lazy {
        ScannerMultiCouponBatchCoordinator(
            detectedCropFieldExtractor = detectedCropFieldExtractor,
            detectedCropCouponBuilder = detectedCropCouponBuilder,
            saveScannedCouponUseCase = saveScannedCouponUseCase,
            analyticsTracker = analyticsTracker,
            persistCouponCrop = { bitmap -> persistCouponCrop(bitmap) },
            releaseCouponInstance = { instance -> twoStageDetector?.releaseInstances(listOf(instance)) },
            setUiState = { state -> _uiState.value = state }
        )
    }

    private val postExtractionOrchestrator by lazy {
        ScannerPostExtractionOrchestrator(
            context = context,
            couponRepository = couponRepository,
            performanceMonitor = performanceMonitor,
            analyticsTracker = analyticsTracker,
            uriPersistenceManager = uriPersistenceManager,
            saveScannedCouponUseCase = saveScannedCouponUseCase,
            guardedFullImageFallbackUseCase = guardedFullImageFallbackUseCase,
            detectedCropFieldExtractor = detectedCropFieldExtractor,
            detectedCropCouponBuilder = detectedCropCouponBuilder,
            finalizeCoupon = { coupon, ocrText, captureTimestamp ->
                finalizeCoupon(coupon, ocrText, captureTimestamp)
            },
            persistCouponCrop = { bitmap -> persistCouponCrop(bitmap) },
            releaseCouponInstance = { instance -> twoStageDetector?.releaseInstances(listOf(instance)) },
            sink = object : ScannerPostExtractionOrchestrator.Sink {
                override var pendingPreview: PendingPreview?
                    get() = this@ScannerViewModel.pendingPreview
                    set(value) {
                        this@ScannerViewModel.pendingPreview = value
                    }
                override var pendingMultiCouponPreview: List<CouponProcessingSummary>
                    get() = this@ScannerViewModel.pendingMultiCouponPreview
                    set(value) {
                        this@ScannerViewModel.pendingMultiCouponPreview = value
                    }
                override var lastExtractionResult: Pair<com.example.coupontracker.universal.UniversalExtractionResult, String>?
                    get() = this@ScannerViewModel.lastExtractionResult
                    set(value) {
                        this@ScannerViewModel.lastExtractionResult = value
                    }

                override fun setUiState(state: ScannerUiState) {
                    _uiState.value = state
                }
            }
        )
    }
    private val scanCoordinator by lazy {
        ScannerScanCoordinator(
            context = context,
            bitmapManager = bitmapManager,
            analyticsTracker = analyticsTracker,
            uriPersistenceManager = uriPersistenceManager,
            extractCouponUseCase = extractCouponUseCase,
            multiEngineOCR = multiEngineOCR,
            detectorProvider = { twoStageDetector },
            detectorInitErrorMessageProvider = { detectorInitErrorMessage },
            postExtractionOrchestrator = postExtractionOrchestrator,
            setUiState = { state -> _uiState.value = state }
        )
    }
    private val previewCoordinator by lazy {
        ScannerPreviewCoordinator(
            couponRepository = couponRepository,
            postExtractionOrchestrator = postExtractionOrchestrator,
            sink = object : ScannerPreviewCoordinator.Sink {
                override var pendingPreview: PendingPreview?
                    get() = this@ScannerViewModel.pendingPreview
                    set(value) {
                        this@ScannerViewModel.pendingPreview = value
                    }
                override var pendingMultiCouponPreview: List<CouponProcessingSummary>
                    get() = this@ScannerViewModel.pendingMultiCouponPreview
                    set(value) {
                        this@ScannerViewModel.pendingMultiCouponPreview = value
                    }

                override fun setUiState(state: ScannerUiState) {
                    _uiState.value = state
                }
            }
        )
    }
    private val couponSelectionCoordinator by lazy {
        ScannerCouponSelectionCoordinator(
            postExtractionOrchestrator = postExtractionOrchestrator,
            multiCouponBatchCoordinator = multiCouponBatchCoordinator,
            captureTimestampProvider = { imageUri -> extractCaptureTimestamp(imageUri) },
            setUiState = { state -> _uiState.value = state }
        )
    }
    private val feedbackCoordinator by lazy {
        ScannerFeedbackCoordinator(
            performanceMonitor = performanceMonitor,
            universalExtractionService = universalExtractionService,
            validatorFeedbackRecorder = validatorFeedbackRecorder,
            sink = object : ScannerFeedbackCoordinator.Sink {
                override var lastExtractionResult: Pair<com.example.coupontracker.universal.UniversalExtractionResult, String>?
                    get() = this@ScannerViewModel.lastExtractionResult
                    set(value) {
                        this@ScannerViewModel.lastExtractionResult = value
                    }
                override var pendingPreview: PendingPreview?
                    get() = this@ScannerViewModel.pendingPreview
                    set(value) {
                        this@ScannerViewModel.pendingPreview = value
                    }

                override fun setUiState(state: ScannerUiState) {
                    _uiState.value = state
                }
            }
        )
    }

    // Store extraction results for feedback learning
    private var lastExtractionResult: Pair<com.example.coupontracker.universal.UniversalExtractionResult, String>? = null

    init {
        multiEngineOCR.setNetworkAvailability(true)
    }

    companion object {
        private const val TAG = "ScannerViewModel"

        @VisibleForTesting
        internal fun parseExpiryDate(
            dateString: String?,
            locale: Locale = Locale.getDefault()
        ): Date? = DetectedCropCouponBuilder.parseExpiryDate(dateString, locale)

        @VisibleForTesting
        internal fun markDetectedCropOcrProvisional(coupon: Coupon): Coupon =
            DetectedCropCouponBuilder.markOcrProvisional(coupon)
    }

    private data class DetectorInitializationResult(
        val detector: TwoStageDetector?,
        val errorMessage: String?,
        val exception: Throwable?
    )

    private fun initializeTwoStageDetector(): DetectorInitializationResult {
        return try {
            val detector = TwoStageDetector(context, isDebugBuild = BuildConfig.DEBUG)
            telemetryService.trackMultiCouponDetectorState(MultiCouponDetectorState.ENABLED)
            DetectorInitializationResult(detector, null, null)
        } catch (disabled: MultiCouponDetectorDisabledException) {
            val message = disabled.message ?: "Multi-coupon detector is disabled."
            telemetryService.trackMultiCouponDetectorState(MultiCouponDetectorState.DISABLED, disabled.reasonCode)
            Log.w(TAG, "TwoStageDetector disabled: ${disabled.reasonCode}")
            DetectorInitializationResult(null, message, disabled)
        } catch (e: IllegalStateException) {
            val message = e.message ?: "Multi-coupon detector assets are not available for this build."
            Log.e(TAG, "TwoStageDetector initialization blocked", e)
            telemetryService.trackExtractionResult(
                ExtractResult.Failed(
                    stage = ExtractionStage.TWO_STAGE_DETECTION,
                    error = e
                ),
                RunPath(
                    strategy = "OCR_FIRST",
                    final = "two_stage_detector_initialization_failure",
                    reasons = mutableListOf("stub_mode_manifest")
                )
            )
            telemetryService.trackMultiCouponDetectorState(MultiCouponDetectorState.DISABLED, "illegal_state_exception")
            DetectorInitializationResult(null, message, e)
        } catch (e: Exception) {
            val message = e.message ?: "Failed to initialize multi-coupon detector."
            Log.e(TAG, "TwoStageDetector initialization failed", e)
            telemetryService.trackExtractionResult(
                ExtractResult.Failed(
                    stage = ExtractionStage.TWO_STAGE_DETECTION,
                    error = e
                ),
                RunPath(
                    strategy = "OCR_FIRST",
                    final = "two_stage_detector_initialization_failure",
                    reasons = mutableListOf("unexpected_initialization_error")
                )
            )
            telemetryService.trackMultiCouponDetectorState(MultiCouponDetectorState.DISABLED, "unexpected_initialization_error")
            DetectorInitializationResult(null, message, e)
        }
    }

    init {
        // Assume network is available by default
        multiEngineOCR.setNetworkAvailability(true)

        // Surface detector initialization status
        detectorInitErrorMessage?.let { error ->
            val message = "Multi-coupon detection unavailable: $error"
            Log.w(TAG, message, detectorInitializationResult.exception)
        } ?: run {
            val modelInfo = twoStageDetector?.getModelInfo()
            Log.d(TAG, "TwoStageDetector initialized: $modelInfo")
        }
    }

    /**
     * Enhanced scan method that uses two-stage detection for multi-coupon support
     */
    fun scanImage(imageUri: Uri, persistImmediately: Boolean = true) {
        viewModelScope.launch {
            scanCoordinator.scanImage(imageUri, persistImmediately)
        }
    }

    fun confirmPreviewSave(updatedCoupon: Coupon? = null) {
        viewModelScope.launch {
            previewCoordinator.confirmPreviewSave(updatedCoupon)
        }
    }

    fun confirmMultiCouponPreviewSave() {
        viewModelScope.launch {
            previewCoordinator.confirmMultiCouponPreviewSave()
        }
    }

    fun clearPendingPreview() {
        previewCoordinator.clearPendingPreview()
    }

    fun getPendingPreviewCoupon(): Coupon? = pendingPreview?.coupon

    @VisibleForTesting
    internal fun setPendingPreviewForTest(coupon: Coupon, llmStatus: LlmProgress) {
        pendingPreview = PendingPreview(
            coupon = coupon,
            normalizedDescription = CouponDedupUtils.normalizeDescription(coupon.description),
            llmStatus = llmStatus,
            debugSnapshot = null
        )
    }

    /**
     * Handle selection of a specific coupon from multiple detected coupons
     */
    fun selectCoupon(selectedInstance: CouponInstance, originalImageUri: String?) {
        viewModelScope.launch {
            couponSelectionCoordinator.selectCoupon(selectedInstance, originalImageUri)
        }
    }

    /**
     * Process all detected coupons and save them
     */
    fun processAllCoupons(couponInstances: List<CouponInstance>, originalImageUri: String?) {
        viewModelScope.launch {
            couponSelectionCoordinator.processAllCoupons(couponInstances, originalImageUri)
        }
    }

    fun processSelectedCoupons(couponInstances: List<CouponInstance>, originalImageUri: String?) {
        viewModelScope.launch {
            couponSelectionCoordinator.processSelectedCoupons(couponInstances, originalImageUri)
        }
    }

    private suspend fun persistCouponCrop(bitmap: Bitmap): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "coupon_crops").apply { mkdirs() }
            val file = File(dir, "coupon_crop_${System.currentTimeMillis()}_${bitmap.width}x${bitmap.height}.jpg")
            FileOutputStream(file).use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
            }
            Uri.fromFile(file).toString()
        }.onFailure { error ->
            Log.w(TAG, "Failed to persist coupon crop", error)
        }.getOrNull()
    }

    private fun extractCaptureTimestamp(imageUri: String?): Date? {
        if (imageUri.isNullOrBlank()) return null
        return runCatching {
            ImageMetadataExtractor.extractCaptureTimestamp(context, Uri.parse(imageUri))
        }.onFailure { error ->
            Log.w(TAG, "Failed to extract capture timestamp for $imageUri", error)
        }.getOrNull()
    }

    /**
     * Confirm that the extraction was correct (positive feedback)
     */
    fun confirmExtractionCorrect() {
        viewModelScope.launch {
            feedbackCoordinator.confirmExtractionCorrect()
        }
    }
    
    /**
     * Submit user corrections (negative feedback with corrections)
     */
    fun submitExtractionCorrection(
        correctedStoreName: String?,
        correctedCode: String?,
        correctedDetail: String?,
        correctedExpiry: String?
    ) {
        viewModelScope.launch {
            feedbackCoordinator.submitExtractionCorrection(
                correctedStoreName = correctedStoreName,
                correctedCode = correctedCode,
                correctedDetail = correctedDetail,
                correctedExpiry = correctedExpiry
            )
        }
    }
    
    /**
     * Check if feedback can be collected (i.e., there's a recent extraction to learn from)
     */
    fun canCollectFeedback(): Boolean {
        return feedbackCoordinator.canCollectFeedback()
    }

    /**
     * Save the scanned coupon to the repository
     */
    fun saveCoupon(coupon: Coupon) {
        viewModelScope.launch {
            try {
                couponRepository.insertCoupon(coupon)
                _uiState.value = ScannerUiState.Saved(coupon)
            } catch (e: Exception) {
                Log.e(TAG, "Error saving coupon", e)
                _uiState.value = ScannerUiState.Error("Error saving coupon: ${e.message}")
            }
        }
    }

    /**
     * Reset the UI state
     */
    fun resetState() {
        clearPendingPreview()
        _uiState.value = ScannerUiState.Initial
    }

    /**
     * Clean up resources
     */
    override fun onCleared() {
        super.onCleared()
        try {
            twoStageDetector?.cleanupBitmaps()
        } catch (e: Exception) {
            Log.e(TAG, "Error cleaning up TwoStageDetector", e)
        }
    }

    private fun finalizeCoupon(
        base: Coupon,
        ocrText: String?,
        captureTimestamp: Date?
    ): Coupon {
        val refined = CouponPostProcessor.refine(
            coupon = base,
            context = CouponFixContext(
                ocrText = ocrText,
                captureTimestamp = captureTimestamp
            )
        )
        val normalized = refined.copy(expiryDate = normalizeExpiryDate(refined.expiryDate, captureTimestamp))
        val assessment = CouponExtractionConfidenceScorer.score(normalized, ocrText)
        return normalized.copy(
            extractionQualityScore = assessment.score,
            extractionConfidenceBreakdown = normalized.extractionConfidenceBreakdown.ifEmpty {
                assessment.fieldConfidences
            },
            needsAttention = normalized.needsAttention ||
                assessment.recommendation != ExtractionRecommendation.SAVE_DIRECTLY
        )
    }
}

/**
 * Enhanced UI state for the scanner with multi-coupon support
 */
sealed class ScannerUiState {
    object Initial : ScannerUiState()
    data class Scanning(val progress: LlmProgressUpdate? = null) : ScannerUiState()
    data class Success(val coupon: Coupon, val llmStatus: LlmProgress) : ScannerUiState()
    data class Saved(val coupon: Coupon) : ScannerUiState()
    data class AlreadySaved(val existingCoupon: Coupon, val llmStatus: LlmProgress) : ScannerUiState()
    data class Error(val message: String) : ScannerUiState()
    
    // New states for multi-coupon support
    data class MultiCouponDetected(
        val couponInstances: List<CouponInstance>, 
        val originalBitmap: Bitmap, 
        val imageUri: String?
    ) : ScannerUiState()

    data class MultiCouponPreview(val extractedCoupons: List<CouponProcessingSummary>) : ScannerUiState()
    
    data class AllCouponsSaved(val processedCoupons: List<CouponProcessingSummary>) : ScannerUiState()
}

data class CouponProcessingSummary(
    val coupon: Coupon,
    val llmStatus: LlmProgress
)
