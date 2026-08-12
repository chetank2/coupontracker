package com.example.coupontracker.extraction.candidate

/**
 * Resolves semantic fields only when their role is expressed inside the owned crop.
 * OCR presence alone is insufficient: a product noun, discount modifier, or CTA must
 * never become the merchant merely because it is prominent.
 */
object CandidateCropFieldResolver {
    data class Fields(
        val store: String?,
        val offer: String?
    )

    fun resolve(cropOcr: String): Fields {
        val lines = cropOcr.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toList()
        return Fields(
            store = resolveCommercialStore(lines),
            offer = resolveOfferBlock(lines)
        )
    }

    private fun resolveCommercialStore(lines: List<String>): String? {
        val rolePatterns = listOf(
            Regex("""(?i)\bfrom\s+([\p{L}\p{N}&.'-]+(?:\s+[\p{L}\p{N}&.'-]+){0,3})\s+(?:website|app|store|site)\b"""),
            Regex("""(?i)\bat\s+([\p{L}\p{N}&.'-]+(?:\s+[\p{L}\p{N}&.'-]+){0,3})\s+(?:website|app|store|site)\b"""),
            Regex("""(?i)\bon\s+([\p{L}\p{N}&.'-]+(?:\s+[\p{L}\p{N}&.'-]+){0,3})\s+(?:website|app|store|site)\b"""),
            Regex("""(?i)\bon\s+([\p{L}][\p{L}\p{N}&.-]{2,})['’]s\b"""),
            Regex("""(?i)\bby\s+([\p{L}][\p{L}\p{N}&.'-]{2,})\b"""),
            Regex("""(?i)\bpurchase\s+of\s+(?:any\s+)?([\p{L}][\p{L}\p{N}&.'-]{2,})\b"""),
            Regex("""(?i)\bfrom\s+([\p{L}][\p{L}\p{N}&'-]{2,})(?:\.[a-z]{2,})?\s*$"""),
            Regex("""(?i)\bat\s+([\p{L}][\p{L}\p{N}&.'-]{2,})\s*$"""),
            Regex("""(?i)\bon\s+([\p{L}][\p{L}\p{N}&.'-]{2,}(?:\s+[\p{L}][\p{L}\p{N}&.'-]{2,})?)\s*$""")
        )
        for (pattern in rolePatterns) {
            for (line in lines.asReversed()) {
                val value = pattern.find(line)?.groupValues?.getOrNull(1)
                    ?.trim()
                    ?.trimEnd('.', ',', '*')
                    ?.removeSuffix("'s")
                    ?.takeIf(::isPlausibleMerchant)
                if (value != null) return value
            }
        }
        return null
    }

    private fun resolveOfferBlock(lines: List<String>): String? {
        val codeIndex = lines.indexOfFirst(CODE_LINE::containsMatchIn)
            .let { if (it >= 0) it else lines.size }
        val eligible = lines.take(codeIndex)
        val start = eligible.indexOfFirst(OFFER_START::containsMatchIn)
        if (start < 0) return null
        return eligible.drop(start)
            .takeWhile { line ->
                !ACTION_LINE.matches(line) &&
                    !EXPIRY_LINE.containsMatchIn(line) &&
                    !DETAILS_LINE.matches(line) &&
                    !CouponOcrRoleClassifier.isOfferExcluded(line)
            }
            .filterNot(CouponOcrRoleClassifier::isOfferExcluded)
            .joinToString(" ")
            .replace(WHITESPACE, " ")
            .trim()
            .takeIf { it.length >= 5 }
    }

    private fun isPlausibleMerchant(value: String): Boolean {
        val normalized = value.lowercase()
        return normalized !in NON_MERCHANTS &&
            value.length in 3..48 &&
            value.any(Char::isLetter)
    }

    private val OFFER_START = Regex(
        """(?i)\b(?:you\s+won|get\b|(?:flat|upto|up\s+to)|buy\s+|free\b|enjoy\s+|cashback\b)"""
    )
    private val CODE_LINE = Regex("""(?i)\b(?:coupon\s+|promo\s+)?code\s*[:#-]""")
    private val ACTION_LINE = Regex("""(?i)^(?:shop|buy|avail|redeem|subscribe|claim|book)\s+now\b.*$""")
    private val EXPIRY_LINE = Regex("""(?i)\bexpires?\s+(?:on|in)\b""")
    private val DETAILS_LINE = Regex("""(?i)^(?:i\s+)?offer\s+details$""")
    private val RATING_LINE = Regex("""^[\p{L}][\p{L}\p{N}&.' -]{1,30}\s+[0-5][.,][0-9]{1,2}$""")
    private val WHITESPACE = Regex("""\s+""")
    private val NON_MERCHANTS = setOf(
        "any",
        "just",
        "minimum",
        "orders",
        "order",
        "purchase",
        "prepaid",
        "website",
        "app",
        "store",
        "site"
    )
}
