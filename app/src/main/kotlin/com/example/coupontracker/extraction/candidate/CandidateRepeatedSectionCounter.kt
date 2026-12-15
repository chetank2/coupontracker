package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import kotlin.math.max

/**
 * Counts repeated coupon sections from crop-owned OCR geometry.
 *
 * A single coupon commonly has both a code and an expiry, so different signal
 * types are not added together. Repetition means that the same structural
 * signal appears in separate spatial clusters (for example, two code rows or
 * two expiry rows). This stays merchant-independent and deliberately errs on
 * the safe side: values greater than one block automatic persistence.
 */
object CandidateRepeatedSectionCounter {
    fun count(
        spans: List<OcrTextSpan>,
        cropWidth: Int,
        cropHeight: Int
    ): Int {
        require(cropWidth > 0 && cropHeight > 0)
        if (spans.isEmpty()) return 0

        val signals = spans.mapNotNull { span ->
            classify(span.text)?.let { kind -> Signal(kind, span.boundingBox) }
        }
        if (signals.isEmpty()) return 1

        return signals
            .groupBy { it.kind }
            .values
            .maxOf { group -> spatialClusterCount(group, cropWidth, cropHeight) }
            .coerceAtLeast(1)
    }

    private fun spatialClusterCount(
        signals: List<Signal>,
        cropWidth: Int,
        cropHeight: Int
    ): Int {
        val clusters = mutableListOf<MutableList<Signal>>()
        val horizontalGap = max(MIN_GAP_PX, (cropWidth * HORIZONTAL_GAP_RATIO).toInt())
        val verticalGap = max(MIN_GAP_PX, (cropHeight * VERTICAL_GAP_RATIO).toInt())

        signals.sortedWith(compareBy<Signal> { it.bounds.top }.thenBy { it.bounds.left })
            .forEach { signal ->
                val cluster = clusters.firstOrNull { members ->
                    members.any { member ->
                        member.bounds.isNear(signal.bounds, horizontalGap, verticalGap)
                    }
                }
                if (cluster == null) clusters += mutableListOf(signal) else cluster += signal
            }
        return clusters.size
    }

    private fun Rect.isNear(other: Rect, horizontalGap: Int, verticalGap: Int): Boolean {
        val xGap = when {
            right < other.left -> other.left - right
            other.right < left -> left - other.right
            else -> 0
        }
        val yGap = when {
            bottom < other.top -> other.top - bottom
            other.bottom < top -> top - other.bottom
            else -> 0
        }
        return xGap <= horizontalGap && yGap <= verticalGap
    }

    private fun classify(text: String): SignalKind? {
        val normalized = text.trim()
        return when {
            NO_CODE_SIGNAL.containsMatchIn(normalized) -> SignalKind.CODE
            CODE_SIGNAL.containsMatchIn(normalized) -> SignalKind.CODE
            EXPIRY_SIGNAL.containsMatchIn(normalized) -> SignalKind.EXPIRY
            else -> null
        }
    }

    private data class Signal(val kind: SignalKind, val bounds: Rect)

    private enum class SignalKind { CODE, EXPIRY }

    private const val MIN_GAP_PX = 24
    private const val HORIZONTAL_GAP_RATIO = 0.06
    private const val VERTICAL_GAP_RATIO = 0.08
    private val NO_CODE_SIGNAL = Regex(
        "\\b(?:no\\s+(?:coupon\\s+|promo\\s+)?code|without\\s+(?:a\\s+)?code)\\b",
        RegexOption.IGNORE_CASE
    )
    private val CODE_SIGNAL = Regex(
        "\\b(?:(?:promo|coupon|voucher|redeem)\\s+code|use\\s+(?:the\\s+)?code|code\\s*[:#])\\b",
        RegexOption.IGNORE_CASE
    )
    private val EXPIRY_SIGNAL = Regex(
        "\\b(?:expir(?:y|es|ed)|valid\\s+(?:till|until|through|for))\\b|" +
            "\\b\\d{1,2}[./-]\\d{1,2}[./-](?:\\d{2}|\\d{4})\\b",
        RegexOption.IGNORE_CASE
    )
}
