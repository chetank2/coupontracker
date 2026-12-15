package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.ui.components.CameraAttempt
import com.example.coupontracker.ui.components.FrameLease
import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope

import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * Data class representing the UI state for smart capture
 */
data class SmartCaptureUiState(
    val isProcessing: Boolean = false,
    val detectedMode: CaptureMode? = null,
    val capturedImageUri: Uri? = null,
    val detectedBarcode: Barcode? = null,
    val detectedMultipleCoupons: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Enum representing different capture modes
 */
enum class CaptureMode {
    SINGLE_COUPON,
    MULTIPLE_COUPONS,
    QR_CODE,
    MANUAL
}

/**
 * ViewModel for the smart capture functionality
 */
@HiltViewModel
class SmartCaptureViewModel @Inject constructor(
    application: Application,
    @ApplicationContext private val context: Context
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SmartCaptureUiState())
    val uiState: StateFlow<SmartCaptureUiState> = _uiState.asStateFlow()

    // Barcode scanner options
    private val barcodeOptions = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(
            Barcode.FORMAT_QR_CODE,
            Barcode.FORMAT_AZTEC,
            Barcode.FORMAT_DATA_MATRIX,
            Barcode.FORMAT_PDF417
        )
        .build()

    // Barcode scanner
    private val barcodeScanner: BarcodeScanner = BarcodeScanning.getClient(barcodeOptions)

    companion object {
        private const val TAG = "SmartCaptureViewModel"
        private const val FILENAME_FORMAT = "yyyy-MM-dd-HH-mm-ss-SSS"
    }

    /**
     * Reset the UI state
     */
    fun resetState() {
        _uiState.value = SmartCaptureUiState()
    }

    /**
     * Process an image for smart detection
     */
    private var analysisOwner: CameraAttempt? = null

    internal fun attachAnalysis(owner: CameraAttempt) {
        analysisOwner = owner
    }

    internal fun detachAnalysis(owner: CameraAttempt) {
        if (analysisOwner !== owner) return
        analysisOwner = null
        _uiState.value = _uiState.value.copy(isProcessing = false)
    }

    @ExperimentalGetImage
    internal fun processImage(imageProxy: ImageProxy, owner: CameraAttempt) {
        val frame = FrameLease(imageProxy::close)
        if (!owner.current || analysisOwner !== owner || _uiState.value.isProcessing) {
            frame.close()
            return
        }
        try {
            val mediaImage = imageProxy.image
            if (mediaImage == null) {
                frame.close()
                return
            }
            _uiState.value = _uiState.value.copy(isProcessing = true)
            val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
            barcodeScanner.process(image).addOnCompleteListener { task ->
                frame.finish(owner) {
                    if (analysisOwner === owner) {
                        val code = if (task.isSuccessful) task.result.firstOrNull() else null
                        _uiState.value = when {
                            !task.isSuccessful -> _uiState.value.copy(isProcessing = false, errorMessage = "Scan failed")
                            code != null -> _uiState.value.copy(detectedMode = CaptureMode.QR_CODE, detectedBarcode = code)
                            else -> _uiState.value.copy(detectedMode = CaptureMode.SINGLE_COUPON, isProcessing = false)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            frame.close()
            if (analysisOwner === owner) {
                _uiState.value = _uiState.value.copy(isProcessing = false, errorMessage = "Scan failed")
            }
        }
    }

    /**
     * Capture an image and save it to a file
     */
    fun captureImage(
        imageCapture: ImageCapture,
        executor: Executor,
        onImageSaved: (Uri) -> Unit,
        onError: (ImageCaptureException) -> Unit
    ) {
        // Create a timestamped file
        val photoFile = File(
            context.cacheDir,
            SimpleDateFormat(FILENAME_FORMAT, Locale.US).format(System.currentTimeMillis()) + ".jpg"
        )

        // Create output options
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        // Capture the image
        imageCapture.takePicture(
            outputOptions,
            executor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val savedUri = Uri.fromFile(photoFile)
                    _uiState.value = _uiState.value.copy(capturedImageUri = savedUri)
                    onImageSaved(savedUri)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Image capture failed", exception)
                    _uiState.value = _uiState.value.copy(
                        isProcessing = false,
                        errorMessage = "Failed to capture image: ${exception.message}"
                    )
                    onError(exception)
                }
            }
        )
    }

    /**
     * Set the detected mode manually
     */
    fun setDetectedMode(mode: CaptureMode) {
        _uiState.value = _uiState.value.copy(detectedMode = mode)

        // Track mode selection
        viewModelScope.launch {
            try {
                // Analytics tracking removed for simplicity
                Log.d(TAG, "Mode selected: ${mode.name}")
            } catch (e: Exception) {
                Log.e(TAG, "Error logging mode selection", e)
            }
        }
    }

    /**
     * Clear the error message
     */
    fun clearError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }

    override fun onCleared() {
        super.onCleared()
        barcodeScanner.close()
    }
}
