package com.example.coupontracker.extraction.rules

import com.example.coupontracker.util.GenericFieldHeuristics
import com.example.coupontracker.util.RedeemCodeSanitizer
import java.util.Locale
import java.util.regex.Pattern

object CouponCodeExtractor {
    fun extract(text: String): String? {
        return extractCandidate(text)?.value
    }

    fun extractCandidate(text: String): CouponCodeCandidate? {
        return CODE_STRATEGIES
            .asSequence()
            .flatMap { strategy -> strategy.extract(text).asSequence() }
            .firstOrNull { candidate -> candidate.trust != CodeCandidateTrust.REJECTED }
    }

    fun findInLines(lines: List<String>, start: Int, endInclusive: Int): String? {
        if (lines.isEmpty()) return null
        val safeStart = start.coerceIn(lines.indices)
        val safeEnd = endInclusive.coerceIn(lines.indices)
        if (safeStart > safeEnd) return null
        for (index in safeStart..safeEnd) {
            if (!lines[index].contains("code", ignoreCase = true)) continue
            extractAtLine(lines, index)?.let { return it }
        }
        return null
    }

    fun extractAtLine(lines: List<String>, index: Int): String? {
        val line = lines.getOrNull(index) ?: return null
        if (isNoCodeLine(line)) return null
        val inline = Regex("(?i)\\bcode\\s*[:\\-–—]?\\s*([A-Za-z0-9][A-Za-z0-9_-]{4,})\\b")
            .find(line)
            ?.groupValues
            ?.getOrNull(1)
        val candidate = inline ?: lines.getOrNull(index + 1)
            ?.trim()
            ?.split(Regex("\\s+"))
            ?.firstOrNull { token -> token.length >= 5 && token.all { it.isLetterOrDigit() } }
        return RedeemCodeSanitizer.sanitizePreserve(candidate)
            ?.takeUnless(GenericFieldHeuristics::isGenericOrMissingCode)
    }

    private val CODE_STRATEGIES: List<CouponCodeStrategy> = listOf(
        SplitCodeLineStrategy,
        CodeLineStrategy,
        InlineLabeledCodeStrategy,
        InlineCodeWordStrategy,
        StandaloneAlnumStrategy,
        ForegroundModalAlphaStrategy,
        ContextLineCodeStrategy
    )

    private object SplitCodeLineStrategy : CouponCodeStrategy {
        override val id: String = "split_code_line"

        override fun extract(text: String): List<CouponCodeCandidate> {
            val splitCodeLinePattern = Pattern.compile(
                "(?im)^\\s*code\\s*[-–—:]?\\s*$\\R\\s*([A-Za-z0-9][A-Za-z0-9_-]{4,})\\b"
            )
            val splitCodeLineMatcher = splitCodeLinePattern.matcher(text)
            if (!splitCodeLineMatcher.find()) return emptyList()
            val code = splitCodeLineMatcher.group(1)
            return code.toCandidate(id, "labeled_split_line", 0.92f)?.let(::listOf).orEmpty()
        }
    }

    private object CodeLineStrategy : CouponCodeStrategy {
        override val id: String = "code_line"

        override fun extract(text: String): List<CouponCodeCandidate> {
            val codeLinePattern = Pattern.compile("(?im)^\\s*code\\s*[-–—:]?\\s*(.+)$")
            val codeLineMatcher = codeLinePattern.matcher(text)
            val candidates = mutableListOf<CouponCodeCandidate>()
            while (codeLineMatcher.find()) {
                if (isNoCodeLine(codeLineMatcher.group(0).orEmpty())) continue
                val code = codeLineMatcher.group(1)
                code.toCandidate(id, "labeled_line", 0.9f)?.let(candidates::add)
            }
            return candidates
        }
    }

    private object InlineLabeledCodeStrategy : CouponCodeStrategy {
        override val id: String = "inline_labeled_code"

