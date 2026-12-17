package com.example.coupontracker.ui.modelsettings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.data.preferences.SecureWriteResult
import com.example.coupontracker.model.*
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationException
import com.example.coupontracker.llm.gemma.GemmaVisionControlState
import com.example.coupontracker.llm.gemma.GemmaVisionControlReason
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.example.coupontracker.llm.DownloadResult
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeHealth
import javax.inject.Inject

data class VisionChoiceState(
    val selection: VisionSelection,
    val enabled: Boolean,
    val progress: String? = null,
    val message: String? = null
)

data class ModelChoiceState(
    val model: CouponTextModel?,
    val progress: String? = null,
    val error: String? = null,
    val cancelled: Boolean = false,
)

data class ModelImportUiState(
    val isGemmaVisionInstalled: Boolean = false,
    val gemmaVisionInfo: ModelManifest? = null,
    val gemmaVisionSizeMB: Int = 0,
    val isImporting: Boolean = false,
    val importProgress: Int = 0,
    val importMessage: String = "",
    val importError: String? = null,
    val gemmaRuntimeState: GemmaVisionRuntimeState = GemmaVisionRuntimeState.NOT_INSTALLED,
    val gemmaRuntimeMessage: String = "",
    val gemmaRuntimeCheckRunning: Boolean = false,
    val gemmaControlState: GemmaVisionControlState = GemmaVisionControlState.UNAVAILABLE,
    val gemmaControlReason: GemmaVisionControlReason = GemmaVisionControlReason.MODEL_NOT_INSTALLED
)

internal fun ModelImportUiState.afterGemmaDelete(deleted: Boolean): ModelImportUiState =
    if (deleted) {
        copy(
            isGemmaVisionInstalled = false,
            gemmaVisionInfo = null,
            gemmaVisionSizeMB = 0,
            importError = null
        )
    } else {
        copy(importError = "Gemma Vision deletion was incomplete. Please retry.")
    }

