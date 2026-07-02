package com.example.coupontracker.universal

import com.example.coupontracker.data.model.FieldType
import com.example.coupontracker.util.IndianDateParser
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

internal class UniversalCandidateBlender(
    private val textHeuristics: UniversalExtractionTextHeuristics = UniversalExtractionTextHeuristics
) {
    private companion object {
        private const val DEFAULT_THRESHOLD = 0.35f
        private val FIELD_THRESHOLDS = mapOf(
            FieldType.STORE_NAME to 0.45f,
            FieldType.DESCRIPTION to 0.40f,
            FieldType.COUPON_CODE to 0.55f,
            FieldType.EXPIRY_DATE to 0.50f,
            FieldType.AMOUNT to 0.42f
        )
    }

    fun blendCandidates(
        candidateBuckets: Map<FieldType, List<ExtractionCandidate>>,
        cleanedOcr: String,
        context: ExtractionContext
    ): Map<FieldType, ExtractionCandidate> {
        val blended = mutableMapOf<FieldType, ExtractionCandidate>()
        for ((fieldType, candidates) in candidateBuckets) {
            if (candidates.isEmpty()) continue
            val normalizedCounts = candidates.groupingBy { textHeuristics.normalizeForField(fieldType, it.text) }.eachCount()
            var bestCandidate: ExtractionCandidate? = null
            var bestScore = 0f

            for (candidate in candidates.sortedByDescending { it.confidence }) {
                val normalized = textHeuristics.normalizeForField(fieldType, candidate.text)
                val consensusBoost = ((normalizedCounts[normalized] ?: 1) - 1) * 0.08f
                val validated = applyFieldValidation(
                    fieldType = fieldType,
                    text = candidate.text,
                    baseConfidence = candidate.confidence + consensusBoost,
                    cleanedOcr = cleanedOcr,
                    context = context
                )
                val threshold = FIELD_THRESHOLDS[fieldType] ?: DEFAULT_THRESHOLD

                if (validated >= threshold && validated >= bestScore) {
                    bestCandidate = candidate.copy(confidence = validated.coerceAtMost(1f))
                    bestScore = validated
                } else if (bestCandidate == null && candidate.text.isNotBlank()) {
                    bestCandidate = candidate.copy(confidence = validated.coerceAtMost(1f))
                    bestScore = validated
                }
            }

            bestCandidate?.let { blended[fieldType] = it }
        }
        return blended
    }

    fun calculateOverallConfidence(
        blendedFields: Map<FieldType, ExtractionCandidate>,
        accumulator: Map<FieldType, MutableList<ExtractionCandidate>>
    ): Float {
        if (blendedFields.isEmpty()) return 0f

        var weightedSum = 0f
        var totalWeight = 0f

        for ((field, candidate) in blendedFields) {
            val baseWeight = when (field) {
                FieldType.STORE_NAME -> 1.3f
                FieldType.DESCRIPTION -> 1.4f
                FieldType.COUPON_CODE -> 1.2f
                FieldType.EXPIRY_DATE -> 1.1f
                FieldType.AMOUNT -> 1.0f
                else -> 0.8f
            }
            val normalized = textHeuristics.normalizeForField(field, candidate.text)
            val consensus = accumulator[field]
                ?.count { textHeuristics.normalizeForField(field, it.text) == normalized }
                ?.coerceAtLeast(1) ?: 1
            val consensusBoost = (consensus - 1) * 0.05f
            val adjusted = (candidate.confidence + consensusBoost).coerceAtMost(1f)
            weightedSum += adjusted * baseWeight
            totalWeight += baseWeight
        }

        return (weightedSum / totalWeight).coerceIn(0f, 1f)
    }

    private fun applyFieldValidation(
        fieldType: FieldType,
        text: String,
        baseConfidence: Float,
        cleanedOcr: String,
        context: ExtractionContext
    ): Float {
        var confidence = baseConfidence
        when (fieldType) {
            FieldType.COUPON_CODE -> {
                val normalized = text.trim().uppercase(Locale.ROOT)
                if (normalized.contains("NO_CODE")) {
                    confidence = if (textHeuristics.hasExplicitNoCodeEvidence(cleanedOcr, context)) {
                        min(confidence, 0.45f)
                    } else {
                        0f
                    }
                } else if (!normalized.matches(Regex("[A-Z0-9-]{4,}"))) {
                    confidence *= 0.6f
                }
            }
            FieldType.AMOUNT -> {
                val value = textHeuristics.parseCompoundAmountValue(text)
                if (value == null || value <= 0.0) {
                    confidence *= 0.5f
                } else if (text.contains("+")) {
                    confidence = max(confidence, 0.55f)
                }
            }
            FieldType.EXPIRY_DATE -> {
                val baseDate = with(textHeuristics) { context.baseLocalDate() }
                val parseResult = IndianDateParser.extractExpiryFromText(text, baseDate)
                if (parseResult.date != null) {
                    confidence = max(confidence, parseResult.confidence)
                } else {
                    val fallback = IndianDateParser.extractExpiryFromText(cleanedOcr, baseDate)
                    if (fallback.date == null) {
                        confidence *= 0.6f
                    }
                }
            }
            FieldType.STORE_NAME -> {
                if (textHeuristics.isGenericStoreName(text)) {
                    confidence *= 0.5f
                }
            }
            FieldType.DESCRIPTION -> {
                if (textHeuristics.isGenericDescription(text)) {
                    confidence *= 0.5f
                }
            }
            else -> {}
        }
        return confidence.coerceIn(0f, 1f)
    }
}
