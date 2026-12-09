package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.extraction.vision.VisionRoleSpanIds
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.util.RedeemCodeSanitizer
import java.security.MessageDigest
import java.util.Locale

data class CandidateOcrSpanRef(
    val id: String,
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val confidence: Double = 1.0
) {
    fun promptRow(requestId: String = id): String =
        "$requestId|$left,$top,$right,$bottom|${text.toPromptCell()}"

    private fun String.toPromptCell(): String = replace('|', ' ')
        .replace(Regex("[\\r\\n]+"), " ")
        .replace(Regex("[ \\t]+"), " ")
        .trim()
}

/**
 * Request-local identity boundary for field Gemma. Durable evidence IDs never
 * leave this adapter; the model sees short S1..Sn aliases and complete OCR rows.
 */
data class CandidateOcrRoleRequest(
    val rows: List<CandidateOcrRoleRequestRow>,
    val sourceSpanCount: Int
) {
    val allowlistText: String = rows.joinToString(
        separator = ",",
        prefix = "ALIASES:[",
        postfix = "]"
    ) { "\"${it.alias}\"" }
    val promptText: String = buildString {
        append(allowlistText)
        rows.forEach { row -> append('\n').append(row.promptRow()) }
    }
    val transmittedSpanCount: Int get() = rows.size
    val omittedSpanCount: Int get() = sourceSpanCount - transmittedSpanCount
    val complete: Boolean get() = omittedSpanCount == 0
    val overflowed: Boolean get() = !complete

    init {
        require(sourceSpanCount >= rows.size)
    }

    fun restore(selection: VisionRoleSpanIds, allowGroundedEchoes: Boolean = false): CandidateRoleAliasDecision {
        val byAlias = rows.associateBy(CandidateOcrRoleRequestRow::alias)
        val resolved = if (allowGroundedEchoes) selection.copy(
            store = resolveEchoes(selection.store, allowCurrencyEcho = false),
            offer = resolveEchoes(selection.offer, allowCurrencyEcho = true)
        ) else selection
        val selected = resolved.byRole().filterValues(List<String>::isNotEmpty)
        val aliases = selected.values.flatten()
        if (aliases.any { !REQUEST_ALIAS.matches(it) }) {
            return CandidateRoleAliasDecision.Rejected(
                "VLM_ROLE_ALIAS_INVALID:${aliasDiagnostic(resolved, aliases, byAlias.keys).encoded()}"
            )
        }
        if (aliases.any { it !in byAlias }) {
            return CandidateRoleAliasDecision.Rejected("VLM_ROLE_UNKNOWN_ALIAS")
        }
        if (aliases.size != aliases.distinct().size) {
            return CandidateRoleAliasDecision.Rejected("VLM_ROLE_ALIAS_DUPLICATE_OR_CROSS_ROLE")
        }
        fun durable(values: List<String>): List<String> = values.map { alias ->
            requireNotNull(byAlias[alias]).durableId
        }
        return CandidateRoleAliasDecision.Accepted(
            VisionRoleSpanIds(
                store = durable(resolved.store),
                offer = durable(resolved.offer),
                code = durable(resolved.code),
                expiry = durable(resolved.expiry)
            )
        )
    }

    private fun resolveEchoes(values: List<String>, allowCurrencyEcho: Boolean): List<String> {
        if (values.all(REQUEST_ALIAS::matches)) return values
        val ordered = BoundedOcrTextReconstructor.lines(rows.map { it.span.toBoxedSpan() })
            .flatMap { line -> line.spanIndexes.map(rows::get) }
        return values.flatMap { value ->
            if (REQUEST_ALIAS.matches(value)) return@flatMap listOf(value)
            val echo = value.normalizedEcho()
            val matching = ordered.indices.flatMap { start ->
                (start + 1..ordered.size).map { end -> ordered.subList(start, end) }
            }.filter { group ->
                val ocr = group.joinToString(" ") { it.span.text }.normalizedEcho()
                ocr == echo || (allowCurrencyEcho && ocr == echo.replace(CURRENCY_BEFORE_NUMBER, ""))
            }
            matching.singleOrNull()?.map { it.alias } ?: listOf(value)
        }
    }

    private fun String.normalizedEcho(): String = trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    private fun aliasDiagnostic(
        selection: VisionRoleSpanIds,
        aliases: List<String>,
        transmittedAliases: Set<String>
    ): CandidateAliasRejectionDiagnostic {
        val classifications = aliases
            .filterNot(REQUEST_ALIAS::matches)
            .map(::classifyInvalidAlias)
        return CandidateAliasRejectionDiagnostic(
            invalidCount = classifications.size,
            lowercasePrefixCount = classifications.count {
                it == CandidateAliasFormat.LOWERCASE_PREFIX
            },
            whitespaceWrappedCount = classifications.count {
                it == CandidateAliasFormat.WHITESPACE_WRAPPED
            },
            leadingZeroCount = classifications.count {
                it == CandidateAliasFormat.LEADING_ZERO
            },
            compositeDelimitedCount = classifications.count {
                it == CandidateAliasFormat.COMPOSITE_DELIMITED
            },
            otherCount = classifications.count { it == CandidateAliasFormat.OTHER },
            storeSelectedCount = selection.store.size,
            offerSelectedCount = selection.offer.size,
            codeSelectedCount = selection.code.size,
            expirySelectedCount = selection.expiry.size,
            transmittedCount = transmittedSpanCount,
            omittedCount = omittedSpanCount,
            exactKnownSelectedCount = aliases.count { it in transmittedAliases },
            allSelectionsExactAndKnown = aliases.all { it in transmittedAliases },
            requestComplete = complete
        )
    }

    private companion object {
        val REQUEST_ALIAS = Regex("S[1-9][0-9]*")
        val CURRENCY_BEFORE_NUMBER = Regex("[₹\\x24€£](?=\\d)")

        fun classifyInvalidAlias(value: String): CandidateAliasFormat = when {
            value != value.trim() -> CandidateAliasFormat.WHITESPACE_WRAPPED
            LOWERCASE_ALIAS.matches(value) -> CandidateAliasFormat.LOWERCASE_PREFIX
            LEADING_ZERO_ALIAS.matches(value) -> CandidateAliasFormat.LEADING_ZERO
            value.any { it.isWhitespace() || it in COMPOSITE_DELIMITERS } ->
                CandidateAliasFormat.COMPOSITE_DELIMITED
            else -> CandidateAliasFormat.OTHER
        }

        val LOWERCASE_ALIAS = Regex("s[0-9]+")
        val LEADING_ZERO_ALIAS = Regex("S0[0-9]+")
        val COMPOSITE_DELIMITERS = setOf(',', ';', '|', '/', '\\', '[', ']', '{', '}', '"', '\'')
    }
}

