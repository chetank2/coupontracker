package com.example.coupontracker.ui

import android.app.Application
import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import com.example.coupontracker.camera.CaptureReadiness
import com.example.coupontracker.camera.DetectedTextBlock
import com.example.coupontracker.camera.LiveTextDetectionAnalyzer
import com.example.coupontracker.ui.components.CameraAttempt
import com.example.coupontracker.ui.components.CameraDestination
import com.example.coupontracker.ui.viewmodel.CameraUiState
import com.example.coupontracker.ui.viewmodel.SmartCameraViewModel
import com.example.coupontracker.ui.viewmodel.SmartCaptureUiState
import com.example.coupontracker.ui.viewmodel.SmartCaptureViewModel
import com.google.mlkit.vision.barcode.BarcodeScanning
import io.mockk.*
import kotlin.coroutines.Continuation
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CameraOwnershipTest {
    private val original = mockk<Uri>()
    private val fresh = mockk<Uri>()
    private val saved = mockk<ImageCapture.OutputFileResults>()
    private val failed = mockk<ImageCaptureException>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class Preview {
        val owner = CameraAttempt()
        val text = MutableStateFlow(listOf(mockk<DetectedTextBlock>()))
        val readiness = MutableStateFlow(CaptureReadiness.READY)
        val analyzer = mockk<LiveTextDetectionAnalyzer> {
            every { detectedText } returns text
            every { captureReadiness } returns readiness
            every { close() } just Runs
        }
        fun attach(vm: SmartCameraViewModel) { vm.attach(owner, analyzer) }
    }

    @Test fun replacedPreviewDropsDelayedPhotoErrorAndReadiness() {
        val vm = SmartCameraViewModel(mockk(), mockk())
        val first = Preview()
        val second = Preview()
        first.attach(vm)
        val old = requireNotNull(vm.photoCallback(first.owner, original, false) { _, _ -> null })
        second.attach(vm)
        val active = requireNotNull(vm.photoCallback(second.owner, fresh, false) { _, _ -> null })
        assertNull(vm.photoCallback(second.owner, fresh, false) { _, _ -> null })
        first.readiness.value = CaptureReadiness.LOW_CONFIDENCE
        first.text.value = emptyList()
        old.onImageSaved(saved)
        old.onError(failed)
        vm.detach(first.owner)
        assertEquals(CameraUiState.Capturing, vm.uiState.value)
        assertEquals(CaptureReadiness.READY, vm.captureReadiness.value)
        assertSame(second.text.value, vm.detectedText.value)
        active.onImageSaved(saved)
        active.onError(failed)
        assertEquals(CameraUiState.Success(fresh), vm.uiState.value)
        second.owner.dispose()
        assertEquals(CameraUiState.Idle, vm.uiState.value)
        assertTrue(vm.detectedText.value.isEmpty())
        assertEquals(CaptureReadiness.NOT_READY, vm.captureReadiness.value)
        verify(exactly = 1) { first.analyzer.close(); second.analyzer.close() }
    }

    @Test fun suspendedCropSuccessFallbackAndFailureCannotReplaceANewerCapture() {
        for (result in listOf(Result.success(original), Result.success(null), Result.failure<Uri?>(Exception()))) {
            val vm = SmartCameraViewModel(mockk(), mockk())
            val first = Preview()
            val second = Preview()
            first.attach(vm)
            lateinit var resume: Continuation<Uri?>
            val delayed = requireNotNull(vm.photoCallback(first.owner, original, true) { _, _ ->
                suspendCoroutine { resume = it }
            })
            delayed.onImageSaved(saved)
            assertEquals(CameraUiState.Processing, vm.uiState.value)
            second.attach(vm)
            requireNotNull(vm.photoCallback(second.owner, fresh, false) { _, _ -> null }).onImageSaved(saved)
            resume.resumeWith(result)
            assertEquals(CameraUiState.Success(fresh), vm.uiState.value)
            second.owner.dispose()
        }
    }

    @Test fun currentPreviewPublishesCropOrFallbackAndRejectsDuplicateErrors() {
        for (result in listOf(fresh, null)) {
            val vm = SmartCameraViewModel(mockk(), mockk())
            val preview = Preview()
            preview.attach(vm)
            var crops = 0
            val callback = requireNotNull(vm.photoCallback(preview.owner, original, true) { _, _ -> crops++; result })
            repeat(2) { callback.onImageSaved(saved) }
            callback.onError(failed)
            assertEquals(1, crops)
            assertEquals(CameraUiState.Success(result ?: original), vm.uiState.value)
            preview.owner.dispose()
        }
    }

    @Test fun activeCropFailureReportsOnceAndIsClearedWithItsOwner() {
        val vm = SmartCameraViewModel(mockk(), mockk())
        val preview = Preview()
        preview.attach(vm)
        val callback = requireNotNull(vm.photoCallback(preview.owner, original, true) { _, _ -> error("private path") })
        callback.onImageSaved(saved)
        callback.onImageSaved(saved)
        assertEquals(CameraUiState.Error("Processing failed"), vm.uiState.value)
        preview.owner.dispose()
        assertEquals(CameraUiState.Idle, vm.uiState.value)
    }

    @Test fun manualAndBackInvalidateTheActualSmartCaptureCallbackBeforeLeaving() {
        mockkStatic(BarcodeScanning::class)
        try {
            every { BarcodeScanning.getClient(any()) } returns mockk(relaxed = true)
            val app = mockk<Application>()
            val vm = SmartCaptureViewModel(app, app)
            for (manual in listOf(true, false)) {
                val destination = CameraDestination()
                val previous = CameraAttempt()
                destination.attach(previous)
                vm.attachAnalysis(previous)
                var savedCount = 0
                var errors = 0
                var routes = 0
                val old = vm.photoCallback(previous, original, { savedCount++ }, { errors++ })
                destination.leave(if (manual) previous else null) {
                    assertFalse(vm.owns(previous))
                    routes++
                }
                val current = CameraAttempt()
                vm.attachAnalysis(current)
                vm.detachAnalysis(previous)
                vm.attachAnalysis(previous)
                vm.resetState()
                old.onImageSaved(saved)
                old.onError(failed)
                destination.leave(previous) { routes++ }
                assertEquals(SmartCaptureUiState(), vm.uiState.value)
                val callback = vm.photoCallback(current, fresh, { savedCount++ }, { errors++ })
                repeat(2) { callback.onImageSaved(saved) }
                callback.onError(failed)
                assertEquals(1, routes)
                assertEquals(1, savedCount)
                assertEquals(0, errors)
                assertEquals(fresh, vm.uiState.value.capturedImageUri)
                current.dispose()
            }
        } finally {
            unmockkStatic(BarcodeScanning::class)
        }
    }
}
