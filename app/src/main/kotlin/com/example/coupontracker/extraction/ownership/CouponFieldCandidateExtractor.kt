package com.example.coupontracker.extraction.ownership

import com.example.coupontracker.extraction.rules.CouponCodeExtractor
import com.example.coupontracker.extraction.rules.CouponDescriptionExtractor
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.ocr.OcrTextSpan

class CouponFieldCandidateExtractor(
    private val descriptionExtractor: CouponDescriptionExtractor = CouponDescriptionExtractor()
) {
    fun extract(groups: List<CouponOwnershipGroup>): List<CouponFieldCandidate> {
        return groups
            .flatMap(::extractGroupCandidates)
            .sortedWith(
                compareBy<CouponFieldCandidate> { it.field.ordinal }
                    .thenBy { it.rejectionReason != null }
                    .thenByDescending { it.exactCodeEvidence }
                    .thenByDescending { it.supportCount }
                    .thenBy { it.sourceGroupId }
            )
    }

    private fun extractGroupCandidates(group: CouponOwnershipGroup): List<CouponFieldCandidate> {
        val orderedSpans = group.ocrSpans
            .filter { it.text.isNotBlank() && !it.boundingBox.isEmpty }
            .sortedWith(compareBy<OcrTextSpan> { it.boundingBox.top }.thenBy { it.boundingBox.left })
        if (orderedSpans.isEmpty()) return emptyList()

        val groupText = orderedSpans.joinToString("\n") { it.text.trim() }
        val ambiguous = group.ambiguous || group.ownershipConfidence < MIN_TRUSTED_CANDIDATE_CONFIDENCE
        val groupRejection = when {
            group.ambiguous -> "ambiguous_ownership_group"
            group.ownershipConfidence < MIN_TRUSTED_CANDIDATE_CONFIDENCE -> "low_ownership_confidence"
            else -> null
        }

        val store = extractStoreCandidate(group, orderedSpans, ambiguous, groupRejection)
        val code = extractCodeCandidate(group, orderedSpans, groupText, ambiguous, groupRejection)
        val expiry = extractExpiryCandidate(group, orderedSpans, ambiguous, groupRejection)
        val description = extractDescriptionCandidate(
            group = group,
            spans = orderedSpans,
            groupText = groupText,
            storeText = store?.text,
            codeText = code?.text,
            ambiguous = ambiguous,
            groupRejection = groupRejection
        )

        return listOfNotNull(store, code, expiry, description)
    }

    private fun extractStoreCandidate(
        group: CouponOwnershipGroup,
        spans: List<OcrTextSpan>,
        ambiguous: Boolean,
        groupRejection: String?
    ): CouponFieldCandidate? {
        val storeSpan = spans.firstOrNull { span ->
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
            field = CouponFieldType.STORE,
            group = group,
            ambiguous = ambiguous,
            rejectionReason = groupRejection
        )
    }

    private fun extractCodeCandidate(
        group: CouponOwnershipGroup,
        spans: List<OcrTextSpan>,
        groupText: String,
        ambiguous: Boolean,
        groupRejection: String?
    ): CouponFieldCandidate? {
        val code = CouponCodeExtractor.extract(groupText)
        if (code == null) {
            val noCodeSpans = spans.filter { CouponTextBlocks.isNoCodeLine(it.text) }
            if (noCodeSpans.isEmpty()) return null
            return CouponFieldCandidate(
                field = CouponFieldType.CODE,
                text = NO_CODE_NEEDED,
                ocrSpans = noCodeSpans,
                sourceGroupId = group.groupId,
                supportCount = noCodeSpans.size,
                ambiguous = ambiguous,
                rejectionReason = groupRejection ?: "no_code_required",
                exactCodeEvidence = false
            )
        }

        val exactSpans = spans.filter { span ->
            span.text.contains(code, ignoreCase = true)
        }
        val supportSpans = exactSpans.ifEmpty {
            spans.filter { span -> CouponCodeExtractor.extract(span.text) == code }
        }
        return CouponFieldCandidate(
            field = CouponFieldType.CODE,
            text = code,
            ocrSpans = supportSpans,
            sourceGroupId = group.groupId,
            supportCount = supportSpans.size,
            ambiguous = ambiguous,
            rejectionReason = groupRejection ?: if (supportSpans.isEmpty()) "code_not_backed_by_ocr_span" else null,
            exactCodeEvidence = supportSpans.isNotEmpty()
        )
    }

    private fun extractExpiryCandidate(
        group: CouponOwnershipGroup,
        spans: List<OcrTextSpan>,
        ambiguous: Boolean,
        groupRejection: String?
    ): CouponFieldCandidate? {
        val expirySpans = spans.filter { CouponTextBlocks.isExpiryLine(it.text) }
        if (expirySpans.isEmpty()) return null
        return CouponFieldCandidate(
            field = CouponFieldType.EXPIRY,
            text = expirySpans.joinToString(" ") { it.text.trim() },
            ocrSpans = expirySpans,
            sourceGroupId = group.groupId,
            supportCount = expirySpans.size,
            ambiguous = ambiguous,
            rejectionReason = groupRejection,
            exactCodeEvidence = false
        )
    }

    private fun extractDescriptionCandidate(
        group: CouponOwnershipGroup,
        spans: List<OcrTextSpan>,
        groupText: String,
        storeText: String?,
        codeText: String?,
        ambiguous: Boolean,
        groupRejection: String?
    ): CouponFieldCandidate? {
        val offerSpan = spans.firstOrNull { CouponTextBlocks.looksLikeSelectedCardOfferLine(it.text) }
        if (offerSpan != null) {
            return offerSpan.toCandidate(
                field = CouponFieldType.DESCRIPTION,
                group = group,
                ambiguous = ambiguous,
                rejectionReason = groupRejection
            )
        }
        val description = descriptionExtractor.extractRawOfferDescription(groupText, codeText)
            ?: descriptionExtractor.extract(groupText, storeName = storeText, redeemCode = codeText, sourceText = groupText)
            ?: return null
        val supportingSpans = spans.filter { span ->
            description.contains(span.text.trim(), ignoreCase = true) ||
                span.text.contains(description, ignoreCase = true)
        }
        return CouponFieldCandidate(
            field = CouponFieldType.DESCRIPTION,
            text = description,
            ocrSpans = supportingSpans,
            sourceGroupId = group.groupId,
            supportCount = supportingSpans.size,
            ambiguous = ambiguous,
            rejectionReason = groupRejection ?: if (supportingSpans.isEmpty()) "description_not_backed_by_single_ocr_span" else null,
            exactCodeEvidence = false
        )
    }

    private fun OcrTextSpan.toCandidate(
        field: CouponFieldType,
        group: CouponOwnershipGroup,
        ambiguous: Boolean,
        rejectionReason: String?
    ): CouponFieldCandidate {
        return CouponFieldCandidate(
            field = field,
            text = text.trim(),
            ocrSpans = listOf(this),
            sourceGroupId = group.groupId,
            supportCount = 1,
            ambiguous = ambiguous,
            rejectionReason = rejectionReason,
            exactCodeEvidence = false
        )
    }

    private companion object {
        private const val MIN_TRUSTED_CANDIDATE_CONFIDENCE = 0.5f
        private const val NO_CODE_NEEDED = "NO CODE NEEDED"
    }
}