@HiltViewModel
class ModelImportViewModel @Inject constructor(
    private val modelImportManager: ModelImportManager,
    private val modelDownloadManager: com.example.coupontracker.llm.ModelDownloadManager,
    private val securePreferencesManager: SecurePreferencesManager,
    private val gemmaVisionRuntime: GemmaVisionRuntime,
    private val couponModels: CouponModelStore,
    private val gemmaVisionControl: GemmaVisionControl,
    private val visionModels: CouponVisionModelStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModelImportUiState())
    val uiState: StateFlow<ModelImportUiState> = _uiState.asStateFlow()

    private var installJob: Job? = null
    private val _choice = MutableStateFlow(ModelChoiceState(couponModels.installed))
    val choice = _choice.asStateFlow()

    private fun visionState(message: String? = null) = VisionChoiceState(
        visionModels.selection, securePreferencesManager.isGemmaVisionVerifierEnabled(), message = message
    )
    private val _visionChoice = MutableStateFlow(visionState())
    val visionChoice = _visionChoice.asStateFlow()

    fun addVision(url: String, uri: Uri?, checksum: String, role: VisionCapability) = changeVision {
        visionModels.add(url, uri, checksum, role, it)
    }

    fun recheckVision(role: VisionCapability) = changeVision { visionModels.recheck(role, it) }

    fun useDefaultVision(remove: Boolean) = changeVision { visionModels.useDefault(remove) }

    fun setCustomVisionEnabled(enabled: Boolean) {
        if (!visionModels.selection.custom || installJob?.isActive == true) return
        val saved = securePreferencesManager.setGemmaVisionVerifierEnabled(enabled)
        _visionChoice.value = visionState(if (saved == SecureWriteResult.SUCCESS) null else "Couldn’t save image preferences.")
    }

    private fun changeVision(action: suspend ((String) -> Unit) -> Unit) {
        if (installJob?.isActive == true || uiState.value.isImporting || uiState.value.gemmaRuntimeCheckRunning) return
        installJob = viewModelScope.launch {
            _visionChoice.value = visionState().copy(progress = "Preparing…")
            var message: String? = null
            try {
                action { status -> _visionChoice.update { it.copy(progress = status) } }
            } catch (cancel: CancellationException) {
                message = "Setup cancelled."
                throw cancel
            } catch (error: ModelInputException) {
                message = error.message
            } catch (_: java.io.IOException) {
                message = "Check the file, link and free storage. For gated downloads, use Files."
            } catch (_: Exception) {
                message = "Couldn’t use this model. Check the file or try a smaller model."
            } finally {
                _visionChoice.value = visionState(message)
                checkInstalledModel()
            }
        }
    }

    fun addModel(url: String, checksum: String, uri: Uri? = null) = changeModel { progress ->
        if (uri == null) couponModels.download(url, checksum, progress)
        else couponModels.importFile(uri, checksum, progress)
    }

    fun cancelInstall() = installJob?.cancel()

    fun selectModel(custom: Boolean) = changeModel { couponModels.select(custom) }

    fun removeModel() = changeModel { couponModels.remove() }

    private fun changeModel(action: suspend ((String) -> Unit) -> Unit) {
        if (setupBusy()) return
        installJob = viewModelScope.launch {
            _choice.value = ModelChoiceState(couponModels.installed, progress = "Preparing…")
            var failure: String? = null
            var wasCancelled = false
            try {
                action { status -> _choice.update { it.copy(progress = status) } }
            } catch (cancelled: CancellationException) {
                wasCancelled = true
                throw cancelled
            } catch (error: ModelInputException) {
                failure = error.message
            } catch (_: GemmaVisionGenerationException) {
                failure = "Compatibility check failed. The model couldn’t return a valid coupon line number. Try another instruction model."
            } catch (_: java.io.IOException) {
                failure = "Check the link, file access and free space. For gated models, use Files."
            } catch (_: Exception) {
                failure = "Couldn’t run this model. Check device support or try a smaller model."
            } finally {
                _choice.value = ModelChoiceState(couponModels.installed, error = failure, cancelled = wasCancelled)
            }
        }
    }

    init {
        checkInstalledModel()
    }

    private fun setupBusy() = installJob?.isActive == true || uiState.value.isImporting ||
        uiState.value.gemmaRuntimeCheckRunning

    fun checkInstalledModel() {
        try {
            refreshGemma()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            _uiState.update {
                it.copy(
                    gemmaRuntimeState = GemmaVisionRuntimeState.FAILED,
                    gemmaControlState = GemmaVisionControlState.UNAVAILABLE,
                    importError = "Could not read model settings."
                )
            }
        }
    }

    private fun refreshGemma() {
        val gemmaInstalled = modelImportManager.isGemmaVisionInstalled()
        val gemmaInfo = if (gemmaInstalled) modelImportManager.getGemmaVisionManifest() else null
        val gemmaSizeMB = if (gemmaInstalled) modelImportManager.getGemmaVisionSizeMB() else 0
        val gemmaHealth = gemmaVisionRuntime.currentHealth()
        val gemmaControl = gemmaVisionControl.current()
        _uiState.value = _uiState.value.copy(
            isGemmaVisionInstalled = gemmaInstalled,
            gemmaVisionInfo = gemmaInfo,
            gemmaVisionSizeMB = gemmaSizeMB,
            gemmaRuntimeState = gemmaHealth.state,
            gemmaRuntimeMessage = gemmaHealth.message,
            gemmaControlState = gemmaControl.state,
            gemmaControlReason = gemmaControl.reason
        )
    }

    fun importGemmaVisionModel(uri: Uri) = installGemma { progress ->
        when (val result = modelImportManager.importGemmaVisionModel(uri) { progress(it.percent) }) {
            is ImportResult.Success -> null
            is ImportResult.Failed -> result.reason
            is ImportResult.Progress -> "Incomplete model import"
        }
    }

    fun downloadGemmaVisionModel() = installGemma { progress ->
        when (val result = modelDownloadManager.downloadGemmaVisionModel { progress(it.progressPercent) }) {
            is DownloadResult.Success -> null
            is DownloadResult.Error -> result.message
        }
    }

    // Both managers own their IO dispatch. Only the current operation may publish progress.
    private fun installGemma(install: suspend ((Int) -> Unit) -> String?) {
        if (setupBusy() || visionChoice.value.selection.custom) return
        _uiState.update { it.copy(isImporting = true, importProgress = 0, importError = null) }
        viewModelScope.launch {
            val owner = currentCoroutineContext()[Job]!!
            try {
                val error = install { percent ->
                    _uiState.update {
                        if (owner.isActive && it.isImporting) it.copy(importProgress = percent.coerceIn(0, 100))
                        else it
                    }
                }
                currentCoroutineContext().ensureActive()
                if (error == null) {
                    gemmaVisionRuntime.invalidateHealth()
                    checkInstalledModel()
                } else {
                    _uiState.update { it.copy(importError = error) }
                }
            } catch (_: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                _uiState.update { it.copy(importError = "Setup timed out.") }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _uiState.update { it.copy(importError = "Setup failed.") }
            } finally {
                _uiState.update { it.copy(isImporting = false, importProgress = 0) }
            }
        }
    }

    fun deleteGemmaVisionModel() {
        if (setupBusy()) return
        viewModelScope.launch {
            val deleted = modelImportManager.deleteGemmaVisionModel()
            if (deleted) gemmaVisionRuntime.invalidateHealth()
            _uiState.value = _uiState.value.afterGemmaDelete(deleted)
        }
    }

    fun setGemmaVisionEnabled(enabled: Boolean) {
        if (setupBusy()) return
        if (enabled && uiState.value.gemmaRuntimeState != GemmaVisionRuntimeState.READY) return
        val control = try {
            gemmaVisionControl.setEnabled(enabled)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            _uiState.update {
                it.copy(
                    gemmaControlState = GemmaVisionControlState.UNAVAILABLE,
                    gemmaControlReason = GemmaVisionControlReason.SECURE_SETTING_WRITE_FAILED,
                    importError = "Secure settings unavailable."
                )
            }
            return
        }
        _uiState.value = _uiState.value.copy(
            gemmaControlState = control.state,
            gemmaControlReason = control.reason,
            importError = if (enabled && control.state != GemmaVisionControlState.ENABLED) {
                "Gemma Vision cannot be enabled: ${control.reason.name.lowercase().replace('_', ' ')}"
            } else null
        )
    }

    fun runGemmaVisionHealthCheck() {
        if (setupBusy() || !uiState.value.isGemmaVisionInstalled || visionChoice.value.selection.custom) return
        _uiState.update { it.copy(gemmaRuntimeCheckRunning = true, importError = null) }
        viewModelScope.launch {
            try {
                val health = try {
                    gemmaVisionRuntime.runHealthCheck()
                } catch (_: TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                    GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.FAILED, "Image check timed out.")
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.FAILED, "Image check failed.")
                }
                currentCoroutineContext().ensureActive()
                _uiState.update {
                    it.copy(
                        gemmaRuntimeState = health.state,
                        gemmaRuntimeMessage = health.message,
                        gemmaControlState = GemmaVisionControlState.UNAVAILABLE,
                        gemmaControlReason = GemmaVisionControlReason.HEALTH_CHECK_FAILED
                    )
                }
                if (health.state != GemmaVisionRuntimeState.READY) {
                    if (securePreferencesManager.setGemmaVisionVerifierEnabled(false) != SecureWriteResult.SUCCESS) {
                        _uiState.update { it.copy(gemmaControlReason = GemmaVisionControlReason.SECURE_SETTING_WRITE_FAILED) }
                    }
                } else {
                    val control = gemmaVisionControl.current()
                    _uiState.update { it.copy(gemmaControlState = control.state, gemmaControlReason = control.reason) }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _uiState.update { it.copy(importError = "Secure settings unavailable.") }
            } finally {
                _uiState.update { it.copy(gemmaRuntimeCheckRunning = false) }
            }
        }
    }
}
