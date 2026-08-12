package com.example.coupontracker.universal

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldType
import com.example.coupontracker.extraction.FieldCandidate
import com.example.coupontracker.extraction.ProgressiveExtractionService
import com.example.coupontracker.extraction.TextBlock
import com.example.coupontracker.extraction.validation.CouponFieldBundleValidator
import com.example.coupontracker.extraction.validation.FieldValueBundle
import com.example.coupontracker.extraction.validation.SpatialFieldConsistencyValidator
import com.example.coupontracker.util.OcrTextCleaner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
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
    private val passRunner = UniversalCandidatePassRunner(
        androidContext = androidContext,
        fieldDetector = fieldDetector,
        patternLearner = patternLearner,
        confidenceScorer = confidenceScorer,
        progressiveExtractionService = progressiveExtractionService,
        textHeuristics = textHeuristics
    )

    companion object {
        private const val TAG = "UniversalExtractionService"
    }

    suspend fun extractCoupon(
        image: Bitmap,
        ocrText: String,
        context: ExtractionContext = ExtractionContext(),
        ocrBlocks: List<TextBlock> = emptyList()
    ): UniversalExtractionResult = withContext(Dispatchers.Default) {
        if (context.authoritativeCandidateMode) {
            require(!context.sessionId.isNullOrBlank()) {
                "Authoritative extraction requires a processing session"
            }
            require(!context.candidateId.isNullOrBlank()) {
                "Authoritative extraction requires a processing candidate"
            }
            require(context.ownershipProof?.proven == true) {
                "Authoritative extraction requires positive crop ownership proof"
            }
            require(context.cropBounds != null) {
                "Authoritative extraction requires crop bounds"
            }
            require((context.sourceWidth ?: 0) > 0 && (context.sourceHeight ?: 0) > 0) {
                "Authoritative extraction requires source dimensions"
            }
            require(ocrBlocks.isNotEmpty() || context.ocrBlocks.isNotEmpty()) {
                "Authoritative extraction requires crop-scoped OCR blocks"
            }
        }
        val cleanedOcr = OcrTextCleaner.cleanOcrText(ocrText).trim().ifBlank { ocrText }
        val contextWithText = context.copy(
            cleanedOcrText = cleanedOcr,
            originalOcrText = ocrText,
            ocrBlocks = ocrBlocks.ifEmpty { context.ocrBlocks }
        )

        var candidateBuckets = emptyMap<FieldType, List<ExtractionCandidate>>()
        // A Bitmap's toString() value is an object identity, not a resolvable URI. Keeping
        // the absence explicit prevents metadata extraction from silently changing the
        // relative-expiry reference time in a downstream pass.
        val imageUri = contextWithText.sourceImageUri.orEmpty()

        return@withContext try {
            Log.d(TAG, "Starting universal extraction with cleaned OCR length=${cleanedOcr.length}")
            val mutableCandidateBuckets = passRunner.collectCandidates(
                image = image,
                cleanedOcr = cleanedOcr,
                imageUri = imageUri,
                context = contextWithText
            )

            val allCandidates = mutableCandidateBuckets.mapValues { it.value.toList() }
                .also { candidateBuckets = it }
            val blendedFields = candidateBlender.blendCandidates(allCandidates, cleanedOcr, contextWithText)
            val coupon = couponFactory.buildCouponFromFields(blendedFields, imageUri, cleanedOcr, contextWithText)
            val confidence = candidateBlender.calculateOverallConfidence(blendedFields, mutableCandidateBuckets)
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Universal extraction failed", e)
            UniversalExtractionResult(
                coupon = couponFactory.createReviewOnlyCoupon(cleanedOcr),
                confidence = 0f,
                extractedFields = emptyMap(),
                allCandidates = candidateBuckets,
                success = false,
                error = e.message
            )
        }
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
