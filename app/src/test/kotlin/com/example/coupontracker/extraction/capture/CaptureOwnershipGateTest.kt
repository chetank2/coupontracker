package com.example.coupontracker.extraction.capture

import com.example.coupontracker.ml.ScreenshotClassifier
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureOwnershipGateTest {
    private val gate = CaptureOwnershipGate()

    @Test
    fun `blocks mixed modal no-code screenshot before full-image OCR`() {
        val decision = gate.evaluate(
            quickOcrText = """
                My vouchers
                Scratch & win
                UNI GOLDX CARD
                Zero Forex Card
                NO CODE NEEDED
                CLAIM NOW >
                BE 10X
                Free AI Webinar
                NO CODE NEEDED
                CLAIM NOW >
                MAKEMYTRIP FLIGHTS
                Flat 15% off
                FLYMART
            """.trimIndent(),
            classification = ScreenshotClassifier.ClassificationResult(
                type = ScreenshotClassifier.ScreenshotType.SINGLE_SCREENSHOT,
                confidence = 0.8f,
                indicators = mapOf(
                    "couponIndicatorUniqueCount" to 2,
                    "couponIndicatorCount" to 5,
                    "codeCount" to 0,
                    "uniqueCodeCount" to 0,
                    "sectionMarkerCount" to 0,
                    "ctaTokenCount" to 0
                )
            )
        )

        assertTrue(decision is CaptureOwnershipGateDecision.BlockFullImageExtraction)
        assertTrue((decision as CaptureOwnershipGateDecision.BlockFullImageExtraction).reason.contains("ownership_not_proven"))
        assertTrue(decision.reason.contains("noCodeRows=2"))
        assertTrue(decision.reason.contains("actionRows=2"))
    }

    @Test
    fun `allows clean single screenshot evidence`() {
        val decision = gate.evaluate(
            quickOcrText = """
                BE 10X
                Free AI Webinar
                NO CODE NEEDED
                Claim Now
            """.trimIndent(),
            classification = ScreenshotClassifier.ClassificationResult(
                type = ScreenshotClassifier.ScreenshotType.SINGLE_SCREENSHOT,
                confidence = 0.8f,
                indicators = mapOf(
                    "couponIndicatorUniqueCount" to 1,
                    "couponIndicatorCount" to 1,
                    "codeCount" to 0,
                    "uniqueCodeCount" to 0,
                    "sectionMarkerCount" to 0,
                    "ctaTokenCount" to 0
                )
            )
        )

        assertTrue(decision is CaptureOwnershipGateDecision.Allow)
    }
}
