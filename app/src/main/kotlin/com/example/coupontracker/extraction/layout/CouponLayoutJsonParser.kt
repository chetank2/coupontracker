package com.example.coupontracker.extraction.layout

import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class CouponLayoutJsonParser {

    fun parse(raw: String): CouponLayoutDetection {
        val root = JSONObject(extractJsonObject(raw))
        rejectFinalCouponFields(root, "root")
        val cardsArray = root.optJSONArray("cards") ?: JSONArray()
        val rejected = mutableListOf<String>()
        val cards = buildList {
            for (i in 0 until cardsArray.length()) {
                val item = cardsArray.optJSONObject(i)
                if (item == null) {
                    rejected += "card_${i}_not_object"
                    continue
                }
                rejectFinalCouponFields(item, "card_$i")
                val card = parseCard(item, i)
                if (card == null) {
                    rejected += "card_${i}_missing_or_invalid_bounds"
                } else {
                    add(card)
                }
            }
        }
        return CouponLayoutDetection(
            cards = cards,
            source = LayoutDetectionSource.VLM,
            confidence = root.optDouble("confidence", cards.map { it.confidence }.averageOrZero()).toFloat(),
            diagnostics = LayoutDiagnostics(
                detectorName = "vlm",
                rawCardCount = cardsArray.length(),
                acceptedCardCount = cards.size,
                rejectedReasons = rejected,
                contractVersion = LAYOUT_CONTRACT_VERSION,
                parserPath = "legacy_pixel_bounds"
            )
        )
    }

    private fun parseCard(json: JSONObject, index: Int): CouponCardRegion? {
        val box = json.optJSONObject("box") ?: json.optJSONObject("bounds") ?: return null
        val x = box.optDouble("x", Double.NaN)
        val y = box.optDouble("y", Double.NaN)
        val width = box.optDouble("width", Double.NaN)
        val height = box.optDouble("height", Double.NaN)
        if (!x.isFinite() || !y.isFinite() || !width.isFinite() || !height.isFinite()) return null
        if (x < 0.0 || y < 0.0 || width <= 0.0 || height <= 0.0) return null
        if (x + width > Int.MAX_VALUE || y + height > Int.MAX_VALUE) return null

        val completeness = parseCompleteness(json.optString("completeness", "partial"))
        val confidence = json.optDouble("confidence", 0.5).toFloat().coerceIn(0f, 1f)
        return CouponCardRegion(
            bounds = Rect(
                x.toInt(),
                y.toInt(),
                (x + width).toInt(),
                (y + height).toInt()
            ),
            completeness = completeness,
            confidence = confidence,
            visibleFields = parseVisibleFields(json.optJSONArray("visibleFields")),
            reason = json.optString("reason").takeIf { it.isNotBlank() },
            sourceIndex = index
        )
    }

    private fun parseCompleteness(value: String): CardCompleteness {
        return when (value.normalizeToken()) {
            "complete" -> CardCompleteness.COMPLETE
            "too_incomplete", "tooincomplete", "incomplete" -> CardCompleteness.TOO_INCOMPLETE
            else -> CardCompleteness.PARTIAL
        }
    }

    private fun parseVisibleFields(array: JSONArray?): Set<VisibleCouponField> {
        if (array == null) return emptySet()
        return buildSet {
            for (i in 0 until array.length()) {
                val field = when (array.optString(i).normalizeToken()) {
                    "merchant", "store", "store_name", "brand" -> VisibleCouponField.MERCHANT
                    "offer", "discount", "cashback", "benefit" -> VisibleCouponField.OFFER
                    "code", "coupon_code", "promo_code", "redeem_code" -> VisibleCouponField.CODE
                    "expiry", "expiration", "validity", "valid_until" -> VisibleCouponField.EXPIRY
                    "terms", "tnc", "conditions" -> VisibleCouponField.TERMS
                    "action", "redeem", "copy", "apply" -> VisibleCouponField.ACTION
                    else -> null
                }
                field?.let(::add)
            }
        }
    }

    private fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed

        val start = raw.indexOf('{')
        require(start >= 0) { "No JSON object found in layout response" }
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until raw.length) {
            val char = raw[i]
            when {
                escaped -> escaped = false
                char == '\\' && inString -> escaped = true
                char == '"' -> inString = !inString
                inString -> Unit
                char == '{' -> depth++
                char == '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, i + 1)
                }
            }
        }
        error("Unterminated JSON object in layout response")
    }

    private fun rejectFinalCouponFields(json: JSONObject, location: String) {
        val forbidden = FINAL_COUPON_FIELDS.firstOrNull(json::has) ?: return
        throw IllegalArgumentException(
            "$LAYOUT_CONTRACT_VERSION $location contains forbidden final field '$forbidden'"
        )
    }

    private fun String.normalizeToken(): String {
        return trim()
            .lowercase(Locale.ROOT)
            .replace('-', '_')
            .replace(' ', '_')
    }

    private fun List<Float>.averageOrZero(): Double {
        return if (isEmpty()) 0.0 else average()
    }

    private companion object {
        private const val LAYOUT_CONTRACT_VERSION = "layout-v2"
        private val FINAL_COUPON_FIELDS = setOf(
            "store",
            "storeName",
            "merchant",
            "description",
            "offer",
            "code",
            "redeemCode",
            "couponCode",
            "promoCode",
            "expiry",
            "expiryText",
            "expiryDate"
        )
    }
}
