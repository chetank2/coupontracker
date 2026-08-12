package com.example.coupontracker.extraction.ownership

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.util.GenericFieldHeuristics
import java.util.Locale

class RedeemCodeOwnershipGate(
    private val saveEligibilityPolicy: CouponSaveEligibilityPolicy = CouponSaveEligibilityPolicy()
) {
    fun sanitizeForPersistence(coupon: Coupon): Coupon {
        if (!hasUnsafeUnownedRedeemCode(coupon)) return coupon
        return coupon.copy(
            redeemCode = null,
            primaryRedeemCode = null,
            redeemCodes = null,
            codeState = Coupon.CodeState.UNKNOWN,
            needsAttention = true,
            cleanupStatus = when (coupon.cleanupStatus) {
                Coupon.CleanupStatus.CLEANED -> Coupon.CleanupStatus.FAILED
                else -> coupon.cleanupStatus
            },
            cleanupError = coupon.cleanupError ?: UNSAFE_CODE_MESSAGE
        )
    }

    fun shouldClearExistingRedeemCode(incoming: Coupon): Boolean {
        return hasUnsafeUnownedRedeemCode(incoming) ||
            (
                isReviewOnlyMultiCoupon(incoming) &&
                    !saveEligibilityPolicy.hasCaptureOwnershipProof(incoming)
                )
    }

    private fun hasUnsafeUnownedRedeemCode(coupon: Coupon): Boolean {
        val code = coupon.redeemCode
            ?.takeIf { !GenericFieldHeuristics.isGenericOrMissingCode(it) }
            ?: return false
        if (saveEligibilityPolicy.hasCaptureOwnershipProof(coupon)) return false
        val candidates = labeledCodeCandidates(coupon.rawOcrText.orEmpty())
        if (candidates.size < 2) return false
        val normalizedCode = normalizeCode(code)
        return normalizedCode in candidates
    }

    private fun isReviewOnlyMultiCoupon(coupon: Coupon): Boolean {
        val source = coupon.extractionSource.orEmpty()
        val stage = coupon.extractionStage.orEmpty()
        val evidence = coupon.debugVisionEvidence.orEmpty()
        return source == MULTI_COUPON_IMPORT_REVIEW ||
            stage == MULTI_COUPON_IMPORT_REVIEW ||
            evidence.contains("multi_coupon_import_review", ignoreCase = true) ||
            coupon.cleanupError.orEmpty().contains("Multi-coupon image needs crop selection", ignoreCase = true)
    }

    private fun labeledCodeCandidates(rawOcrText: String): Set<String> {
        return CODE_LABEL_REGEX
            .findAll(rawOcrText)
            .map { match -> normalizeCode(match.groupValues[1]) }
            .filter { it.length >= MIN_CODE_LENGTH }
            .filterNot { it in GENERIC_CODE_TOKENS }
            .toSet()
    }

    private fun normalizeCode(value: String): String {
        return value.uppercase(Locale.ROOT)
            .replace(Regex("""[^A-Z0-9]+"""), "")
    }

    companion object {
        private const val MULTI_COUPON_IMPORT_REVIEW = "MULTI_COUPON_IMPORT_REVIEW"
        private const val MIN_CODE_LENGTH = 4
        private const val UNSAFE_CODE_MESSAGE =
            "Redeem code needs active-card ownership verification before saving"
        private val CODE_LABEL_REGEX = Regex(
            """(?i)\b(?:code|coupon\s+code|promo\s+code)\s*[:#-]?\s*([A-Z0-9][A-Z0-9 _-]{2,31})"""
        )
        private val GENERIC_CODE_TOKENS = setOf(
            "CODE",
            "COUPON",
            "PROMO",
            "NEEDED",
            "REQUIRED"
        )
    }
}
