package com.example.coupontracker.extraction.ownership

import com.example.coupontracker.data.model.Coupon
import org.json.JSONObject

class CouponSaveEligibilityPolicy {
    fun hasCaptureOwnershipProof(coupon: Coupon): Boolean {
        val runPath = coupon.extractionRunPath.orEmpty()
        val evidence = coupon.debugVisionEvidence.orEmpty()
        return runPath in TRUSTED_OWNERSHIP_RUN_PATHS ||
            runPath.startsWith(TRUSTED_OWNED_OCR_RUN_PREFIX) ||
            evidence.hasTrustedOwnershipStage() ||
            evidence.hasTrustedOwnershipProof()
    }

    private fun String.hasTrustedOwnershipStage(): Boolean {
        return TRUSTED_OWNERSHIP_EVIDENCE_STAGES.any { contains(it) }
    }

    private fun String.hasTrustedOwnershipProof(): Boolean {
        if (isBlank()) return false
        return runCatching {
            val root = JSONObject(this)
            val proof = root.optJSONObject("ownershipProof") ?: return@runCatching false
            proof.optBoolean("ambiguous", true) == false &&
                proof.optDouble("confidence", 0.0) >= CouponOwnershipConfig.MIN_PROOF_CONFIDENCE &&
                proof.optString("source").isNotBlank() &&
                proof.optString("groupType").isNotBlank()
        }.getOrDefault(false)
    }

    companion object {
        const val TRUSTED_OWNED_OCR_RUN_PREFIX = "owned_ocr_"
        const val PRE_SAVE_GEMMA_LAYOUT_RUN_PATH = "presave_gemma_layout_owned_crop"
        const val OWNED_OCR_CANDIDATE_STAGE = "owned_ocr_candidate_field_extraction"
        const val OWNED_OCR_FIELD_STAGE = "owned_ocr_field_extraction"
        const val PRE_SAVE_GEMMA_LAYOUT_STAGE = "presave_gemma_layout_ownership"

        private val TRUSTED_OWNERSHIP_RUN_PATHS = setOf(PRE_SAVE_GEMMA_LAYOUT_RUN_PATH)
        private val TRUSTED_OWNERSHIP_EVIDENCE_STAGES = setOf(
            OWNED_OCR_CANDIDATE_STAGE,
            OWNED_OCR_FIELD_STAGE,
            PRE_SAVE_GEMMA_LAYOUT_STAGE
        )
    }
}
