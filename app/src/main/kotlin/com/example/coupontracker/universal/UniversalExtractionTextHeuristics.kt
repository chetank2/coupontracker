package com.example.coupontracker.universal

import android.util.Log
import com.example.coupontracker.data.model.FieldType
import com.example.coupontracker.extraction.quality.OfferTextQuality
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

internal object UniversalExtractionTextHeuristics {
    private const val TAG = "UniversalExtractionTextHeuristics"

    private val GENERIC_STORE_NAMES = setOf(
        "store",
        "shop",
        "brand",
        "seller",
        "minimum",
        "minimum order",
        "minimum order value",
        "order value",
        "value",
        "validity",
        "details"
    )
    private val GENERIC_DESCRIPTION_PHRASES = setOf(
        "coupon offer",
        "coupon extracted",
        "no description",
        "error processing coupon"
    )
    private val EXPLICIT_NO_CODE_PHRASES = listOf(
        Regex("\\bno\\s+(?:coupon\\s+|promo\\s+|voucher\\s+)?code\\s+(?:needed|required)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:coupon\\s+|promo\\s+|voucher\\s+)?code\\s+(?:not\\s+required|is\\s+not\\s+required)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bwithout\\s+(?:a\\s+)?(?:coupon\\s+|promo\\s+|voucher\\s+)?code\\b", RegexOption.IGNORE_CASE),
        Regex("\\bauto[-\\s]?applied\\b", RegexOption.IGNORE_CASE),
        Regex("\\bautomatically\\s+applied\\b", RegexOption.IGNORE_CASE)
    )
    private val STANDALONE_NO_CODE_LINES = setOf(
        "no code",
        "no coupon code",
        "no promo code",
        "no voucher code"
    )
    private val NON_CODE_PLACEHOLDER_TOKENS = setOf(
        "NEEDED",
        "REQUIRED",
        "FOUND",
        "DETECTED",
        "MISSING",
        "UNKNOWN"
    )

    fun ExtractionContext.baseLocalDate(): LocalDate {
        return captureTimestamp
            ?.toInstant()
            ?.atZone(ZoneId.of("Asia/Kolkata"))
            ?.toLocalDate()
            ?: LocalDate.now()
    }

    fun parseCompoundAmountValue(text: String): Double? {
        val normalized = text.lowercase(Locale.ROOT)
        val percentMatch = Regex("(\\d+(?:\\.\\d+)?)%").find(normalized)
        if (percentMatch != null) {
            return percentMatch.groupValues[1].toDoubleOrNull()
        }
        val amountMatch = Regex("(?:₹|rs\\.?|inr|usd|eur|gbp|\\$|€|£)?\\s*(\\d+(?:,\\d{3})*(?:\\.\\d+)?)").find(normalized)
        if (amountMatch != null) {
            return amountMatch.groupValues[1].replace(",", "").toDoubleOrNull()
        }
        return null
    }

    fun normalizeForField(fieldType: FieldType, text: String): String {
        return when (fieldType) {
            FieldType.COUPON_CODE -> text.trim().uppercase(Locale.ROOT)
            FieldType.AMOUNT -> text.replace("\\s".toRegex(), "").lowercase(Locale.ROOT)
            FieldType.STORE_NAME -> text.trim().lowercase(Locale.ROOT)
            FieldType.EXPIRY_DATE -> text.trim().lowercase(Locale.ROOT)
            else -> text.trim().lowercase(Locale.ROOT)
        }
    }

    fun hasExplicitNoCodeEvidence(
        text: String?,
        context: ExtractionContext? = null
    ): Boolean {
        val evidenceText = listOfNotNull(
            text,
            context?.cleanedOcrText,
            context?.originalOcrText
        )
            .joinToString("\n")
            .trim()

        if (evidenceText.isBlank()) return false

        if (EXPLICIT_NO_CODE_PHRASES.any { it.containsMatchIn(evidenceText) }) return true

        return evidenceText.lineSequence()
            .map { line ->
                line.lowercase(Locale.ROOT)
                    .replace(Regex("[^a-z0-9]+"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            .any { it in STANDALONE_NO_CODE_LINES }
    }

    fun applyLearnedPattern(pattern: String, text: String): String {
        return try {
            val regex = Regex(pattern, RegexOption.IGNORE_CASE)
            regex.find(text)?.value ?: ""
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply learned pattern $pattern", e)
            ""
        }
    }

    fun detectCompoundAmount(text: String): String? {
        val regex = Regex("""₹\s*\d[\d,]*(?:\s*\+\s*₹?\s*\d[\d,]*\s*(?:cashback|back)?)""", RegexOption.IGNORE_CASE)
        return regex.find(text)?.value?.trim()
    }

    fun detectCouponCode(text: String): String? {
        val regex = Regex("""(?i)(?:code|apply|use)[:\s-]*([A-Z0-9]{4,})""")
        return regex.findAll(text)
            .mapNotNull { match ->
                val matchedText = match.value.lowercase(Locale.ROOT)
                val code = match.groupValues.getOrNull(1)?.uppercase(Locale.ROOT)
                code
                    ?.takeUnless { it in NON_CODE_PLACEHOLDER_TOKENS }
                    ?.takeUnless { matchedText.contains(Regex("\\bno\\s+code\\b")) }
            }
            .firstOrNull()
    }

    fun extractStoreFromContext(text: String, context: ExtractionContext): String? {
        val prioritized = context.brandHint?.takeIf { it.isNotBlank() }
        if (prioritized != null && !isGenericStoreName(prioritized)) return prioritized

        val pattern = Regex("""(?i)(?:from|at|by)\s+([A-Za-z0-9&' ]{3,30})""")
        val match = pattern.find(text)
        val candidate = match?.groupValues?.getOrNull(1)?.trim()
        if (candidate != null && !isGenericStoreName(candidate)) {
            return candidate.split(" ").joinToString(" ") { token ->
                token.lowercase(Locale.ROOT).replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
                }
            }
        }

        val firstLine = text.lines().map { it.trim() }.firstOrNull { it.isNotBlank() && it.any { ch -> ch.isLetter() } }
        return firstLine?.takeIf { !isGenericStoreName(it) }
    }

    fun extractMeaningfulSnippet(text: String): String? {
        val candidates = text.lines()
            .map { it.trim() }
            .filter { it.length >= 6 && !it.startsWith("http", ignoreCase = true) }
            .filterNot { line ->
                val lower = line.lowercase(Locale.ROOT)
                lower.contains("terms and conditions") ||
                    lower.contains("valid on all platforms") ||
                    lower.startsWith("tnc", ignoreCase = true)
            }
            .filter { line ->
                OfferTextQuality.isLikelyOfferText(line) &&
                    !OfferTextQuality.isLikelyDateOrContextNoise(line)
            }
        val snippet = candidates.firstOrNull()
        return snippet?.take(180)
    }

    fun isGenericStoreName(name: String?): Boolean {
        if (name.isNullOrBlank()) return true
        val normalized = name.trim().lowercase(Locale.ROOT)
        if (normalized.matches(Regex("store\\d*"))) return true

        return GENERIC_STORE_NAMES.any { generic ->
            normalized == generic || normalized.startsWith("$generic ")
        }
    }

    fun isGenericDescription(description: String?): Boolean {
        if (description.isNullOrBlank()) return true
        val normalized = description.trim().lowercase(Locale.ROOT)
        return GENERIC_DESCRIPTION_PHRASES.any { normalized.contains(it) } ||
            !OfferTextQuality.isLikelyOfferText(description) ||
            OfferTextQuality.isLikelyDateOrContextNoise(description)
    }
}
