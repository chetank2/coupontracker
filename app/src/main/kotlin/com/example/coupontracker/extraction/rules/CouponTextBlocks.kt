package com.example.coupontracker.extraction.rules

import java.util.Locale
import java.util.regex.Pattern

object CouponTextBlocks {
    fun normalizeKey(value: String): String {
        return value.lowercase()
            .replace("[^\\p{L}\\p{N}]+".toRegex(), " ")
            .replace("\\s+".toRegex(), " ")
            .trim()
    }

    fun isCodeLine(line: String): Boolean {
        return Pattern.compile("(?i)\\b(?:code|coupon\\s+code|promo\\s+code)\\b\\s*[:\\-–—]?", Pattern.UNICODE_CASE)
            .matcher(line)
            .find()
    }

    fun isNoCodeLine(line: String): Boolean {
        return Pattern.compile("(?i)\\bno\\s+cod(?:e)?(?:\\s+needed|required)?\\b", Pattern.UNICODE_CASE)
            .matcher(line)
            .find()
    }

    fun hasNoCodeEvidence(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        if (text.lineSequence().any(::isNoCodeLine)) return true

        val tokens = text.lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false

        val joined = tokens.joinToString(" ")
        if (Regex("\\bno\\s+code(?:\\s+needed|required)?\\b").containsMatchIn(joined)) return true
        if (tokens.joinToString("").contains("nocodeneeded")) return true

        for (index in tokens.indices) {
            val token = tokens[index]
            if (!token.isNeededToken()) continue
            val window = tokens.subList((index - 4).coerceAtLeast(0), (index + 1).coerceAtMost(tokens.size))
            val hasNoSignal = window.any { it == "no" || it == "not" }
            val hasCodeSignal = window.any { it.isCodeTokenOrDamage() }
            if (hasNoSignal && hasCodeSignal) return true
        }
        return false
    }

    fun isExpiryLine(line: String): Boolean {
        return Pattern.compile(
            "(?i)\\bexpires?\\s+in\\s+\\d+\\s+(?:days?|hours?)\\b|\\bexpires?\\b|\\bvalid\\s+(?:till|until|through)\\b",
            Pattern.UNICODE_CASE
        ).matcher(line).find()
    }

    fun isActionLine(line: String): Boolean {
        return Pattern.compile(
            "(?i)^(details|offer\\s+details|redeem|redeem\\s+now|copy|copy\\s+code|tap\\s+to\\s+copy|view\\s+details|claim\\s+(?:now|iow)|open\\s+(?:n\\s*)?now|book\\s+now|i'?ll\\s+use\\s+it\\s+later|iil\\s+use\\s+it\\s+later)(?:\\s*[!>›]\\s*)?(?:\\s+\\d+)?$",
            Pattern.UNICODE_CASE
        )
            .matcher(line.trim())
            .find()
    }

    fun isChromeLine(line: String): Boolean {
        val normalized = normalizeKey(line)
        if (normalized in setOf("vouchers", "active", "lifetime", "faq", "faqs")) return true
        if (isPhoneStatusBarNoise(line)) return true
        return Pattern.compile("(?i)\\b(vouchers?|active|lifetime)\\b.*\\d")
            .matcher(line)
            .find()
    }

    fun prepareFieldText(text: String): String {
        return trimLeadingPreviousCouponTail(text).lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .filterNot(::isPhoneStatusBarNoise)
            .joinToString("\n")
    }

    fun looksLikeSelectedCardOfferLine(line: String): Boolean {
        return Pattern.compile(
            "(?i)\\b(you\\s+won|get|save|flat|off|cashback|discount|bonus|reward|products?|membership|voucher|free)\\b|₹|rs\\.?",
            Pattern.UNICODE_CASE
        ).matcher(line).find()
    }

    fun isPhoneStatusBarNoise(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isBlank()) return false
        val normalized = trimmed.replace("\\s+".toRegex(), " ")
        val lower = normalized.lowercase()
        if (Regex("^\\d{1,2}:\\d{2}$").matches(normalized)) return true
        if (Regex("(?i)^(?:yo|vo|volte)?\\s*5g\\s*\\d{0,3}%?\\s*[a-z]?$").matches(normalized)) return true
        if (Regex("(?i)\\b(?:vo|yo|volte)\\s*5g\\b").containsMatchIn(normalized) && normalized.length <= 16) return true
        if (Regex("^\\d{1,3}%$").matches(normalized)) return true
        if (lower in setOf("5g", "4g", "lte", "volte", "vo 5g", "yo 5g")) return true
        return false
    }

    private fun String.isNeededToken(): Boolean {
        return this == "needed" || this == "required" || this == "need" || this == "reqd"
    }

    private fun String.isCodeTokenOrDamage(): Boolean {
        return this == "code" || this == "cod" || this == "c0de" || this == "dde"
    }

    fun trimLeadingPreviousCouponTail(text: String): String {
        val lines = text.lines().map { it.trim() }
        val meaningfulLines = lines.filter { it.isNotBlank() }
        if (meaningfulLines.size < 4) return text

        val firstExpiryIndex = meaningfulLines.indexOfFirst(::isExpiryLine)
        if (firstExpiryIndex <= 0) return text

        val beforeExpiry = meaningfulLines.take(firstExpiryIndex)
        val firstCodeBeforeExpiry = beforeExpiry.indexOfFirst(::isCodeLine)
        val firstOfferBeforeExpiry = beforeExpiry.indexOfFirst { line ->
            !isChromeLine(line) && !isActionLine(line) && looksLikeSelectedCardOfferLine(line)
        }
        val hasPreviousCode = firstCodeBeforeExpiry >= 0
        val hasCurrentOfferBeforeExpiry = firstOfferBeforeExpiry >= 0 &&
            (firstCodeBeforeExpiry < 0 || firstOfferBeforeExpiry < firstCodeBeforeExpiry)
        val hasSelectedOffer = meaningfulLines.drop(firstExpiryIndex + 1).take(8).any(::looksLikeSelectedCardOfferLine)
        val hasPreviousCardBoundary = hasPreviousCode || beforeExpiry.any { line ->
            isChromeLine(line) || isActionLine(line)
        }
        if (!hasPreviousCardBoundary || !hasSelectedOffer || hasCurrentOfferBeforeExpiry) return text

        val firstSelectedLineIndex = if (hasPreviousCode) firstExpiryIndex else firstExpiryIndex + 1
        return meaningfulLines.drop(firstSelectedLineIndex).joinToString("\n")
    }
}
