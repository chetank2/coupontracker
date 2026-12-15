package com.example.coupontracker.worker

/**
 * Stable identities for extraction and verification work.
 *
 * WorkManager uniqueness is the concurrency boundary: retries for the same
 * entity and pipeline version converge, while a new pipeline version cannot
 * be suppressed by completed or in-flight work from an older implementation.
 */
object ProcessingWorkIdentity {
    const val COUPON_VERIFICATION_PIPELINE_VERSION = "verify-v2"

    fun couponVerification(
        couponId: Long,
        pipelineVersion: String = COUPON_VERIFICATION_PIPELINE_VERSION
    ): String {
        require(couponId > 0L) { "Coupon verification requires a persisted coupon ID" }
        return "coupon-verification-${component(pipelineVersion)}-$couponId"
    }

    fun couponVerificationTag(couponId: Long): String =
        "coupon_gemma_verification_$couponId"

    fun couponVerificationVersionTag(
        couponId: Long,
        pipelineVersion: String = COUPON_VERIFICATION_PIPELINE_VERSION
    ): String = "${couponVerificationTag(couponId)}-${component(pipelineVersion)}"

    fun candidatePipeline(sessionId: String, pipelineVersion: String): String =
        "candidate-pipeline-${component(pipelineVersion)}-${component(sessionId)}"

    fun candidateDeadline(sessionId: String, pipelineVersion: String): String =
        "candidate-deadline-${component(pipelineVersion)}-${component(sessionId)}"

    fun candidateStageDeadline(
        sessionId: String,
        pipelineVersion: String,
        layoutRevision: Int,
        stage: String,
        candidateId: String? = null
    ): String = buildString {
        append(candidateDeadline(sessionId, pipelineVersion))
        append("-r").append(layoutRevision)
        append('-').append(component(stage.lowercase()))
        candidateId?.let { append('-').append(component(it)) }
    }

    fun candidateDeadlineTag(
        sessionId: String,
        pipelineVersion: String,
        layoutRevision: Int
    ): String = "${candidateDeadline(sessionId, pipelineVersion)}-r$layoutRevision"

    fun candidateLayout(sessionId: String, pipelineVersion: String, layoutRevision: Int = 0): String =
        "candidate-layout-${component(pipelineVersion)}-${component(sessionId)}-r$layoutRevision"

    fun candidateVerification(
        sessionId: String,
        candidateId: String,
        pipelineVersion: String,
        layoutRevision: Int = 0
    ): String =
        "candidate-verification-${component(pipelineVersion)}-" +
            "${component(sessionId)}-r$layoutRevision-${component(candidateId)}"

    fun candidateVerificationLane(
        sessionId: String,
        pipelineVersion: String,
        layoutRevision: Int = 0
    ): String = "candidate-verification-lane-${component(pipelineVersion)}-" +
        "${component(sessionId)}-r$layoutRevision"

    fun candidateGemmaPreflight(
        sessionId: String,
        pipelineVersion: String,
        layoutRevision: Int = 0
    ): String = "candidate-gemma-preflight-${component(pipelineVersion)}-" +
        "${component(sessionId)}-r$layoutRevision"

    private fun component(value: String): String {
        require(value.isNotBlank()) { "Work identity components must not be blank" }
        require(value.length <= MAX_COMPONENT_LENGTH) { "Work identity component is too long" }
        require(value.all { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }) {
            "Unsafe work identity component"
        }
        return value
    }

    private const val MAX_COMPONENT_LENGTH = 128
}
