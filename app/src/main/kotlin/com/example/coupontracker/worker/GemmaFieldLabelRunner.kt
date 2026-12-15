package com.example.coupontracker.worker

import android.util.Log
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.model.ModelExtractionResult
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeoutException

internal class GemmaFieldLabelRunner(
    private val gemmaVisionCouponModel: GemmaVisionCouponModel,
    private val runtimePolicy: VisionRuntimePolicy = VisionRuntimePolicy.default()
) {
    suspend fun run(
        couponId: Long,
        visionInput: VisionInput,
        cropEvidenceText: String?
    ): GemmaFieldLabelRunResult {
        return try {
            val result = withTimeout(runtimePolicy.fieldLabelTimeoutMs) {
                gemmaVisionCouponModel.extractRawFromImage(
                    image = visionInput.bitmap,
                    ocrText = cropEvidenceText,
                    prompt = VisionVerificationPrompts.fieldLabels(),
                    responseTimeoutMs = runtimePolicy.fieldLabelResponseTimeoutMs
                )
            }
            GemmaFieldLabelRunResult.Success(result)
        } catch (error: TimeoutCancellationException) {
            logTimeout(couponId, visionInput, error.message)
            GemmaFieldLabelRunResult.Failure(error, "field_label_timeout", null, cropEvidenceText)
        } catch (error: TimeoutException) {
            logTimeout(couponId, visionInput, error.message)
            GemmaFieldLabelRunResult.Failure(error, "field_label_timeout", null, cropEvidenceText)
        } catch (error: CancellationException) {
            Log.w(
                TAG,
                "GEMMA_FIELD_LABEL_CANCELLED couponId=$couponId source=${visionInput.source} " +
                    "crop=${visionInput.bitmap.width}x${visionInput.bitmap.height} " +
                    "pixelCrop=${visionInput.pixelCrop?.flattenToString()} message=${error.message}"
            )
            throw error
        } catch (error: Throwable) {
            Log.w(
                TAG,
                "GEMMA_FIELD_LABEL_FAILED couponId=$couponId source=${visionInput.source} " +
                    "crop=${visionInput.bitmap.width}x${visionInput.bitmap.height} " +
                    "pixelCrop=${visionInput.pixelCrop?.flattenToString()} message=${error.message}",
                error
            )
            GemmaFieldLabelRunResult.Failure(error, "field_label_model_failed", null, cropEvidenceText)
        }
    }

    private fun logTimeout(couponId: Long, visionInput: VisionInput, message: String?) {
        Log.w(
            TAG,
            "GEMMA_FIELD_LABEL_TIMEOUT couponId=$couponId source=${visionInput.source} " +
                "crop=${visionInput.bitmap.width}x${visionInput.bitmap.height} " +
                "pixelCrop=${visionInput.pixelCrop?.flattenToString()} message=$message"
        )
    }

    private companion object {
        private const val TAG = "GemmaFieldLabelRunner"
    }
}

internal sealed interface GemmaFieldLabelRunResult {
    data class Success(val result: ModelExtractionResult) : GemmaFieldLabelRunResult

    data class Failure(
        val error: Throwable,
        val stage: String,
        val rawVisionJson: String?,
        val rawOcr: String?
    ) : GemmaFieldLabelRunResult
}
