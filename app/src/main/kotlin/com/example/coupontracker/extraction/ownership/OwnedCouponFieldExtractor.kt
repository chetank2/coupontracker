package com.example.coupontracker.extraction.ownership

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.extraction.vision.VisionCouponCard
import com.example.coupontracker.extraction.vision.VisionFieldExtraction
import com.example.coupontracker.ocr.OcrTextSpan
import org.json.JSONObject

class OwnedCouponFieldExtractor(
    private val fieldCandidateExtractor: CouponFieldCandidateExtractor = CouponFieldCandidateExtractor()
) {
    fun extract(group: CouponOwnershipGroup, fallbackText: String?): VisionFieldExtraction? {
        if (!OwnershipTrustPolicy.isTrusted(group)) return null
        if (group.ocrSpans.isEmpty()) return null

        val orderedSpans = group.ocrSpans.sortedWith(compareBy<OcrTextSpan> { it.boundingBox.top }.thenBy { it.boundingBox.left })
        val ownedText = orderedSpans.joinToString("\n") { it.text.trim() }
        val evidenceText = ownedText.ifBlank { fallbackText.orEmpty() }.trim()
        if (evidenceText.isBlank()) return null

        val candidates = fieldCandidateExtractor.extract(listOf(group))
            .filter { candidate -> candidate.sourceGroupId == group.groupId && !candidate.ambiguous }
        val store = candidates.trustedCandidate(CouponFieldType.STORE)?.text ?: return null
        val codeCandidate = candidates.trustedCodeCandidate()
        val noCodeRequired = codeCandidate?.text?.equals(NO_CODE_EVIDENCE, ignoreCase = true) == true ||
            (codeCandidate == null && orderedSpans.any { CouponTextBlocks.isNoCodeLine(it.text) })
        val code = codeCandidate?.text?.takeUnless { noCodeRequired }
        val codeState = when {
            code != null -> Coupon.CodeState.PRESENT
            noCodeRequired -> Coupon.CodeState.NO_CODE_NEEDED
            else -> Coupon.CodeState.UNKNOWN
        }
        val description = candidates.trustedCandidate(CouponFieldType.DESCRIPTION)?.text ?: return null
        val expiryText = candidates.trustedCandidate(CouponFieldType.EXPIRY)?.text
        val expiryState = if (expiryText.isNullOrBlank()) Coupon.ExpiryState.NOT_VISIBLE else Coupon.ExpiryState.PRESENT
        val confidence = group.ownershipConfidence.coerceIn(
            CouponOwnershipConfig.MIN_FIELD_CONFIDENCE,
            CouponOwnershipConfig.MAX_FIELD_CONFIDENCE
        )
        val card = VisionCouponCard(
            storeName = store,
            description = description,
            redeemCode = code,
            expiryText = expiryText,
            codeState = codeState,
            expiryState = expiryState,
            layoutState = when (group.groupType) {
                CouponGroupType.MODAL -> Coupon.LayoutState.MODAL_FOREGROUND
                CouponGroupType.CARD,
                CouponGroupType.LIST_ITEM,
                CouponGroupType.EMAIL_BLOCK,
                CouponGroupType.SCRATCH_CARD,
                CouponGroupType.BANNER -> Coupon.LayoutState.COMPLETE
                CouponGroupType.UNKNOWN -> Coupon.LayoutState.PARTIAL
            },
            confidence = confidence,
            evidence = evidenceText,
            bounds = Rect(group.bounds),
            active = true,
            fieldEvidence = mapOf(
                "store" to listOf(store),
                "description" to listOf(description),
                "code" to buildList {
                    code?.let(::add)
                    if (noCodeRequired) add(NO_CODE_EVIDENCE)
                },
                "expiry" to listOfNotNull(expiryText)
            )
        )
        return VisionFieldExtraction(
            cards = listOf(card),
            activeCard = card,
            confidence = confidence,
            rawEvidence = buildRawEvidence(group, evidenceText, codeState, expiryState)
        )
    }

    private fun buildRawEvidence(
        group: CouponOwnershipGroup,
        text: String,
        codeState: String,
        expiryState: String
    ): String {
        return JSONObject()
            .put("stage", "owned_ocr_field_extraction")
            .put("groupId", group.groupId)
            .put("signal", group.signal.name)
            .put("groupType", group.groupType.name)
            .put("proofReason", group.proofReason)
            .put("ownershipConfidence", group.ownershipConfidence.toDouble())
            .put("codeState", codeState)
            .put("expiryState", expiryState)
            .put("text", text)
            .toString()
    }

    private fun List<CouponFieldCandidate>.trustedCandidate(field: CouponFieldType): CouponFieldCandidate? {
        return firstOrNull { candidate ->
            candidate.field == field &&
                candidate.trust == CouponCandidateTrust.PRIMARY_ELIGIBLE &&
                candidate.rejectionReason == null &&
                candidate.supportCount > 0
        }
    }

    private fun List<CouponFieldCandidate>.trustedCodeCandidate(): CouponFieldCandidate? {
        return firstOrNull { candidate ->
            candidate.field == CouponFieldType.CODE &&
                candidate.supportCount > 0 &&
                (
                    candidate.exactCodeEvidence ||
                        candidate.text.equals(NO_CODE_EVIDENCE, ignoreCase = true)
                    ) &&
                (
                    candidate.rejectionReason == null ||
                        candidate.rejectionReason == "no_code_required"
                    )
        }
    }

    private companion object {
        private const val NO_CODE_EVIDENCE = "NO CODE NEEDED"
    }
}
