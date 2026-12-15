package com.example.coupontracker.worker

import com.example.coupontracker.extraction.candidate.VisualDiagnostic
import com.example.coupontracker.extraction.candidate.VisualDiagnosticOutcome
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GemmaStageTelemetryPolicyTest {
    @Test
    fun `disabled requested gate is denied without inference start`() {
        val telemetry = GemmaStageTelemetryPolicy.resolve(
            requested = true,
            inferenceStarted = false,
            diagnostic = VisualDiagnostic(
                VisualDiagnosticOutcome.DISABLED,
                failureCode = "GEMMA_GATE_USER_DISABLED",
                blockReason = GemmaVisionBlockReason.USER_DISABLED
            )
        )

        assertEquals("DENIED", telemetry.gateOutcome)
        assertEquals("USER_DISABLED", telemetry.gateFailureCode)
        assertEquals("NOT_STARTED", telemetry.inferenceOutcome)
        assertNull(telemetry.inferenceFailureCode)
        assertEquals(0L, telemetry.inferenceLatencyMs)
    }

    @Test
    fun `unavailable model keeps typed denial reason and no inference`() {
        val telemetry = GemmaStageTelemetryPolicy.resolve(
            requested = true,
            inferenceStarted = false,
            diagnostic = VisualDiagnostic(
                VisualDiagnosticOutcome.UNAVAILABLE,
                blockReason = GemmaVisionBlockReason.MODEL_NOT_INSTALLED
            )
        )

        assertEquals("DENIED", telemetry.gateOutcome)
        assertEquals("MODEL_NOT_INSTALLED", telemetry.gateFailureCode)
        assertEquals("NOT_STARTED", telemetry.inferenceOutcome)
    }

    @Test
    fun `recovery required keeps typed denial reason and no inference`() {
        val telemetry = GemmaStageTelemetryPolicy.resolve(
            requested = true,
            inferenceStarted = false,
            diagnostic = VisualDiagnostic(
                VisualDiagnosticOutcome.UNAVAILABLE,
                blockReason = GemmaVisionBlockReason.RECOVERY_REQUIRED
            )
        )

        assertEquals("DENIED", telemetry.gateOutcome)
        assertEquals("RECOVERY_REQUIRED", telemetry.gateFailureCode)
        assertEquals("NOT_STARTED", telemetry.inferenceOutcome)
    }

    @Test
    fun `only started inference has allowed gate and model outcome`() {
        val telemetry = GemmaStageTelemetryPolicy.resolve(
            requested = true,
            inferenceStarted = true,
            diagnostic = VisualDiagnostic(VisualDiagnosticOutcome.SUCCESS_WITH_RESULT, latencyMs = 42L)
        )

        assertEquals("ALLOWED", telemetry.gateOutcome)
        assertEquals("SUCCESS_WITH_RESULT", telemetry.inferenceOutcome)
        assertEquals(42L, telemetry.inferenceLatencyMs)
    }
}
