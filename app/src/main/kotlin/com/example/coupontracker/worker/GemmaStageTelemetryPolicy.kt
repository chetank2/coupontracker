package com.example.coupontracker.worker

import com.example.coupontracker.extraction.candidate.VisualDiagnostic

data class GemmaStageTelemetry(
    val gateOutcome: String,
    val gateFailureCode: String?,
    val inferenceOutcome: String,
    val inferenceFailureCode: String?,
    val inferenceLatencyMs: Long
)

object GemmaStageTelemetryPolicy {
    fun resolve(
        requested: Boolean,
        inferenceStarted: Boolean,
        diagnostic: VisualDiagnostic
    ): GemmaStageTelemetry = when {
        !requested -> GemmaStageTelemetry(
            "NOT_REQUESTED", null, "NOT_STARTED", null, 0L
        )
        !inferenceStarted -> GemmaStageTelemetry(
            "DENIED",
            diagnostic.blockReason?.name ?: diagnostic.failureCode,
            "NOT_STARTED",
            null,
            0L
        )
        else -> GemmaStageTelemetry(
            "ALLOWED",
            null,
            diagnostic.outcome.name,
            diagnostic.failureCode,
            diagnostic.latencyMs
        )
    }
}
