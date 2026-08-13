package com.example.coupontracker.domain.processing

import com.example.coupontracker.data.local.CouponProcessingSession

enum class LegacyProcessingStatus {
    RUNNING,
    EXTRACTED,
    COMPLETED,
    FAILED,
    UNKNOWN
}

/** Keeps legacy lifecycle vocabulary readable but outside candidate control state. */
object ProcessingSessionCompatibilityBoundary {
    const val LEGACY_PIPELINE_VERSION = "legacy-v1"

    fun legacyStatus(session: CouponProcessingSession): LegacyProcessingStatus? {
        if (session.pipelineVersion != LEGACY_PIPELINE_VERSION) return null
        return LegacyProcessingStatus.entries.firstOrNull { it.name == session.status }
            ?: LegacyProcessingStatus.UNKNOWN
    }

    fun isCandidateHomeQueueEligible(session: CouponProcessingSession): Boolean =
        session.pipelineVersion.startsWith("candidate-") &&
            session.status in CANDIDATE_QUEUE_STATUSES &&
            session.homeDismissedAt == null

    private val CANDIDATE_QUEUE_STATUSES = setOf(
        "ACCEPTED",
        "PROPOSING",
        "AWAITING_LAYOUT",
        "EXTRACTING",
        "REVIEW_REQUIRED",
        "FAILED"
    )
}