        override fun extract(text: String): List<CouponCodeCandidate> {
            val codePattern = Pattern.compile(
                "(?i)code\\s*[-–—:]?\\s*([A-Z0-9][A-Z0-9_-]{4,}(?:[-–—][A-Z0-9][A-Z0-9_-]{2,})*)"
            )
            val codeMatcher = codePattern.matcher(text)
            val candidates = mutableListOf<CouponCodeCandidate>()
            while (codeMatcher.find()) {
                val prefix = text.substring(0, codeMatcher.start()).takeLast(16)
                if (isNoCodeLine(prefix + codeMatcher.group(0).orEmpty())) continue
                codeMatcher.group(1).toCandidate(id, "inline_labeled", 0.88f)?.let(candidates::add)
            }
            return candidates
        }
    }

    private object InlineCodeWordStrategy : CouponCodeStrategy {
        override val id: String = "inline_code_word"

        override fun extract(text: String): List<CouponCodeCandidate> {
            val codeWithoutColonPattern = Pattern.compile(
                "(?i)\\bcode\\b\\s*[-–—:]?\\s*([A-Z0-9][A-Z0-9_-]{4,}(?:[-–—][A-Z0-9][A-Z0-9_-]{2,})*)"
            )
            val codeWithoutColonMatcher = codeWithoutColonPattern.matcher(text)
            val candidates = mutableListOf<CouponCodeCandidate>()
            while (codeWithoutColonMatcher.find()) {
                val prefix = text.substring(0, codeWithoutColonMatcher.start()).takeLast(16)
                if (isNoCodeLine(prefix + codeWithoutColonMatcher.group(0).orEmpty())) continue
                codeWithoutColonMatcher.group(1).toCandidate(id, "inline_code_word", 0.84f)
                    ?.let(candidates::add)
            }
            return candidates
        }
    }

    private object StandaloneAlnumStrategy : CouponCodeStrategy {
        override val id: String = "standalone_alnum"

        override fun extract(text: String): List<CouponCodeCandidate> {
            val allCapsDigitsPattern = Pattern.compile("\\b([A-Z0-9]{6,})\\b")
            val allCapsDigitsMatcher = allCapsDigitsPattern.matcher(text)
            val fallbackCodes = mutableListOf<String>()
            while (allCapsDigitsMatcher.find()) {
                if (isNoCodeLine(lineContaining(text, allCapsDigitsMatcher.start(), allCapsDigitsMatcher.end()))) {
                    continue
                }
                val potentialCode = allCapsDigitsMatcher.group(1)
                val codeLength = potentialCode?.length ?: 0
                val looksLikeCode = potentialCode?.any(Char::isDigit) == true
                if (codeLength in 6..40 &&
                    looksLikeCode &&
                    !COMMON_WORDS.contains(potentialCode?.lowercase(Locale.ROOT) ?: "")
                ) {
                    RedeemCodeSanitizer.sanitize(potentialCode)
                        ?.takeUnless(GenericFieldHeuristics::isGenericOrMissingCode)
                        ?.let { fallbackCodes += it }
                }
            }
            return fallbackCodes.maxByOrNull { it.length }
                ?.let { candidate ->
                    CouponCodeCandidate(
                        value = candidate,
                        strategyId = id,
                        confidence = 0.7f,
                        trust = CodeCandidateTrust.PRIMARY_ELIGIBLE,
                        evidenceKind = "standalone_alnum"
                    )
                }
                ?.let(::listOf)
                .orEmpty()
        }
    }

    private object ForegroundModalAlphaStrategy : CouponCodeStrategy {
        override val id: String = "foreground_modal_alpha"

        override fun extract(text: String): List<CouponCodeCandidate> {
            return extractForegroundModalAlphaCode(text)
                ?.let { code ->
                    CouponCodeCandidate(
                        value = code,
                        strategyId = id,
                        confidence = 0.74f,
                        trust = CodeCandidateTrust.PRIMARY_ELIGIBLE,
                        evidenceKind = "offer_action_alpha"
                    )
                }
                ?.let(::listOf)
                .orEmpty()
        }
    }

