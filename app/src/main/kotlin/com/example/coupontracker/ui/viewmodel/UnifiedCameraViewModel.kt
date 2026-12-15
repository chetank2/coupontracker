package com.example.coupontracker.ui.viewmodel

import kotlinx.coroutines.CancellationException
import com.example.coupontracker.data.processing.CouponIntakeSubmission
import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * ViewModel for the unified camera screen
 */
@HiltViewModel
class UnifiedCameraViewModel @Inject constructor(
    application: Application,
    @ApplicationContext private val context: Context,
    private val mediaIntake: com.example.coupontracker.data.processing.CouponMediaIntakeOrchestrator
) : AndroidViewModel(application) {
    
    private val _uiState = MutableStateFlow(UnifiedCameraUiState())
    val uiState: StateFlow<UnifiedCameraUiState> = _uiState.asStateFlow()
    
    companion object {
        private const val TAG = "UnifiedCameraViewModel"
    }
    
    /**
     * Toggle between single and batch mode
     */
    fun toggleBatchMode() {
        if (_uiState.value.busy) return
        _uiState.value = _uiState.value.copy(
            isBatchMode = !_uiState.value.isBatchMode
        )
    }
    
    /**
     * Capture an image
     * @param imageCapture ImageCapture use case
     * @param executor Executor for the capture callback
     */
    fun captureImage(imageCapture: ImageCapture, executor: Executor, current: () -> Boolean, finished: () -> Unit) {
        if (!current() || _uiState.value.busy) return
        _uiState.value = _uiState.value.copy(capturing = true, captureFailed = false)
        fun complete(uri: Uri?) {
            if (!_uiState.value.capturing) return
            _uiState.value = _uiState.value.copy(capturing = false, captureFailed = current() && uri == null)
            if (!current()) return
            if (uri != null) {
                if (_uiState.value.isBatchMode) addToBatchImages(uri) else setCapturedImage(uri)
            }
            finished()
        }
        try {
            val file = createImageFile()
            imageCapture.takePicture(
                ImageCapture.OutputFileOptions.Builder(file).build(),
                executor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) =
                        complete(outputFileResults.savedUri ?: Uri.fromFile(file))

                    override fun onError(exception: ImageCaptureException) = complete(null)
                }
            )
        } catch (_: Exception) {
            complete(null)
        }
    }

    fun retryCamera() {
        _uiState.value = _uiState.value.copy(captureFailed = false)
    }

    /**
     * Set the captured image URI
     * @param uri URI of the captured image
     */
    fun setCapturedImage(uri: Uri) {
        _uiState.value = _uiState.value.copy(
            capturedImageUri = uri
        )
    }
    
    /**
     * Add an image to the batch
     * @param uri URI of the image to add
     */
    fun addToBatchImages(uri: Uri) {
        val currentImages = _uiState.value.capturedBatchImages.toMutableList()
        currentImages.add(uri)
        _uiState.value = _uiState.value.copy(
            capturedBatchImages = currentImages
        )
    }
    
    /**
     * Process all batch images
     */
    fun processBatchImages() {
        val images = _uiState.value.capturedBatchImages
        if (images.isEmpty() || _uiState.value.busy) return
        _uiState.value = _uiState.value.copy(preparing = true, preparationFailed = false)
        viewModelScope.launch {
            try {
                val submission = mediaIntake.prepare(images.map {
                    com.example.coupontracker.data.processing.CouponMediaInput(
                        it, com.example.coupontracker.domain.processing.SourceType.BATCH
                    )
                })
                val id = submission.preparedId()
                _uiState.value = _uiState.value.copy(
                    preparing = false, intakeBatchId = id, preparationFailed = id == null,
                )
            } catch (cancelled: CancellationException) {
                _uiState.value = _uiState.value.copy(preparing = false)
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(preparing = false, preparationFailed = true)
            }
        }
    }

    fun takePreparedBatch(): String? {
        val id = _uiState.value.intakeBatchId ?: return null
        resetState()
        return id
    }

    /**
     * Create a temporary image file
     * @return The created file
     */
    private fun createImageFile(): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val imageFileName = "JPEG_${timeStamp}_"
        val storageDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        return File.createTempFile(
            imageFileName,
            ".jpg",
            storageDir
        )
    }
    
    /**
     * Reset the UI state
     */
    fun resetState() {
        _uiState.value = UnifiedCameraUiState()
    }
}

/**
 * UI state for the unified camera screen
 */
data class UnifiedCameraUiState(
    val isBatchMode: Boolean = false,
    val capturedImageUri: Uri? = null,
    val capturedBatchImages: List<Uri> = emptyList(),
    val intakeBatchId: String? = null,
    val preparing: Boolean = false,
    val preparationFailed: Boolean = false,
    val capturing: Boolean = false,
    val captureFailed: Boolean = false,
) {
    val busy get() = preparing || capturing || intakeBatchId != null || capturedImageUri != null
}

internal fun CouponIntakeSubmission.preparedId() =
    batchId.takeIf { it.isNotBlank() && readyItemCount > 0 && itemCount > 0 }
