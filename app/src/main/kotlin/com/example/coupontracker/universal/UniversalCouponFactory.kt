package com.example.coupontracker.universal

import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldType
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.extraction.quality.OfferTextQuality
import com.example.coupontracker.util.IndianDateParser
import com.example.coupontracker.util.StoreCandidateValidator
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

internal class UniversalCouponFactory(
    private val textHeuristics: UniversalExtractionTextHeuristics = UniversalExtractionTextHeuristics
) {
    private companion object {
        private const val TAG = "UniversalCouponFactory"
        private const val UNOWNED_STAGE = "universal_full_text_candidate_review"
        private const val UNOWNED_REASON = "full_text_candidates_without_owned_surface"
    }

    fun buildCouponFromFields(
        extractedFields: Map<FieldType, ExtractionCandidate>,
        imageUri: String,
        cleanedOcr: String,
        context: ExtractionContext
    ): Coupon {
        val storeNameCandidate = extractedFields[FieldType.STORE_NAME]
            ?.takeIf { candidate -> StoreCandidateValidator.isAcceptable(candidate.text, cleanedOcr) }
        val storeName = storeNameCandidate?.text?.takeIf { it.isNotBlank() }
            ?: textHeuristics.extractStoreFromContext(cleanedOcr, context)
            ?: Coupon.Defaults.UNKNOWN_STORE

        val redeemCode = extractedFields[FieldType.COUPON_CODE]
            ?.text
        val noCodeRequired = redeemCode?.equals("NO_CODE_NEEDED", ignoreCase = true) == true
        val persistedRedeemCode = redeemCode
            ?.takeIf { !noCodeRequired }

        val expiryFallbackText = listOfNotNull(
            cleanedOcr,
            context.originalOcrText
        ).joinToString("\n")
        val expiryDate = extractedFields[FieldType.EXPIRY_DATE]?.text
            ?.let { parseExpiryDate(it, context.captureTimestamp, expiryFallbackText) }
            ?: parseExpiryDate(expiryFallbackText, context.captureTimestamp, expiryFallbackText)

        val amountCandidate = extractedFields[FieldType.AMOUNT]
        val cashbackDetail = amountCandidate
            ?.text
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { DescriptionUtils.formatCashbackDetail(it) ?: it }

        val description = buildDescription(extractedFields, cleanedOcr, storeName)

        val confidenceBreakdown = extractedFields.entries.associate { (fieldType, candidate) ->
            fieldType.name.lowercase(Locale.ROOT) to candidate.confidence
        }

        val storeSource = storeNameCandidate?.context?.get("source")
            ?: storeNameCandidate?.source?.name
        val storeEvidence = storeNameCandidate?.text?.takeIf { it.isNotBlank() }
            ?.let { listOf(it) }
            ?: emptyList()

        val baseCoupon = Coupon(
            storeName = storeName,
            description = description,
            redeemCode = persistedRedeemCode,
            imageUri = imageUri,
            expiryDate = expiryDate,
            storeNameSource = storeSource,
            storeNameEvidence = storeEvidence,
            extractionConfidenceBreakdown = confidenceBreakdown,
            extractionStage = "unowned_candidate",
            extractionRunPath = buildUnownedRunPath(
                candidateCount = extractedFields.size,
                hasStoreCandidate = storeNameCandidate != null,
                hasCodeCandidate = redeemCode != null,
                hasExpiryCandidate = expiryDate != null
            ),
            needsAttention = true,
            extractionSource = Coupon.ExtractionSource.OCR_FAST,
            codeState = when {
                noCodeRequired -> Coupon.CodeState.NO_CODE_NEEDED
                persistedRedeemCode != null -> Coupon.CodeState.PRESENT
                else -> Coupon.CodeState.UNKNOWN
            },
            expiryState = if (expiryDate != null) {
                Coupon.ExpiryState.PRESENT
            } else {
                Coupon.ExpiryState.UNKNOWN
            },
            layoutState = Coupon.LayoutState.LOW_CONFIDENCE,
            debugVisionEvidence = buildUnownedEvidence(
                source = "universal_extraction",
                cleanedOcr = cleanedOcr,
                extractedFields = extractedFields
            )
        )
        return if (cashbackDetail != null) {
            baseCoupon.withAdditionalDetails(cashbackDetail)
        } else {
            baseCoupon
        }
    }

    fun createReviewOnlyCoupon(cleanedOcr: String): Coupon {
        val description = textHeuristics.extractMeaningfulSnippet(cleanedOcr)
            ?: cleanedOcr.take(160).ifBlank { "Captured coupon text" }

        return Coupon(
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = description,
            redeemCode = null,
            imageUri = null,
            status = "NEEDS_REVIEW",
            extractionStage = "unowned_candidate",
            extractionRunPath = buildUnownedRunPath(
                candidateCount = 0,
                hasStoreCandidate = false,
                hasCodeCandidate = false,
                hasExpiryCandidate = false
            ),
            needsAttention = true,
            extractionSource = Coupon.ExtractionSource.OCR_FAST,
            codeState = Coupon.CodeState.UNKNOWN,
            expiryState = Coupon.ExpiryState.UNKNOWN,
            layoutState = Coupon.LayoutState.LOW_CONFIDENCE,
            debugVisionEvidence = buildUnownedEvidence(
                source = "universal_extraction_error",
                cleanedOcr = cleanedOcr,
                extractedFields = emptyMap()
            )
        )
    }

    private fun buildUnownedRunPath(
        candidateCount: Int,
        hasStoreCandidate: Boolean,
        hasCodeCandidate: Boolean,
        hasExpiryCandidate: Boolean
    ): String {
        return JSONObject()
            .put("stage", UNOWNED_STAGE)
            .put("reason", UNOWNED_REASON)
            .put("candidateCount", candidateCount)
            .put("hasStoreCandidate", hasStoreCandidate)
            .put("hasCodeCandidate", hasCodeCandidate)
            .put("hasExpiryCandidate", hasExpiryCandidate)
            .toString()
    }

    private fun buildUnownedEvidence(
        source: String,
        cleanedOcr: String,
        extractedFields: Map<FieldType, ExtractionCandidate>
    ): String {
        val fields = JSONObject()
        extractedFields.forEach { (fieldType, candidate) ->
            fields.put(
                fieldType.name.lowercase(Locale.ROOT),
                JSONObject()
                    .put("source", candidate.source.name)
                    .put("confidence", candidate.confidence)
                    .put("contextSource", candidate.context["source"] ?: candidate.context["pass"])
            )
        }
        return JSONObject()
            .put("stage", UNOWNED_STAGE)
            .put("source", source)
            .put("ownership", "unproven")
            .put("reason", UNOWNED_REASON)
            .put("cleanedOcrLength", cleanedOcr.length)
            .put("fields", fields)
            .toString()
    }

    private fun buildDescription(
        extractedFields: Map<FieldType, ExtractionCandidate>,
        cleanedOcr: String,
        storeName: String
    ): String {
        val descriptionCandidate = extractedFields[FieldType.DESCRIPTION]
            ?.text
            ?.takeIf { !textHeuristics.isGenericDescription(it) }
            ?.takeIf { OfferTextQuality.isLikelyOfferText(it) }
            ?.takeIf { !OfferTextQuality.isLikelyDateOrContextNoise(it) }
        if (descriptionCandidate != null) {
            return descriptionCandidate
        }

        textHeuristics.extractMeaningfulSnippet(cleanedOcr)?.let { return it }

        return buildString {
            append("Offer from $storeName")
        }
    }

    private fun parseExpiryDate(
        dateText: String,
        captureTimestamp: Date?,
        fallbackText: String
    ): Date? {
        return try {
            val baseDate = captureTimestamp?.toInstant()
                ?.atZone(ZoneId.of("Asia/Kolkata"))
                ?.toLocalDate()
                ?: LocalDate.now()
            val parseResult = IndianDateParser.extractExpiryFromText(dateText, baseDate)
            val fallback = IndianDateParser.extractExpiryFromText(fallbackText, baseDate)
            val localDate = parseResult.date
                ?: IndianDateParser.parseExpiryIST(dateText, baseDate).date
                ?: fallback.date
            localDate?.let {
                val zone = ZoneId.of("Asia/Kolkata")
                val endOfDay = it.atTime(LocalTime.of(23, 59, 59))
                Date.from(endOfDay.atZone(zone).toInstant())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse expiry date: $dateText", e)
            null
        }
    }
}
