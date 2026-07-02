package com.example.coupontracker.worker

import android.util.Log
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.ownership.OwnedCouponFieldExtractor
import com.example.coupontracker.extraction.vision.VisionFieldExtraction
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.ocr.OcrEngine

internal class VisionFieldLabelReader(
    ocrEngine: OcrEngine,
    gemmaVisionCouponModel: GemmaVisionCouponModel,
    private val visionFieldJsonParser: VisionFieldJsonParser,
    private val ownedCouponFieldExtractor: OwnedCouponFieldExtractor = OwnedCouponFieldExtractor(),
    private val cropOcrReader: VisionCropOcrReader = VisionCropOcrReader(ocrEngine),
    private val gemmaFieldLabelRunner: GemmaFieldLabelRunner = GemmaFieldLabelRunner(gemmaVisionCouponModel),
    private val cropOcrValueResolver: CropOcrValueResolver = CropOcrValueResolver()
) {
    suspend fun read(couponId: Long, visionInput: VisionInput): VisionFieldLabelReadResult {
        val cropEvidenceText = cropOcrReader.read(visionInput)
        Log.i(
            TAG,
            "CROP_OCR_DONE couponId=$couponId source=${visionInput.source} " +
                "textLength=${cropEvidenceText?.length ?: 0} pixelCrop=${visionInput.pixelCrop?.flattenToString()}"
        )
        // Do not fall back to full-screen OCR here: it can prove fields from
        // background cards for a foreground crop.
        val ownedFieldLabels = visionInput.ownershipGroup
            ?.let { group -> ownedCouponFieldExtractor.extract(group, cropEvidenceText) }
        if (ownedFieldLabels != null) {
            Log.i(
                TAG,
                "OWNED_OCR_FIELD_LABEL_READY couponId=$couponId source=${visionInput.source} " +
                    "groupId=${visionInput.ownershipGroup.groupId} confidence=${"%.2f".format(ownedFieldLabels.confidence)}"
            )
            return VisionFieldLabelReadResult.Success(
                fieldLabels = ownedFieldLabels,
                rawOcr = cropEvidenceText
            )
        }
        Log.i(
            TAG,
            "GEMMA_FIELD_LABEL_STARTED couponId=$couponId source=${visionInput.source} " +
                "crop=${visionInput.bitmap.width}x${visionInput.bitmap.height} " +
                "pixelCrop=${visionInput.pixelCrop?.flattenToString()} ocrChars=${cropEvidenceText?.length ?: 0}"
        )
        val visionResult = when (
            val runResult = gemmaFieldLabelRunner.run(
                couponId = couponId,
                visionInput = visionInput,
                cropEvidenceText = cropEvidenceText
            )
        ) {
            is GemmaFieldLabelRunResult.Failure -> {
                return VisionFieldLabelReadResult.Failure(
                    error = runResult.error,
                    stage = runResult.stage,
                    rawVisionJson = runResult.rawVisionJson,
                    rawOcr = runResult.rawOcr
                )
            }
            is GemmaFieldLabelRunResult.Success -> runResult.result
        }
        Log.i(
            TAG,
            "GEMMA_FIELD_LABEL_RAW couponId=$couponId source=${visionInput.source} " +
                "chars=${visionResult.canonicalJson.length} raw=${visionResult.canonicalJson.take(MAX_RAW_LOG_CHARS)}"
        )
        return runCatching {
            visionFieldJsonParser.parse(visionResult.canonicalJson)
        }.fold(
            onSuccess = { parsedFieldLabels ->
                val fieldLabels = cropOcrValueResolver.resolve(parsedFieldLabels, cropEvidenceText)
                Log.i(
                    TAG,
                    "GEMMA_FIELD_LABEL_PARSED couponId=$couponId source=${visionInput.source} cards=${fieldLabels.cards.size} " +
                        "confidence=${"%.2f".format(fieldLabels.confidence)} " +
                        "activeCode=${fieldLabels.activeCard?.codeState} activeExpiry=${fieldLabels.activeCard?.expiryState}"
                )
                if (fieldLabels.confidence <= 0f || (fieldLabels.activeCard?.confidence ?: 0f) <= 0f) {
                    Log.w(
                        TAG,
                        "GEMMA_FIELD_LABEL_REVIEW_ONLY couponId=$couponId source=${visionInput.source} " +
                            "raw=${visionResult.canonicalJson.take(MAX_RAW_LOG_CHARS)}"
                    )
                }
                VisionFieldLabelReadResult.Success(
                    fieldLabels = fieldLabels,
                    rawOcr = cropEvidenceText
                )
            },
            onFailure = { error ->
                VisionFieldLabelReadResult.Failure(
                    error = error,
                    stage = "field_label_parse_failed",
                    rawVisionJson = visionResult.canonicalJson,
                    rawOcr = cropEvidenceText
                )
            }
        )
    }

    private companion object {
        private const val TAG = "VisionFieldLabelReader"
        private const val MAX_RAW_LOG_CHARS = 2_000
    }
}

internal sealed interface VisionFieldLabelReadResult {
    data class Success(
        val fieldLabels: VisionFieldExtraction,
        val rawOcr: String?
    ) : VisionFieldLabelReadResult

    data class Failure(
        val error: Throwable,
        val stage: String,
        val rawVisionJson: String?,
        val rawOcr: String?
    ) : VisionFieldLabelReadResult
}
