package com.example.coupontracker.worker

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.ownership.CouponOwnershipGroup
import com.example.coupontracker.extraction.ownership.CouponGroupType
import com.example.coupontracker.extraction.ownership.CouponOwnershipSignal
import com.example.coupontracker.extraction.ownership.OwnershipProof
import com.example.coupontracker.extraction.rules.TextExtractor
import com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicy
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.extraction.vision.VisionFieldMergeInput
import com.example.coupontracker.extraction.vision.VisionLayoutCard
import com.example.coupontracker.extraction.vision.VisionVerificationConfig
import com.example.coupontracker.ocr.OcrEngine
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.concurrent.TimeoutException
import kotlin.system.measureTimeMillis

internal data class VisionInput(
    val bitmap: Bitmap,
    val usedTargetedCrop: Boolean,
    val source: String,
    val normalizedBoundsJson: String?,
    val pixelCrop: Rect?,
    val layoutState: String?,
    val debugEvidence: String?,
    val ownershipGroup: CouponOwnershipGroup? = null,
    val ownershipProof: OwnershipProof? = null
) {
    fun toMergeInput(): VisionFieldMergeInput {
        return VisionFieldMergeInput(
            usedTargetedCrop = usedTargetedCrop,
            source = source,
            normalizedBoundsJson = normalizedBoundsJson,
            pixelCrop = pixelCrop,
            layoutState = layoutState,
            debugEvidence = debugEvidence,
            ownershipProof = ownershipProof
        )
    }
}

