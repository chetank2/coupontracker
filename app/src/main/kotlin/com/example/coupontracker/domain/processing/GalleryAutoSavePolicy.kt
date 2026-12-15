package com.example.coupontracker.domain.processing

import com.example.coupontracker.BuildConfig
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.candidate.CandidateAutoSavePolicy
import com.example.coupontracker.extraction.candidate.CandidateBundleValidationInput

/** Only the coordinator can establish a fresh claim. Replays never upgrade a saved session. */
internal object GalleryAutoSavePolicy {
    val enabled get() = BuildConfig.DEBUG && BuildConfig.GALLERY_AUTO_SAVE_ENABLED

    fun resolve(
        configured: CandidatePipelineMode,
        requested: CandidatePipelineMode,
        source: SourceType,
        freshGalleryClaim: Boolean,
        installed: Boolean = enabled
    ): CandidatePipelineModeResolution =
        if (installed && freshGalleryClaim && source == SourceType.GALLERY &&
            configured == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY && requested == configured
        ) {
            CandidatePipelineModeResolution(configured, CandidatePipelineMode.AUTHORITATIVE_SINGLE)
        } else CandidatePipelineReleasePolicy.resolve(configured, requested)

    // Recognize previously scheduled work even when a rollback closes the build gate.
    fun isGalleryAttempt(session: CouponProcessingSession): Boolean =
        session.effectiveMode == CandidatePipelineMode.AUTHORITATIVE_SINGLE.name &&
            session.configuredMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name

    fun inScope(session: CouponProcessingSession): Boolean =
        isGalleryAttempt(session) && session.rolloutMode == session.effectiveMode &&
            session.sourceType == SourceType.GALLERY.name && session.totalItems == 1 &&
            session.pipelineVersion == CANDIDATE_PIPELINE_VERSION && session.layoutRevision == 0 &&
            !session.intakeItemKey.isNullOrBlank() && !session.sourceContentHash.isNullOrBlank() &&
            session.captureTimestamp != null && session.timestampSource in setOf("EXIF_HIGH", "MEDIASTORE_MEDIUM") &&
            session.timestampConfidence in 0.7..1.0

    /** Adds constraints to the shared bundle validator. This alone never authorizes a write. */
    fun eligible(
        input: CandidateBundleValidationInput,
        exactlyOneMeasuredRegion: Boolean,
        allFieldsSupported: Boolean
    ): Boolean = exactlyOneMeasuredRegion && allFieldsSupported &&
        input.mode == CandidatePipelineMode.AUTHORITATIVE_SINGLE && input.regionType == CandidateRegionType.CARD &&
        input.codeState == Coupon.CodeState.PRESENT && input.expiryState == Coupon.ExpiryState.PRESENT &&
        !input.visualStateRequired && !input.visualStateVerified &&
        input.ownershipConfidence in 0.0..1.0 && (input.timestampConfidence ?: 0.0) in 0.7..1.0 &&
        CandidateAutoSavePolicy.evaluate(input).eligible
}
