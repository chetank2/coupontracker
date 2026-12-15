package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.ui.components.CameraAttempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.camera.CaptureReadiness
import com.example.coupontracker.camera.CropResult
import com.example.coupontracker.camera.DetectedTextBlock
import com.example.coupontracker.camera.LiveTextDetectionAnalyzer
import com.example.coupontracker.camera.SmartCropProcessor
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
import javax.inject.Inject

/**
 * ViewModel for smart camera capture with live text detection
 * 
 * Features:
 * - Real-time text detection overlay
 * - Smart crop suggestions
 * - Capture readiness feedback
 * - Automatic image optimization
 */
@HiltViewModel
class SmartCameraViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val smartCropProcessor: SmartCropProcessor
) : ViewModel() {
    
    companion object {
        private const val FILENAME_FORMAT = "yyyy-MM-dd-HH-mm-ss-SSS"
    }
    
    private val _uiState = MutableStateFlow<CameraUiState>(CameraUiState.Idle)
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()
    
    private val _detectedText = MutableStateFlow<List<DetectedTextBlock>>(emptyList())
    val detectedText: StateFlow<List<DetectedTextBlock>> = _detectedText.asStateFlow()
    
    private val _captureReadiness = MutableStateFlow(CaptureReadiness.NOT_READY)
    val captureReadiness: StateFlow<CaptureReadiness> = _captureReadiness.asStateFlow()
    
    private var preview: CameraAttempt? = null
    private var collectors: Job? = null
    private var cropJob: Job? = null
    private var liveTextAnalyzer: LiveTextDetectionAnalyzer? = null

    internal fun owns(owner: CameraAttempt) = owner.current && preview === owner

    internal fun attach(
        owner: CameraAttempt,
        analyzer: LiveTextDetectionAnalyzer = LiveTextDetectionAnalyzer(),
    ): LiveTextDetectionAnalyzer {
        if (!owner.current) {
            analyzer.close()
            return analyzer
        }
        preview?.dispose()
        preview = owner
        owner.release = { detach(owner) }
        liveTextAnalyzer = analyzer
        collectors = viewModelScope.launch {
            launch {
                analyzer.detectedText.collect { if (owns(owner)) _detectedText.value = it }
            }
            launch {
                analyzer.captureReadiness.collect { if (owns(owner)) _captureReadiness.value = it }
            }
        }
        return analyzer
    }

    internal fun detach(owner: CameraAttempt) {
        if (preview !== owner) return
        preview = null
        cropJob?.cancel()
        collectors?.cancel()
        liveTextAnalyzer?.close()
        liveTextAnalyzer = null
        _uiState.value = CameraUiState.Idle
        _detectedText.value = emptyList()
        _captureReadiness.value = CaptureReadiness.NOT_READY
    }

    internal fun capturePhoto(owner: CameraAttempt, imageCapture: ImageCapture, shouldSmartCrop: Boolean) {
        if (!owns(owner) || _uiState.value != CameraUiState.Idle) return
        val file = File(context.cacheDir, SimpleDateFormat(FILENAME_FORMAT, Locale.US).format(Date()) + ".jpg")
        val uri = Uri.fromFile(file)
        val callback = photoCallback(owner, uri, shouldSmartCrop, ::crop) ?: return
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            callback,
        )
    }

    internal fun photoCallback(
        owner: CameraAttempt,
        original: Uri,
        shouldCrop: Boolean,
        cropPhoto: suspend (Uri, List<DetectedTextBlock>) -> Uri?,
    ): ImageCapture.OnImageSavedCallback? {
        if (!owns(owner) || _uiState.value != CameraUiState.Idle) return null
        _uiState.value = CameraUiState.Capturing
        return object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                if (!owns(owner) || _uiState.value != CameraUiState.Capturing) return
                val blocks = _detectedText.value
                if (!shouldCrop || blocks.isEmpty()) {
                    _uiState.value = CameraUiState.Success(original)
                    return
                }
                _uiState.value = CameraUiState.Processing
                cropJob = viewModelScope.launch {
                    if (!owns(owner)) return@launch
                    try {
                        val result = cropPhoto(original, blocks) ?: original
                        if (owns(owner)) _uiState.value = CameraUiState.Success(result)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (owns(owner)) _uiState.value = CameraUiState.Error("Processing failed")
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                if (owns(owner) && _uiState.value == CameraUiState.Capturing) {
                    _uiState.value = CameraUiState.Error("Capture failed")
                }
            }
        }
    }

    private suspend fun crop(uri: Uri, blocks: List<DetectedTextBlock>): Uri? = withContext(Dispatchers.IO) {
        val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            android.graphics.BitmapFactory.decodeStream(stream)
        } ?: throw IllegalStateException("Failed to load image")
        ensureActive()
        val result = smartCropProcessor.cropToTextRegion(bitmap, blocks)
        if (result !is CropResult.Success) return@withContext null
        ensureActive()
        val croppedFile = File(context.cacheDir, "cropped_${System.currentTimeMillis()}.jpg")
        croppedFile.outputStream().use { out ->
            check(result.bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
        }
        Uri.fromFile(croppedFile)
    }

    override fun onCleared() {
        preview?.dispose()
        super.onCleared()
    }
}

/**
 * UI states for camera capture flow
 */
sealed class CameraUiState {
    object Idle : CameraUiState()
    object Capturing : CameraUiState()
    object Processing : CameraUiState()
    data class Success(val uri: Uri) : CameraUiState()
    data class Error(val message: String) : CameraUiState()
}

