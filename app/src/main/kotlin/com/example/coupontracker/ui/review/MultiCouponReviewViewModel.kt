package com.example.coupontracker.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.usecase.ResolveCandidateReviewUseCase
import com.example.coupontracker.ui.intake.IntakePresentation
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import com.example.coupontracker.ui.intake.PersistedCandidatePresentation
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class MultiCouponReviewUiState(
    val sessionId: String? = null,
    val loading: Boolean = false,
    val candidates: List<PersistedCandidatePresentation> = emptyList(),
    val diagnostics: List<PersistedCandidatePresentation> = emptyList(),
    val message: String? = null,
    val failed: Boolean = false
)

/** Presentation-only owner for an existing durable processing session. */
@HiltViewModel
class MultiCouponReviewViewModel @Inject constructor(
    private val coordinator: CouponProcessingCoordinator,
    private val presentationAdapter: IntakePresentationAdapter,
    private val resolveCandidateReview: ResolveCandidateReviewUseCase
) : ViewModel() {
    private val _uiState = MutableStateFlow(MultiCouponReviewUiState())
    val uiState: StateFlow<MultiCouponReviewUiState> = _uiState.asStateFlow()
    private var observation: Job? = null

    fun load(sessionId: String) {
        if (_uiState.value.sessionId == sessionId && observation?.isActive == true) return
        observation?.cancel()
        observation = viewModelScope.launch {
            coordinator.observe(sessionId).collect { snapshot ->
                _uiState.value = when (val state = presentationAdapter.map(snapshot)) {
                    is IntakePresentation.Processing -> MultiCouponReviewUiState(
                        sessionId = sessionId,
                        loading = true
                    )
                    is IntakePresentation.SinglePreview -> MultiCouponReviewUiState(
                        sessionId = sessionId,
                        candidates = listOf(state.candidate)
                    )
                    is IntakePresentation.MultiPreview -> MultiCouponReviewUiState(
                        sessionId = sessionId,
                        candidates = state.candidates,
                        diagnostics = state.diagnostics
                    )
                    is IntakePresentation.ReviewRequired -> MultiCouponReviewUiState(
                        sessionId = sessionId,
                        candidates = state.candidates.filter { it.selectable },
                        diagnostics = state.candidates.filterNot { it.selectable },
                        message = state.reason
                    )
                    is IntakePresentation.Failed -> MultiCouponReviewUiState(
                        sessionId = sessionId,
                        message = state.reason,
                        failed = true
                    )
                }
            }
        }
    }

    fun reject(candidateId: String) {
        val sessionId = _uiState.value.sessionId ?: return
        viewModelScope.launch { resolveCandidateReview.reject(sessionId, candidateId) }
    }
}
