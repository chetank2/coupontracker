package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.extraction.quality.OfferTextQuality
import com.example.coupontracker.util.StoreCandidateValidator
import kotlin.math.abs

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

    /** A complete amount and discount must travel together when the crop supplies both. */
    fun discount(text: String): String? = text.lineSequence()
        .flatMap { DISCOUNT.findAll(it).map { match -> match.value } }
        .distinctBy { it.lowercase() }
        .singleOrNull()

    fun isCompleteOffer(value: String, crop: String, discountRows: List<CandidateOcrSpanRef> = emptyList()): Boolean {
        if (value.trim().split(WHITESPACE).size < 2 || !OfferTextQuality.isLikelyOfferText(value)) return false
        val expectedDiscount = discountText(discountRows) ?: discount(crop) ?: return true
        return discount(value)?.equals(expectedDiscount, ignoreCase = true) == true
    }

    fun discountRows(spans: List<CandidateOcrSpanRef>): List<CandidateOcrSpanRef> {
        val offRows = spans.filter { it.text.trim().equals("off", ignoreCase = true) }
        return spans.filter { it.text.trim().matches(AMOUNT) }.flatMap { amount ->
            offRows.filter { off ->
                val height = amount.bottom - amount.top
                val offHeight = off.bottom - off.top
                height > 0 && offHeight in height / 2..height * 2 &&
                    off.left > amount.left && off.left - amount.right in -height / 2..height &&
                    abs(amount.top + amount.bottom - off.top - off.bottom) <= height
            }.map { listOf(amount, it) }
        }.singleOrNull().orEmpty()
    }

    fun discountText(rows: List<CandidateOcrSpanRef>): String? = rows.takeIf { it.size == 2 }?.let {
        "${it[0].text.trim().removePrefix("*")} ${it[1].text.trim()}"
    }

    /** An isolated, title-case OCR label below the redemption block can be a merchant wordmark. */
    fun isolatedMerchant(spans: List<CandidateOcrSpanRef>, code: String?): CandidateOcrSpanRef? {
        if (code == null) return null
        val codeRow = spans.singleOrNull { it.text.trim() == code } ?: return null
        val bottom = spans.maxOf { it.bottom }
        return spans.filter { span ->
            val name = span.text.trim()
            val height = span.bottom - span.top
            span.top > maxOf(codeRow.bottom, bottom * 3 / 4) &&
                height > 0 && span.confidence >= 0.8 &&
                name.matches(WORDMARK) && StoreCandidateValidator.isAcceptable(name) &&
                spans.none { other ->
                    other !== span &&
                        abs((other.top + other.bottom) - (span.top + span.bottom)) <= 2 * height &&
                        other.left < span.right + height && other.right > span.left - height
                }
        }.singleOrNull()
    }

    /** Logo and heading must independently print the same merchant within the owned crop. */
    fun repeatedMerchant(spans: List<CandidateOcrSpanRef>, offer: String?): String? {
        val firstOfferWord = offer?.substringBefore(' ') ?: return null
        val offerTop = spans.firstOrNull { it.text.trim().equals(firstOfferWord, true) }?.top
            ?: return null
        val words = spans.filter {
            val word = it.text.trim().trimEnd('*')
            word.matches(WORDMARK_TOKEN) && StoreCandidateValidator.isAcceptable(word)
        }
        return words.groupBy { it.text.trim().trimEnd('*').lowercase() }.values.mapNotNull { group ->
            // The larger heading supplies the display spelling. Spatially distinct logo
            // text must corroborate it near the offer.
            val heading = group.maxBy { it.bottom - it.top }
            val height = heading.bottom - heading.top
            val nearOffer = abs(heading.top - offerTop) <= height * 5
            val corroborated = group.any {
                it !== heading && it.bottom - it.top < height &&
                    (it.right <= heading.left || it.left >= heading.right ||
                        it.bottom <= heading.top || it.top >= heading.bottom)
            }
            heading.text.trim().trimEnd('*').takeIf { nearOffer && corroborated }
        }.singleOrNull()
    }

    fun resolve(cropOcr: String, exactCode: String? = null): Fields {
        val lines = cropOcr.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toList()
        return Fields(
            store = resolveCommercialStore(lines),
            offer = resolveOfferBlock(lines, exactCode)
        )
    }

    fun hasExpiryLine(value: String): Boolean = EXPIRY_LINE.containsMatchIn(value)

    private fun resolveCommercialStore(lines: List<String>): String? {
        val domainLabels = lines.mapNotNull { line ->
            DOMAIN_MERCHANT_LABEL.matchEntire(line)?.groupValues?.get(1)
                ?.takeIf { StoreCandidateValidator.isAcceptable(it, line) }
        }.distinctBy(String::lowercase)
        domainLabels.singleOrNull()?.let { return it }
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

    private fun resolveOfferBlock(lines: List<String>, exactCode: String?): String? {
        val codeIndex = lines.indexOfFirst { line ->
            CODE_LINE.containsMatchIn(line) ||
                (exactCode != null && line.substringBefore(' ').equals(exactCode, ignoreCase = true) &&
                    !OFFER_START.containsMatchIn(line) && !DISCOUNT.containsMatchIn(line))
        }
            .let { if (it >= 0) it else lines.size }
        val eligible = lines.take(codeIndex)
        val start = eligible.indexOfFirst(OFFER_START::containsMatchIn)
        if (start < 0) return null
        return eligible.drop(start)
            .takeWhile { line ->
                !ACTION_LINE.matches(line) &&
                    !EXPIRY_LINE.containsMatchIn(line) &&
                    !DETAILS_LINE.matches(line) &&
                    !RATING_LINE.matches(line) &&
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

    private val DOMAIN_MERCHANT_LABEL = Regex(
        """(?i)^(?:www\.)?[a-z0-9-]+\.[a-z]{2,}\s*\|\s*([\p{L}][\p{L} -]{2,40})$"""
    )
    private val OFFER_START = Regex(
        """(?i)\b(?:you(?:(?:['’]ve|\s+have)?\s+)won|get\b|(?:flat|upto|up\s+to)|buy\s+|free\b|enjoy\s+|cashback\b)"""
    )
    private val CODE_LINE = Regex("""(?i)\b(?:coupon\s+|promo\s+)?code\s*[:#-]""")
    private val ACTION_LINE = Regex("""(?i)^(?:shop|buy|avail|redeem|subscribe|claim|book)\s+now\b.*$""")
    private val EXPIRY_LINE = Regex("""(?i)\b(?:expires?\s+(?:on|in|tomorrow)|valid\s+(?:till|until|through))\b""")
    private val DETAILS_LINE = Regex("""(?i)^(?:i\s+)?offer\s+details$""")
    private val RATING_LINE = Regex("""^[\p{L}][\p{L}\p{N}&.'* -]{1,60}\s+[0-5][.,][0-9]{1,2}$""")
    private val WORDMARK_TOKEN = Regex("""\p{L}{4,30}""")
    private val WHITESPACE = Regex("""\s+""")
    private val WORDMARK = Regex("""\p{Lu}[\p{L}]{3,30}""").let {
        Regex("""(?=\p{L}*\p{Ll})${it.pattern}""")
    }
    private val DISCOUNT = Regex("""(?i)(?<![\p{L}\d])(?:(?:₹|Rs\.?|INR|\x24|€|£)\s*)?\d[\d,]*(?:\.\d+)?\s*%?\s+off\b""")
    private val AMOUNT = Regex("""(?i)[₹\x24€£*]?\d[\d,]*(?:\.\d+)?%?""")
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
