package com.example.coupontracker.universal

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldType
import com.example.coupontracker.extraction.FieldCandidate
import com.example.coupontracker.extraction.ProgressiveExtractionResult
import com.example.coupontracker.extraction.ProgressiveExtractionService
import com.example.coupontracker.extraction.TextBlock
import com.example.coupontracker.extraction.validation.CouponFieldBundleValidator
import com.example.coupontracker.extraction.validation.FieldValueBundle
import com.example.coupontracker.extraction.validation.SpatialFieldConsistencyValidator
import com.example.coupontracker.util.IndianDateParser
import com.example.coupontracker.util.OcrTextCleaner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Universal extraction orchestrator that blends deterministic patterns,
 * LLM-driven semantics, learned patterns, heuristics, and contextual defaults.
 * The cleaned OCR transcript is preserved end-to-end so every fallback stage
 * has access to the same canonical text.
 */
@Singleton
class UniversalExtractionService @Inject constructor(
    @ApplicationContext private val androidContext: Context,
    private val fieldDetector: UniversalFieldDetector,
    private val patternLearner: PatternLearningEngine,
    private val confidenceScorer: AdaptiveConfidenceScorer,
    private val progressiveExtractionService: ProgressiveExtractionService
) {
    private val spatialValidator = SpatialFieldConsistencyValidator()
    private val bundleValidator = CouponFieldBundleValidator(spatialValidator)
    private val textHeuristics = UniversalExtractionTextHeuristics
    private val candidateBlender = UniversalCandidateBlender(textHeuristics)
    private val couponFactory = UniversalCouponFactory(textHeuristics)

    companion object {
        private const val TAG = "UniversalExtractionService"
        private val SUPPORTED_FIELDS = setOf(
            FieldType.STORE_NAME,
            FieldType.DESCRIPTION,
            FieldType.COUPON_CODE,
            FieldType.EXPIRY_DATE,
            FieldType.AMOUNT
        )
    }

    suspend fun extractCoupon(
        image: Bitmap,
        ocrText: String,
        context: ExtractionContext = ExtractionContext(),
        ocrBlocks: List<TextBlock> = emptyList()
    ): UniversalExtractionResult = withContext(Dispatchers.Default) {
        val cleanedOcr = OcrTextCleaner.cleanOcrText(ocrText).trim().ifBlank { ocrText }
        val contextWithText = context.copy(
            cleanedOcrText = cleanedOcr,
            originalOcrText = ocrText,
            ocrBlocks = ocrBlocks.ifEmpty { context.ocrBlocks }
        )

        val candidateBuckets = mutableMapOf<FieldType, MutableList<ExtractionCandidate>>()
        val imageUri = image.toString()

        return@withContext try {
            Log.d(TAG, "Starting universal extraction with cleaned OCR length=${cleanedOcr.length}")
            runDeterministicPass(image, cleanedOcr, contextWithText, candidateBuckets)
            runProgressivePass(image, cleanedOcr, imageUri, contextWithText, candidateBuckets)
            runLearnedPatternPass(cleanedOcr, contextWithText, candidateBuckets)
            runHeuristicPass(cleanedOcr, contextWithText, candidateBuckets)
            runDefaultPass(cleanedOcr, contextWithText, candidateBuckets)

            val allCandidates = candidateBuckets.mapValues { it.value.toList() }
            val blendedFields = candidateBlender.blendCandidates(allCandidates, cleanedOcr, contextWithText)
            val coupon = couponFactory.buildCouponFromFields(blendedFields, imageUri, cleanedOcr, contextWithText)
            val confidence = candidateBlender.calculateOverallConfidence(blendedFields, candidateBuckets)
            val fieldCandidates = blendedFields.mapValues { (_, candidate) ->
                FieldCandidate(
                    value = candidate.text,
                    confidence = candidate.confidence,
                    source = candidate.source.name,
                    context = candidate.context["source"] ?: candidate.context["pass"]
                )
            }
            val bundleValidation = bundleValidator.validate(
                bundle = FieldValueBundle(
                    storeName = coupon.storeName,
                    description = coupon.description,
                    redeemCode = coupon.redeemCode,
                    expiryDateText = blendedFields[FieldType.EXPIRY_DATE]?.text
                ),
                fields = fieldCandidates,
                rawOcrText = cleanedOcr,
                ocrBlocks = contextWithText.ocrBlocks,
                imageHeight = image.height
            )
            val spatialResult = bundleValidation.spatialResult
            if (bundleValidation.needsAttention) {
                Log.w(TAG, "Final bundle validation requires checks: ${bundleValidation.reason}")
                return@withContext UniversalExtractionResult(
                    coupon = coupon.copy(needsAttention = true),
                    confidence = confidence.coerceAtMost(if (bundleValidation.trusted) 0.6f else 0.35f),
                    extractedFields = blendedFields,
                    allCandidates = allCandidates,
                    success = bundleValidation.trusted && blendedFields.isNotEmpty(),
                    error = bundleValidation.reason
                )
            }

            if (!spatialResult.consistent) {
                Log.w(TAG, "Spatial validation failed: ${spatialResult.reason}")
                return@withContext UniversalExtractionResult(
                    coupon = coupon.copy(needsAttention = true),
                    confidence = confidence.coerceAtMost(0.35f),
                    extractedFields = blendedFields,
                    allCandidates = allCandidates,
                    success = false,
                    error = spatialResult.reason
                )
            }

            UniversalExtractionResult(
                coupon = coupon,
                confidence = confidence,
                extractedFields = blendedFields,
                allCandidates = allCandidates,
                success = blendedFields.isNotEmpty()
            )
        } catch (e: Exception) {
            Log.e(TAG, "Universal extraction failed", e)
            UniversalExtractionResult(
                coupon = couponFactory.createReviewOnlyCoupon(cleanedOcr),
                confidence = 0f,
                extractedFields = emptyMap(),
                allCandidates = candidateBuckets.mapValues { it.value.toList() },
                success = false,
                error = e.message
            )
        }
    }

    private suspend fun runDeterministicPass(
        image: Bitmap,
        cleanedOcr: String,
        context: ExtractionContext,
        accumulator: MutableMap<FieldType, MutableList<ExtractionCandidate>>
    ) {
        val deterministic = fieldDetector.detectFields(image, cleanedOcr, context)
        appendCandidates(accumulator, deterministic, "deterministic_patterns")
    }

    private suspend fun runProgressivePass(
        image: Bitmap,
        cleanedOcr: String,
        imageUri: String,
        context: ExtractionContext,
        accumulator: MutableMap<FieldType, MutableList<ExtractionCandidate>>
    ) {
        val progressiveResult = try {
            progressiveExtractionService.extractCoupon(
                androidContext = androidContext,
                image = image,
                ocrText = cleanedOcr,
                ocrBlocks = context.ocrBlocks,
                imageUri = imageUri
            )
        } catch (e: Exception) {
            Log.w(TAG, "Progressive pipeline failed: ${e.message}")
            return
        }

        val progressiveCandidates = convertProgressiveCandidates(progressiveResult, cleanedOcr)
        val rescored = progressiveCandidates.mapValues { (field, candidates) ->
            candidates.map { scoreCandidate(field, it) }
        }
        appendCandidates(accumulator, rescored, "progressive_pipeline")
    }

    private suspend fun runLearnedPatternPass(
        cleanedOcr: String,
        context: ExtractionContext,
        accumulator: MutableMap<FieldType, MutableList<ExtractionCandidate>>
    ) {
        val missingFields = SUPPORTED_FIELDS.filter { accumulator[it].isNullOrEmpty() }
        if (missingFields.isEmpty()) return

        val learned = mutableMapOf<FieldType, List<ExtractionCandidate>>()
        for (field in missingFields) {
            val patterns = patternLearner.getRelevantPatterns(field, context)
            if (patterns.isEmpty()) continue

            val candidates = patterns.mapNotNull { learnedPattern ->
                val extracted = textHeuristics.applyLearnedPattern(learnedPattern.pattern, cleanedOcr)
                if (extracted.isBlank()) {
                    null
                } else {
                    ExtractionCandidate(
                        text = extracted,
                        confidence = learnedPattern.confidence,
                        source = ExtractionSource.LEARNED_PATTERN,
                        context = mapOf(
                            "pattern" to learnedPattern.pattern,
                            "pass" to "learned_pattern"
                        )
                    )
                }
            }

            if (candidates.isNotEmpty()) {
                learned[field] = candidates.map { scoreCandidate(field, it) }
            }
        }

        appendCandidates(accumulator, learned, "learned_patterns")
    }

    private suspend fun runHeuristicPass(
        cleanedOcr: String,
        context: ExtractionContext,
        accumulator: MutableMap<FieldType, MutableList<ExtractionCandidate>>
    ) {
        val missingFields = SUPPORTED_FIELDS.filter { accumulator[it].isNullOrEmpty() }.toSet()
        if (missingFields.isEmpty()) return

        val heuristics = mutableMapOf<FieldType, List<ExtractionCandidate>>()

        if (FieldType.EXPIRY_DATE in missingFields) {
            val expirySourceText = listOfNotNull(
                cleanedOcr,
                context.originalOcrText
            ).joinToString("\n")
            val parseResult = IndianDateParser.extractExpiryFromText(
                expirySourceText,
                with(textHeuristics) { context.baseLocalDate() }
            )
            if (parseResult.date != null) {
                val isoDate = parseResult.date.toString()
                val candidate = ExtractionCandidate(
                    text = isoDate,
                    confidence = parseResult.confidence,
                    source = ExtractionSource.CONTEXT_CLUES,
                    context = mapOf(
                        "reason" to parseResult.reason,
                        "pass" to "heuristic_expiry"
                    )
                )
                heuristics[FieldType.EXPIRY_DATE] = listOf(scoreCandidate(FieldType.EXPIRY_DATE, candidate))
            }
        }

        if (FieldType.AMOUNT in missingFields) {
            textHeuristics.detectCompoundAmount(cleanedOcr)?.let { amountText ->
                val candidate = ExtractionCandidate(
                    text = amountText,
                    confidence = 0.52f,
                    source = ExtractionSource.CONTEXT_CLUES,
                    context = mapOf("pass" to "heuristic_amount", "compound" to "true")
                )
                heuristics[FieldType.AMOUNT] = listOf(scoreCandidate(FieldType.AMOUNT, candidate))
            }
        }

        if (FieldType.COUPON_CODE in missingFields) {
            textHeuristics.detectCouponCode(cleanedOcr)?.let { code ->
                val candidate = ExtractionCandidate(
                    text = code,
                    confidence = 0.55f,
                    source = ExtractionSource.CONTEXT_CLUES,
                    context = mapOf("pass" to "heuristic_code")
                )
                heuristics[FieldType.COUPON_CODE] = listOf(scoreCandidate(FieldType.COUPON_CODE, candidate))
            }
        }

        if (FieldType.STORE_NAME in missingFields) {
            textHeuristics.extractStoreFromContext(cleanedOcr, context)?.let { store ->
                val candidate = ExtractionCandidate(
                    text = store,
                    confidence = 0.48f,
                    source = ExtractionSource.CONTEXT_CLUES,
                    context = mapOf("pass" to "heuristic_store")
                )
                heuristics[FieldType.STORE_NAME] = listOf(scoreCandidate(FieldType.STORE_NAME, candidate))
            }
        }

        if (FieldType.DESCRIPTION in missingFields) {
            textHeuristics.extractMeaningfulSnippet(cleanedOcr)?.let { snippet ->
                val candidate = ExtractionCandidate(
                    text = snippet,
                    confidence = 0.45f,
                    source = ExtractionSource.CONTEXT_CLUES,
                    context = mapOf("pass" to "heuristic_description")
                )
                heuristics[FieldType.DESCRIPTION] = listOf(scoreCandidate(FieldType.DESCRIPTION, candidate))
            }
        }

        appendCandidates(accumulator, heuristics, "heuristic_fallbacks")
    }

    private suspend fun runDefaultPass(
        cleanedOcr: String,
        context: ExtractionContext,
        accumulator: MutableMap<FieldType, MutableList<ExtractionCandidate>>
    ) {
        val defaults = mutableMapOf<FieldType, List<ExtractionCandidate>>()

        if (accumulator[FieldType.DESCRIPTION].isNullOrEmpty()) {
            textHeuristics.extractMeaningfulSnippet(cleanedOcr)?.let { snippet ->
                val candidate = ExtractionCandidate(
                    text = snippet,
                    confidence = 0.38f,
                    source = ExtractionSource.CONTEXT_CLUES,
                    context = mapOf("pass" to "context_default")
                )
                defaults[FieldType.DESCRIPTION] = listOf(scoreCandidate(FieldType.DESCRIPTION, candidate))
            }
        }

        if (accumulator[FieldType.COUPON_CODE].isNullOrEmpty()) {
            if (textHeuristics.hasExplicitNoCodeEvidence(cleanedOcr, context)) {
                val candidate = ExtractionCandidate(
                    text = "NO_CODE_NEEDED",
                    confidence = 0.4f,
                    source = ExtractionSource.CONTEXT_CLUES,
                    context = mapOf("pass" to "context_default_code")
                )
                defaults[FieldType.COUPON_CODE] = listOf(scoreCandidate(FieldType.COUPON_CODE, candidate))
            }
        }

        appendCandidates(accumulator, defaults, "context_defaults")
    }

    private fun appendCandidates(
        accumulator: MutableMap<FieldType, MutableList<ExtractionCandidate>>,
        newCandidates: Map<FieldType, List<ExtractionCandidate>>,
        passName: String
    ) {
        for ((field, candidates) in newCandidates) {
            if (candidates.isEmpty()) continue
            val bucket = accumulator.getOrPut(field) { mutableListOf() }
            bucket.addAll(candidates)
            for (candidate in candidates) {
                Log.d(TAG, "Pass $passName produced $field='${candidate.text}' (conf=${candidate.confidence})")
            }
        }
    }

    private suspend fun scoreCandidate(
        fieldType: FieldType,
        candidate: ExtractionCandidate
    ): ExtractionCandidate {
        return try {
            val calibrated = confidenceScorer.scoreCandidate(candidate, fieldType)
            candidate.copy(confidence = calibrated)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to score candidate for $fieldType", e)
            candidate
        }
    }

    private fun convertProgressiveCandidates(
        result: ProgressiveExtractionResult,
        evidenceText: String
    ): Map<FieldType, List<ExtractionCandidate>> {
        return result.extractedFields.mapNotNull { (field, candidate) ->
            if (
                field == FieldType.COUPON_CODE &&
                candidate.value.equals("NO_CODE_NEEDED", ignoreCase = true) &&
                !textHeuristics.hasExplicitNoCodeEvidence(evidenceText)
            ) {
                return@mapNotNull null
            }
            val source = when (candidate.source) {
                "explicit_pattern", "all_caps", "title_case_early", "repeated_word" -> ExtractionSource.PATTERN_MATCHING
                "compound_cashback", "simple_amount", "percentage", "upto_amount" -> ExtractionSource.PATTERN_MATCHING
                "relative_date", "absolute_date", "valid_until" -> ExtractionSource.PATTERN_MATCHING
                "context_code", "generic_code", "no_code_indicator" -> ExtractionSource.CONTEXT_CLUES
                "semantic_from", "semantic_cashback", "semantic_via" -> ExtractionSource.CONTEXT_CLUES
                "semantic_cashback_amount", "semantic_discount_percent", "semantic_discount_amount" -> ExtractionSource.CONTEXT_CLUES
                "semantic_last_amount", "semantic_offer_sentence", "semantic_substantial_sentence" -> ExtractionSource.CONTEXT_CLUES
                "heuristic_capital", "heuristic_number", "heuristic_first_sentence" -> ExtractionSource.PATTERN_MATCHING
                "default_first_line", "default_ocr_text", "default_zero", "default_no_code" -> ExtractionSource.PATTERN_MATCHING
                "learned_pattern" -> ExtractionSource.LEARNED_PATTERN
                else -> ExtractionSource.PATTERN_MATCHING
            }
            val extractionCandidate = ExtractionCandidate(
                text = candidate.value,
                confidence = candidate.confidence,
                source = source,
                context = buildMap {
                    put("source", candidate.source)
                    candidate.context?.let { put("context", it) }
                    put("pass", "progressive")
                }
            )
            field to listOf(extractionCandidate)
        }.toMap()
    }

    suspend fun learnFromSuccess(
        extractionResult: UniversalExtractionResult,
        originalText: String,
        context: ExtractionContext
    ) {
        for ((fieldType, candidate) in extractionResult.extractedFields) {
            patternLearner.learnFromSuccess(
                fieldType = fieldType,
                extractedValue = candidate.text,
                originalText = originalText,
                context = context
            )

            confidenceScorer.updateFromFeedback(
                candidate = candidate,
                fieldType = fieldType,
                wasCorrect = true
            )
        }
    }

    suspend fun learnFromCorrection(
        extractionResult: UniversalExtractionResult,
        correctedCoupon: Coupon,
        originalText: String,
        context: ExtractionContext
    ) {
        correctedCoupon.redeemCode?.let { correctCode ->
            val extractedCandidate = extractionResult.extractedFields[FieldType.COUPON_CODE]
            if (extractedCandidate != null && extractedCandidate.text != correctCode) {
                patternLearner.learnFromCorrection(
                    fieldType = FieldType.COUPON_CODE,
                    incorrectValue = extractedCandidate.text,
                    correctValue = correctCode,
                    originalText = originalText,
                    context = context
                )

                confidenceScorer.updateFromFeedback(
                    candidate = extractedCandidate,
                    fieldType = FieldType.COUPON_CODE,
                    wasCorrect = false
                )
            }
        }

        correctedCoupon.expiryDate?.let { correctDate ->
            val extractedCandidate = extractionResult.extractedFields[FieldType.EXPIRY_DATE]
            if (extractedCandidate != null) {
                val correctDateString = correctDate.toString()
                if (extractedCandidate.text != correctDateString) {
                    patternLearner.learnFromCorrection(
                        fieldType = FieldType.EXPIRY_DATE,
                        incorrectValue = extractedCandidate.text,
                        correctValue = correctDateString,
                        originalText = originalText,
                        context = context
                    )
                }
            }
        }
    }

    suspend fun getExtractionStats(): ExtractionStats {
        val patternStats = patternLearner.getPatternStats()
        val featureImportance = confidenceScorer.getFeatureImportance()
        return ExtractionStats(
            patternStats = patternStats,
            featureImportance = featureImportance,
            totalPatternsLearned = patternStats.values.sumOf { it.totalPatterns }
        )
    }
}

/**
 * Result of universal extraction.
 */
data class UniversalExtractionResult(
    val coupon: Coupon,
    val confidence: Float,
    val extractedFields: Map<FieldType, ExtractionCandidate>,
    val allCandidates: Map<FieldType, List<ExtractionCandidate>>,
    val success: Boolean,
    val error: String? = null
)

/**
 * Aggregated statistics for monitoring.
 */
data class ExtractionStats(
    val patternStats: Map<FieldType, PatternFieldStats>,
    val featureImportance: Map<String, Float>,
    val totalPatternsLearned: Int
)
