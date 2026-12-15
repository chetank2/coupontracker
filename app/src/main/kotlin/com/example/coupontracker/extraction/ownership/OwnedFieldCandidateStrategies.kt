package com.example.coupontracker.extraction.ownership

import com.example.coupontracker.extraction.rules.CouponCodeExtractor
import com.example.coupontracker.extraction.rules.CouponDescriptionExtractor
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.ocr.OcrTextSpan

data class OwnedFieldStrategyInput(
    val group: CouponOwnershipGroup,
    val spans: List<OcrTextSpan>,
    val groupText: String,
    val storeText: String?,
    val codeText: String?,
    val ambiguous: Boolean,
    val groupRejection: String?
)

interface OwnedFieldCandidateStrategy {
    val id: String
    val field: CouponFieldType
    fun extract(input: OwnedFieldStrategyInput): CouponFieldCandidate?
}

object OwnedStoreLineStrategy : OwnedFieldCandidateStrategy {
    override val id: String = "owned_store_line"
    override val field: CouponFieldType = CouponFieldType.STORE

    override fun extract(input: OwnedFieldStrategyInput): CouponFieldCandidate? {
        val storeSpan = input.spans.firstOrNull { span ->
            val text = span.text.trim()
            text.isNotBlank() &&
                !CouponTextBlocks.isNoCodeLine(text) &&
                !CouponTextBlocks.looksLikeSelectedCardOfferLine(text) &&
                !CouponTextBlocks.isActionLine(text) &&
                !CouponTextBlocks.isExpiryLine(text) &&
                !CouponTextBlocks.isChromeLine(text) &&
                CouponCodeExtractor.extract(text) == null
        } ?: return null
        return storeSpan.toCandidate(
            input = input,
            field = field,
            strategyId = id,
            evidenceKind = "first_owned_non_noise_line"
        )
    }
}

class OwnedDescriptionStrategy(
    private val descriptionExtractor: CouponDescriptionExtractor = CouponDescriptionExtractor()
) : OwnedFieldCandidateStrategy {
    override val id: String = "owned_description"
    override val field: CouponFieldType = CouponFieldType.DESCRIPTION

    override fun extract(input: OwnedFieldStrategyInput): CouponFieldCandidate? {
        val offerSpan = input.spans.firstOrNull { CouponTextBlocks.looksLikeSelectedCardOfferLine(it.text) }
        if (offerSpan != null) {
            return offerSpan.toCandidate(
                input = input,
                field = field,
                strategyId = "owned_offer_line",
                evidenceKind = "owned_offer_text"
            )
        }
        val description = descriptionExtractor.extractRawOfferDescription(input.groupText, input.codeText)
            ?: descriptionExtractor.extract(
                input.groupText,
                storeName = input.storeText,
                redeemCode = input.codeText,
                sourceText = input.groupText
            )
            ?: return null
        val supportingSpans = input.spans.filter { span ->
            description.contains(span.text.trim(), ignoreCase = true) ||
                span.text.contains(description, ignoreCase = true)
        }
        return CouponFieldCandidate(
            field = field,
            text = description,
            ocrSpans = supportingSpans,
            sourceGroupId = input.group.groupId,
            supportCount = supportingSpans.size,
            ambiguous = input.ambiguous,
            rejectionReason = input.groupRejection
                ?: if (supportingSpans.isEmpty()) "description_not_backed_by_single_ocr_span" else null,
            exactCodeEvidence = false,
            strategyId = "owned_description_extractor",
            confidence = input.group.ownershipConfidence,
            trust = if (input.groupRejection == null && supportingSpans.isNotEmpty()) {
                CouponCandidateTrust.PRIMARY_ELIGIBLE
            } else {
                CouponCandidateTrust.REJECTED
            },
            evidenceKind = "owned_description_text"
        )
    }
}

object OwnedExpiryLineStrategy : OwnedFieldCandidateStrategy {
    override val id: String = "owned_expiry_line"
    override val field: CouponFieldType = CouponFieldType.EXPIRY

    override fun extract(input: OwnedFieldStrategyInput): CouponFieldCandidate? {
        val expirySpans = input.spans.filter { CouponTextBlocks.isExpiryLine(it.text) }
        if (expirySpans.isEmpty()) return null
        return CouponFieldCandidate(
            field = field,
            text = expirySpans.joinToString(" ") { it.text.trim() },
            ocrSpans = expirySpans,
            sourceGroupId = input.group.groupId,
            supportCount = expirySpans.size,
            ambiguous = input.ambiguous,
            rejectionReason = input.groupRejection,
            exactCodeEvidence = false,
            strategyId = id,
            confidence = input.group.ownershipConfidence,
            trust = if (input.groupRejection == null) {
                CouponCandidateTrust.PRIMARY_ELIGIBLE
            } else {
                CouponCandidateTrust.REJECTED
            },
            evidenceKind = "owned_expiry_text"
        )
    }
}

private fun OcrTextSpan.toCandidate(
    input: OwnedFieldStrategyInput,
    field: CouponFieldType,
    strategyId: String,
    evidenceKind: String
): CouponFieldCandidate {
    return CouponFieldCandidate(
        field = field,
        text = text.trim(),
        ocrSpans = listOf(this),
        sourceGroupId = input.group.groupId,
        supportCount = 1,
        ambiguous = input.ambiguous,
        rejectionReason = input.groupRejection,
        exactCodeEvidence = false,
        strategyId = strategyId,
        confidence = input.group.ownershipConfidence,
        trust = if (input.groupRejection == null) {
            CouponCandidateTrust.PRIMARY_ELIGIBLE
        } else {
            CouponCandidateTrust.REJECTED
        },
        evidenceKind = evidenceKind
    )
}
