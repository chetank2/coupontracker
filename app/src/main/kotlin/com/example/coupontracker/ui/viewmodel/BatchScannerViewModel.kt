package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.ui.components.*
import kotlinx.coroutines.CancellationException
import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.BuildConfig
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.usecase.BatchScanReadinessUseCase
import com.example.coupontracker.domain.usecase.SaveBatchCouponsUseCase
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.extraction.capture.BatchCaptureOrchestrator
import com.example.coupontracker.extraction.capture.BatchImageExtractionOrchestrator
import com.example.coupontracker.util.CouponInputManager
import com.example.coupontracker.util.ExtractionTelemetryService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BatchScannerViewModel @Inject constructor(
    application: Application,
    @ApplicationContext private val context: Context,
    private val ocrEngine: com.example.coupontracker.ocr.OcrEngine,  // Tesseract OCR engine
    private val bitmapManager: com.example.coupontracker.util.BitmapManager,  // V2: Bitmap memory management
    private val couponInputManager: CouponInputManager,
    private val telemetryService: ExtractionTelemetryService,
    private val batchScanReadinessUseCase: BatchScanReadinessUseCase,
    private val batchCaptureOrchestrator: BatchCaptureOrchestrator,
    private val batchImageExtractionOrchestrator: BatchImageExtractionOrchestrator,
    private val saveBatchCouponsUseCase: SaveBatchCouponsUseCase
    ,private val mediaIntake: com.example.coupontracker.data.processing.CouponMediaIntakeOrchestrator
) : AndroidViewModel(application) {

    private val _shared = MutableStateFlow<SharedRead?>(null)
    internal val shared = _shared.asStateFlow()
    private var sharedBatch: String? = null

    fun consumeIntakeBatch(batchId: String) {
        if (sharedBatch == batchId) return
        sharedBatch = batchId
        _shared.value = SharedRead.Reading
        viewModelScope.launch {
            try {
                val prepared = mediaIntake.getPrepared(batchId)
                if (sharedBatch != batchId) return@launch
                val read = sharedRead(prepared)
                _shared.value = read
                if (read !is SharedRead.Available || prepared == null) return@launch
                prepared.items
                    .filter { it.status == "READY" && !it.durableUri.isNullOrBlank() }
                    .groupBy { SourceType.valueOf(it.sourceType) }
                    .forEach { (sourceType, items) ->
                        addImages(items.mapNotNull { it.durableUri?.let(Uri::parse) }, sourceType)
                    }
                updateState { it.copy(intakeBatchId = batchId) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (sharedBatch == batchId) _shared.value = SharedRead.Unavailable
            }
        }
    }

    private val _uiState = MutableStateFlow(BatchScannerUiState())
    val uiState: StateFlow<BatchScannerUiState> = _uiState.asStateFlow()

    private val multiEngineOCR = com.example.coupontracker.util.MultiEngineOCR(context, ocrEngine)
    private val selectedImageManager = BatchSelectedImageManager(context)
    private val detectorInitializer = BatchDetectorInitializer(
        context = context,
        telemetryService = telemetryService,
        isDebugBuild = BuildConfig.DEBUG
    )
    private val readinessHandler = BatchProcessingReadinessHandler(
        batchScanReadinessUseCase = batchScanReadinessUseCase,
        telemetryService = telemetryService
    )
    private val detectorInitializationResult = detectorInitializer.initializeTwoStageDetector()
    private val twoStageDetector = detectorInitializationResult.detector
    private val detectorInitErrorMessage = detectorInitializationResult.errorMessage
    
    // V2.1: Hybrid detector for multi-coupon per image detection
    private val hybridDetector = com.example.coupontracker.ml.HybridCouponDetector(context, ocrEngine)

    companion object {
        private const val TAG = "BatchScannerViewModel"
    }

    init {
        // Enable OCR availability for batch capture.
        multiEngineOCR.setNetworkAvailability(true)
        Log.d(TAG, "MultiEngineOCR network availability enabled for batch processing")

        when (val effect = detectorInitializer.resolveInitialStateEffect(
            result = detectorInitializationResult,
            fallbackDetectorAvailable = { hybridDetector.isPartiallyAvailable() }
        )) {
            BatchDetectorInitialStateEffect.None -> Unit
            is BatchDetectorInitialStateEffect.Notice -> updateState { current ->
                current.copy(error = null, notice = effect.message)
            }
            is BatchDetectorInitialStateEffect.Error -> updateState { it.copy(error = effect.message) }
        }
    }

    /**
     * Add images to the batch
     * @param uris List of image URIs to add
     */
    fun addImages(
        uris: List<Uri>,
        sourceType: com.example.coupontracker.domain.processing.SourceType =
            com.example.coupontracker.domain.processing.SourceType.BATCH
    ) {
        val updatedImages = selectedImageManager.addImages(
            _uiState.value.selectedImages,
            uris,
            sourceType
        )
        if (updatedImages !== _uiState.value.selectedImages) {
            _uiState.value = _uiState.value.copy(selectedImages = updatedImages)
        }
    }

    /**
     * Add a PDF to the batch
     * @param uri PDF URI to add
     */
    fun addPdf(uri: Uri) {
        val updatedImages = selectedImageManager.addPdf(_uiState.value.selectedImages, uri)
        if (updatedImages !== _uiState.value.selectedImages) {
            _uiState.value = _uiState.value.copy(selectedImages = updatedImages)
        }
    }

    /**
     * Remove an image from the batch
     * @param index Index of the image to remove
     */
    fun removeImage(index: Int) {
        val currentImages = _uiState.value.selectedImages.toMutableList()
        if (index in currentImages.indices) {
            val removed = currentImages.removeAt(index)
            val updatedStatuses = _uiState.value.imageProcessingStatuses.filterNot {
                it.image.uri.toString() == removed.uri.toString()
            }
            _uiState.value = _uiState.value.copy(
                selectedImages = currentImages,
                imageProcessingStatuses = updatedStatuses
            )
        }
    }

    /**
     * Clear all selected images
     */
    fun clearImages() {
        _uiState.value = _uiState.value.copy(
            selectedImages = emptyList(),
            processedCoupons = emptyList(),
            imageProcessingStatuses = emptyList(),
            processedCount = 0,
            currentlyProcessingImage = null,
            error = null
        )
    }
    
    /**
     * Check if batch scanning is supported on this build. We consider the
     * feature available when either the dedicated two-stage detector is ready
     * or the OCR anchor fallback path can handle segmentation.
     */
    fun isBatchScanningSupported(): Boolean {
        return try {
            hybridDetector.isPartiallyAvailable()
        } catch (e: Exception) {
            Log.e(TAG, "Error checking batch scanning support", e)
            false
        }
    }

    /**
     * Indicates whether we're currently relying on the OCR-only fallback for
     * coupon segmentation (i.e., two-stage models are unavailable).
     */
    fun isOcrFallbackActive(): Boolean {
        return try {
            hybridDetector.isOcrOnlyMode()
        } catch (e: Exception) {
            Log.e(TAG, "Error checking OCR fallback state", e)
            false
        }
    }

    /**
     * Process all selected images
     * V2: REAL IMPLEMENTATION - Routes through selected strategy
     */
    fun processImages() {
        val state = _uiState.value
        val busy = state.beginScan() ?: return
        if (!_uiState.compareAndSet(state, busy)) return
        viewModelScope.launch {
            try {
                // V2: Get active strategy
                val strategy = com.example.coupontracker.util.ExtractionConfig.getStrategy()
                Log.d(TAG, "Batch: Starting with strategy ${strategy.name}, ${_uiState.value.selectedImages.size} images")

                val candidateSessions = _uiState.value.intakeBatchId?.let { batchId ->
                    mediaIntake.processClaimed(batchId)
                } ?: _uiState.value.selectedImages.flatMap { selected ->
                    if (selected.isPdf()) couponInputManager.startPdfCandidateProcessingAll(selected.uri)
                    else listOfNotNull(couponInputManager.startCandidateProcessing(selected.uri, selected.sourceType))
                }
                if (
                    candidateSessions.isNotEmpty() &&
                    couponInputManager.isCandidatePipelineAuthoritative()
                ) {
                    updateState {
                        it.copy(
                            isProcessing = false,
                            processingAccepted = true,
                            processingSessionIds = candidateSessions.map { result -> result.sessionId },
                            notice = null,
                            error = null
                        )
                    }
                    return@launch
                }

                when (val readiness = readinessHandler.evaluate(
                    twoStageDetectorAvailable = twoStageDetector != null,
                    fallbackDetectorAvailable = hybridDetector.isPartiallyAvailable(),
                    detectorInitErrorMessage = detectorInitErrorMessage
                )) {
                    BatchProcessingReadinessEffect.Ready -> Unit
                    is BatchProcessingReadinessEffect.Abort -> {
                        Log.e(TAG, "Batch: No detector or fallback available - aborting processing")
                        updateState { it.copy(isProcessing = false, error = readiness.message) }
                        return@launch
                    }
                    is BatchProcessingReadinessEffect.UseOcrAnchorFallback -> {
                        Log.w(TAG, "Batch: TwoStageDetector unavailable - using OCR anchor fallback")
                        updateState {
                            it.copy(notice = readiness.notice)
                        }
                    }
                }

                updateState {
                    it.copy(
                        isProcessing = true,
                        processedCount = 0,
                        error = null,
                        imageProcessingStatuses = emptyList(),
                        currentlyProcessingImage = null
                    )
                }

                val images = _uiState.value.selectedImages
                val inputs = images.map { it.toBatchCaptureInput() }
                val selectedImagesByUri = images.associateBy { it.uri.toString() }

                val batchResult = batchCaptureOrchestrator.process(
                    inputs = inputs,
                    decodeBitmap = { inputUri ->
                        android.graphics.BitmapFactory.decodeStream(
                            context.contentResolver.openInputStream(inputUri)
                        )
                    },
                    trackBitmap = { bitmapManager.trackBitmap(it) },
                    releaseBitmap = { bitmapManager.releaseBitmap(it) },
                    processPdf = { inputUri -> couponInputManager.processPdfUri(inputUri) },
                    extractImageCoupons = { inputUri, imageBitmap ->
                        batchImageExtractionOrchestrator.extract(
                            uri = inputUri,
                            bitmap = imageBitmap,
                            runOcr = { sourceBitmap -> multiEngineOCR.processImage(sourceBitmap) },
                            detectRegions = { sourceBitmap, ocrResult ->
                                hybridDetector.detectCoupons(sourceBitmap, ocrResult)
                            },
                            trackBitmap = bitmapManager::trackBitmap,
                            releaseBitmap = bitmapManager::releaseBitmap
                        )
                    },
                    onItemStarted = { input ->
                        updateState {
                            it.copy(currentlyProcessingImage = selectedImagesByUri[input.uri.toString()])
                        }
                    },
                    onItemFinished = { progress ->
                        updateState {
                            it.copy(
                                processedCount = progress.processedCount,
                                currentlyProcessingImage = null,
                                imageProcessingStatuses = progress.itemStatuses.toImageProcessingStatuses(
                                    selectedImagesByUri
                                )
                            )
                        }
                    }
                )

                updateState {
                    it.copy(
                        isProcessing = false,
                        processedCoupons = batchResult.coupons,
                        error = batchResult.errorMessage,
                        imageProcessingStatuses = batchResult.itemStatuses.toImageProcessingStatuses(
                            selectedImagesByUri
                        ),
                        currentlyProcessingImage = null
                    )
                }
            } catch (cancelled: CancellationException) {
                updateState { it.copy(isProcessing = false, currentlyProcessingImage = null) }
                throw cancelled
            } catch (e: Exception) {
                Log.e(TAG, "Error processing images", e)
                updateState {
                    it.copy(
                        isProcessing = false,
                        error = "Error processing images: ${e.message}",
                        currentlyProcessingImage = null
                    )
                }
            }
        }
    }

    /**
     * Update the UI state
     */
    private fun updateState(update: (BatchScannerUiState) -> BatchScannerUiState) {
        _uiState.value = update(_uiState.value)
    }

    /**
     * Remove a processed coupon
     * @param index Index of the coupon to remove
     */
    fun removeCoupon(index: Int) {
        val currentCoupons = _uiState.value.processedCoupons.toMutableList()
        if (index in currentCoupons.indices) {
            currentCoupons.removeAt(index)
            _uiState.value = _uiState.value.copy(processedCoupons = currentCoupons)
        }
    }

    /**
     * Save all processed coupons
     */
    fun saveAllCoupons() {
        val state = _uiState.value
        val busy = state.beginSave() ?: return
        if (!_uiState.compareAndSet(state, busy)) return
        viewModelScope.launch {
            try {
                saveBatchCouponsUseCase(state.processedCoupons)
                _uiState.value = BatchScannerUiState(saved = true)
            } catch (cancelled: CancellationException) {
                updateState { it.copy(isSaving = false, saveFailed = true) }
                throw cancelled
            } catch (_: Exception) {
                // Individual inserts may already have committed. Never replay the batch here.
                updateState { it.copy(isSaving = false, saveFailed = true) }
            }
        }
    }

    /**
     * Reset processed coupons but keep selected images
     */
    fun resetProcessedCoupons() {
        _uiState.value = _uiState.value.copy(
            processedCoupons = emptyList(),
            imageProcessingStatuses = emptyList(),
            processedCount = 0,
            currentlyProcessingImage = null,
            error = null
        )
    }

    /**
     * Reset the UI state
     */
    fun resetState() {
        _uiState.value = BatchScannerUiState()
    }

    override fun onCleared() {
        super.onCleared()
        // V2: Cleanup detector bitmap crops to prevent memory leaks
        try {
            twoStageDetector?.cleanupBitmaps()
            Log.d(TAG, "Cleaned up TwoStageDetector bitmap crops")
        } catch (e: Exception) {
            Log.e(TAG, "Error cleaning up TwoStageDetector", e)
        }
    }
}

/**
 * UI state for the batch scanner
 */
data class BatchScannerUiState(
    val selectedImages: List<SelectedImage> = emptyList(),
    val processedCoupons: List<Coupon> = emptyList(),
    val isProcessing: Boolean = false,
    val isSaving: Boolean = false,
    val processedCount: Int = 0,
    val error: String? = null,
    val imageProcessingStatuses: List<ImageProcessingStatus> = emptyList(),
    val currentlyProcessingImage: SelectedImage? = null,
    val notice: String? = null,
    val processingAccepted: Boolean = false,
    val processingSessionIds: List<String> = emptyList(),
    val intakeBatchId: String? = null,
    val saved: Boolean = false,
    val saveFailed: Boolean = false,
) {
    internal fun beginScan(): BatchScannerUiState? =
        if (isProcessing || isSaving || saved || saveFailed || selectedImages.isEmpty() ||
            processingSessionIds.isNotEmpty() || processedCoupons.isNotEmpty()) null
        else copy(isProcessing = true, error = null)

    internal fun beginSave(): BatchScannerUiState? =
        if (isProcessing || isSaving || saved || saveFailed || processedCoupons.isEmpty()) null
        else copy(isSaving = true, error = null)
}

data class SelectedImage(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val selectionOrder: Int,
    val sourceType: com.example.coupontracker.domain.processing.SourceType =
        com.example.coupontracker.domain.processing.SourceType.BATCH
) {
    fun isImage(): Boolean = mimeType.startsWith("image/") || mimeType == "image/*"
    fun isPdf(): Boolean = mimeType == "application/pdf"
}

data class ImageProcessingStatus(
    val image: SelectedImage,
    val success: Boolean,
    val message: String?,
    val couponsFound: Int = 0
)