internal class VisionCropPreparer(
    private val ocrEngine: OcrEngine,
    private val gemmaVisionCouponModel: GemmaVisionCouponModel,
    private val visionFieldJsonParser: VisionFieldJsonParser,
    private val visionEvidenceMergePolicy: VisionEvidenceMergePolicy,
    private val textExtractor: TextExtractor,
    private val ocrTargetedCropPreparer: VisionOcrTargetedCropPreparer = VisionOcrTargetedCropPreparer(
        ocrEngine = ocrEngine,
        textExtractor = textExtractor
    ),
    private val foregroundRecovery: VisionForegroundRecovery = VisionForegroundRecovery(
        ocrEngine = ocrEngine,
        visionFieldJsonParser = visionFieldJsonParser
    ),
    private val layoutDetectorTimeoutMs: Long = VisionVerificationConfig.LAYOUT_DETECTOR_TIMEOUT_MS
) {
    suspend fun prepareTwoPassVisionInput(source: Bitmap, coupon: Coupon, rawOcr: String): VisionInput? {
        Log.i(TAG, "GEMMA_LAYOUT_STARTED image=${source.width}x${source.height}")
        var layoutFailureEvidence: String? = null
        var layoutRawJson: String? = null
        val layoutCrop = runCatching {
            withTimeout(layoutDetectorTimeoutMs) {
                val warmupMs = measureTimeMillis {
                    gemmaVisionCouponModel.prepareVisionRuntime("layout")
                }
                Log.i(TAG, "GEMMA_LAYOUT_WARMUP_DONE elapsedMs=$warmupMs")
                val result = gemmaVisionCouponModel.extractLayoutFromImage(
                    image = source,
                    prompt = VisionVerificationPrompts.layout()
                )
                layoutRawJson = result.canonicalJson
                Log.i(
                    TAG,
                    "GEMMA_LAYOUT_RAW_DONE latencyMs=${result.latencyMs} responseChars=${result.canonicalJson.length}"
                )
                val detection = visionFieldJsonParser.parseLayout(result.canonicalJson)
                val selected = detection.activeCard
                Log.i(
                    TAG,
                    "GEMMA_LAYOUT_PARSED cards=${detection.cards.size} confidence=${"%.2f".format(detection.confidence)} " +
                        "selectedConfidence=${"%.2f".format(selected?.confidence ?: 0f)} bounds=${selected?.bounds}"
                )
                if (
                    selected == null ||
                    detection.confidence < VisionVerificationConfig.MIN_LAYOUT_CONFIDENCE ||
                    selected.confidence < VisionVerificationConfig.MIN_LAYOUT_CONFIDENCE
                ) {
                    Log.w(TAG, "GEMMA_LAYOUT_REJECTED reason=low_confidence")
                    null
                } else {
                    cropBitmapToLayoutCard(source, selected)
                }
            }
        }.onFailure { error ->
            val stage = layoutFailureStage(error)
            Log.w(TAG, "GEMMA_LAYOUT_REJECTED stage=$stage reason=${error.javaClass.simpleName} message=${error.message}")
            layoutFailureEvidence = visionEvidenceMergePolicy.buildFailureEvidence(
                stage = stage,
                visionInput = null,
                error = error,
                rawVisionJson = layoutRawJson
            )
        }.getOrNull()
        if (layoutCrop != null) return layoutCrop

        val visualLayoutCrop = recoverForegroundSurfaceCrop(source, layoutRawJson)
        if (visualLayoutCrop != null) return visualLayoutCrop

        return prepareOcrTargetedVisionBitmap(source, coupon, rawOcr, layoutFailureEvidence)
    }

    private fun cropBitmapToLayoutCard(
        source: Bitmap,
        card: VisionLayoutCard,
        ownershipProof: OwnershipProof? = null
    ): VisionInput? {
        val ownedBounds = card.bounds.toPixelRect(source, 0f)
        val pixelCrop = card.bounds.toPixelRect(source, VisionVerificationConfig.LAYOUT_CROP_PADDING_RATIO)
        val widthRatio = ownedBounds.width().toFloat() / source.width.toFloat()
        val heightRatio = ownedBounds.height().toFloat() / source.height.toFloat()
        val areaRatio = (ownedBounds.width().toFloat() * ownedBounds.height().toFloat()) /
            (source.width.toFloat() * source.height.toFloat())
        if (widthRatio >= VisionVerificationConfig.MAX_LAYOUT_CROP_WIDTH_RATIO ||
            heightRatio >= VisionVerificationConfig.MAX_LAYOUT_CROP_HEIGHT_RATIO ||
            areaRatio >= VisionVerificationConfig.MAX_LAYOUT_CROP_AREA_RATIO
        ) {
            Log.w(
                TAG,
                "GEMMA_LAYOUT_REJECTED reason=crop_too_large pixelCrop=${pixelCrop.flattenToString()} " +
                    "widthRatio=${"%.2f".format(widthRatio)} heightRatio=${"%.2f".format(heightRatio)} " +
                    "areaRatio=${"%.2f".format(areaRatio)}"
            )
            return null
        }
        Log.i(
            TAG,
            "GEMMA_LAYOUT_CROP_SELECTED normalizedBounds=${card.bounds} pixelCrop=${pixelCrop.flattenToString()} " +
                "layoutState=${card.layoutState} confidence=${"%.2f".format(card.confidence)}"
        )
        val crop = Bitmap.createBitmap(source, pixelCrop.left, pixelCrop.top, pixelCrop.width(), pixelCrop.height())
        Log.i(TAG, "GEMMA_LAYOUT_CROP_READY source=${source.width}x${source.height} crop=${crop.width}x${crop.height}")
        val resolvedOwnershipProof = ownershipProof ?: OwnershipProof(
            source = CouponOwnershipSignal.VLM_LAYOUT,
            groupType = if (card.layoutState == Coupon.LayoutState.MODAL_FOREGROUND) {
                CouponGroupType.MODAL
            } else {
                CouponGroupType.CARD
            },
            bounds = ownedBounds,
            confidence = card.confidence,
            reason = "vision_layout_active_card",
            containedSpanCount = 0,
            ambiguous = false
        )
        return VisionInput(
            bitmap = crop,
            usedTargetedCrop = true,
            source = "layout",
            normalizedBoundsJson = buildNormalizedBoundsJson(card).toString(),
            pixelCrop = pixelCrop,
            layoutState = card.layoutState,
            debugEvidence = null,
            ownershipGroup = null,
            ownershipProof = resolvedOwnershipProof
        )
    }

    private fun buildNormalizedBoundsJson(card: VisionLayoutCard): JSONObject {
        return JSONObject()
            .put("x", card.bounds.x.toDouble())
            .put("y", card.bounds.y.toDouble())
            .put("w", card.bounds.w.toDouble())
            .put("h", card.bounds.h.toDouble())
    }

    private suspend fun recoverForegroundSurfaceCrop(source: Bitmap, layoutRawJson: String?): VisionInput? {
        val recovery = foregroundRecovery.recover(source, layoutRawJson) ?: return null
        return cropBitmapToLayoutCard(source, recovery.card, recovery.proof)
    }

    private suspend fun prepareOcrTargetedVisionBitmap(
        source: Bitmap,
        coupon: Coupon,
        rawOcr: String,
        debugEvidence: String?
    ): VisionInput? {
        return ocrTargetedCropPreparer.prepare(source, coupon, rawOcr, debugEvidence)
    }

    private fun layoutFailureStage(error: Throwable): String {
        return when (error) {
            is TimeoutCancellationException -> "layout_timeout"
            is TimeoutException -> "layout_timeout"
            is kotlinx.coroutines.CancellationException -> "layout_cancelled"
            is IllegalArgumentException -> "layout_parse_failed"
            else -> "layout_failed"
        }
    }

    private companion object {
        private const val TAG = "VisionCropPreparer"
    }
}
