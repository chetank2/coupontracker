package com.example.coupontracker.ui.modelsettings

import android.net.Uri
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.data.preferences.SecureWriteResult
import com.example.coupontracker.llm.DownloadProgress
import com.example.coupontracker.llm.DownloadResult
import com.example.coupontracker.llm.ModelDownloadManager
import com.example.coupontracker.llm.gemma.*
import com.example.coupontracker.model.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class ModelImportViewModelGemmaSetupTest {
    private val imports = mockk<ModelImportManager>(relaxed = true)
    private val downloads = mockk<ModelDownloadManager>()
    private val prefs = mockk<SecurePreferencesManager>(relaxed = true)
    private val runtime = mockk<GemmaVisionRuntime>(relaxed = true)
    private val control = mockk<GemmaVisionControl>()
    private val vision = mockk<CouponVisionModelStore>()
    private val ready = GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.READY, "OK")

    @Before fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        every { vision.selection } returns VisionSelection()
        every { imports.isGemmaVisionInstalled() } returns true
        every { imports.getGemmaVisionManifest() } returns null
        every { runtime.currentHealth() } returns ready
        every { control.current() } returns GemmaVisionControlSnapshot(
            GemmaVisionControlState.DISABLED, GemmaVisionControlReason.DISABLED_BY_USER
        )
        every { prefs.setGemmaVisionVerifierEnabled(false) } returns SecureWriteResult.SUCCESS
    }

    @After fun reset() = Dispatchers.resetMain()

    private fun create() = ModelImportViewModel(
        imports, downloads, prefs, runtime, mockk { every { installed } returns null }, control, vision
    )

    @Test fun checkFailureAndTimeoutDisableVerificationAndPermitRetry() = runTest {
        val vm = create()
        coEvery { runtime.runHealthCheck() } throws IllegalStateException()
        vm.runGemmaVisionHealthCheck()
        vm.runGemmaVisionHealthCheck()
        assertTrue(vm.uiState.value.gemmaRuntimeCheckRunning)
        runCurrent()
        assertEquals(VisionStatus.FAILED, vm.uiState.value.status())
        coVerify(exactly = 1) { runtime.runHealthCheck() }
        coEvery { runtime.runHealthCheck() } coAnswers { withTimeout(1) { delay(10); ready } }
        vm.runGemmaVisionHealthCheck()
        advanceUntilIdle()
        assertEquals(VisionStatus.FAILED, vm.uiState.value.status())
        verify(exactly = 2) { prefs.setGemmaVisionVerifierEnabled(false) }
        coEvery { runtime.runHealthCheck() } returns ready
        vm.runGemmaVisionHealthCheck()
        runCurrent()
        assertEquals(VisionStatus.OFF, vm.uiState.value.status())
        verify(exactly = 0) { prefs.setGemmaVisionVerifierEnabled(true) }
    }

    @Test fun staleToggleAfterFailureDoesNotEnableAndControlExceptionsAreRecoverable() = runTest {
        val vm = create()
        coEvery { runtime.runHealthCheck() } throws IllegalStateException()
        vm.runGemmaVisionHealthCheck()
        runCurrent()
        vm.setGemmaVisionEnabled(true)
        verify(exactly = 0) { control.setEnabled(true) }
        coEvery { runtime.runHealthCheck() } returns ready
        vm.runGemmaVisionHealthCheck()
        runCurrent()
        every { control.setEnabled(true) } throws IllegalStateException()
        vm.setGemmaVisionEnabled(true)
        assertEquals(VisionStatus.UNAVAILABLE, vm.uiState.value.status())
        assertEquals(SetupNotice.SETTINGS, vm.uiState.value.notice())
    }

    @Test fun failedCheckCannotClaimDisabledWhenSecureSettingsFail() = runTest {
        val vm = create()
        every { prefs.setGemmaVisionVerifierEnabled(false) } returns SecureWriteResult.REJECTED
        coEvery { runtime.runHealthCheck() } returns ready.copy(state = GemmaVisionRuntimeState.FAILED)
        vm.runGemmaVisionHealthCheck()
        runCurrent()
        assertEquals(VisionStatus.FAILED, vm.uiState.value.status())
        assertEquals(SetupNotice.SETTINGS, vm.uiState.value.notice())
        every { control.current() } throws IllegalStateException()
        coEvery { runtime.runHealthCheck() } returns ready
        vm.runGemmaVisionHealthCheck()
        runCurrent()
        assertEquals(VisionStatus.UNAVAILABLE, vm.uiState.value.status())
        assertEquals(SetupNotice.SETTINGS, vm.uiState.value.notice())
    }

    @Test fun restrictedDownloadAndThrownErrorsClearProgressAndAllowAnotherAttempt() = runTest {
        every { imports.isGemmaVisionInstalled() } returns false
        val vm = create()
        val progress = slot<(DownloadProgress) -> Unit>()
        coEvery { downloads.downloadGemmaVisionModel(capture(progress)) } returns DownloadResult.Error("HTTP 401")
        vm.downloadGemmaVisionModel()
        vm.downloadGemmaVisionModel()
        runCurrent()
        coVerify(exactly = 1) { downloads.downloadGemmaVisionModel(any()) }
        assertEquals(SetupNotice.ACCESS, vm.uiState.value.notice())
        assertFalse(vm.uiState.value.isImporting)
        coEvery { downloads.downloadGemmaVisionModel(any()) } throws java.io.IOException()
        vm.downloadGemmaVisionModel()
        progress.captured(DownloadProgress(71, "Late"))
        assertEquals(0, vm.uiState.value.importProgress)
        runCurrent()
        assertFalse(vm.uiState.value.isImporting)
        assertEquals(SetupNotice.VISION_FAILED, vm.uiState.value.notice())
        coEvery { imports.importGemmaVisionModel(any(), any()) } throws java.io.IOException()
        vm.importGemmaVisionModel(mockk<Uri>())
        runCurrent()
        assertFalse(vm.uiState.value.isImporting)
        every { imports.isGemmaVisionInstalled() } returns true
        every { runtime.currentHealth() } returns ready.copy(state = GemmaVisionRuntimeState.NOT_TESTED)
        coEvery { downloads.downloadGemmaVisionModel(any()) } returns DownloadResult.Success(3100f, "1")
        vm.downloadGemmaVisionModel()
        runCurrent()
        assertNull(vm.uiState.value.notice())
        assertEquals(VisionStatus.UNCHECKED, vm.uiState.value.status())
    }

    @Test fun failedInitialProbeAndCancelledCheckNeverStrandProgress() = runTest {
        every { runtime.currentHealth() } throws IllegalStateException()
        val vm = create()
        assertFalse(vm.uiState.value.status().ready)
        every { runtime.currentHealth() } returns ready
        vm.checkInstalledModel()
        coEvery { runtime.runHealthCheck() } throws CancellationException()
        vm.runGemmaVisionHealthCheck()
        runCurrent()
        assertFalse(vm.uiState.value.gemmaRuntimeCheckRunning)
        assertNull(vm.uiState.value.notice())
    }
}
