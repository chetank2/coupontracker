package com.example.coupontracker.extraction.vision

import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.CouponDedupUtils
import com.example.coupontracker.extraction.ownership.OwnershipProof
import com.example.coupontracker.model.ModelCatalog
import org.json.JSONObject
import java.util.Date

/**
 * Merge policy entry point for two-pass vision evidence.
 */
class VisionEvidenceMergePolicy : VisionOcrMergePolicy() {

    fun mergeFieldLabels(
        current: Coupon,
        vision: VisionFieldExtraction,
        rawOcr: String?,
        visionInput: VisionFieldMergeInput,
        captureTimestamp: Date
    ): Coupon {
        val card = vision.activeCard
        if (card == null) {
            Log.w(TAG, "Gemma field-label pass returned no active card")
            return current.copy(
                cleanupStatus = Coupon.CleanupStatus.FAILED,
                cleanupFinishedAt = Date(),
                cleanupError = "Some fields could not be checked",
                lastCleanedBy = null,
                extractionSource = current.extractionSource.withoutTrustedModelSource(),
                needsAttention = true,
                updatedAt = Date()
            )
        }

        val decision = VisionMergeDecision.build(
            current = current,
            vision = vision,
            rawOcr = rawOcr,
            visionInput = visionInput,
            captureTimestamp = captureTimestamp
        )
        Log.i(
            TAG,
            "${if (decision.reviewRequired) "MERGE_REJECTED" else "MERGE_ACCEPTED"} " +
                "source=${visionInput.source} layoutState=${decision.layoutState} " +
                "codeState=${decision.codeState} expiryState=${decision.expiryState} " +
                "hasCropEvidence=${decision.hasCropEvidence} selectedExpiry=${decision.selectedExpiry != null} " +
                "exactCode=${decision.exactCode != null} noCodeRequired=${decision.noCodeRequired} " +
                "ambiguousOcrFallback=${decision.ambiguousOcrFallback} " +
                "unprovenOcrFallbackBoundary=${decision.unprovenOcrFallbackBoundary} " +
                "contradictions=${decision.contradictionReasons.joinToString(",").ifBlank { "none" }}"
        )
        return current.copy(
            storeName = if (decision.fieldMutationAllowed) decision.selectedStore else current.storeName,
            description = if (decision.fieldMutationAllowed) decision.selectedDescription else current.description,
            redeemCode = if (decision.fieldMutationAllowed) decision.exactCode else current.redeemCode,
            expiryDate = if (decision.fieldMutationAllowed) decision.selectedExpiry else current.expiryDate,
            codeState = if (decision.fieldMutationAllowed) decision.codeState else current.codeState,
            expiryState = if (decision.fieldMutationAllowed) decision.expiryState else current.expiryState,
            layoutState = decision.layoutState,
            debugVisionEvidence = buildVisionFieldEvidence(vision, visionInput, decision),
            cleanupStatus = if (decision.reviewRequired) Coupon.CleanupStatus.FAILED else Coupon.CleanupStatus.CLEANED,
            cleanupFinishedAt = Date(),
            cleanupError = if (decision.reviewRequired) "Some fields could not be checked" else null,
            lastCleanedBy = if (decision.reviewRequired) null else ModelCatalog.GEMMA_VISION_READER_NAME,
            extractionSource = decision.extractionSource.takeIf { decision.fieldMutationAllowed }
                ?: current.extractionSource,
            extractionRunPath = decision.runPath.takeIf { decision.fieldMutationAllowed }
                ?: current.extractionRunPath,
            normalizedDescription = if (decision.fieldMutationAllowed) {
                CouponDedupUtils.normalizeDescription(decision.selectedDescription)
            } else {
                current.normalizedDescription
            },
            needsAttention = current.needsAttention || decision.reviewRequired,
            fieldTrustJson = decision.fieldTrustJson,
            updatedAt = Date()
        )
    }

