package com.example.coupontracker.extraction.vision

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.ownership.CouponOwnershipGroup
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.util.GenericFieldHeuristics
import org.json.JSONObject
import java.util.Locale

internal data class OcrFallbackAmbiguity(
    val ambiguous: Boolean,
    val reasons: List<String>,
    val distinctCodeLikeTokens: Int,
    val couponMarkerRows: Int,
    val anchorRows: Int,
    val boundaryProof: OcrFallbackBoundaryProof?
)

internal data class OcrFallbackBoundaryProof(
    val proven: Boolean,
    val source: String,
    val reason: String
)

internal class OcrTargetedFallbackBoundaryPolicy {
    fun evaluate(
        cropSpans: List<OcrTextSpan>,
        anchorSpans: List<OcrTextSpan>,
        coupon: Coupon
    ): OcrFallbackAmbiguity {
        val currentCode = coupon.redeemCode
            ?.takeIf { !GenericFieldHeuristics.isGenericOrMissingCode(it) }
            ?.let(::normalizeCodeToken)
        val codeLikeTokens = cropSpans
            .flatMap { span -> CODE_LIKE_TOKEN_REGEX.findAll(span.text.uppercase(Locale.ROOT)).map { it.value } }
            .map(::normalizeCodeToken)
            .filter { token -> token.length >= MIN_CODE_LIKE_TOKEN_LENGTH }
            .filterNot { token -> token in GENERIC_CODE_TOKENS }
            .distinct()
        val competingCodes = codeLikeTokens.filter { token -> currentCode == null || token != currentCode }
        val markerRows = cropSpans
            .filter { span -> COUPON_SECTION_MARKER_REGEX.containsMatchIn(normalizeEvidence(span.text)) }
            .map { rowBucket(it.boundingBox) }
            .distinct()
            .size
        val anchorRows = anchorSpans
            .map { rowBucket(it.boundingBox) }
            .distinct()
            .size
        val reasons = buildList {
            if (codeLikeTokens.size >= 2) add("multiple_code_like_tokens")
            if (competingCodes.isNotEmpty() && currentCode != null) add("competing_code_like_token")
            if (markerRows >= MIN_MULTI_SECTION_MARKER_ROWS && anchorRows >= MIN_MULTI_SECTION_ANCHOR_ROWS) {
                add("multiple_coupon_marker_rows")
            }
        }
        val boundaryProof = proveForegroundModalBoundary(
            cropSpans = cropSpans,
            coupon = coupon,
            hasAmbiguity = reasons.isNotEmpty()
        )
        return OcrFallbackAmbiguity(
            ambiguous = reasons.isNotEmpty(),
            reasons = reasons,
            distinctCodeLikeTokens = codeLikeTokens.size,
            couponMarkerRows = markerRows,
            anchorRows = anchorRows,
            boundaryProof = boundaryProof
        )
    }

    fun evaluateNoCodeOwnershipGroup(group: CouponOwnershipGroup): OcrFallbackAmbiguity {
        val proof = OcrFallbackBoundaryProof(
            proven = !group.ambiguous && group.ownershipConfidence >= MIN_OWNERSHIP_CONFIDENCE,
            source = "ocr_no_code_ownership_group",
            reason = group.proofReason
        )
        return OcrFallbackAmbiguity(
            ambiguous = group.ambiguous || !proof.proven,
            reasons = buildList {
                if (group.ambiguous) add("multiple_competing_ownership_groups")
                if (group.ownershipConfidence < MIN_OWNERSHIP_CONFIDENCE) add("low_ownership_confidence")
            },
            distinctCodeLikeTokens = 0,
            couponMarkerRows = 1,
            anchorRows = group.ocrSpans.map { rowBucket(it.boundingBox) }.distinct().size,
            boundaryProof = proof
        )
    }

