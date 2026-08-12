package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.debug.ExtractionDebugRepository
import com.example.coupontracker.debug.ExtractionDebugSnapshot
import com.example.coupontracker.extraction.ownership.RedeemCodeOwnershipGate
import com.example.coupontracker.util.AnalyticsTracker
import com.example.coupontracker.util.CouponExtractionConfidenceScorer
import com.example.coupontracker.util.ExtractionRecommendation
import com.example.coupontracker.worker.CouponVerificationScheduler
import com.example.coupontracker.domain.policy.CouponProductVisibilityPolicy
import java.util.Date
import javax.inject.Inject

class SaveScannedCouponUseCase @Inject constructor(
    private val couponRepository: CouponRepository,
    private val debugRepository: ExtractionDebugRepository,
    private val analyticsTracker: AnalyticsTracker,
    private val verificationScheduler: CouponVerificationScheduler
) {
    private val redeemCodeOwnershipGate = RedeemCodeOwnershipGate()

    suspend operator fun invoke(
        coupon: Coupon,
        normalizedDescription: String,
        llmStatusName: String,
        debugSnapshot: ExtractionDebugSnapshot?
    ): SaveScannedCouponResult {
        val safeCoupon = redeemCodeOwnershipGate.sanitizeForPersistence(coupon)
        if (!CouponProductVisibilityPolicy.isUserCoupon(safeCoupon)) {
            analyticsTracker.trackEvent(
                AnalyticsTracker.EVENT_CAPTURE_COMPLETED,
                mapOf(
                    "persisted" to false,
                    "result" to "rejected_internal_artifact",
                    "llm_status" to llmStatusName
                )
            )
            return SaveScannedCouponResult(
                savedCouponId = 0L,
                couponForUi = safeCoupon,
                kind = SaveScannedCouponResult.Kind.REJECTED,
                analyticsResult = "rejected_internal_artifact",
                persisted = false
            )
        }
        val savedCouponId = couponRepository.saveOrMergeCoupon(
            coupon = safeCoupon,
            normalizedDescription = normalizedDescription,
            imagePhash = null,
            imageSignature = null
        )
        val savedCoupon = couponRepository.getCouponById(savedCouponId)

        debugSnapshot?.let { snapshot ->
            debugRepository.updateSnapshot(savedCouponId, snapshot)
        }

        val isDuplicate = savedCoupon?.createdAt?.before(safeCoupon.createdAt) == true
        val couponForUi = savedCoupon ?: safeCoupon.copy(id = savedCouponId)
        val persisted = !isDuplicate
        val analyticsResult = if (isDuplicate) "duplicate" else "created"

        analyticsTracker.trackEvent(
            AnalyticsTracker.EVENT_CAPTURE_COMPLETED,
            mapOf(
                "persisted" to persisted,
                "result" to analyticsResult,
                "llm_status" to llmStatusName
            )
        )

        if (persisted || couponForUi.requiresLayoutOwnershipVerification()) {
            maybeQueueAutomaticVerification(couponForUi)
        }

        return SaveScannedCouponResult(
            savedCouponId = savedCouponId,
            couponForUi = couponForUi,
            kind = if (isDuplicate) SaveScannedCouponResult.Kind.ALREADY_SAVED else SaveScannedCouponResult.Kind.SAVED,
            analyticsResult = analyticsResult,
            persisted = persisted
        )
    }

    private suspend fun maybeQueueAutomaticVerification(coupon: Coupon) {
        val assessment = CouponExtractionConfidenceScorer.score(coupon, coupon.rawOcrText)
        val layoutOwnershipVerification = coupon.requiresLayoutOwnershipVerification()
        if (assessment.recommendation != ExtractionRecommendation.VERIFY_WITH_VISION &&
            !layoutOwnershipVerification
        ) {
            return
        }
        if (coupon.cleanupStatus == Coupon.CleanupStatus.RUNNING ||
            coupon.hasTrustedCleanup()
        ) {
            return
        }

        couponRepository.updateCoupon(
            coupon.copy(
                cleanupStatus = Coupon.CleanupStatus.PENDING,
                cleanupError = null,
                cleanupStartedAt = null,
                cleanupFinishedAt = null,
                updatedAt = Date()
            )
        )

        verificationScheduler.enqueueAutomatic(coupon.id)
    }

    private fun Coupon.hasTrustedCleanup(): Boolean {
        return cleanupStatus == Coupon.CleanupStatus.CLEANED &&
            !needsAttention &&
            extractionSource in setOf(
                Coupon.ExtractionSource.VISION_VERIFIED,
                Coupon.ExtractionSource.QWEN_CLEANED,
                Coupon.ExtractionSource.OCR_VERIFIED
            )
    }

    private fun Coupon.requiresLayoutOwnershipVerification(): Boolean {
        return layoutState == Coupon.LayoutState.LOW_CONFIDENCE &&
            needsAttention &&
            (
                debugVisionEvidence.orEmpty().contains("layout_source=heuristic") ||
                    cleanupError.orEmpty().contains("layout ownership", ignoreCase = true)
                )
    }
}

data class SaveScannedCouponResult(
    val savedCouponId: Long,
    val couponForUi: Coupon,
    val kind: Kind,
    val analyticsResult: String,
    val persisted: Boolean
) {
    enum class Kind {
        SAVED,
        ALREADY_SAVED,
        REJECTED
    }
}