    private fun buildVisionFieldEvidence(
        vision: VisionFieldExtraction,
        visionInput: VisionFieldMergeInput,
        decision: VisionMergeDecision
    ): String {
        val card = vision.activeCard
        val crop = visionInput.pixelCrop
        val fallbackEvidence = OcrTargetedFallbackEvidence.from(visionInput)
        return JSONObject()
            .put("stage", "two_pass_gemma_crop_label")
            .put("contractVersion", FIELD_STATE_CONTRACT_VERSION)
            .put("source", visionInput.source)
            .put("confidence", vision.confidence.toDouble())
            .put("cardConfidence", card?.confidence?.toDouble())
            .put("codeState", card?.codeState)
            .put("expiryState", card?.expiryState)
            .put("layoutState", card?.layoutState ?: visionInput.layoutState)
            .put("fieldVisibility", card?.fieldVisibility?.let { JSONObject(it) })
            .put("evidence", card?.evidence)
            .put("ambiguousOcrFallback", fallbackEvidence.ambiguous)
            .put("singleCardBoundaryProven", fallbackEvidence.singleCardBoundaryProven)
            .put("fieldMutationAllowed", visionInput.hasOwnedFieldAuthority())
            .put("contradictionReasons", decision.contradictionReasons)
            .put("ownershipProof", visionInput.ownershipProof?.toJson())
            .put(
                "rawVisionJson",
                vision.rawEvidence.takeIf {
                    vision.confidence < MIN_FIELD_LABEL_CONFIDENCE ||
                        (card?.confidence ?: 0f) < MIN_FIELD_LABEL_CONFIDENCE ||
                        fallbackEvidence.ambiguous ||
                        fallbackEvidence.unprovenBoundary
                }
            )
            .put("normalizedBounds", visionInput.normalizedBoundsJson?.let(::JSONObject))
            .put("layoutAttempt", visionInput.debugEvidence?.let(::JSONObject))
            .put("pixelCrop", crop?.let { rect ->
                JSONObject()
                    .put("left", rect.left)
                    .put("top", rect.top)
                    .put("right", rect.right)
                    .put("bottom", rect.bottom)
            })
            .toString()
    }

    private fun VisionFieldMergeInput.hasOwnedFieldAuthority(): Boolean {
        val fallbackEvidence = OcrTargetedFallbackEvidence.from(this)
        return usedTargetedCrop &&
            (
                ownershipProof?.proven == true ||
                    source == "layout" ||
                    (
                        fallbackEvidence.isOcrTargetedFallback &&
                            !fallbackEvidence.reviewOnly
                        )
                )
    }

    private fun OwnershipProof.toJson(): JSONObject {
        return JSONObject()
            .put("source", source.name)
            .put("groupType", groupType.name)
            .put("confidence", confidence.toDouble())
            .put("ambiguous", ambiguous)
            .put("reason", reason)
            .put("containedSpanCount", containedSpanCount)
            .put(
                "bounds",
                JSONObject()
                    .put("left", bounds.left)
                    .put("top", bounds.top)
                    .put("right", bounds.right)
                    .put("bottom", bounds.bottom)
            )
    }

    fun buildFailureEvidence(
        stage: String,
        visionInput: VisionFieldMergeInput?,
        error: Throwable,
        rawVisionJson: String?,
        rawOcr: String? = null
    ): String {
        val crop = visionInput?.pixelCrop
        return JSONObject()
            .put("stage", stage)
            .put("source", visionInput?.source)
            .put("errorType", error::class.java.simpleName)
            .put("errorMessage", error.message)
            .put("rawVisionJson", rawVisionJson)
            .put("rawOcrText", rawOcr)
            .put("normalizedBounds", visionInput?.normalizedBoundsJson?.let(::JSONObject))
            .put("layoutState", visionInput?.layoutState)
            .put("layoutAttempt", visionInput?.debugEvidence?.let(::JSONObject))
            .put("pixelCrop", crop?.let { rect ->
                JSONObject()
                    .put("left", rect.left)
                    .put("top", rect.top)
                    .put("right", rect.right)
                    .put("bottom", rect.bottom)
            })
            .toString()
    }

    private fun String?.withoutTrustedModelSource(): String? {
        return when (this) {
            Coupon.ExtractionSource.VISION_VERIFIED,
            Coupon.ExtractionSource.QWEN_CLEANED -> null
            else -> this
        }
    }

    private companion object {
        private const val TAG = "VisionEvidenceMergePolicy"
        private const val MIN_FIELD_LABEL_CONFIDENCE = 0.5f
        private const val FIELD_STATE_CONTRACT_VERSION = "field-state-v2"
    }
}
