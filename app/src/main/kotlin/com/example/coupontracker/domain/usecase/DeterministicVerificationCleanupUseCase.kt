package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.CouponDedupUtils
import com.example.coupontracker.extraction.quality.OfferTextQuality
import com.example.coupontracker.extraction.rules.TextExtractor
import com.example.coupontracker.util.CouponExtractionConfidenceScorer
import com.example.coupontracker.util.ExtractionRecommendation
import com.example.coupontracker.util.GenericFieldHeuristics
import com.example.coupontracker.util.OcrEvidenceValidator
import com.example.coupontracker.util.PostOcrCouponNormalizer
import com.example.coupontracker.util.StoreCandidateValidator
import org.json.JSONObject
import java.util.Date
import java.util.Locale

class DeterministicVerificationCleanupUseCase(
    private val textExtractor: TextExtractor = TextExtractor()
) {
    fun clean(
        current: Coupon,
        rawOcr: String,
        captureTimestamp: Date? = null
    ): Coupon? {
        val allowUserEditedFallback = current.extractionSource == Coupon.ExtractionSource.USER_EDITED
        val info = textExtractor.extractCouponInfoSync(rawOcr, captureTimestamp ?: current.createdAt)
        val extractedCode = info.redeemCode?.trim()
            ?.takeIf { !GenericFieldHeuristics.isGenericOrMissingCode(it) }
            ?.takeIf { OcrEvidenceValidator.isPhraseSupported(it, rawOcr) }
        val currentStrongCode = current.redeemCode
            ?.takeIf { it.isNotBlank() && !GenericFieldHeuristics.isGenericOrMissingCode(it) }
            ?.takeIf { OcrEvidenceValidator.isPhraseSupported(it, rawOcr) }
        val selectedCode = extractedCode ?: currentStrongCode ?: current.redeemCode
            ?.takeIf { allowUserEditedFallback && it.isNotBlank() }
        val noCodeRequired = hasNoCodeEvidence(rawOcr)
        val codeSource = when {
            extractedCode != null -> FIELD_SOURCE_OCR_RULE
            currentStrongCode != null -> FIELD_SOURCE_PRESERVED
            noCodeRequired -> FIELD_SOURCE_OCR_RULE
            selectedCode != null && allowUserEditedFallback -> FIELD_SOURCE_USER_EDITED
            else -> FIELD_SOURCE_MISSING
        }

        val extractedStore = info.storeName.trim()
            .takeIf { it.isNotBlank() && !GenericFieldHeuristics.isGenericOrMissing(it) }
            ?.takeIf { OcrEvidenceValidator.isPhraseSupported(it, rawOcr) }
        val currentStrongStore = current.storeName
            .takeIf { it.isNotBlank() && !GenericFieldHeuristics.isGenericOrMissing(it) }
            .takeIf { StoreCandidateValidator.isAcceptable(it, rawOcr) }
            .takeIf { OcrEvidenceValidator.isPhraseSupported(it, rawOcr) }
        val preserveCurrentStore = current.extractionSource in setOf(
            Coupon.ExtractionSource.USER_EDITED,
            Coupon.ExtractionSource.VISION_VERIFIED
        )
        val selectedStore = if (preserveCurrentStore) {
            currentStrongStore ?: extractedStore
        } else {
            extractedStore ?: currentStrongStore
        } ?: current.storeName
            .takeIf { allowUserEditedFallback && it.isNotBlank() && !GenericFieldHeuristics.isGenericOrMissing(it) }
            ?: return null
        val storeSource = when {
            preserveCurrentStore && selectedStore == currentStrongStore -> FIELD_SOURCE_PRESERVED
            selectedStore == extractedStore -> FIELD_SOURCE_OCR_RULE
            selectedStore == currentStrongStore -> FIELD_SOURCE_PRESERVED
            allowUserEditedFallback -> FIELD_SOURCE_USER_EDITED
            else -> FIELD_SOURCE_MISSING
        }

        val scopedOcr = textExtractor.extractCouponBlockForStore(rawOcr, selectedStore) ?: rawOcr
        val normalized = PostOcrCouponNormalizer.normalize(
            currentDescription = "",
            ocrText = scopedOcr,
            storeName = selectedStore,
            redeemCode = selectedCode
        )
        val normalizedDescription = normalized.description
            ?.takeIf(::isSupportedCleanupDescription)
            ?.takeIf { OcrEvidenceValidator.isPhraseSupported(it, rawOcr) || hasSupportedDescriptionTokens(it, rawOcr) }
        val extractedDescription = info.description.takeIf(::isSupportedCleanupDescription)
            ?.takeIf { OcrEvidenceValidator.isPhraseSupported(it, rawOcr) || hasSupportedDescriptionTokens(it, rawOcr) }
        val currentStrongDescription = current.description
            .takeIf(::isSupportedCleanupDescription)
            ?.takeIf { OcrEvidenceValidator.isPhraseSupported(it, rawOcr) || hasSupportedDescriptionTokens(it, rawOcr) }
        val selectedDescription = selectBestCleanupDescription(
            normalizedDescription,
            extractedDescription,
            currentStrongDescription
        )
            ?: current.description.takeIf { allowUserEditedFallback && GenericFieldHeuristics.isMeaningfulDescription(it) }
            ?: return null
        val descriptionSource = when {
            selectedDescription == normalizedDescription || selectedDescription == extractedDescription -> FIELD_SOURCE_OCR_RULE
            selectedDescription == currentStrongDescription -> FIELD_SOURCE_PRESERVED
            allowUserEditedFallback -> FIELD_SOURCE_USER_EDITED
            else -> FIELD_SOURCE_MISSING
        }

        val currentStrongExpiry = current.expiryDate
        val selectedExpiry = info.expiryDate ?: currentStrongExpiry ?: current.expiryDate.takeIf { allowUserEditedFallback }
        val expirySource = when {
            info.expiryDate != null -> FIELD_SOURCE_OCR_RULE
            currentStrongExpiry != null -> FIELD_SOURCE_PRESERVED
            selectedExpiry != null && allowUserEditedFallback -> FIELD_SOURCE_USER_EDITED
            else -> FIELD_SOURCE_MISSING
        }
        if (selectedCode.isNullOrBlank() && selectedExpiry == null && !noCodeRequired) {
            return null
        }

        val verified = current.copy(
            storeName = selectedStore,
            description = selectedDescription,
            expiryDate = selectedExpiry,
            redeemCode = selectedCode,
            codeState = when {
                !selectedCode.isNullOrBlank() -> Coupon.CodeState.PRESENT
                noCodeRequired -> Coupon.CodeState.NO_CODE_NEEDED
                else -> current.codeState
            },
            expiryState = when {
                selectedExpiry != null -> Coupon.ExpiryState.PRESENT
                else -> current.expiryState
            },
            category = info.category,
            status = info.status ?: Coupon.Status.ACTIVE,
            minimumPurchase = info.minimumPurchase,
            maximumDiscount = info.maximumDiscount,
            paymentMethod = info.paymentMethod,
            platformType = info.platformType,
            usageLimit = info.usageLimit,
            cleanupStatus = Coupon.CleanupStatus.CLEANED,
            cleanupFinishedAt = Date(),
            cleanupError = null,
            lastCleanedBy = "OCR rules",
            extractionSource = if (allowUserEditedFallback && listOf(storeSource, descriptionSource, codeSource, expirySource).contains(FIELD_SOURCE_USER_EDITED)) {
                Coupon.ExtractionSource.USER_EDITED
            } else {
                Coupon.ExtractionSource.OCR_VERIFIED
            },
            extractionRunPath = buildFieldSourceRunPath(
                stage = "deterministic_cleanup",
                storeSource = storeSource,
                descriptionSource = descriptionSource,
                codeSource = codeSource,
                expirySource = expirySource
            ),
            normalizedDescription = CouponDedupUtils.normalizeDescription(selectedDescription),
            needsAttention = normalized.needsAttention || listOf(storeSource, descriptionSource, codeSource, expirySource).contains(FIELD_SOURCE_USER_EDITED),
            updatedAt = Date()
        )
        return withConfidenceAssessment(verified, rawOcr)
    }

    private fun isSupportedCleanupDescription(value: String?): Boolean {
        return GenericFieldHeuristics.isMeaningfulDescription(value) &&
            OfferTextQuality.isLikelyOfferText(value) &&
            !OfferTextQuality.isLikelyDateOrContextNoise(value)
    }

    private fun selectBestCleanupDescription(vararg candidates: String?): String? {
        return candidates
            .filterNotNull()
            .distinctBy { it.trim().lowercase(Locale.ROOT) }
            .maxWithOrNull(
                compareBy<String> { OfferTextQuality.score(it) }
                    .thenBy { it.length }
            )
    }

    private fun buildFieldSourceRunPath(
        stage: String,
        storeSource: String,
        descriptionSource: String,
        codeSource: String,
        expirySource: String
    ): String {
        return JSONObject()
            .put("stage", stage)
            .put("storeName", storeSource)
            .put("description", descriptionSource)
            .put("redeemCode", codeSource)
            .put("expiryDate", expirySource)
            .toString()
    }

    private fun hasSupportedDescriptionTokens(description: String, rawOcr: String?): Boolean {
        if (rawOcr.isNullOrBlank()) return true
        val ocrTokens = rawOcr.lowercase(Locale.ROOT)
        val candidateTokens = description
            .lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .map { it.trim(',', '.', '*', ':', ';', '(', ')') }
            .filter { it.length >= 3 }
        val supportedCount = candidateTokens.count { token -> ocrTokens.contains(token) }
        return if (candidateTokens.size <= 2) {
            candidateTokens.isNotEmpty() && supportedCount == candidateTokens.size
        } else {
            supportedCount >= 3
        }
    }

    private fun hasNoCodeEvidence(rawOcr: String?): Boolean {
        val normalized = rawOcr.orEmpty()
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isBlank()) return false
        return Regex("\\bno\\s+code(?:\\s+needed|required)?\\b").containsMatchIn(normalized) ||
            normalized.contains("nocodeneeded") ||
            normalized.contains("no code needed")
    }

    private fun withConfidenceAssessment(coupon: Coupon, rawOcr: String?): Coupon {
        val assessment = CouponExtractionConfidenceScorer.score(coupon, rawOcr)
        return coupon.copy(
            extractionQualityScore = assessment.score,
            extractionConfidenceBreakdown = coupon.extractionConfidenceBreakdown.ifEmpty {
                assessment.fieldConfidences
            },
            needsAttention = coupon.needsAttention ||
                assessment.recommendation != ExtractionRecommendation.SAVE_DIRECTLY
        )
    }

    private companion object {
        private const val FIELD_SOURCE_OCR_RULE = "OCR_RULE"
        private const val FIELD_SOURCE_MISSING = "MISSING"
        private const val FIELD_SOURCE_USER_EDITED = "USER_EDITED"
        private const val FIELD_SOURCE_PRESERVED = "PRESERVED"
    }
}
