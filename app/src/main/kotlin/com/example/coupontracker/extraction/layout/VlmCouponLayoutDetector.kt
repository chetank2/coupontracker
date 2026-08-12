package com.example.coupontracker.extraction.layout

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import com.example.coupontracker.BuildConfig
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.model.ModelRole
import com.example.coupontracker.extraction.model.ModelSelector
import com.example.coupontracker.extraction.model.RawVisionExtractionModel
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.extraction.vision.VisionLayoutCard
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy

class VlmCouponLayoutDetector(
    private val modelSelector: ModelSelector,
    private val securePreferencesManager: SecurePreferencesManager? = null,
    private val parser: CouponLayoutJsonParser = CouponLayoutJsonParser(),
    private val visionParser: VisionFieldJsonParser = VisionFieldJsonParser(),
    private val runtimePolicy: VisionRuntimePolicy = VisionRuntimePolicy.default()
) : CouponLayoutDetector {

    override val name: String = "vlm_layout"

    override suspend fun detectLayout(
        bitmap: Bitmap,
        context: LayoutDetectionContext
    ): CouponLayoutDetection {
        val failures = mutableListOf<String>()
        if (securePreferencesManager?.isGemmaVisionVerifierEnabled() == false) {
            return CouponLayoutDetection(
                cards = emptyList(),
                source = LayoutDetectionSource.VLM,
                confidence = 0f,
                diagnostics = LayoutDiagnostics(
                    detectorName = name,
                    rejectedReasons = listOf("gemma_vision_verifier_disabled")
                )
            )
        }
        val adapter = runCatching { modelSelector.select(ModelRole.LOW_CONFIDENCE_RETRY) }
            .onFailure { failures += "retry_slot_unavailable" }
            .getOrNull()

        if (adapter == null || adapter.mode.name !in VLM_MODE_NAMES) {
            return CouponLayoutDetection(
                cards = emptyList(),
                source = LayoutDetectionSource.VLM,
                confidence = 0f,
                diagnostics = LayoutDiagnostics(
                    detectorName = name,
                    rejectedReasons = failures + "retry_mode_not_vision"
                )
            )
        }

        val rawAdapter = adapter as? RawVisionExtractionModel
        if (rawAdapter == null) {
            return CouponLayoutDetection(
                cards = emptyList(),
                source = LayoutDetectionSource.VLM,
                confidence = 0f,
                diagnostics = LayoutDiagnostics(
                    detectorName = name,
                    rejectedReasons = failures + "${adapter.mode.name}:raw_vision_unavailable"
                )
            )
        }

        val detection = runCatching {
                val result = when (rawAdapter) {
                    is GemmaVisionCouponModel -> rawAdapter.extractLayoutFromImage(
                        image = bitmap,
                        prompt = GemmaVisionPrompts.LAYOUT,
                        ocrText = context.ocrText.takeIf { it.isNotBlank() },
                        policy = runtimePolicy
                    )
                    else -> rawAdapter.extractRawFromImage(
                        image = bitmap,
                        ocrText = context.ocrText.takeIf { it.isNotBlank() },
                        prompt = GemmaVisionPrompts.LAYOUT
                    )
                }
                if (BuildConfig.DEBUG) {
                    Log.i(
                        TAG,
                        "VLM_LAYOUT_RESPONSE mode=${adapter.mode.name} " +
                            "chars=${result.canonicalJson.length} body=${boundedLayoutDiagnostic(result.canonicalJson)}"
                    )
                }
                parseLayoutResult(result.canonicalJson, bitmap)
            }.onFailure { error ->
                failures += buildString {
                    append(adapter.mode.name)
                    append(':')
                    append(error.javaClass.simpleName)
                    error.message?.takeIf { it.isNotBlank() }?.let { message ->
                        append(':')
                        append(message.take(MAX_FAILURE_DIAGNOSTIC_CHARS))
                    }
                }
                Log.w(TAG, "VLM layout mode ${adapter.mode} failed: ${error.message}")
            }.getOrNull()
        if (detection != null) {
            return detection.copy(
                source = LayoutDetectionSource.VLM,
                diagnostics = detection.diagnostics.copy(
                    detectorName = name,
                    rejectedReasons = detection.diagnostics.rejectedReasons + failures
                )
            )
        }
        return CouponLayoutDetection(
            cards = emptyList(),
            source = LayoutDetectionSource.VLM,
            confidence = 0f,
            diagnostics = LayoutDiagnostics(
                detectorName = name,
                rejectedReasons = failures
            )
        )
    }

    private fun parseLayoutResult(rawJson: String, bitmap: Bitmap): CouponLayoutDetection {
        val normalizedAttempt = runCatching {
            val parsed = visionParser.parseLayout(rawJson)
            val mappedCards = parsed.cards.mapIndexed { index, card ->
                card.toCouponCardRegion(bitmap, index)
            }
            val distinctCards = deduplicateCards(mappedCards)
            CouponLayoutDetection(
                cards = distinctCards,
                source = LayoutDetectionSource.VLM,
                confidence = parsed.confidence,
                diagnostics = LayoutDiagnostics(
                    detectorName = name,
                    rawCardCount = parsed.cards.size,
                    acceptedCardCount = distinctCards.size,
                    rejectedReasons = List(parsed.cards.size - distinctCards.size) {
                        "duplicate_layout_region"
                    },
                    contractVersion = LAYOUT_CONTRACT_VERSION,
                    parserPath = "normalized_bounds"
                )
            )
        }
        val normalized = normalizedAttempt.getOrNull()
        if (normalized != null && normalized.cards.isNotEmpty()) return normalized

        val strictReason = normalizedAttempt.exceptionOrNull()?.let { error ->
            "normalized_schema_rejected:${error.javaClass.simpleName}:${error.message?.take(160)}"
        } ?: "normalized_schema_empty"
        val legacy = runCatching { parser.parse(rawJson) }
            .getOrElse { error ->
                throw IllegalArgumentException(
                    "$LAYOUT_CONTRACT_VERSION rejected response; " +
                        "$strictReason; legacy_schema_rejected:${error.javaClass.simpleName}:${error.message?.take(160)}",
                    error
                )
            }
        val validLegacyCards = legacy.cards.filter { card ->
            !card.bounds.isEmpty &&
                card.bounds.left >= 0 &&
                card.bounds.top >= 0 &&
                card.bounds.right <= bitmap.width &&
                card.bounds.bottom <= bitmap.height
        }
        val geometryRejections = legacy.cards.size - validLegacyCards.size
        return legacy.copy(
            cards = validLegacyCards,
            diagnostics = legacy.diagnostics.copy(
                detectorName = name,
                acceptedCardCount = validLegacyCards.size,
                rejectedReasons = legacy.diagnostics.rejectedReasons +
                    strictReason +
                    List(geometryRejections) { "legacy_card_outside_source_bounds" },
                fallbackUsed = true,
                contractVersion = LAYOUT_CONTRACT_VERSION,
                parserPath = "legacy_pixel_bounds"
            )
        )
    }

    private fun deduplicateCards(cards: List<CouponCardRegion>): List<CouponCardRegion> {
        val accepted = mutableListOf<CouponCardRegion>()
        cards.sortedWith(
            compareByDescending<CouponCardRegion> { it.foreground || it.modal }
                .thenByDescending { it.confidence }
        ).forEach { candidate ->
            if (accepted.none { existing -> candidate.bounds.iou(existing.bounds) >= DUPLICATE_IOU }) {
                accepted += candidate
            }
        }
        return accepted
    }

    private fun Rect.iou(other: Rect): Double {
        val intersectionWidth = (minOf(right, other.right) - maxOf(left, other.left)).coerceAtLeast(0)
        val intersectionHeight = (minOf(bottom, other.bottom) - maxOf(top, other.top)).coerceAtLeast(0)
        val intersection = intersectionWidth.toLong() * intersectionHeight
        if (intersection == 0L) return 0.0
        val union = width().toLong() * height() + other.width().toLong() * other.height() - intersection
        return if (union <= 0L) 0.0 else intersection.toDouble() / union
    }

    private fun VisionLayoutCard.toCouponCardRegion(bitmap: Bitmap, index: Int): CouponCardRegion {
        val left = (bounds.x * bitmap.width).toInt().coerceIn(0, bitmap.width)
        val top = (bounds.y * bitmap.height).toInt().coerceIn(0, bitmap.height)
        val right = (bounds.right * bitmap.width).toInt().coerceIn(left, bitmap.width)
        val bottom = (bounds.bottom * bitmap.height).toInt().coerceIn(top, bitmap.height)
        return CouponCardRegion(
            bounds = Rect(left, top, right, bottom),
            completeness = when (layoutState) {
                Coupon.LayoutState.COMPLETE,
                Coupon.LayoutState.MODAL_FOREGROUND -> CardCompleteness.COMPLETE
                Coupon.LayoutState.LOW_CONFIDENCE -> CardCompleteness.TOO_INCOMPLETE
                else -> CardCompleteness.PARTIAL
            },
            confidence = confidence,
            visibleFields = emptySet(),
            reason = "vlm_normalized_layout_${layoutState.lowercase()}",
            sourceIndex = index,
            foreground = active,
            modal = modal
        )
    }

    companion object {
        private const val TAG = "VlmCouponLayoutDetector"
        private const val LAYOUT_CONTRACT_VERSION = "layout-v2"
        private const val MAX_LAYOUT_DIAGNOSTIC_CHARS = 1_600
        private const val MAX_FAILURE_DIAGNOSTIC_CHARS = 240
        private const val DUPLICATE_IOU = 0.95
        private val VLM_MODE_NAMES = setOf(
            "VLM_GEMMA",
            "VLM_QWEN",
            "VLM_MINICPM"
        )

        internal fun boundedLayoutDiagnostic(raw: String): String {
            val singleLine = raw.replace(Regex("""\s+"""), " ").trim()
            if (singleLine.length <= MAX_LAYOUT_DIAGNOSTIC_CHARS) return singleLine
            val side = MAX_LAYOUT_DIAGNOSTIC_CHARS / 2
            return singleLine.take(side) + "…" + singleLine.takeLast(side)
        }
    }
}
