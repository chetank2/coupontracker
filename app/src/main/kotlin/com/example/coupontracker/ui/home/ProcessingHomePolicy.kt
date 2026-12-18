package com.example.coupontracker.ui.home

import com.example.coupontracker.data.local.CouponProcessingSession

enum class ProcessingHomeClassification {
    LIVE,
    ACTION_REQUIRED,
    HIDDEN
}

enum class ProcessingHomeAction {
    REVIEW,
    CHECK_AREA,
    RETRY,
    REMOVE
}

/** Single Home-facing classification for durable candidate processing sessions. */
object ProcessingHomePolicy {
    val authoritativeModes = setOf(
        "AUTHORITATIVE_REVIEW_ONLY",
        "AUTHORITATIVE_SINGLE",
        "AUTHORITATIVE_MULTI"
    )
    val liveStatuses = setOf("ACCEPTED", "PROPOSING", "AWAITING_LAYOUT", "EXTRACTING")
    val actionRequiredStatuses = setOf("REVIEW_REQUIRED", "FAILED")

    fun classify(session: CouponProcessingSession): ProcessingHomeClassification {
        if (!session.pipelineVersion.startsWith("candidate-") ||
            session.effectiveMode !in authoritativeModes ||
            session.homeDismissedAt != null
        ) {
            return ProcessingHomeClassification.HIDDEN
        }
        return when (session.status) {
            in liveStatuses -> ProcessingHomeClassification.LIVE
            in actionRequiredStatuses -> ProcessingHomeClassification.ACTION_REQUIRED
            else -> ProcessingHomeClassification.HIDDEN
        }
    }

    fun uniqueSessions(sessions: List<CouponProcessingSession>): List<CouponProcessingSession> = sessions
        .sortedWith(
            compareByDescending<CouponProcessingSession> { it.updatedAt }
                .thenByDescending { it.createdAt }
        )
        .distinctBy { it.sourceContentHash ?: "session:${it.sessionId}" }

    fun actions(
        status: String,
        readyCandidateCount: Int,
        hasRemainingArea: Boolean = false,
        removable: Boolean = false,
    ): Set<ProcessingHomeAction> = buildSet {
        when {
            status == "REVIEW_REQUIRED" && readyCandidateCount > 0 ->
                add(ProcessingHomeAction.REVIEW)
            status == "REVIEW_REQUIRED" && readyCandidateCount == 0 && hasRemainingArea ->
                add(ProcessingHomeAction.CHECK_AREA)
            status in actionRequiredStatuses -> {
                add(ProcessingHomeAction.RETRY)
                if (removable && readyCandidateCount == 0 && !hasRemainingArea) add(ProcessingHomeAction.REMOVE)
            }
            else -> Unit
        }
    }
}