    fun buildEvidence(layoutFailureEvidence: String?, ambiguity: OcrFallbackAmbiguity, rect: Rect): String {
        val proof = ambiguity.boundaryProof
        val cropJson = JSONObject()
            .put("ambiguous", ambiguity.ambiguous)
            .put("singleCardBoundaryProven", proof?.proven == true)
            .put("boundaryProofSource", proof?.source ?: JSONObject.NULL)
            .put("boundaryProofReason", proof?.reason ?: JSONObject.NULL)
            .put("reasons", ambiguity.reasons)
            .put("distinctCodeLikeTokens", ambiguity.distinctCodeLikeTokens)
            .put("couponMarkerRows", ambiguity.couponMarkerRows)
            .put("anchorRows", ambiguity.anchorRows)
            .put(
                "pixelCrop",
                JSONObject()
                    .put("left", rect.left)
                    .put("top", rect.top)
                    .put("right", rect.right)
                    .put("bottom", rect.bottom)
            )
        return JSONObject()
            .put("layoutAttempt", layoutFailureEvidence?.let(::JSONObject))
            .put("ocrTargetedFallback", cropJson)
            .toString()
    }

    private fun proveForegroundModalBoundary(
        cropSpans: List<OcrTextSpan>,
        coupon: Coupon,
        hasAmbiguity: Boolean
    ): OcrFallbackBoundaryProof? {
        if (hasAmbiguity) return null
        val storeTokens = evidenceTokens(coupon.storeName)
        if (storeTokens.isEmpty()) return null
        val sorted = cropSpans.sortedBy { it.boundingBox.top }
        val storeIndex = sorted.indexOfFirst { span ->
            val normalized = normalizeEvidence(span.text)
            storeTokens.any { token -> normalized.contains(token) }
        }
        if (storeIndex < 0) return null
        val window = sorted.drop(storeIndex).take(MODAL_BOUNDARY_WINDOW_SPANS)
        val hasOffer = window.any { span ->
            CouponTextBlocks.looksLikeSelectedCardOfferLine(span.text)
        }
        val hasAction = window.any { span ->
            CouponTextBlocks.isActionLine(span.text)
        }
        val hasStandaloneCode = window.any { span ->
            STANDALONE_ALPHA_CODE_REGEX.matches(span.text.trim())
        }
        val markerRows = window
            .filter { span -> COUPON_SECTION_MARKER_REGEX.containsMatchIn(normalizeEvidence(span.text)) }
            .map { rowBucket(it.boundingBox) }
            .distinct()
            .size
        if (!hasOffer || !hasAction || !hasStandaloneCode || markerRows > 1) return null
        return OcrFallbackBoundaryProof(
            proven = true,
            source = "ocr_modal_cluster",
            reason = "store_offer_code_action_cluster"
        )
    }

    private fun evidenceTokens(value: String?): List<String> {
        return normalizeEvidence(value.orEmpty())
            .split(" ")
            .map { it.trim() }
            .filter { it.length >= MIN_EVIDENCE_TOKEN_LENGTH }
            .distinct()
    }

    private fun normalizeEvidence(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun normalizeCodeToken(value: String): String {
        return value.uppercase(Locale.ROOT)
            .replace(Regex("""[^A-Z0-9]+"""), "")
            .trim()
    }

    private fun centerY(rect: Rect): Int = (rect.top + rect.bottom) / 2

    private fun rowBucket(rect: Rect): Int = centerY(rect) / ROW_BUCKET_PX

    private companion object {
        private const val MIN_EVIDENCE_TOKEN_LENGTH = 4
        private const val MIN_CODE_LIKE_TOKEN_LENGTH = 5
        private const val MIN_MULTI_SECTION_MARKER_ROWS = 2
        private const val MIN_MULTI_SECTION_ANCHOR_ROWS = 2
        private const val MODAL_BOUNDARY_WINDOW_SPANS = 7
        private const val MIN_OWNERSHIP_CONFIDENCE = 0.5f
        private const val ROW_BUCKET_PX = 72
        private val CODE_LIKE_TOKEN_REGEX = Regex("""\b(?=[A-Z0-9-]{5,}\b)(?=.*[A-Z])(?=.*\d)[A-Z0-9-]+\b""")
        private val STANDALONE_ALPHA_CODE_REGEX = Regex("""^[A-Z]{5,16}$""")
        private val COUPON_SECTION_MARKER_REGEX = Regex("""\b(code|coupon|promo|voucher|expires?|valid|redeem)\b""")
        private val GENERIC_CODE_TOKENS = setOf(
            "VALID",
            "VOUCHER",
            "COUPON",
            "PROMO",
            "REDEEM",
            "EXPIRES"
        )
    }
}
