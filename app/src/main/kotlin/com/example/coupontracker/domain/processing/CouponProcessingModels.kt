package com.example.coupontracker.domain.processing

import android.net.Uri
import com.example.coupontracker.BuildConfig
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import kotlinx.coroutines.flow.Flow

const val CANDIDATE_PIPELINE_VERSION = "candidate-v34"

enum class SourceType {
    SCANNER,
    GALLERY,
    SMART_CAPTURE,
    SHARE_INTENT,
    PDF_PAGE,
    BATCH,
    IMAGE_URI
}

enum class CandidatePipelineMode {
    OFF,
    SHADOW,
    AUTHORITATIVE_REVIEW_ONLY,
    AUTHORITATIVE_SINGLE,
    AUTHORITATIVE_MULTI;

    val isAuthoritative: Boolean
        get() = this == AUTHORITATIVE_REVIEW_ONLY ||
            this == AUTHORITATIVE_SINGLE ||
            this == AUTHORITATIVE_MULTI
}

data class CandidatePipelineModeResolution(
    val configuredMode: CandidatePipelineMode,
    val effectiveMode: CandidatePipelineMode,
    val downgradeReason: String? = null
)

data class CandidatePipelineReleaseGates(
    val singleAutoSaveEnabled: Boolean,
    val multiAutoSaveEnabled: Boolean
)

/** Compile-time release interlock; runtime callers cannot enable writes. */
object CandidatePipelineReleasePolicy {
    fun resolve(
        configuredMode: CandidatePipelineMode,
        requestedMode: CandidatePipelineMode,
        gates: CandidatePipelineReleaseGates = installedGates()
    ): CandidatePipelineModeResolution {
        if (requestedMode == CandidatePipelineMode.OFF || configuredMode == CandidatePipelineMode.OFF) {
            return CandidatePipelineModeResolution(
                configuredMode = configuredMode,
                effectiveMode = CandidatePipelineMode.OFF,
                downgradeReason = if (
                    requestedMode == CandidatePipelineMode.OFF && configuredMode != CandidatePipelineMode.OFF
                ) "REQUEST_DISABLED" else null
            )
        }
        if (configuredMode == CandidatePipelineMode.SHADOW || requestedMode == CandidatePipelineMode.SHADOW) {
            return CandidatePipelineModeResolution(configuredMode, CandidatePipelineMode.SHADOW)
        }
        if (configuredMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY ||
            requestedMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
        ) {
            return CandidatePipelineModeResolution(
                configuredMode,
                CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
            )
        }
        val requestedTarget = if (configuredMode == CandidatePipelineMode.AUTHORITATIVE_SINGLE ||
            requestedMode == CandidatePipelineMode.AUTHORITATIVE_SINGLE
        ) {
            CandidatePipelineMode.AUTHORITATIVE_SINGLE
        } else {
            CandidatePipelineMode.AUTHORITATIVE_MULTI
        }
        val singleOpen = gates.singleAutoSaveEnabled
        val multiOpen = gates.multiAutoSaveEnabled && singleOpen
        val effective = when {
            requestedTarget == CandidatePipelineMode.AUTHORITATIVE_SINGLE && singleOpen ->
                CandidatePipelineMode.AUTHORITATIVE_SINGLE
            requestedTarget == CandidatePipelineMode.AUTHORITATIVE_MULTI && multiOpen ->
                CandidatePipelineMode.AUTHORITATIVE_MULTI
            else -> CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
        }
        val reason = when {
            effective == requestedTarget -> null
            requestedTarget == CandidatePipelineMode.AUTHORITATIVE_MULTI ->
                "MULTI_AUTO_SAVE_RELEASE_GATE_CLOSED"
            else -> "SINGLE_AUTO_SAVE_RELEASE_GATE_CLOSED"
        }
        return CandidatePipelineModeResolution(configuredMode, effective, reason)
    }

    fun installedGates() = CandidatePipelineReleaseGates(
        singleAutoSaveEnabled = BuildConfig.CANDIDATE_SINGLE_AUTO_SAVE_ENABLED,
        multiAutoSaveEnabled = BuildConfig.CANDIDATE_MULTI_AUTO_SAVE_ENABLED
    )

}

enum class SessionStatus {
    ACCEPTED,
    PROPOSING,
    AWAITING_LAYOUT,
    EXTRACTING,
    REVIEW_REQUIRED,
    COMPLETED,
    FAILED
}

enum class CandidateStatus {
    PROPOSED,
    BOUNDARY_VALIDATED,
    READY,
    SELECTED,
    EXTRACTING,
    VALIDATED,
    COMMITTING,
    AUTO_SAVED,
    COMMITTED,
    REVIEW_REQUIRED,
    PARTIAL_ONLY,
    REJECTED,
    FAILED
}

enum class CandidateRegionType {
    CARD,
    MODAL,
    PARTIAL_CARD,
    NON_COUPON,
    FULL_IMAGE_SENTINEL
}

enum class CandidateCompleteness {
    COMPLETE,
    PARTIAL_TOP,
    PARTIAL_BOTTOM,
    OCCLUDED
}

enum class BundleValidationDecision {
    PENDING,
    ACCEPT,
    REVIEW,
    REJECT
}

const val CANDIDATE_BUNDLE_VALIDATION_VERSION = "candidate-bundle-v2"

enum class TimestampSource(val confidence: Double) {
    EXIF_HIGH(1.0),
    MEDIASTORE_MEDIUM(0.7),
    FILESYSTEM_LOW(0.35),
    IMPORT_TIME_LOW(0.1)
}

data class CouponProcessingRequest(
    val sourceUri: Uri,
    val sourceType: SourceType,
    val requestedMode: CandidatePipelineMode,
    val intakeItemKey: String? = null
)

data class CouponProcessingResult(
    val sessionId: String,
    val status: SessionStatus,
    val effectiveMode: CandidatePipelineMode,
    val detectedCandidateCount: Int,
    val committedCouponIds: List<Long>,
    val reviewCandidateCount: Int
)

data class CouponProcessingSnapshot(
    val session: CouponProcessingSession,
    val candidates: List<CouponProcessingCandidate>,
    val fieldEvidence: List<com.example.coupontracker.data.local.CouponCandidateFieldEvidence> = emptyList(),
    val boundaryEvidence: List<com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence> = emptyList()
)

enum class CouponProcessingOutcome {
    PROCESSING,
    PREVIEW,
    REVIEW,
    COMPLETED,
    FAILED
}

fun CouponProcessingSnapshot.durableOutcome(): CouponProcessingOutcome = when {
    session.status == SessionStatus.FAILED.name -> CouponProcessingOutcome.FAILED
    candidates.any { it.status == CandidateStatus.REVIEW_REQUIRED.name } ->
        CouponProcessingOutcome.REVIEW
    candidates.any { it.status == CandidateStatus.VALIDATED.name } ->
        CouponProcessingOutcome.PREVIEW
    session.status == SessionStatus.COMPLETED.name -> CouponProcessingOutcome.COMPLETED
    else -> CouponProcessingOutcome.PROCESSING
}

interface CouponProcessingCoordinator {
    suspend fun start(request: CouponProcessingRequest): CouponProcessingResult
    fun observe(sessionId: String): Flow<CouponProcessingSnapshot>
}
