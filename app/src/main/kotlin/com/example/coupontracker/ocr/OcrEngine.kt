package com.example.coupontracker.ocr

import android.graphics.Bitmap
import android.graphics.Rect
import kotlinx.coroutines.CancellationException

/**
 * Generic OCR engine interface
 * Allows switching between different OCR implementations
 */
interface OcrEngine {
    /** One engine execution yielding both exact text and its bounded evidence. */
    suspend fun recognizeBoxed(bitmap: Bitmap): BoxedOcrResult {
        val spans = recognizeWithBoxes(bitmap)
        return BoxedOcrResult(
            text = BoundedOcrTextReconstructor.reconstruct(spans),
            spans = spans,
            engineIdentity = javaClass.simpleName
        )
    }
    /** A reading from a recognizer absent from the prior attempt, if available. */
    suspend fun recognizeIndependentBoxed(bitmap: Bitmap, prior: OcrAttempt): BoxedOcrResult? = null

    /** Independent reading of one word already localized by the primary recognizer. */
    suspend fun recognizeIndependentWord(bitmap: Bitmap, span: OcrTextSpan): String? = null

    /**
     * Recognize text from bitmap
     * @return Recognized text string
     */
    suspend fun recognize(bitmap: Bitmap): String
    
    /**
     * Recognize text with bounding boxes
     * @return List of text spans with coordinates
     */
    suspend fun recognizeWithBoxes(bitmap: Bitmap): List<OcrTextSpan>
    
    /**
     * Check if engine is ready
     */
    fun isReady(): Boolean
    
    /**
     * Release resources
     */
    fun release()
}

data class BoxedOcrResult(
    val text: String,
    val spans: List<OcrTextSpan>,
    val engineIdentity: String,
    val attempt: OcrAttempt = OcrAttempt.success(engineIdentity, spans.isNotEmpty()),
    val sourceSpans: Map<String, List<OcrTextSpan>> = emptyMap()
)

enum class OcrAttemptOutcome { SUCCESS_EMPTY, SUCCESS_WITH_RESULT, TIMEOUT, CANCELLED, FAILED }

data class OcrEngineAttempt(
    val engineIdentity: String,
    val outcome: OcrAttemptOutcome,
    val startedAt: Long,
    val completedAt: Long,
    val failureCode: String? = null
) {
    val latencyMs: Long get() = (completedAt - startedAt).coerceAtLeast(0L)
}

data class OcrAttempt(
    val engines: List<OcrEngineAttempt>,
    private val acceptedOutcome: OcrAttemptOutcome? = null
) {
    val startedAt: Long get() = engines.minOfOrNull(OcrEngineAttempt::startedAt) ?: 0L
    val completedAt: Long get() = engines.maxOfOrNull(OcrEngineAttempt::completedAt) ?: startedAt
    val latencyMs: Long get() = (completedAt - startedAt).coerceAtLeast(0L)
    val outcome: OcrAttemptOutcome get() = acceptedOutcome ?: engines.lastOrNull()?.outcome ?: OcrAttemptOutcome.FAILED
    val engineIdentity: String get() = engines.joinToString("+") { it.engineIdentity }
    val failureCode: String? get() = engines.lastOrNull()?.failureCode

    companion object {
        fun success(engine: String, hasSpans: Boolean, now: Long = System.currentTimeMillis()) =
            OcrAttempt(listOf(OcrEngineAttempt(engine, if (hasSpans) OcrAttemptOutcome.SUCCESS_WITH_RESULT else OcrAttemptOutcome.SUCCESS_EMPTY, now, now)), if (hasSpans) OcrAttemptOutcome.SUCCESS_WITH_RESULT else OcrAttemptOutcome.SUCCESS_EMPTY)
    }
}

open class OcrAttemptException(
    val attempt: OcrAttempt,
    cause: Throwable
) : RuntimeException(cause)

class OcrAttemptCancellationException(
    val ocrAttempt: OcrAttempt,
    cause: CancellationException
) : CancellationException(cause.message) {
    init { initCause(cause) }
}

/**
 * Text span with bounding box information
 */
data class OcrTextSpan(
    val text: String,
    val boundingBox: Rect,
    val confidence: Float,
    val angleDegrees: Float = 0f
)
