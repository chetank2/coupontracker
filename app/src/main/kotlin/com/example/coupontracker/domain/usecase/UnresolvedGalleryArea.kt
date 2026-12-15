package com.example.coupontracker.domain.usecase

import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.processing.CandidateSourceArtifact
import com.example.coupontracker.data.processing.CandidateSourceArtifactStore
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import com.example.coupontracker.extraction.candidate.PixelBounds
import java.io.IOException
import javax.inject.Inject

/** Only the displayed source, region and saved peers may be confirmed together. */
data class RemainingArea(
    val sessionId: String,
    val revision: Int,
    val candidateId: String,
    val source: CandidateSourceArtifact,
    val bounds: PixelBounds,
    val saved: Map<String, Pair<Long, PixelBounds>>
)

class UnresolvedGalleryArea @Inject constructor(
    private val db: CouponDatabase,
    private val sources: CandidateSourceArtifactStore,
    private val review: ResolveCandidateReviewUseCase
) {
    suspend fun confirm(displayed: RemainingArea): Boolean = db.withTransaction {
        if (find(displayed.sessionId, displayed.revision) != displayed) return@withTransaction false
        review.reject(displayed.sessionId, displayed.candidateId) == CandidateReviewResult.Rejected
    }

    suspend fun find(id: String, revision: Int): RemainingArea? {
        val session = db.couponProcessingSessionDao().getById(id) ?: return null
        if (session.layoutRevision != revision || session.pipelineVersion != CANDIDATE_PIPELINE_VERSION ||
            session.sourceType != "GALLERY" || session.status != "REVIEW_REQUIRED" ||
            session.effectiveMode != "AUTHORITATIVE_REVIEW_ONLY" || session.configuredMode != session.effectiveMode ||
            session.rolloutMode != session.effectiveMode || session.lastCompletedStage != "USER_REVIEW" ||
            session.homeDismissedAt != null || session.completedAt != null ||
            session.failureCode != null || session.failureReason != null ||
            session.totalItems != 1 || session.processedItems != 1 || session.reviewCandidateCount != 1 ||
            session.partialCandidateCount != 0 || session.rejectedCandidateCount != 0 ||
            session.persistedCouponCount < 1 || session.readyCandidateCount != session.persistedCouponCount ||
            db.couponProcessingStageLeaseDao().activeForRevision(id, revision).isNotEmpty()
        ) return null

        val rows = db.couponProcessingCandidateDao().getForRevision(id, revision)
        if (rows.size != session.detectedCandidateCount || rows.size != session.persistedCouponCount + 1 ||
            rows.any { it.autoSaveEligible || it.completeness != "COMPLETE" ||
                it.parentCandidateId != null || it.supersededByCandidateId != null }
        ) return null
        val area = rows.singleOrNull { it.status == "REVIEW_REQUIRED" } ?: return null
        if (area.regionType != "CARD" || !area.ownershipAmbiguous || area.boundaryValidated ||
            area.rejectionReason != "BOUNDARY_OR_OWNERSHIP_AMBIGUOUS" || area.repeatedSectionCount != 0 ||
            area.bundleValidationDecision != "PENDING" || area.bundleValidationReason != null ||
            area.selectedCouponId != null ||
            area.cropArtifactUri != null || area.cropOcrText != null || area.cropPixelLeft != null ||
            area.cropPixelTop != null || area.cropPixelRight != null || area.cropPixelBottom != null ||
            db.couponCandidateFieldEvidenceDao().getForCandidate(id, area.candidateId).isNotEmpty() ||
            db.couponCandidateOcrSpanDao().getForCandidate(id, area.candidateId).isNotEmpty()
        ) return null

        val source = CandidateSourceArtifact(
            session.originalSourceUri ?: return null, session.normalizedSourceUri ?: return null,
            session.sourceWidth ?: return null, session.sourceHeight ?: return null,
            session.sourceOrientation ?: return null, session.sourceContentHash ?: return null,
            session.captureTimestamp ?: return null, session.timestampSource, session.timestampConfidence
        )
        if (source.normalizedUri != session.sourceUri) return null
        val bounds = area.bounds(source) ?: return null
        val evidence = db.couponCandidateBoundaryEvidenceDao().getForRevision(id, revision)
        val saved = mutableMapOf<String, Pair<Long, PixelBounds>>()
        for (row in rows) {
            val region = row.bounds(source) ?: return null
            val proof = evidence.filter { it.candidateId == row.candidateId }
            val expected = if (row == area) "OBSERVED" else "ACCEPTED"
            if (proof.isEmpty() || proof.any { it.status != expected ||
                    it.pixelLeft != region.left || it.pixelTop != region.top ||
                    it.pixelRight != region.right || it.pixelBottom != region.bottom }
            ) return null
            if (row == area) continue
            val coupon = row.selectedCouponId ?: return null
            val crop = row.bounds(source, padded = true) ?: return null
            if (row.status != "COMMITTED" || row.regionType !in setOf("CARD", "MODAL") ||
                !row.boundaryValidated || row.ownershipAmbiguous || row.cropArtifactUri.isNullOrBlank() ||
                !crop.contains(region) || bounds.intersection(crop) != null ||
                saved.values.any { (other, box) -> other == coupon || box.intersection(crop) != null } ||
                db.couponDao().getCouponById(coupon)?.imageUri != row.cropArtifactUri
            ) return null
            saved[row.candidateId] = coupon to crop
        }
        try {
            if (sources.readableSourceUri(id, source.normalizedUri) != source.normalizedUri ||
                !sources.canAlignCrop(source.normalizedUri, source.width, source.height) ||
                !sources.isValid(source)
            ) return null
        } catch (_: IOException) {
            return null
        }
        return RemainingArea(id, revision, area.candidateId, source, bounds, saved)
    }

    private fun CouponProcessingCandidate.bounds(source: CandidateSourceArtifact, padded: Boolean = false): PixelBounds? {
        val l = (if (padded) cropPixelLeft else pixelLeft) ?: return null
        val t = (if (padded) cropPixelTop else pixelTop) ?: return null
        val r = (if (padded) cropPixelRight else pixelRight) ?: return null
        val b = (if (padded) cropPixelBottom else pixelBottom) ?: return null
        if (l < 0 || t < 0 || r <= l || b <= t || r > source.width || b > source.height) return null
        return PixelBounds(l, t, r, b)
    }
}