enum class CandidateAliasFormat {
    LOWERCASE_PREFIX,
    WHITESPACE_WRAPPED,
    LEADING_ZERO,
    COMPOSITE_DELIMITED,
    OTHER
}

data class CandidateAliasRejectionDiagnostic(
    val invalidCount: Int,
    val lowercasePrefixCount: Int,
    val whitespaceWrappedCount: Int,
    val leadingZeroCount: Int,
    val compositeDelimitedCount: Int,
    val otherCount: Int,
    val storeSelectedCount: Int,
    val offerSelectedCount: Int,
    val codeSelectedCount: Int,
    val expirySelectedCount: Int,
    val transmittedCount: Int,
    val omittedCount: Int,
    val exactKnownSelectedCount: Int,
    val allSelectionsExactAndKnown: Boolean,
    val requestComplete: Boolean
) {
    fun encoded(): String = listOf(
        "invalid=$invalidCount",
        "lowercase=$lowercasePrefixCount",
        "wrapped=$whitespaceWrappedCount",
        "leadingZero=$leadingZeroCount",
        "composite=$compositeDelimitedCount",
        "other=$otherCount",
        "storeCount=$storeSelectedCount",
        "offerCount=$offerSelectedCount",
        "codeCount=$codeSelectedCount",
        "expiryCount=$expirySelectedCount",
        "transmitted=$transmittedCount",
        "omitted=$omittedCount",
        "exactKnown=$exactKnownSelectedCount",
        "allExactKnown=$allSelectionsExactAndKnown",
        "requestComplete=$requestComplete"
    ).joinToString(";")
}

data class CandidateOcrRoleRequestRow(
    val alias: String,
    val durableId: String,
    val span: CandidateOcrSpanRef
) {
    fun promptRow(): String = span.promptRow(alias)
}

