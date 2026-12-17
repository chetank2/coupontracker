package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.OcrTextSpan

/**
 * Keeps exact fields in the same visual section as the candidate's primary
 * evidence. Action rows terminate a coupon surface unless separate geometry
 * proves that a following field is still owned by it.
 */
object CandidateFieldOwnershipPolicy {
    fun evaluate(
        spans: List<OcrTextSpan>,
        anchorValues: List<String>,
        code: String?,
        expiryPresent: Boolean,
        reviewDayBadge: Boolean = false
    ): CandidateFieldOwnershipDecision {
        val lines = BoundedOcrTextReconstructor.lines(spans)
        val values = anchorValues.map(::normalize).filter { it.length >= MIN_VALUE_LENGTH }
        val anchorIndexes = lines.indices.filter { index ->
            val line = normalize(lines[index].text)
            values.any { value -> supports(line, value) }
        }
        if ((code != null || expiryPresent) && anchorIndexes.isEmpty()) {
            return CandidateFieldOwnershipDecision(
                primaryFieldsOwned = false,
                codeOwned = false,
                expiryOwned = false,
                reason = "PRIMARY_FIELD_CLUSTER_MISSING"
            )
        }

        val actionIndexes = lines.indices.filter { ACTION_ROW.containsMatchIn(lines[it].text) }
        fun owned(fieldIndexes: List<Int>): Boolean = fieldIndexes.isNotEmpty() &&
            fieldIndexes.all { fieldIndex ->
                anchorIndexes.any { anchorIndex ->
                    actionIndexes.none { actionIndex ->
                        actionIndex > minOf(anchorIndex, fieldIndex) &&
                            actionIndex < maxOf(anchorIndex, fieldIndex)
                    }
                }
            }

        val codeIndexes = code?.let(::normalize)?.let { exactCode ->
            lines.indices.filter { normalize(lines[it].text).contains(exactCode) }
        }.orEmpty()
        val expiryIndexes = if (reviewDayBadge) {
            if (CandidateExpiryResolutionPolicy.dayBadge(lines.joinToString("\n") { it.text }) != null) listOf(0)
            else emptyList()
        } else lines.indices.filter { EXPIRY_SIGNAL.containsMatchIn(lines[it].text) }
        val bundles = if (spans.isEmpty()) emptyList() else CouponBundleSeedGenerator.generate(
            spans = spans,
            sourceWidth = spans.maxOf { it.boundingBox.right }.coerceAtLeast(1),
            sourceHeight = spans.maxOf { it.boundingBox.bottom }.coerceAtLeast(1)
        )
        fun bundleIds(lineIndexes: List<Int>): Set<String> {
            val spanIndexes = lineIndexes.flatMap { lines[it].spanIndexes }.toSet()
            return bundles.filter { it.spanIndexes.any(spanIndexes::contains) }
                .map { it.bundleId }.toSet()
        }
        val primaryValueBundles = values.map { value ->
            bundleIds(lines.indices.filter { supports(normalize(lines[it].text), value) })
        }
        val primaryFieldsOwned = bundles.size <= 1 ||
            primaryValueBundles.isNotEmpty() &&
            primaryValueBundles.all { it.size == 1 } &&
            primaryValueBundles.flatten().toSet().size == 1
        fun sameBundle(fieldIndexes: List<Int>): Boolean {
            if (bundles.size <= 1) return true
            val anchorBundles = bundleIds(anchorIndexes)
            val fieldBundles = bundleIds(fieldIndexes)
            return anchorBundles.size == 1 && fieldBundles == anchorBundles
        }
        val codeOwned = primaryFieldsOwned &&
            (code == null || owned(codeIndexes) && sameBundle(codeIndexes))
        val expiryOwned = primaryFieldsOwned &&
            (!expiryPresent || owned(expiryIndexes) && sameBundle(expiryIndexes))
        val reason = when {
            !primaryFieldsOwned -> "PRIMARY_FIELDS_DIFFERENT_COUPON_BUNDLE"
            !codeOwned && codeIndexes.isEmpty() -> "CODE_SPAN_MISSING"
            !codeOwned && !sameBundle(codeIndexes) -> "CODE_DIFFERENT_COUPON_BUNDLE"
            !codeOwned -> "CODE_CROSSES_ACTION_BOUNDARY"
            !expiryOwned && expiryIndexes.isEmpty() -> "EXPIRY_SPAN_MISSING"
            !expiryOwned && !sameBundle(expiryIndexes) -> "EXPIRY_DIFFERENT_COUPON_BUNDLE"
            !expiryOwned -> "EXPIRY_CROSSES_ACTION_BOUNDARY"
            else -> null
        }
        return CandidateFieldOwnershipDecision(
            primaryFieldsOwned = primaryFieldsOwned,
            codeOwned = codeOwned,
            expiryOwned = expiryOwned,
            reason = reason
        )
    }

    private fun supports(line: String, value: String): Boolean {
        if (line.contains(value) || value.contains(line)) return true
        val tokens = value.split(' ').filter { it.length >= 4 }.distinct()
        return tokens.isNotEmpty() &&
            tokens.count(line::contains).toDouble() / tokens.size >= MIN_ANCHOR_TOKEN_SUPPORT
    }

    private fun normalize(value: String): String = value
        .lowercase()
        .replace(NON_WORD, " ")
        .replace(WHITESPACE, " ")
        .trim()

    private const val MIN_VALUE_LENGTH = 3
    private const val MIN_ANCHOR_TOKEN_SUPPORT = 0.7
    private val NON_WORD = Regex("[^a-z0-9]+")
    private val WHITESPACE = Regex("\\s+")
    private val ACTION_ROW = Regex(
        "\\b(?:details?|redeem(?:\\s+now)?|claim(?:\\s+now)?)\\b",
        RegexOption.IGNORE_CASE
    )
    private val EXPIRY_SIGNAL = Regex(
        "\\b(?:expir(?:y|es|ed)|valid\\s+(?:till|until|through|for|in))\\b|" +
            "\\b\\d{1,2}[./-]\\d{1,2}[./-](?:\\d{2}|\\d{4})\\b",
        RegexOption.IGNORE_CASE
    )
}

data class CandidateFieldOwnershipDecision(
    val primaryFieldsOwned: Boolean,
    val codeOwned: Boolean,
    val expiryOwned: Boolean,
    val reason: String? = null
)
