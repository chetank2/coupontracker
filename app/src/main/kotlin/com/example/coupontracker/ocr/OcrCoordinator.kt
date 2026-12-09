package com.example.coupontracker.ocr

import android.graphics.Bitmap
import com.example.coupontracker.util.ExtractionTelemetryService
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Primary OcrEngine. Runs MLKit first; if any fallback predicate fires, also
 * runs Tesseract and merges the two span lists. The merged list is used as
 * the downstream OCR input; `recognize()` returns the flattened text.
 */
@Singleton
class OcrCoordinator(
    private val primary: MlKitOcrEngine,
    private val secondary: TesseractOcrEngine,
    private val predicates: List<OcrFallbackPredicate>,
    private val telemetry: ExtractionTelemetryService? = null,
    private val primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
    private val fallbackTimeoutMs: Long = FALLBACK_TIMEOUT_MS
) : OcrEngine {

    private val secondaryUnavailableReported = AtomicBoolean(false)

    @Inject
    constructor(
        primary: MlKitOcrEngine,
        secondary: TesseractOcrEngine,
        telemetry: ExtractionTelemetryService
    ) : this(primary, secondary, OcrFallbackPredicates.DEFAULT_CHAIN, telemetry)

    override suspend fun recognize(bitmap: Bitmap): String = recognizeBoxed(bitmap).text

    override suspend fun recognizeWithBoxes(bitmap: Bitmap): List<OcrTextSpan> =
        recognizeBoxed(bitmap).spans

    override suspend fun recognizeBoxed(bitmap: Bitmap): BoxedOcrResult {
        val primaryStartedAt = System.currentTimeMillis()
        val primaryResult = try {
            withTimeout(primaryTimeoutMs) { primary.recognizeBoxed(bitmap) }
        } catch (error: CancellationException) {
            val attempt = failedAttempt("MLKIT", primaryStartedAt, error)
            if (error is TimeoutCancellationException) throw OcrAttemptException(attempt, error)
            throw OcrAttemptCancellationException(attempt, error)
        } catch (error: Throwable) {
            throw OcrAttemptException(failedAttempt("MLKIT", primaryStartedAt, error), error)
        }
        val primarySpans = normalize(primaryResult.spans)
        val primaryText = BoundedOcrTextReconstructor.reconstruct(primarySpans)
        val primaryAttempt = completedAttempt("MLKIT", primaryStartedAt, primarySpans)
        val meanConfidence = if (primarySpans.isEmpty()) 0f
            else primarySpans.sumOf { it.confidence.toDouble() }.toFloat() / primarySpans.size

        val reason = predicates
            .map { it.evaluate(OcrResult(primaryText, primarySpans, meanConfidence)) }
            .firstOrNull { it != OcrFallbackReason.NONE }
            ?: OcrFallbackReason.NONE

        if (reason == OcrFallbackReason.NONE) {
            telemetry?.recordOcrFallback(reason.name, triggered = false)
            return canonical(primarySpans, listOf(primaryAttempt))
        }

        val fallbackStartedAt = System.currentTimeMillis()
        val secondaryResult = try {
            withTimeout(fallbackTimeoutMs) {
                val ready = secondary.isReady() ||
                    (!secondaryUnavailableReported.get() && secondary.ensureReady())
                if (!ready) return@withTimeout null
                telemetry?.recordOcrFallback(reason.name, triggered = true)
                secondary.recognizeBoxed(bitmap)
            }
        } catch (error: CancellationException) {
            val fallbackAttempt = failedEngineAttempt("TESSERACT", fallbackStartedAt, error)
            if (error !is TimeoutCancellationException) {
                throw OcrAttemptCancellationException(OcrAttempt(listOf(primaryAttempt, fallbackAttempt)), error)
            }
            telemetry?.recordOcrFallbackFailure(reason.name, "Timeout")
            return canonical(primarySpans, listOf(primaryAttempt, fallbackAttempt))
        } catch (error: Throwable) {
            telemetry?.recordOcrFallbackFailure(reason.name, error.javaClass.simpleName)
            return canonical(primarySpans, listOf(primaryAttempt, failedEngineAttempt("TESSERACT", fallbackStartedAt, error)))
        }
        if (secondaryResult == null) {
            telemetry?.recordOcrFallback(reason.name, triggered = false)
            if (secondaryUnavailableReported.compareAndSet(false, true)) {
                val cause = runCatching { secondary.lastInitializationStats().errorMessage }
                    .getOrNull()
                    ?.take(120)
                    ?: SECONDARY_UNAVAILABLE
                telemetry?.recordOcrFallbackFailure(reason.name, cause)
            }
            return canonical(primarySpans, listOf(primaryAttempt))
        }
        val secondarySpans = normalize(secondaryResult.spans)
        val merged = normalize(OcrMerger.merge(primarySpans, secondarySpans))
        return canonical(
            merged, listOf(primaryAttempt, completedAttempt("TESSERACT", fallbackStartedAt, secondarySpans))
        ).copy(sourceSpans = mapOf("MLKIT" to primarySpans, "TESSERACT" to secondarySpans))
    }

    override suspend fun recognizeIndependentBoxed(bitmap: Bitmap, prior: OcrAttempt): BoxedOcrResult? {
        if (prior.engines.isEmpty() || prior.engines.any { it.engineIdentity != "MLKIT" }) return null
        val startedAt = System.currentTimeMillis()
        return withTimeoutOrNull(fallbackTimeoutMs) {
            if (!secondary.isReady() && !secondary.ensureReady()) return@withTimeoutOrNull null
            val spans = normalize(secondary.recognizeBoxed(bitmap).spans)
            canonical(spans, listOf(completedAttempt("TESSERACT", startedAt, spans)))
        }
    }

    override fun isReady(): Boolean = primary.isReady()

    override suspend fun recognizeIndependentWord(bitmap: Bitmap, span: OcrTextSpan): String? =
        withTimeoutOrNull(fallbackTimeoutMs) {
            if (!secondary.isReady() && !secondary.ensureReady()) return@withTimeoutOrNull null
            secondary.recognizeWord(bitmap, span.boundingBox, span.angleDegrees)
        }

    override fun release() {
        runCatching { primary.release() }
        runCatching { secondary.release() }
    }

    private companion object {
        const val SECONDARY_UNAVAILABLE = "EngineUnavailable"
        const val PRIMARY_TIMEOUT_MS = 15_000L
        const val FALLBACK_TIMEOUT_MS = 20_000L
    }

    private fun canonical(spans: List<OcrTextSpan>, engines: List<OcrEngineAttempt>) =
        BoxedOcrResult(
            text = BoundedOcrTextReconstructor.reconstruct(spans),
            spans = spans,
            engineIdentity = engines.joinToString("+") { it.engineIdentity },
            attempt = OcrAttempt(
                engines,
                if (spans.isEmpty()) OcrAttemptOutcome.SUCCESS_EMPTY else OcrAttemptOutcome.SUCCESS_WITH_RESULT
            )
        )

    private fun normalize(spans: List<OcrTextSpan>): List<OcrTextSpan> = spans.mapNotNull { span ->
        span.text.trim().replace(Regex("\\s+"), " ").takeIf(String::isNotBlank)?.let { normalized ->
            span.copy(text = normalized, confidence = span.confidence.coerceIn(0f, 1f))
        }
    }

    private fun completedAttempt(engine: String, startedAt: Long, spans: List<OcrTextSpan>) =
        OcrEngineAttempt(engine, if (spans.isEmpty()) OcrAttemptOutcome.SUCCESS_EMPTY else OcrAttemptOutcome.SUCCESS_WITH_RESULT, startedAt, System.currentTimeMillis())

    private fun failedEngineAttempt(engine: String, startedAt: Long, error: Throwable) =
        OcrEngineAttempt(
            engine,
            if (error is TimeoutCancellationException) OcrAttemptOutcome.TIMEOUT else if (error is CancellationException) OcrAttemptOutcome.CANCELLED else OcrAttemptOutcome.FAILED,
            startedAt,
            System.currentTimeMillis(),
            error.javaClass.simpleName
        )

    private fun failedAttempt(engine: String, startedAt: Long, error: Throwable) =
        OcrAttempt(listOf(failedEngineAttempt(engine, startedAt, error)))
}
