package com.example.coupontracker.universal

import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldType
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.extraction.quality.OfferTextQuality
import com.example.coupontracker.util.IndianDateParser
import com.example.coupontracker.util.StoreCandidateValidator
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
            ?.takeIf { !it.equals("NO_CODE_NEEDED", ignoreCase = true) }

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

        val needsAttention = storeName == Coupon.Defaults.UNKNOWN_STORE ||
            storeNameCandidate == null ||
            storeNameCandidate.confidence < 0.5f

        val baseCoupon = Coupon(
            storeName = storeName,
            description = description,
            redeemCode = redeemCode,
            imageUri = imageUri,
            expiryDate = expiryDate,
            storeNameSource = storeSource,
            storeNameEvidence = storeEvidence,
            extractionConfidenceBreakdown = confidenceBreakdown,
            needsAttention = needsAttention
        )
        return if (cashbackDetail != null) {
            baseCoupon.withAdditionalDetails(cashbackDetail)
        } else {
            baseCoupon
        }
    }

    fun createReviewOnlyCoupon(cleanedOcr: String): Coupon {
        val description = textHeuristics.extractMeaningfulSnippet(cleanedOcr)
            ?: cleanedOcr.take(160).ifBlank { "Review required" }

        return Coupon(
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = description,
            redeemCode = null,
            imageUri = null,
            status = "NEEDS_REVIEW",
            needsAttention = true
        )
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
