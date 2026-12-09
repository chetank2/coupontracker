package com.example.coupontracker.ui.review

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.usecase.SubmitUserCropOutcome
import com.example.coupontracker.domain.usecase.SubmitUserCropUseCase
import com.example.coupontracker.extraction.candidate.PixelBounds
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class UserCropUiState(
    val sourceUri: String? = null,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val revision: Int = 0,
    val left: Float = 0.08f,
    val top: Float = 0.08f,
    val right: Float = 0.92f,
    val bottom: Float = 0.92f,
    val submitted: Boolean = false,
    val routeValid: Boolean = true,
    val error: String? = null
)

@HiltViewModel
class UserCropViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sessionDao: CouponProcessingSessionDao,
    private val submitUserCrop: SubmitUserCropUseCase
) : ViewModel() {
    private val sessionId = requireNotNull(savedStateHandle.get<String>("sessionId"))
    private val expectedRevision = requireNotNull(savedStateHandle.get<Int>("expectedRevision"))
    private val _uiState = MutableStateFlow(UserCropUiState())
    val uiState: StateFlow<UserCropUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val session = sessionDao.getById(sessionId) ?: return@launch
            _uiState.value = _uiState.value.copy(
                sourceUri = session.normalizedSourceUri,
                sourceWidth = session.sourceWidth ?: 0,
                sourceHeight = session.sourceHeight ?: 0,
                revision = expectedRevision,
                error = if (session.layoutRevision == expectedRevision) {
                    null
                } else {
                    "This crop request is stale. Reopen the processing session."
                },
                routeValid = session.layoutRevision == expectedRevision
            )
        }
    }

    fun update(left: Float, top: Float, right: Float, bottom: Float) {
        _uiState.value = _uiState.value.copy(
            left = left.coerceIn(0f, right - MIN_GAP),
            top = top.coerceIn(0f, bottom - MIN_GAP),
            right = right.coerceIn(left + MIN_GAP, 1f),
            bottom = bottom.coerceIn(top + MIN_GAP, 1f),
            error = if (_uiState.value.routeValid) null else _uiState.value.error
        )
    }

    fun submit() {
        val state = _uiState.value
        if (state.sourceWidth <= 0 || state.sourceHeight <= 0 || state.error != null) return
        viewModelScope.launch {
            runCatching {
                submitUserCrop(
                    sessionId = sessionId,
                    expectedRevision = state.revision,
                    requestedBounds = PixelBounds(
                        (state.left * state.sourceWidth).toInt(),
                        (state.top * state.sourceHeight).toInt(),
                        (state.right * state.sourceWidth).toInt(),
                        (state.bottom * state.sourceHeight).toInt()
                    )
                )
            }.onSuccess { result ->
                when (result.outcome) {
                    SubmitUserCropOutcome.CREATED, SubmitUserCropOutcome.EXISTING -> {
                        _uiState.value = _uiState.value.copy(submitted = true, error = null)
                    }
                    SubmitUserCropOutcome.SUPERSEDED -> {
                        _uiState.value = _uiState.value.copy(
                            routeValid = false,
                            error = result.reason
                                ?: "This crop request is stale. Reopen the processing session."
                        )
                    }
                    SubmitUserCropOutcome.INVALID, SubmitUserCropOutcome.LEGACY_UNSUPPORTED -> {
                        _uiState.value = _uiState.value.copy(
                            error = result.reason ?: "This session cannot accept a crop."
                        )
                    }
                }
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(error = error.message ?: "Crop failed")
            }
        }
    }

    private companion object { const val MIN_GAP = 0.05f }
}
