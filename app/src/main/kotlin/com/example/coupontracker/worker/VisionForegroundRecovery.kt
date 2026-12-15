package com.example.coupontracker.worker

import android.graphics.Bitmap
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.ownership.OwnershipProof
import com.example.coupontracker.extraction.ownership.VisualOwnershipDetector
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.extraction.vision.VisionLayoutCard
import com.example.coupontracker.extraction.vision.VisionNormalizedBounds
import com.example.coupontracker.ocr.OcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class VisionForegroundRecoveryResult(
    val card: VisionLayoutCard,
    val proof: OwnershipProof
)

internal class VisionForegroundRecovery(
    private val ocrEngine: OcrEngine,
    private val visionFieldJsonParser: VisionFieldJsonParser,
    private val visualOwnershipDetector: VisualOwnershipDetector = VisualOwnershipDetector()
) {
    suspend fun recover(source: Bitmap, layoutRawJson: String?): VisionForegroundRecoveryResult? {
        val layoutIntent = layoutRawJson?.let { raw ->
            runCatching { visionFieldJsonParser.parseLayoutIntent(raw) }.getOrNull()
        } ?: return null
        if (!layoutIntent.foregroundOrModal) return null
        val spans = withContext(Dispatchers.IO) { ocrEngine.recognizeWithBoxes(source) }
            .filter { it.text.isNotBlank() && !it.boundingBox.isEmpty }
        val proof = visualOwnershipDetector.detectForegroundSurface(source, spans) ?: run {
            Log.i(TAG, "GEMMA_LAYOUT_GEOMETRY_RECOVERY_REJECTED reason=no_visual_surface")
            return null
        }
        if (!proof.proven) {
            Log.i(
                TAG,
                "GEMMA_LAYOUT_GEOMETRY_RECOVERY_REJECTED reason=ownership_proof_not_trusted " +
                    "confidence=${"%.2f".format(proof.confidence)} ambiguous=${proof.ambiguous}"
            )
            return null
        }
        val normalizedBounds = VisionNormalizedBounds(
            x = proof.bounds.left.toFloat() / source.width.toFloat(),
            y = proof.bounds.top.toFloat() / source.height.toFloat(),
            w = proof.bounds.width().toFloat() / source.width.toFloat(),
            h = proof.bounds.height().toFloat() / source.height.toFloat()
        )
        val card = VisionLayoutCard(
            id = "visual_foreground_surface",
            bounds = normalizedBounds,
            confidence = proof.confidence,
            layoutState = Coupon.LayoutState.MODAL_FOREGROUND,
            active = true,
            modal = true
        )
        Log.i(
            TAG,
            "GEMMA_LAYOUT_GEOMETRY_RECOVERED pixelCrop=${proof.bounds.flattenToString()} " +
                "containedSpans=${proof.containedSpanCount} confidence=${"%.2f".format(proof.confidence)} " +
                "proofSource=${proof.source} reason=${proof.reason}"
        )
        return VisionForegroundRecoveryResult(card = card, proof = proof)
    }

    private companion object {
        private const val TAG = "VisionForegroundRecovery"
    }
}
