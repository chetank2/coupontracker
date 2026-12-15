package com.example.coupontracker.worker

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.extraction.rules.CouponCodeExtractor
import com.example.coupontracker.extraction.rules.CouponDescriptionExtractor
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.extraction.vision.VisionCouponCard
import com.example.coupontracker.extraction.vision.VisionFieldExtraction

internal class CropOcrValueResolver(
    private val descriptionExtractor: CouponDescriptionExtractor = CouponDescriptionExtractor()
) {
    fun resolve(fieldLabels: VisionFieldExtraction, cropOcr: String?): VisionFieldExtraction {
        val card = fieldLabels.activeCard ?: return fieldLabels
        val lines = cropOcr
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.toList()
            .orEmpty()
        if (lines.isEmpty()) return fieldLabels

        val code = if (card.codeState == Coupon.CodeState.PRESENT) {
            CouponCodeExtractor.extract(lines.joinToString("\n"))
        } else {
            null
        }
        val cropText = lines.joinToString("\n")
        val noCodeSupported = card.codeState == Coupon.CodeState.NO_CODE_NEEDED &&
            CouponTextBlocks.hasNoCodeEvidence(cropText)
        val resolvedCodeState = when {
            code != null -> Coupon.CodeState.PRESENT
            noCodeSupported -> Coupon.CodeState.NO_CODE_NEEDED
            card.codeState == Coupon.CodeState.NO_CODE_NEEDED -> Coupon.CodeState.UNKNOWN
            else -> card.codeState
        }

        val store = card.storeName ?: extractStore(lines)
        val description = card.description ?: extractDescription(lines, store, code)
        val expiryText = if (card.expiryState == Coupon.ExpiryState.PRESENT) {
            card.expiryText ?: lines.firstOrNull { CouponTextBlocks.isExpiryLine(it) }
        } else {
            null
        }
        val resolvedExpiryState = when {
            card.expiryState == Coupon.ExpiryState.PRESENT && expiryText.isNullOrBlank() -> Coupon.ExpiryState.UNKNOWN
            else -> card.expiryState
        }

        val resolvedCard = card.copy(
            storeName = store,
            description = description,
            redeemCode = code,
            expiryText = expiryText,
            codeState = resolvedCodeState,
            expiryState = resolvedExpiryState,
            evidence = cropText,
            fieldEvidence = card.fieldEvidence + mapOf(
                "store" to listOfNotNull(store),
                "description" to listOfNotNull(description),
                "code" to buildList {
                    code?.let(::add)
                    if (noCodeSupported) add(NO_CODE_EVIDENCE)
                },
                "expiry" to listOfNotNull(expiryText)
            )
        )
        return fieldLabels.copy(
            cards = fieldLabels.cards.map { cardInList ->
                if (cardInList === card || cardInList.active) resolvedCard else cardInList
            },
            activeCard = resolvedCard,
            rawEvidence = lines.joinToString("\n")
        )
    }

    private fun extractStore(lines: List<String>): String? {
        return lines.firstOrNull { line ->
            !CouponTextBlocks.isNoCodeLine(line) &&
                !CouponTextBlocks.looksLikeSelectedCardOfferLine(line) &&
                !CouponTextBlocks.isActionLine(line) &&
                !CouponTextBlocks.isExpiryLine(line) &&
                !CouponTextBlocks.isChromeLine(line) &&
                CouponCodeExtractor.extract(line) == null
        }
    }

    private fun extractDescription(lines: List<String>, store: String?, code: String?): String? {
        val text = lines.joinToString("\n")
        val ownedOfferLine = lines.firstOrNull { CouponTextBlocks.looksLikeSelectedCardOfferLine(it) }
        return ownedOfferLine
            ?: descriptionExtractor.extractRawOfferDescription(text, code)
            ?: descriptionExtractor.extract(text, storeName = store.orEmpty(), redeemCode = code, sourceText = text)
            ?: DescriptionUtils.NEEDS_REVIEW_DESCRIPTION
    }

    private companion object {
        private const val NO_CODE_EVIDENCE = "NO CODE NEEDED"
    }
}
