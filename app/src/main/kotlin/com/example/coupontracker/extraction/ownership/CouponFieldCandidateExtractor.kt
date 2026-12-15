package com.example.coupontracker.extraction.ownership

import com.example.coupontracker.extraction.rules.CouponCodeExtractor
import com.example.coupontracker.extraction.rules.CodeCandidateTrust
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.ocr.OcrTextSpan

class CouponFieldCandidateExtractor(
    private val storeStrategy: OwnedFieldCandidateStrategy = OwnedStoreLineStrategy,
    private val descriptionStrategy: OwnedFieldCandidateStrategy = OwnedDescriptionStrategy(),
    private val expiryStrategy: OwnedFieldCandidateStrategy = OwnedExpiryLineStrategy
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
        val ambiguous = group.ambiguous ||
            group.ownershipConfidence < CouponOwnershipConfig.MIN_TRUSTED_CANDIDATE_CONFIDENCE
        val groupRejection = when {
            group.ambiguous -> "ambiguous_ownership_group"
            group.ownershipConfidence < CouponOwnershipConfig.MIN_TRUSTED_CANDIDATE_CONFIDENCE ->
                "low_ownership_confidence"
            else -> null
        }

        val storeInput = OwnedFieldStrategyInput(
            group = group,
            spans = orderedSpans,
            groupText = groupText,
            storeText = null,
            codeText = null,
            ambiguous = ambiguous,
            groupRejection = groupRejection
        )
        val store = storeStrategy.extract(storeInput)
        val code = extractCodeCandidate(group, orderedSpans, groupText, ambiguous, groupRejection)
        val expiry = expiryStrategy.extract(
            storeInput.copy(
                storeText = store?.text,
                codeText = code?.text
            )
        )
        val description = descriptionStrategy.extract(
            storeInput.copy(
                storeText = store?.text,
                codeText = code?.text
            )
        )

        return listOfNotNull(store, code, expiry, description)
    }

    private fun extractCodeCandidate(
        group: CouponOwnershipGroup,
        spans: List<OcrTextSpan>,
        groupText: String,
        ambiguous: Boolean,
        groupRejection: String?
    ): CouponFieldCandidate? {
        val codeCandidate = CouponCodeExtractor.extractCandidate(groupText)
        if (codeCandidate == null) {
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
                exactCodeEvidence = false,
                strategyId = "no_code_state",
                confidence = group.ownershipConfidence,
                trust = CouponCandidateTrust.REVIEW_ONLY,
                evidenceKind = "no_code_phrase"
            )
        }

        val code = codeCandidate.value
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
            exactCodeEvidence = supportSpans.isNotEmpty(),
            strategyId = codeCandidate.strategyId,
            confidence = codeCandidate.confidence,
            trust = codeCandidate.trust.toCouponCandidateTrust(),
            evidenceKind = codeCandidate.evidenceKind
        )
    }

    private fun CodeCandidateTrust.toCouponCandidateTrust(): CouponCandidateTrust {
        return when (this) {
            CodeCandidateTrust.PRIMARY_ELIGIBLE -> CouponCandidateTrust.PRIMARY_ELIGIBLE
            CodeCandidateTrust.REVIEW_ONLY -> CouponCandidateTrust.REVIEW_ONLY
            CodeCandidateTrust.REJECTED -> CouponCandidateTrust.REJECTED
        }
    }

    private companion object {
        private const val NO_CODE_NEEDED = "NO CODE NEEDED"
    }
}
