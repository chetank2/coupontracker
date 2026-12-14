package com.example.coupontracker.domain.processing

import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.candidate.CandidateBundleValidationInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryAutoSavePolicyTest {
    private val review = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
    private val single = CandidatePipelineMode.AUTHORITATIVE_SINGLE

    @Test fun onlyFreshSingleGalleryCanUseInstalledOption() {
        for (mode in CandidatePipelineMode.entries) for (source in SourceType.entries) {
            for (claim in listOf(false, true)) for (installed in listOf(false, true)) {
                val result = GalleryAutoSavePolicy.resolve(mode, mode, source, claim, installed)
                val expected = if (mode == review && source == SourceType.GALLERY && claim && installed) single
                    else CandidatePipelineReleasePolicy.resolve(mode, mode).effectiveMode
                assertEquals(expected, result.effectiveMode)
                assertEquals(mode, result.configuredMode)
            }
        }
        assertEquals(review, GalleryAutoSavePolicy.resolve(review, single, SourceType.GALLERY, true, true).effectiveMode)
    }

    @Test fun replayOrWeakTimeCannotQualify() {
        val session = CouponProcessingSession(
            "session", sourceType = "GALLERY", status = "EXTRACTING",
            configuredMode = review.name, effectiveMode = single.name, rolloutMode = single.name,
            pipelineVersion = CANDIDATE_PIPELINE_VERSION, totalItems = 1,
            intakeItemKey = "batch:image", sourceContentHash = "hash",
            timestampSource = "EXIF_HIGH", captureTimestamp = 12L, timestampConfidence = 1.0
        )
        assertTrue(GalleryAutoSavePolicy.inScope(session))
        listOf(
            session.copy(layoutRevision = 1), session.copy(totalItems = 2), session.copy(sourceType = "BATCH"),
            session.copy(intakeItemKey = null), session.copy(sourceContentHash = null),
            session.copy(captureTimestamp = null), session.copy(timestampSource = "FILESYSTEM_LOW"),
            session.copy(timestampConfidence = 0.69), session.copy(configuredMode = single.name),
            session.copy(pipelineVersion = "candidate-v33"), session.copy(rolloutMode = review.name)
        ).forEach { assertFalse(GalleryAutoSavePolicy.inScope(it)) }
    }

    @Test fun onlyFullySupportedIsolatedMeasuredCardsQualify() {
        val good = CandidateBundleValidationInput(
            mode = single, regionType = CandidateRegionType.CARD, completeness = CandidateCompleteness.COMPLETE,
            boundaryValidated = true, ownershipAmbiguous = false, ownershipConfidence = 1.0,
            configuredOwnershipThreshold = 0.5, repeatedSectionCount = 1, spatiallyConsistent = true,
            storeSupportedByCrop = true, offerSupportedByCrop = true, codeState = Coupon.CodeState.PRESENT,
            codeHasSingleCropOwnedOcrEvidence = true, noCodeStateGroundedInCrop = false,
            expiryState = Coupon.ExpiryState.PRESENT, expiryGroundedInCrop = true, relativeExpiry = true,
            timestampConfidence = 1.0, repositoryWouldDowngradeAcceptedField = false
        )
        assertTrue(GalleryAutoSavePolicy.eligible(good, true, true))
        assertFalse(GalleryAutoSavePolicy.eligible(good, false, true))
        assertFalse(GalleryAutoSavePolicy.eligible(good, true, false))
        listOf(
            good.copy(mode = review), good.copy(regionType = CandidateRegionType.MODAL),
            good.copy(codeState = Coupon.CodeState.NO_CODE_NEEDED, noCodeStateGroundedInCrop = true),
            good.copy(expiryState = Coupon.ExpiryState.NOT_VISIBLE), good.copy(timestampConfidence = 0.4),
            good.copy(ownershipAmbiguous = true), good.copy(visualStateRequired = true, visualStateVerified = true),
            good.copy(completePeerCandidateCount = 2), good.copy(fieldOwnershipConflictReason = "conflict"),
            good.copy(spatiallyConsistent = false), good.copy(storeSupportedByCrop = false),
            good.copy(offerSupportedByCrop = false), good.copy(repositoryWouldDowngradeAcceptedField = true)
        ).forEach { assertFalse(GalleryAutoSavePolicy.eligible(it, true, true)) }
    }
}
