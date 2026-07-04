package com.example.coupontracker.extraction.ownership

import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan

data class CouponOwnershipGroup(
    val groupId: String = "",
    val bounds: Rect,
    val ocrSpans: List<OcrTextSpan>,
    val groupType: CouponGroupType,
    val signal: CouponOwnershipSignal,
    val couponLikeScore: Int,
    val ownershipConfidence: Float,
    val proofReason: String,
    val ambiguous: Boolean = false
)

data class CouponOwnershipResult(
    val groups: List<CouponOwnershipGroup>,
    val activeGroupId: String?,
    val unownedSpans: List<OcrTextSpan>,
    val fieldCandidates: List<CouponFieldCandidate> = emptyList(),
    val diagnostics: List<String> = emptyList()
)

data class OwnershipProof(
    val source: CouponOwnershipSignal,
    val groupType: CouponGroupType,
    val bounds: Rect,
    val confidence: Float,
    val reason: String,
    val containedSpanCount: Int,
    val ambiguous: Boolean = false
) {
    val proven: Boolean
        get() = OwnershipTrustPolicy.isProven(this)
}

data class CouponFieldCandidate(
    val field: CouponFieldType,
    val text: String,
    val ocrSpans: List<OcrTextSpan>,
    val sourceGroupId: String,
    val supportCount: Int,
    val ambiguous: Boolean,
    val rejectionReason: String? = null,
    val exactCodeEvidence: Boolean = false,
    val strategyId: String? = null,
    val confidence: Float = 0f,
    val trust: CouponCandidateTrust = CouponCandidateTrust.PRIMARY_ELIGIBLE,
    val evidenceKind: String? = null
)

enum class CouponCandidateTrust {
    PRIMARY_ELIGIBLE,
    REVIEW_ONLY,
    REJECTED
}

data class OwnedOcrSpan(
    val span: OcrTextSpan,
    val groupId: String,
    val membershipConfidence: Float
)

enum class CouponFieldType {
    STORE,
    CODE,
    EXPIRY,
    DESCRIPTION
}

enum class CouponGroupType {
    CARD,
    MODAL,
    LIST_ITEM,
    EMAIL_BLOCK,
    SCRATCH_CARD,
    BANNER,
    UNKNOWN
}

enum class CouponOwnershipSignal {
    OCR_NO_CODE_CLUSTER,
    OCR_CODE_CLUSTER,
    VLM_LAYOUT,
    DETECTOR_REGION,
    HEURISTIC_REGION
}
