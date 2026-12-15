package com.example.coupontracker.extraction.capture

import com.example.coupontracker.ml.ScreenshotClassifier

internal class CaptureOwnershipGate {
    fun evaluate(
        quickOcrText: String,
        classification: ScreenshotClassifier.ClassificationResult
    ): CaptureOwnershipGateDecision {
        val uniqueIndicators = classification.indicators["couponIndicatorUniqueCount"] as? Int ?: 0
        val totalIndicators = classification.indicators["couponIndicatorCount"] as? Int ?: 0
        val codeCount = classification.indicators["codeCount"] as? Int ?: 0
        val uniqueCodeCount = classification.indicators["uniqueCodeCount"] as? Int ?: 0
        val sectionMarkerCount = classification.indicators["sectionMarkerCount"] as? Int ?: 0
        val ctaTokenCount = classification.indicators["ctaTokenCount"] as? Int ?: 0
        val noCodeRows = NO_CODE_REGEX.findAll(quickOcrText).count()
        val offerRows = OFFER_REGEX.findAll(quickOcrText).count()
        val actionRows = ACTION_REGEX.findAll(quickOcrText).count()

        val mixedEvidence =
            uniqueCodeCount > 1 ||
                codeCount > 1 ||
                sectionMarkerCount >= 3 ||
                noCodeRows >= 1 && (codeCount >= 1 || offerRows >= 2) ||
                noCodeRows >= 2 && (offerRows >= 1 || actionRows >= 2) ||
                noCodeRows >= 1 && offerRows >= 1 && actionRows >= 2 ||
                uniqueIndicators >= 4 && totalIndicators >= 6 && ctaTokenCount >= 1

        return if (
            classification.type != ScreenshotClassifier.ScreenshotType.CAMERA_CAPTURE &&
            mixedEvidence
        ) {
            CaptureOwnershipGateDecision.BlockFullImageExtraction(
                reason = buildString {
                    append("ownership_not_proven")
                    append("; uniqueIndicators=").append(uniqueIndicators)
                    append("; totalIndicators=").append(totalIndicators)
                    append("; codeCount=").append(codeCount)
                    append("; uniqueCodeCount=").append(uniqueCodeCount)
                    append("; sectionMarkers=").append(sectionMarkerCount)
                    append("; noCodeRows=").append(noCodeRows)
                    append("; offerRows=").append(offerRows)
                    append("; actionRows=").append(actionRows)
                }
            )
        } else {
            CaptureOwnershipGateDecision.Allow
        }
    }

    private companion object {
        private val NO_CODE_REGEX = Regex("""\bno\s+code\s+(?:needed|required)\b""", RegexOption.IGNORE_CASE)
        private val OFFER_REGEX = Regex(
            """\b(?:\d{1,3}%\s+off|up\s+to\s+\d{1,3}%|flat\s+\d{1,3}%|cashback|free\s+[a-z0-9])\b""",
            RegexOption.IGNORE_CASE
        )
        private val ACTION_REGEX = Regex(
            """\b(?:claim\s+now|claim|book\s+now|open\s+now|redeem\s+now|copy|use\s+it\s+later)\b""",
            RegexOption.IGNORE_CASE
        )
    }
}

internal sealed interface CaptureOwnershipGateDecision {
    data object Allow : CaptureOwnershipGateDecision
    data class BlockFullImageExtraction(val reason: String) : CaptureOwnershipGateDecision
}
