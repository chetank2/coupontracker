package com.example.coupontracker.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.util.CouponInputManager
import com.example.coupontracker.util.CouponImageIntakeResult
import com.example.coupontracker.domain.processing.SourceType
import com.google.gson.Gson
import dagger.hilt.android.lifecycle.HiltViewModel
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel for the unified upload screen
 */
@HiltViewModel
class UnifiedUploadViewModel @Inject constructor(
    application: Application,
    private val couponRepository: CouponRepository,
    private val couponInputManager: CouponInputManager,
    private val mediaIntake: com.example.coupontracker.data.processing.CouponMediaIntakeOrchestrator
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(UnifiedUploadUiState())
    val uiState: StateFlow<UnifiedUploadUiState> = _uiState.asStateFlow()

    companion object {
        private const val TAG = "UnifiedUploadViewModel"
    }

    /**
     * Add a single image
     * @param uri Image URI to process
     */
    fun addSingleImage(uri: Uri) {
        _uiState.value = _uiState.value.copy(
            selectedSingleImageUri = uri,
            error = null
        )
    }

    /**
     * Add multiple images
     * @param uris List of image URIs to process
     */
    fun addMultipleImages(uris: List<Uri>) {
        viewModelScope.launch {
            try {
                _uiState.value = _uiState.value.copy(
                    isProcessing = true,
                    error = null
                )

                val submission = mediaIntake.prepare(
                    uris.map { com.example.coupontracker.data.processing.CouponMediaInput(it, SourceType.BATCH) }
                )

                val pendingCount = uris.size
                _uiState.value = _uiState.value.copy(
                    isProcessing = false,
                    navigateToBatchScanner = true,
                    intakeBatchId = submission.batchId,
                    pendingBatchCount = pendingCount
                )
            } catch (e: Exception) {
                handleError(e, "Error processing multiple images")
            }
        }
    }

    /**
     * Add a PDF
     * @param uri PDF URI to process
     */
    fun addPdf(uri: Uri) {
        viewModelScope.launch {
            try {
                _uiState.value = _uiState.value.copy(isProcessing = true, error = null)
                val submission = mediaIntake.prepare(
                    listOf(
                        com.example.coupontracker.data.processing.CouponMediaInput(
                            uri,
                            SourceType.PDF_PAGE
                        )
                    )
                )
                _uiState.value = _uiState.value.copy(
                    isProcessing = false,
                    navigateToBatchScanner = true,
                    intakeBatchId = submission.batchId,
                    pendingBatchCount = submission.readyItemCount
                )
            } catch (e: Exception) {
                handleError(e, "Error staging PDF")
            }
        }
    }

    /**
     * Process one image. PDFs use the durable multi-page intake above.
     * @param uri URI of the media to process
     * @param mediaType User-facing media label for errors
     */
    private fun processMedia(uri: Uri, mediaType: String) {
        viewModelScope.launch {
            try {
                _uiState.value = _uiState.value.copy(
                    isProcessing = true,
                    error = null
                )

                val intake = couponInputManager.processImageIntake(
                    imageUri = uri,
                    sourceType = SourceType.GALLERY,
                    persistLegacyImage = true
                )
                when (intake) {
                    is CouponImageIntakeResult.CandidateSession -> {
                        _uiState.value = _uiState.value.copy(
                            isProcessing = false,
                            processingSessionId = intake.processing.sessionId
                        )
                    }
                    is CouponImageIntakeResult.LegacyCoupon -> {
                        _uiState.value = _uiState.value.copy(
                            isProcessing = false,
                            processedCoupon = intake.coupon
                        )
                    }
                    CouponImageIntakeResult.NoCoupon -> {
                        _uiState.value = _uiState.value.copy(
                            isProcessing = false,
                            processingSessionId = null,
                            error = "No trusted coupon could be extracted from this image"
                        )
                    }
                }
            } catch (e: Exception) {
                handleError(e, "Error processing ${mediaType}")
            }
        }
    }

    /**
     * Handle errors in a consistent way
     * @param e The exception that occurred
     * @param message The error message prefix
     */
    private fun handleError(e: Exception, message: String) {
        Log.e(TAG, message, e)
        _uiState.value = _uiState.value.copy(
            isProcessing = false,
            error = "$message: ${e.message}"
        )
    }

    /**
     * Reset the UI state
     */
    fun resetState() {
        _uiState.value = UnifiedUploadUiState()
    }

    override fun onCleared() {
        super.onCleared()
        couponInputManager.cleanup()
    }
}

/**
 * UI state for the unified upload screen
 */
data class UnifiedUploadUiState(
    val isProcessing: Boolean = false,
    val processedCoupon: Coupon? = null,
    val navigateToBatchScanner: Boolean = false,
    val error: String? = null,
    val pendingBatchCount: Int = 0,
    val processingSessionId: String? = null,
    val selectedSingleImageUri: Uri? = null,
    val intakeBatchId: String? = null
)
