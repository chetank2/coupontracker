package com.example.coupontracker.extraction.ownership

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.rules.CouponCodeExtractor
import com.example.coupontracker.extraction.rules.CouponDescriptionExtractor
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.extraction.vision.VisionCouponCard
import com.example.coupontracker.extraction.vision.VisionFieldExtraction
import com.example.coupontracker.ocr.OcrTextSpan
import org.json.JSONObject

class OwnedCouponFieldExtractor(
    private val descriptionExtractor: CouponDescriptionExtractor = CouponDescriptionExtractor()
) {
    fun extract(group: CouponOwnershipGroup, fallbackText: String?): VisionFieldExtraction? {
        if (group.ambiguous || group.ownershipConfidence < MIN_OWNERSHIP_CONFIDENCE) return null
        if (group.ocrSpans.isEmpty()) return null

        val orderedSpans = group.ocrSpans.sortedWith(compareBy<OcrTextSpan> { it.boundingBox.top }.thenBy { it.boundingBox.left })
        val ownedText = orderedSpans.joinToString("\n") { it.text.trim() }
        val evidenceText = ownedText.ifBlank { fallbackText.orEmpty() }.trim()
        if (evidenceText.isBlank()) return null

        val store = extractStore(orderedSpans) ?: return null
        val code = CouponCodeExtractor.extract(evidenceText)
        val noCodeRequired = code == null && orderedSpans.any { CouponTextBlocks.isNoCodeLine(it.text) }
        val codeState = when {
            code != null -> Coupon.CodeState.PRESENT
            noCodeRequired -> Coupon.CodeState.NO_CODE_NEEDED
            else -> Coupon.CodeState.UNKNOWN
        }
        val description = extractDescription(evidenceText, store, code, orderedSpans) ?: return null
        val expiryText = orderedSpans.firstOrNull { CouponTextBlocks.isExpiryLine(it.text) }?.text?.trim()
        val expiryState = if (expiryText.isNullOrBlank()) Coupon.ExpiryState.NOT_VISIBLE else Coupon.ExpiryState.PRESENT
        val confidence = group.ownershipConfidence.coerceIn(MIN_FIELD_CONFIDENCE, 0.98f)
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

    private fun extractStore(spans: List<OcrTextSpan>): String? {
        return spans.firstOrNull { span ->
            val text = span.text.trim()
            text.isNotBlank() &&
                !CouponTextBlocks.isNoCodeLine(text) &&
                !CouponTextBlocks.looksLikeSelectedCardOfferLine(text) &&
                !CouponTextBlocks.isActionLine(text) &&
                !CouponTextBlocks.isExpiryLine(text) &&
                !CouponTextBlocks.isChromeLine(text)
        }?.text?.trim()
    }

    private fun extractDescription(
        text: String,
        store: String,
        code: String?,
        spans: List<OcrTextSpan>
    ): String? {
        val ownedOfferLine = spans.firstOrNull { CouponTextBlocks.looksLikeSelectedCardOfferLine(it.text) }?.text?.trim()
        return ownedOfferLine
            ?: descriptionExtractor.extractRawOfferDescription(text, code)
            ?: descriptionExtractor.extract(text, storeName = store, redeemCode = code, sourceText = text)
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

    private companion object {
        private const val MIN_OWNERSHIP_CONFIDENCE = 0.5f
        private const val MIN_FIELD_CONFIDENCE = 0.65f
        private const val NO_CODE_EVIDENCE = "NO CODE NEEDED"
    }
}