    private object ContextLineCodeStrategy : CouponCodeStrategy {
        override val id: String = "context_line_code"

        override fun extract(text: String): List<CouponCodeCandidate> {
            val lines = text.lines()
            for (index in lines.indices) {
                val line = lines[index]
                if (!line.contains("code", ignoreCase = true)) continue
                extractAtLine(lines, index)?.let { code ->
                    return listOf(
                        CouponCodeCandidate(
                            value = code,
                            strategyId = id,
                            confidence = 0.82f,
                            trust = CodeCandidateTrust.PRIMARY_ELIGIBLE,
                            evidenceKind = "near_code_label"
                        )
                    )
                }
            }
            return emptyList()
        }
    }

    private fun isNoCodeLine(line: String): Boolean {
        return CouponTextBlocks.isNoCodeLine(line)
    }

    private fun extractForegroundModalAlphaCode(text: String): String? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        for (index in lines.indices) {
            val token = lines[index]
            if (!isStandaloneAlphaCodeToken(token)) continue
            val previousWindow = lines.subList((index - 3).coerceAtLeast(0), index)
            val nextWindow = lines.subList(index + 1, (index + 4).coerceAtMost(lines.size))
            val hasOfferContext = previousWindow.any(CouponTextBlocks::looksLikeSelectedCardOfferLine)
            val hasActionContext = nextWindow.any(CouponTextBlocks::isActionLine)
            if (!hasOfferContext || !hasActionContext) continue
            RedeemCodeSanitizer.sanitizePreserve(token)
                ?.takeUnless(GenericFieldHeuristics::isGenericOrMissingCode)
                ?.let { return it }
        }
        return null
    }

    private fun isStandaloneAlphaCodeToken(value: String): Boolean {
        val token = value.trim()
        if (!Regex("^[A-Z]{5,16}$").matches(token)) return false
        return token.lowercase(Locale.ROOT) !in COMMON_WORDS
    }

    private fun lineContaining(text: String, start: Int, end: Int): String {
        val safeStart = start.coerceIn(0, text.length)
        val safeEnd = end.coerceIn(safeStart, text.length)
        val previousIndex = (safeStart - 1).coerceAtLeast(0)
        val lineStart = text.lastIndexOf('\n', previousIndex).let { if (it < 0) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', safeEnd).let { if (it < 0) text.length else it }
        return text.substring(lineStart, lineEnd)
    }

    private fun String?.toCandidate(
        strategyId: String,
        evidenceKind: String,
        confidence: Float
    ): CouponCodeCandidate? {
        val sanitized = RedeemCodeSanitizer.sanitizePreserve(this)
            ?.takeIf { it.length in 5..40 }
            ?.takeUnless(GenericFieldHeuristics::isGenericOrMissingCode)
            ?: return null
        return CouponCodeCandidate(
            value = sanitized,
            strategyId = strategyId,
            confidence = confidence,
            trust = CodeCandidateTrust.PRIMARY_ELIGIBLE,
            evidenceKind = evidenceKind
        )
    }

    private val COMMON_WORDS = setOf(
        "SAVE",
        "OFFER",
        "DISCOUNT",
        "COUPON",
        "REDEEM",
        "DETAILS",
        "EXPIRES",
        "VALID",
        "CASHBACK",
        "MEMBERSHIP"
    ).map { it.lowercase(Locale.ROOT) }.toSet()
}

interface CouponCodeStrategy {
    val id: String
    fun extract(text: String): List<CouponCodeCandidate>
}

data class CouponCodeCandidate(
    val value: String,
    val strategyId: String,
    val confidence: Float,
    val trust: CodeCandidateTrust,
    val evidenceKind: String
)

enum class CodeCandidateTrust {
    PRIMARY_ELIGIBLE,
    REVIEW_ONLY,
    REJECTED
}
