package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.ui.components.CameraAttempt
import com.example.coupontracker.ui.components.FrameLease
import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel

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
        private const val FILENAME_FORMAT = "yyyy-MM-dd-HH-mm-ss-SSS"
    }

    private var analysisOwner: CameraAttempt? = null

    // Retry has already disposed its preview. A delayed retry must not clear a newer one.
    internal fun resetState() {
        if (analysisOwner == null) _uiState.value = SmartCaptureUiState()
    }

    internal fun owns(owner: CameraAttempt) = analysisOwner === owner && owner.current

    internal fun attachAnalysis(owner: CameraAttempt) {
        if (!owner.current || analysisOwner === owner) return
        analysisOwner?.dispose()
        analysisOwner = owner
        owner.release = { detachAnalysis(owner) }
    }

    internal fun detachAnalysis(owner: CameraAttempt) {
        if (analysisOwner !== owner) return
        analysisOwner = null
        _uiState.value = SmartCaptureUiState()
    }

    @ExperimentalGetImage
    internal fun processImage(imageProxy: ImageProxy, owner: CameraAttempt) {
        val frame = FrameLease(imageProxy::close)
        if (!owns(owner) || owner.taking || _uiState.value.isProcessing) {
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
                    if (owns(owner) && !owner.taking) {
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
            if (owns(owner) && !owner.taking) {
                _uiState.value = _uiState.value.copy(isProcessing = false, errorMessage = "Scan failed")
            }
        }
    }

    /**
     * Capture an image and save it to a file
     */
    internal fun captureImage(
        owner: CameraAttempt,
        imageCapture: ImageCapture,
        executor: Executor,
        onImageSaved: (Uri) -> Unit,
        onError: (ImageCaptureException) -> Unit,
    ) {
        if (!owns(owner)) return
        val file = File(
            context.cacheDir,
            SimpleDateFormat(FILENAME_FORMAT, Locale.US).format(System.currentTimeMillis()) + ".jpg"
        )
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            executor,
            photoCallback(owner, Uri.fromFile(file), onImageSaved, onError),
        )
    }

    internal fun photoCallback(
        owner: CameraAttempt,
        uri: Uri,
        onImageSaved: (Uri) -> Unit,
        onError: (ImageCaptureException) -> Unit,
    ) = object : ImageCapture.OnImageSavedCallback {
        private var finished = false

        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
            if (!owns(owner) || finished) return
            finished = true
            _uiState.value = _uiState.value.copy(capturedImageUri = uri)
            if (owns(owner)) onImageSaved(uri)
        }

        override fun onError(exception: ImageCaptureException) {
            if (!owns(owner) || finished) return
            finished = true
            _uiState.value = _uiState.value.copy(isProcessing = false, errorMessage = "Capture failed")
            if (owns(owner)) onError(exception)
        }
    }

    override fun onCleared() {
        analysisOwner?.dispose()
        super.onCleared()
        barcodeScanner.close()
    }
}
