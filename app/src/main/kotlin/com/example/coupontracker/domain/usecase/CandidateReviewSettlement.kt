package com.example.coupontracker.domain.usecase

import com.example.coupontracker.domain.processing.GalleryAutoSavePolicy
import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import javax.inject.Inject

/** Repair reviews settled by older builds, without dismissing any upload or changing its evidence. */
class ReconcileCompletedHybridReviews @Inject constructor(private val database: CouponDatabase) {
    suspend operator fun invoke() {
        val sessions = database.couponProcessingSessionDao()
        for (snapshot in sessions.getByStatuses(listOf("REVIEW_REQUIRED"))) {
            if (!snapshot.isHybridReview() || snapshot.lastCompletedStage != "USER_REVIEW" ||
                snapshot.persistedCouponCount <= 0 || snapshot.reviewCandidateCount <= 0
            ) continue
            database.withTransaction {
                if (sessions.getById(snapshot.sessionId) != snapshot) return@withTransaction
                database.settleCandidateReview(snapshot, System.currentTimeMillis(), reconcileOnly = true)
            }
        }
    }
}

private fun CouponProcessingSession.isHybridReview() =
    ((pipelineVersion in setOf("candidate-v33", CANDIDATE_PIPELINE_VERSION) &&
        effectiveMode == "AUTHORITATIVE_REVIEW_ONLY") ||
        (GalleryAutoSavePolicy.isGalleryAttempt(this) && pipelineVersion == CANDIDATE_PIPELINE_VERSION &&
            sourceType == "GALLERY" && totalItems == 1)) &&
        rolloutMode == effectiveMode && status == "REVIEW_REQUIRED" && completedAt == null &&
        failureCode == null && failureReason == null

/** Called inside the review decision transaction, after updating the candidate. */
internal suspend fun CouponDatabase.settleCandidateReview(
    session: CouponProcessingSession, now: Long, reconcileOnly: Boolean = false
) {
    val active = couponProcessingCandidateDao().activeCandidates(session)
    val committed = active.mapNotNull { it.selectedCouponId }.distinct().size
    val reviews = active.count { it.status == "VALIDATED" || it.status == "REVIEW_REQUIRED" }
    val rejected = active.count { it.status == "REJECTED" }
    val diagnosticsOnly = committed > 0 && reviews > 0 && session.isHybridReview() &&
        onlyDeniedCompanionsRemain(session, active, now)
    if (reconcileOnly && (!diagnosticsOnly || session.persistedCouponCount != committed ||
            session.reviewCandidateCount != reviews || session.rejectedCandidateCount != rejected)
    ) return

    val remaining = if (diagnosticsOnly) 0 else reviews
    check(couponProcessingSessionDao().settleReviewSessionCas(
        session.sessionId, session.layoutRevision,
        if (remaining == 0) "COMPLETED" else "REVIEW_REQUIRED",
        committed, remaining, rejected,
        if (remaining == 0) session.totalItems else session.processedItems,
        if (remaining == 0) null else session.failureCode,
        if (remaining == 0) null else session.failureReason,
        now, if (remaining == 0) now else null
    ) == 1) { "Review session changed before settlement" }
}

private suspend fun CouponDatabase.onlyDeniedCompanionsRemain(
    session: CouponProcessingSession, active: List<CouponProcessingCandidate>, now: Long
): Boolean {
    val id = session.sessionId
    val revision = session.layoutRevision
    if (couponProcessingStageLeaseDao().liveCount(id, revision, now) != 0) return false
    val boundaries = couponCandidateBoundaryEvidenceDao().getForRevision(id, revision)
    for (row in active) {
        if (row.status == "REJECTED" && row.rejectionReason == "USER_REJECTED" &&
            row.selectedCouponId == null
        ) continue
        if (row.ownershipSource != HybridCandidateAdapter.SOURCE || row.ownershipAmbiguous ||
            !row.boundaryValidated || row.completeness != "COMPLETE" || row.cropArtifactUri.isNullOrBlank() ||
            row.regionType !in setOf("CARD", "MODAL") || row.autoSaveEligible
        ) return false
        val boundary = boundaries.singleOrNull { it.candidateId == row.candidateId } ?: return false
        if (boundary.status != "ACCEPTED" || boundary.source != "VISUAL_SURFACE") return false
        if (row.status == "COMMITTED" && row.selectedCouponId != null) continue
        if (row.status != "REVIEW_REQUIRED" || row.selectedCouponId != null ||
            row.bundleValidationDecision != "REVIEW" || row.rejectionReason != "NO_CROP_IDENTITY" ||
            row.bundleValidationReason != row.rejectionReason
        ) return false
        val evidence = couponCandidateFieldEvidenceDao().getForCandidate(id, row.candidateId)
            .singleOrNull() ?: return false
        if (evidence.fieldType != "RAW_CROP_OCR" || evidence.source != "OCR" ||
            evidence.status != "OBSERVED" || evidence.reason != row.rejectionReason
        ) return false
    }
    return true
}
