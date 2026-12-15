package com.example.coupontracker.universal

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.coupontracker.data.model.FieldType
import com.example.coupontracker.extraction.ProgressiveExtractionResult
import com.example.coupontracker.extraction.ProgressiveExtractionService
import com.example.coupontracker.util.IndianDateParser
import kotlinx.coroutines.CancellationException

internal class UniversalCandidatePassRunner(
    private val androidContext: Context,
    private val fieldDetector: UniversalFieldDetector,
    private val patternLearner: PatternLearningEngine,
    private val confidenceScorer: AdaptiveConfidenceScorer,
    private val progressiveExtractionService: ProgressiveExtractionService,
    private val textHeuristics: UniversalExtractionTextHeuristics = UniversalExtractionTextHeuristics
) {
    suspend fun collectCandidates(
        image: Bitmap,
        cleanedOcr: String,
        imageUri: String,
        context: ExtractionContext
    ): MutableMap<FieldType, MutableList<ExtractionCandidate>> {
        val candidateBuckets = mutableMapOf<FieldType, MutableList<ExtractionCandidate>>()
        // java.util.Date is mutable. Snapshot its value once, then give each pass a
        // defensive context so no pass can change another pass's relative-date clock.
        val captureTimestampMillis = context.captureTimestamp?.time
        fun passContext(): ExtractionContext = context.copy(
            captureTimestamp = captureTimestampMillis?.let { java.util.Date(it) }
        )
        runDeterministicPass(image, cleanedOcr, passContext(), candidateBuckets)
        runProgressivePass(image, cleanedOcr, imageUri, passContext(), candidateBuckets)
        runLearnedPatternPass(cleanedOcr, passContext(), candidateBuckets)
        runHeuristicPass(cleanedOcr, passContext(), candidateBuckets)
        runDefaultPass(cleanedOcr, passContext(), candidateBuckets)
        return candidateBuckets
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
                imageUri = imageUri,
                captureTimestamp = context.captureTimestamp?.let { java.util.Date(it.time) }
            )
        } catch (e: CancellationException) {
            throw e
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
        } catch (e: CancellationException) {
            throw e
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

    private companion object {
        private const val TAG = "UniversalCandidatePassRunner"
        private val SUPPORTED_FIELDS = setOf(
            FieldType.STORE_NAME,
            FieldType.DESCRIPTION,
            FieldType.COUPON_CODE,
            FieldType.EXPIRY_DATE,
            FieldType.AMOUNT
        )
    }
}
