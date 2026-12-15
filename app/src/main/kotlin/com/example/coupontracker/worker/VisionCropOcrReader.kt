package com.example.coupontracker.worker

import com.example.coupontracker.ocr.OcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class VisionCropOcrReader(
    private val ocrEngine: OcrEngine
) {
    suspend fun read(visionInput: VisionInput): String? {
        val cropOcrText = withContext(Dispatchers.IO) {
            ocrEngine.recognize(visionInput.bitmap)
        }
        val ownedGroupText = visionInput.ownershipGroup
            ?.ocrSpans
            ?.joinToString("\n") { it.text.trim() }
            ?.takeIf { it.isNotBlank() }
        return cropOcrText.takeIf { it.isNotBlank() } ?: ownedGroupText
    }
}