sealed interface CandidateRoleAliasDecision {
    data class Accepted(val durableSelection: VisionRoleSpanIds) : CandidateRoleAliasDecision
    data class Rejected(val reason: String) : CandidateRoleAliasDecision
}

object CandidateOcrRoleRequestFactory {
    fun create(
        supplied: List<CandidateOcrSpanRef>,
        exactCode: String? = null,
        preferred: List<CandidateOcrSpanRef> = emptyList()
    ): CandidateOcrRoleRequest {
        require(supplied.map(CandidateOcrSpanRef::id).distinct().size == supplied.size) {
            "Candidate OCR role request requires unique durable span IDs"
        }
        val ordered = supplied.sortedWith(
            compareBy<CandidateOcrSpanRef> { it.top }
                .thenBy { it.left }
                .thenBy { it.bottom }
                .thenBy { it.right }
                .thenBy { it.id }
        )
        val covered = if (ordered.size <= MAX_REQUEST_ROWS) {
            ordered
        } else {
            val codeRows = ordered.filter { exactCode != null && it.text.trim() == exactCode }
            val priority = (codeRows + preferred.filter { it in ordered } +
                ordered.filter { ROLE_SIGNAL.containsMatchIn(it.text) })
                .distinct()
                .take(maxOf(MAX_REQUEST_ROWS / 2, (codeRows + preferred).distinct().size)
                    .coerceAtMost(MAX_REQUEST_ROWS - 2))
            val remaining = ordered.filterNot(priority::contains)
            val slots = MAX_REQUEST_ROWS - priority.size
            val sampled = (0 until slots).map { index -> remaining[index * remaining.lastIndex / (slots - 1)] }
            val selected = (priority + sampled).toMutableSet()
            val amount = BoundedOcrTextReconstructor.lines(ordered.map(CandidateOcrSpanRef::toBoxedSpan))
                .filter { ROLE_SIGNAL.containsMatchIn(it.text) }
                .flatMap { it.spanIndexes.map(ordered::get) }
                .firstOrNull { it !in selected && it.text.trim().matches(BARE_AMOUNT) }
            if (amount != null) {
                selected.remove(sampled.first())
                selected.add(amount)
            }
            val merchant = CandidateCropFieldResolver.isolatedMerchant(ordered, exactCode)
            if (merchant != null && merchant !in selected) {
                sampled.firstOrNull { it in selected }?.let(selected::remove)
                selected.add(merchant)
            }
            ordered.filter(selected::contains)
        }
        val boundedRows = mutableListOf<CandidateOcrRoleRequestRow>()
        covered.forEach { span ->
            val alias = "S${boundedRows.size + 1}"
            val row = CandidateOcrRoleRequestRow(alias, span.id, span)
            val candidateRows = boundedRows + row
            val candidateChars = CandidateOcrRoleRequest(
                rows = candidateRows,
                sourceSpanCount = supplied.size
            ).promptText.length
            if (candidateChars <= MAX_REQUEST_CHARS) {
                boundedRows += row
            }
        }
        return CandidateOcrRoleRequest(
            rows = boundedRows,
            sourceSpanCount = supplied.size
        )
    }

    private const val MAX_REQUEST_ROWS = 8
    private const val MAX_REQUEST_CHARS = 360
    private val BARE_AMOUNT = Regex("[0-9]{1,6}")
    private val ROLE_SIGNAL = Regex("""(?i)\b(?:flat|off|cashback|expir(?:es|y)|valid)\b|[₹\x24€£*]\s*\d|\d\s*%""")
}

internal fun CandidateOcrSpanRef.toBoxedSpan() =
    OcrTextSpan(text, Rect(left, top, right, bottom), confidence.toFloat())

