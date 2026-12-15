package com.example.coupontracker.extraction.vision

data class VisionRuntimePolicy(
    val fieldLabelResponseTimeoutMs: Long,
    val fieldLabelTimeoutGraceMs: Long,
    val layoutResponseTimeoutMs: Long,
    val layoutMaxImageEdge: Int,
    val layoutDetectorTimeoutMs: Long
) {
    val fieldLabelTimeoutMs: Long = fieldLabelResponseTimeoutMs + fieldLabelTimeoutGraceMs

    companion object {
        fun default(): VisionRuntimePolicy {
            return VisionRuntimePolicy(
                fieldLabelResponseTimeoutMs = VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS,
                fieldLabelTimeoutGraceMs = VisionVerificationConfig.FIELD_LABEL_TIMEOUT_GRACE_MS,
                layoutResponseTimeoutMs = VisionVerificationConfig.LAYOUT_RESPONSE_TIMEOUT_MS,
                layoutMaxImageEdge = VisionVerificationConfig.LAYOUT_MAX_IMAGE_EDGE,
                layoutDetectorTimeoutMs = VisionVerificationConfig.LAYOUT_DETECTOR_TIMEOUT_MS
            )
        }
    }
}
