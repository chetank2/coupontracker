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
import com.example.coupontracker.llm.gemma.GemmaVisionControlState
import com.example.coupontracker.llm.gemma.GemmaVisionControlReason
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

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
    private val gemmaVisionControl: GemmaVisionControl
) : ViewModel() {

    private val _uiState = MutableStateFlow(ModelImportUiState())
    val uiState: StateFlow<ModelImportUiState> = _uiState.asStateFlow()

    init {
        checkInstalledModel()
    }

    fun checkInstalledModel() {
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

    fun importGemmaVisionModel(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isImporting = true,
                importProgress = 0,
                importMessage = "Starting Gemma Vision import...",
                importError = null
            )

            val result = modelImportManager.importGemmaVisionModel(uri) { progress ->
                _uiState.value = _uiState.value.copy(
                    importProgress = progress.percent,
                    importMessage = progress.message
                )
            }

            when (result) {
                is ImportResult.Success -> {
                    gemmaVisionRuntime.invalidateHealth()
                    val health = gemmaVisionRuntime.currentHealth()
                    _uiState.value = _uiState.value.copy(
                        isImporting = false,
                        isGemmaVisionInstalled = true,
                        gemmaVisionInfo = result.manifest,
                        gemmaVisionSizeMB = result.sizeMB,
                        gemmaRuntimeState = health.state,
                        gemmaRuntimeMessage = health.message,
                        importProgress = 100,
                        importMessage = "Gemma Vision import complete"
                    )
                }
                is ImportResult.Failed -> {
                    _uiState.value = _uiState.value.copy(
                        isImporting = false,
                        importError = result.reason
                    )
                }
                else -> {}
            }
        }
    }

    fun deleteGemmaVisionModel() {
        viewModelScope.launch {
            val deleted = modelImportManager.deleteGemmaVisionModel()
            if (deleted) gemmaVisionRuntime.invalidateHealth()
            _uiState.value = _uiState.value.afterGemmaDelete(deleted)
        }
    }

    fun setGemmaVisionEnabled(enabled: Boolean) {
        val control = gemmaVisionControl.setEnabled(enabled)
        _uiState.value = _uiState.value.copy(
            gemmaControlState = control.state,
            gemmaControlReason = control.reason,
            importError = if (enabled && control.state != GemmaVisionControlState.ENABLED) {
                "Gemma Vision cannot be enabled: ${control.reason.name.lowercase().replace('_', ' ')}"
            } else null
        )
    }

    fun runGemmaVisionHealthCheck() {
        if (!_uiState.value.isGemmaVisionInstalled || _uiState.value.gemmaRuntimeCheckRunning) return
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                _uiState.value = _uiState.value.copy(
                    gemmaRuntimeCheckRunning = true,
                    gemmaRuntimeMessage = "Testing image inference..."
                )
            }
            val health = gemmaVisionRuntime.runHealthCheck()
            if (health.state != GemmaVisionRuntimeState.READY) {
                if (securePreferencesManager.setGemmaVisionVerifierEnabled(false) != SecureWriteResult.SUCCESS) {
                    withContext(Dispatchers.Main) {
                        _uiState.value = _uiState.value.copy(
                            importError = "Could not disable Gemma verification because secure settings are unavailable."
                        )
                    }
                }
            }
            withContext(Dispatchers.Main) {
                val control = gemmaVisionControl.current()
                _uiState.value = _uiState.value.copy(
                    gemmaRuntimeCheckRunning = false,
                    gemmaRuntimeState = health.state,
                    gemmaRuntimeMessage = health.message,
                    gemmaControlState = control.state,
                    gemmaControlReason = control.reason
                )
            }
        }
    }

    fun downloadGemmaVisionModel() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    _uiState.value = _uiState.value.copy(
                        isImporting = true,
                        importProgress = 0,
                        importMessage = "Starting Gemma Vision download...",
                        importError = null
                    )
                }

                val result = modelDownloadManager.downloadGemmaVisionModel { progress ->
                    viewModelScope.launch(Dispatchers.Main) {
                        _uiState.value = _uiState.value.copy(
                            importProgress = progress.progressPercent.coerceAtLeast(0),
                            importMessage = progress.statusMessage
                        )
                    }
                }

                when (result) {
                    is com.example.coupontracker.llm.DownloadResult.Success -> {
                        gemmaVisionRuntime.invalidateHealth()
                        withContext(Dispatchers.Main) {
                            _uiState.value = _uiState.value.copy(
                                isImporting = false,
                                isGemmaVisionInstalled = true,
                                gemmaVisionInfo = modelImportManager.getGemmaVisionManifest(),
                                gemmaVisionSizeMB = result.modelSizeMB.toInt(),
                                importProgress = 100,
                                importMessage = "Gemma Vision download complete"
                            )
                            checkInstalledModel()
                        }
                    }
                    is com.example.coupontracker.llm.DownloadResult.Error -> {
                        withContext(Dispatchers.Main) {
                            _uiState.value = _uiState.value.copy(
                                isImporting = false,
                                importError = result.message
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("ModelImportViewModel", "Gemma Vision download failed", e)
                withContext(Dispatchers.Main) {
                    _uiState.value = _uiState.value.copy(
                        isImporting = false,
                        importError = "Gemma Vision download failed: ${e.message}"
                    )
                }
            }
        }
    }
}