/** Immutable content identity for the exact bounded OCR snapshot sent to Gemma. */
object CandidateOcrSpanRefFactory {
    fun create(
        candidatePrefix: String,
        passKind: String,
        spans: List<OcrTextSpan>
    ): List<CandidateOcrSpanRef> {
        require(candidatePrefix.isNotBlank() && passKind in setOf("primary", "alternate"))
        val occurrences = mutableMapOf<String, Int>()
        return spans.map { span ->
            val identity = listOf(
                span.text.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT),
                span.boundingBox.left,
                span.boundingBox.top,
                span.boundingBox.right,
                span.boundingBox.bottom
            ).joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(identity.toByteArray(Charsets.UTF_8))
                .take(10)
                .joinToString("") { "%02x".format(it) }
            val occurrence = occurrences.getOrDefault(digest, 0)
            occurrences[digest] = occurrence + 1
            CandidateOcrSpanRef(
                id = "$candidatePrefix-$passKind-$digest-$occurrence",
                text = span.text,
                left = span.boundingBox.left,
                top = span.boundingBox.top,
                right = span.boundingBox.right,
                bottom = span.boundingBox.bottom,
                confidence = span.confidence.toDouble()
            )
        }
    }
}

data class CandidateOcrRoleProjection(
    val store: String? = null,
    val offer: String? = null,
    val code: String? = null,
    val expiryText: String? = null,
    val spanIdsByField: Map<String, List<String>> = emptyMap()
)

sealed interface CandidateRoleSelectionDecision {
    data class Accepted(val projection: CandidateOcrRoleProjection) : CandidateRoleSelectionDecision
    data class Rejected(val reason: String) : CandidateRoleSelectionDecision
}

object CandidateOcrRoleProjector {
    fun project(
        selection: VisionRoleSpanIds,
        supplied: List<CandidateOcrSpanRef>,
        expectedCandidatePrefix: String
    ): CandidateRoleSelectionDecision {
        if (supplied.map(CandidateOcrSpanRef::id).distinct().size != supplied.size) {
            return CandidateRoleSelectionDecision.Rejected("VLM_ROLE_DUPLICATE_SUPPLIED_ID")
        }
        if (supplied.any { !OcrEvidenceId.belongsToCandidateCrop(it.id, expectedCandidatePrefix) }) {
            return CandidateRoleSelectionDecision.Rejected("VLM_ROLE_CROSS_CANDIDATE_ID")
        }
        val byId = supplied.associateBy { it.id }
        val selected = selection.byRole().filterValues { it.isNotEmpty() }
        val allIds = selected.values.flatten()
        if (allIds.any { !OcrEvidenceId.belongsToCandidateCrop(it, expectedCandidatePrefix) }) {
            return CandidateRoleSelectionDecision.Rejected("VLM_ROLE_CROSS_CANDIDATE_ID")
        }
        if (allIds.any { it !in byId }) {
            return CandidateRoleSelectionDecision.Rejected("VLM_ROLE_UNKNOWN_SPAN_ID")
        }
        if (allIds.size != allIds.distinct().size) {
            return CandidateRoleSelectionDecision.Rejected("VLM_ROLE_DUPLICATE_CONFLICT")
        }
        fun text(ids: List<String>): String? = ids
            .mapNotNull(byId::get)
            .sortedWith(compareBy<CandidateOcrSpanRef> { it.top }.thenBy { it.left })
            .joinToString(" ") { it.text.trim() }
            .trim()
            .takeIf(String::isNotBlank)
        val rawCode = text(selection.code)
        val code = rawCode
            ?.replace(CODE_LABEL, "")
            ?.trim()
            ?.let(RedeemCodeSanitizer::sanitizePreserve)
        if (rawCode != null && code == null) {
            return CandidateRoleSelectionDecision.Rejected("VLM_ROLE_CODE_INVALID")
        }
        return CandidateRoleSelectionDecision.Accepted(
            CandidateOcrRoleProjection(
                store = text(selection.store),
                offer = BoundedOcrTextReconstructor.reconstruct(selection.offer.mapNotNull(byId::get)
                    .map(CandidateOcrSpanRef::toBoxedSpan)).replace('\n', ' ').takeIf(String::isNotBlank)
                    ?.replace(Regex("""(?<!\S)\*(?=\d)"""), "")
                    ?: text(selection.offer),
                code = code,
                expiryText = text(selection.expiry),
                spanIdsByField = mapOf(
                    "STORE" to selection.store,
                    "OFFER" to selection.offer,
                    "CODE" to selection.code,
                    "EXPIRY" to selection.expiry
                ).filterValues { it.isNotEmpty() }
            )
        )
    }

    private val CODE_LABEL = Regex(
        """(?i)^\s*(?:coupon\s+code|promo\s+code|code)\s*[:#-]?\s*"""
    )
}
