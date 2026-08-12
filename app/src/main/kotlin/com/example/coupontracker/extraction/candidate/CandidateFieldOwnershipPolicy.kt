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
        expiryPresent: Boolean
    ): CandidateFieldOwnershipDecision {
        val lines = BoundedOcrTextReconstructor.lines(spans)
        val values = anchorValues.map(::normalize).filter { it.length >= MIN_VALUE_LENGTH }
        val anchorIndexes = lines.indices.filter { index ->
            val line = normalize(lines[index].text)
            values.any { value -> supports(line, value) }
        }
        if ((code != null || expiryPresent) && anchorIndexes.isEmpty()) {
            return CandidateFieldOwnershipDecision(false, false, "PRIMARY_FIELD_CLUSTER_MISSING")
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
        val expiryIndexes = lines.indices.filter { EXPIRY_SIGNAL.containsMatchIn(lines[it].text) }
        val codeOwned = code == null || owned(codeIndexes)
        val expiryOwned = !expiryPresent || owned(expiryIndexes)
        val reason = when {
            !codeOwned && codeIndexes.isEmpty() -> "CODE_SPAN_MISSING"
            !codeOwned -> "CODE_CROSSES_ACTION_BOUNDARY"
            !expiryOwned && expiryIndexes.isEmpty() -> "EXPIRY_SPAN_MISSING"
            !expiryOwned -> "EXPIRY_CROSSES_ACTION_BOUNDARY"
            else -> null
        }
        return CandidateFieldOwnershipDecision(codeOwned, expiryOwned, reason)
    }

    private fun supports(line: String, value: String): Boolean {
        if (line.contains(value) || value.contains(line)) return true
        val tokens = value.split(' ').filter { it.length >= 4 }.distinct()
        return tokens.isNotEmpty() && tokens.count(line::contains) * 2 >= tokens.size
    }

    private fun normalize(value: String): String = value
        .lowercase()
        .replace(NON_WORD, " ")
        .replace(WHITESPACE, " ")
        .trim()

    private const val MIN_VALUE_LENGTH = 3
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
    val codeOwned: Boolean,
    val expiryOwned: Boolean,
    val reason: String? = null
)
