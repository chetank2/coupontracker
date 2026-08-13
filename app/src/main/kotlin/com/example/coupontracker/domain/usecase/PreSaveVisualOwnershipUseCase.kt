package com.example.coupontracker.domain.usecase

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.TextBlock
import com.example.coupontracker.extraction.capture.OcrFirstCouponExtractor
import com.example.coupontracker.extraction.capture.OcrFirstExtractionResult
import com.example.coupontracker.extraction.capture.OcrInputScope
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.rules.TextExtractor
import com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicy
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.model.ModelPaths
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.util.SecurePreferencesManager
import com.example.coupontracker.worker.VisionCropPreparer
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import java.util.Date
import javax.inject.Inject

class PreSaveVisualOwnershipUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ocrEngine: OcrEngine,
    private val gemmaVisionCouponModel: GemmaVisionCouponModel,
    private val securePreferencesManager: SecurePreferencesManager,
    private val ocrFirstCouponExtractor: OcrFirstCouponExtractor
) {
    private val visionFieldJsonParser = VisionFieldJsonParser()
    private val visionEvidenceMergePolicy = VisionEvidenceMergePolicy()
    private val textExtractor = TextExtractor()
    private val visionCropPreparer = VisionCropPreparer(
        ocrEngine = ocrEngine,
        gemmaVisionCouponModel = gemmaVisionCouponModel,
        visionFieldJsonParser = visionFieldJsonParser,
        visionEvidenceMergePolicy = visionEvidenceMergePolicy,
        textExtractor = textExtractor
    )

    suspend operator fun invoke(
        bitmap: Bitmap,
        imageUri: String?,
        rawOcrText: String,
        captureTimestamp: Date?
    ): OcrFirstExtractionResult? {
        if (!securePreferencesManager.isGemmaVisionVerifierEnabled()) {
            Log.i(TAG, "PRE_SAVE_GEMMA_SKIPPED reason=disabled")
            return null
        }
        val gemmaStatus = ModelPaths.getGemmaVisionInstallStatus(context)
        if (!gemmaStatus.installed) {
            Log.i(TAG, "PRE_SAVE_GEMMA_SKIPPED reason=not_installed message=${gemmaStatus.message}")
            return null
        }

        val seedCoupon = Coupon(
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Ownership review pending",
            redeemCode = null,
            imageUri = imageUri,
            needsAttention = true,
            rawOcrText = rawOcrText,
            layoutState = Coupon.LayoutState.LOW_CONFIDENCE
        )
        val visionInput = visionCropPreparer.prepareTwoPassVisionInput(bitmap, seedCoupon, rawOcrText)
        if (visionInput == null) {
            Log.i(TAG, "PRE_SAVE_GEMMA_REJECTED reason=no_crop")
            return null
        }
        if (visionInput.source != GEMMA_LAYOUT_SOURCE || visionInput.pixelCrop == null) {
            Log.i(
                TAG,
                "PRE_SAVE_GEMMA_REJECTED reason=not_gemma_layout source=${visionInput.source} " +
                    "pixelCrop=${visionInput.pixelCrop?.flattenToString()}"
            )
            return null
        }

        val boxedOcr = ocrEngine.recognizeBoxed(visionInput.bitmap)
        val cropText = boxedOcr.text
        if (cropText.isBlank()) {
            Log.i(TAG, "PRE_SAVE_GEMMA_REJECTED reason=blank_owned_crop_ocr")
            return null
        }
        val cropBlocks = boxedOcr.spans.map { span ->
            TextBlock(
                text = span.text,
                bounds = RectF(span.boundingBox),
                confidence = span.confidence
            )
        }
        val extraction = ocrFirstCouponExtractor.extractFromOcr(
            bitmap = visionInput.bitmap,
            ocrText = cropText,
            ocrBlocks = cropBlocks,
            imageUri = imageUri,
            captureTimestamp = captureTimestamp,
            inputScope = OcrInputScope.SCOPED_CROP
        )
        if (!extraction.success) {
            Log.i(TAG, "PRE_SAVE_GEMMA_REJECTED reason=scoped_extraction_failed failure=${extraction.failureReason}")
            return null
        }

        val evidence = JSONObject()
            .put("stage", "presave_gemma_layout_ownership")
            .put("source", visionInput.source)
            .put("pixelCrop", visionInput.pixelCrop.flattenToString())
            .put("layoutState", visionInput.layoutState)
            .put("normalizedBounds", visionInput.normalizedBoundsJson)
            .put(
                "ownershipProof",
                visionInput.ownershipProof?.let { proof ->
                    JSONObject()
                        .put("source", proof.source.name)
                        .put("groupType", proof.groupType.name)
                        .put("confidence", proof.confidence.toDouble())
                        .put("reason", proof.reason)
                        .put("containedSpanCount", proof.containedSpanCount)
                        .put("ambiguous", proof.ambiguous)
                } ?: JSONObject.NULL
            )
            .put("scopedRunPath", extraction.coupon.extractionRunPath)
            .toString()
        val ownedCoupon = extraction.coupon.copy(
            layoutState = visionInput.layoutState ?: extraction.coupon.layoutState,
            debugVisionEvidence = evidence,
            extractionRunPath = PRE_SAVE_RUN_PATH,
            // The persisted OCR evidence must have the same ownership scope as
            // the extracted fields. Full-screen OCR is candidate evidence only.
            rawOcrText = cropText,
            extractionSource = Coupon.ExtractionSource.OCR_FAST
        )
        Log.i(
            TAG,
            "PRE_SAVE_GEMMA_ACCEPTED store='${ownedCoupon.storeName}' codeState=${ownedCoupon.codeState} " +
                "pixelCrop=${visionInput.pixelCrop.flattenToString()}"
        )
        return extraction.copy(coupon = ownedCoupon)
    }

    companion object {
        const val PRE_SAVE_RUN_PATH = "presave_gemma_layout_owned_crop"
        const val OWNERSHIP_EVIDENCE_STAGE = "presave_gemma_layout_ownership"
        private const val GEMMA_LAYOUT_SOURCE = "layout"
        private const val TAG = "PreSaveVisualOwnership"
    }
}
