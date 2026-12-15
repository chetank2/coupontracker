package com.example.coupontracker.worker

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.ownership.CouponOwnershipGrouper
import com.example.coupontracker.extraction.ownership.CouponOwnershipGroup
import com.example.coupontracker.extraction.rules.TextExtractor
import com.example.coupontracker.extraction.vision.OcrFallbackAmbiguity
import com.example.coupontracker.extraction.vision.OcrTargetedFallbackBoundaryPolicy
import com.example.coupontracker.extraction.vision.VisionVerificationConfig
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.util.GenericFieldHeuristics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

internal class VisionOcrTargetedCropPreparer(
    private val ocrEngine: OcrEngine,
    private val textExtractor: TextExtractor,
    private val couponOwnershipGrouper: CouponOwnershipGrouper = CouponOwnershipGrouper(),
    private val fallbackBoundaryPolicy: OcrTargetedFallbackBoundaryPolicy = OcrTargetedFallbackBoundaryPolicy()
) {
    suspend fun prepare(
        source: Bitmap,
        coupon: Coupon,
        rawOcr: String,
        debugEvidence: String?
    ): VisionInput? {
        val crop = runCatching { cropBitmapToCouponEvidence(source, coupon, rawOcr) }
            .onFailure { Log.w(TAG, "Could not create target crop for Gemma Vision: ${it.message}") }
            .getOrNull()
        if (crop == null) {
            Log.w(TAG, "Gemma Vision rejected original bitmap fallback because no crop was isolated")
            return null
        }
        Log.d(
            TAG,
            "Gemma Vision using OCR-targeted crop ${source.width}x${source.height} -> " +
                "${crop.bitmap.width}x${crop.bitmap.height} pixelCrop=${crop.rect.flattenToString()}"
        )
        val fallbackEvidence = fallbackBoundaryPolicy.buildEvidence(debugEvidence, crop.ambiguity, crop.rect)
        return VisionInput(
            bitmap = crop.bitmap,
            usedTargetedCrop = true,
            source = "ocr_targeted_fallback",
            normalizedBoundsJson = null,
            pixelCrop = crop.rect,
            layoutState = when {
                crop.ambiguity.boundaryProof?.proven == true -> Coupon.LayoutState.MODAL_FOREGROUND
                crop.ambiguity.ambiguous -> Coupon.LayoutState.MULTI_CARD
                else -> null
            },
            debugEvidence = fallbackEvidence,
            ownershipGroup = crop.ownershipGroup
        )
    }

    private data class TargetedCrop(
        val bitmap: Bitmap,
        val rect: Rect,
        val ambiguity: OcrFallbackAmbiguity,
        val ownershipGroup: CouponOwnershipGroup?
    )

    private suspend fun cropBitmapToCouponEvidence(source: Bitmap, coupon: Coupon, rawOcr: String): TargetedCrop? {
        val spans = withContext(Dispatchers.IO) { ocrEngine.recognizeWithBoxes(source) }
            .filter { it.text.isNotBlank() && !it.boundingBox.isEmpty }
        if (spans.isEmpty()) return null

        val anchorSpans = spans.filter { span -> isCouponAnchorSpan(span, coupon, rawOcr) }
        val exactCodeAnchors = coupon.redeemCode
            ?.takeIf { !GenericFieldHeuristics.isGenericOrMissingCode(it) }
            ?.let { code -> anchorSpans.count { normalizeEvidence(it.text).contains(normalizeEvidence(code)) } }
            ?: 0
        if (exactCodeAnchors == 0) {
            detectForegroundNoCodeModalCrop(source, spans)?.let { return it }
        }
        if (anchorSpans.size < VisionVerificationConfig.MIN_OCR_CROP_ANCHORS && exactCodeAnchors == 0) {
            return null
        }

        val minAnchorY = anchorSpans.minOf { it.boundingBox.top }
        val maxAnchorY = anchorSpans.maxOf { it.boundingBox.bottom }
        val verticalPadding = (source.height * VisionVerificationConfig.OCR_CROP_VERTICAL_PADDING_RATIO).toInt()
            .coerceAtLeast(VisionVerificationConfig.MIN_OCR_CROP_PADDING_PX)
        val cropTop = (minAnchorY - verticalPadding).coerceAtLeast(0)
        val initialCropBottom = (maxAnchorY + verticalPadding).coerceAtMost(source.height)
        val maxCropHeight = (source.height * VisionVerificationConfig.MAX_OCR_CROP_HEIGHT_RATIO).toInt().coerceAtLeast(1)
        val cropBottom = if (initialCropBottom - cropTop > maxCropHeight) {
            (cropTop + maxCropHeight).coerceAtMost(source.height)
        } else {
            initialCropBottom
        }
        val cropHeight = cropBottom - cropTop
        if (cropHeight <= 0) return null

        val horizontalBounds = spans
            .filter { centerY(it.boundingBox) in cropTop..cropBottom }
            .map { it.boundingBox }
        val cropLeft = (horizontalBounds.minOfOrNull { it.left } ?: 0)
            .minus((source.width * VisionVerificationConfig.OCR_CROP_HORIZONTAL_PADDING_RATIO).toInt())
            .coerceAtLeast(0)
        val cropRight = (horizontalBounds.maxOfOrNull { it.right } ?: source.width)
            .plus((source.width * VisionVerificationConfig.OCR_CROP_HORIZONTAL_PADDING_RATIO).toInt())
            .coerceAtMost(source.width)
        val cropWidth = cropRight - cropLeft
        if (cropWidth <= 0) return null

        val rect = Rect(cropLeft, cropTop, cropRight, cropBottom)
        val cropSpans = spans.filter { span ->
            val centerY = centerY(span.boundingBox)
            centerY in rect.top..rect.bottom &&
                span.boundingBox.right >= rect.left &&
                span.boundingBox.left <= rect.right
        }
        val ambiguity = fallbackBoundaryPolicy.evaluate(
            cropSpans = cropSpans,
            anchorSpans = anchorSpans,
            coupon = coupon
        )
        val anchoredCrop = TargetedCrop(
            bitmap = Bitmap.createBitmap(source, rect.left, rect.top, rect.width(), rect.height()),
            rect = rect,
            ambiguity = ambiguity,
            ownershipGroup = null
        )
        if (ambiguity.boundaryProof?.proven == true) return anchoredCrop
        return detectForegroundNoCodeModalCrop(source, spans) ?: anchoredCrop
    }

    private fun detectForegroundNoCodeModalCrop(source: Bitmap, spans: List<OcrTextSpan>): TargetedCrop? {
        val group = couponOwnershipGrouper.selectBestNoCodeGroup(source, spans) ?: return null
        val ambiguity = fallbackBoundaryPolicy.evaluateNoCodeOwnershipGroup(group)
        return TargetedCrop(
            bitmap = Bitmap.createBitmap(source, group.bounds.left, group.bounds.top, group.bounds.width(), group.bounds.height()),
            rect = group.bounds,
            ambiguity = ambiguity,
            ownershipGroup = group.takeIf { ambiguity.boundaryProof?.proven == true }
        )
    }

    private fun isCouponAnchorSpan(span: OcrTextSpan, coupon: Coupon, rawOcr: String): Boolean {
        val text = normalizeEvidence(span.text)
        if (text.isBlank()) return false

        coupon.redeemCode
            ?.takeIf { !GenericFieldHeuristics.isGenericOrMissingCode(it) }
            ?.let { code ->
                if (text.contains(normalizeEvidence(code))) return true
            }

        val storeTokens = evidenceTokens(coupon.storeName)
        if (storeTokens.any { token -> text.contains(token) }) return true

        val descriptionTokens = evidenceTokens(coupon.description)
            .filterNot { it in GENERIC_DESCRIPTION_ANCHORS }
        if (descriptionTokens.any { token -> text.contains(token) }) return true

        val scopedOcr = textExtractor.extractCouponBlockForStore(rawOcr, coupon.storeName).orEmpty()
        val scopedTokens = evidenceTokens(scopedOcr)
        return scopedTokens.take(MAX_SCOPED_ANCHOR_TOKENS).any { token -> text.contains(token) }
    }

    private fun evidenceTokens(value: String?): List<String> {
        return normalizeEvidence(value.orEmpty())
            .split(" ")
            .map { it.trim() }
            .filter { it.length >= MIN_EVIDENCE_TOKEN_LENGTH }
            .filterNot { it in GENERIC_DESCRIPTION_ANCHORS }
            .distinct()
    }

    private fun normalizeEvidence(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun centerY(rect: Rect): Int = (rect.top + rect.bottom) / 2

    private companion object {
        private const val TAG = "VisionOcrTargetedCrop"
        private const val MIN_EVIDENCE_TOKEN_LENGTH = 4
        private const val MAX_SCOPED_ANCHOR_TOKENS = 18
        private val GENERIC_DESCRIPTION_ANCHORS = setOf(
            "coupon",
            "offer",
            "details",
            "redeem",
            "cashback",
            "valid",
            "expires",
            "prime",
            "more",
            "with"
        )
    }
}
