package com.example.coupontracker.ocr

import android.graphics.Bitmap
import android.graphics.Rect
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OcrCoordinatorTest {

    private val bitmap = mockk<Bitmap>(relaxed = true)

    private fun span(t: String) =
        OcrTextSpan(t, Rect(0, 0, 10, 10), 0.9f)

    @Test
    fun independentReadUsesOnlyTheOtherRecognizer() = runBlocking {
        val mlkit = mockk<MlKitOcrEngine>()
        val tesseract = mockk<TesseractOcrEngine>()
        every { tesseract.isReady() } returns true
        coEvery { tesseract.recognizeBoxed(bitmap) } returns
            BoxedOcrResult("Code: SAVE10", listOf(span("Code: SAVE10")), "TESSERACT")
        val coordinator = OcrCoordinator(mlkit, tesseract, emptyList())
        val prior = OcrAttempt.success("MLKIT", hasSpans = true)

        val alternate = requireNotNull(coordinator.recognizeIndependentBoxed(bitmap, prior))
        assertEquals("TESSERACT", alternate.attempt.engineIdentity)
        assertEquals("Code: SAVE10", alternate.text)
        assertEquals(null, coordinator.recognizeIndependentBoxed(
            bitmap, OcrAttempt(prior.engines + alternate.attempt.engines)
        ))
        coVerify(exactly = 1) { tesseract.recognizeBoxed(bitmap) }
        coVerify(exactly = 0) { mlkit.recognizeBoxed(any()) }
    }

    @Test
    fun `MLKit result passes predicates so Tesseract never runs`() = runBlocking {
        val mlkit = mockk<MlKitOcrEngine>()
        coEvery { mlkit.recognizeBoxed(bitmap) } returns BoxedOcrResult(
            "ignored engine text",
            listOf(span("SAVE50 expires 01 Jun 2026 at Flipkart")),
            "MLKIT"
        )

        val tesseract = mockk<TesseractOcrEngine>()
        val coordinator = OcrCoordinator(mlkit, tesseract, OcrFallbackPredicates.DEFAULT_CHAIN)

        val spans = coordinator.recognizeWithBoxes(bitmap)
        assertEquals(1, spans.size)
        coVerify(exactly = 1) { mlkit.recognizeBoxed(bitmap) }
        coVerify(exactly = 0) { mlkit.recognize(bitmap) }
        coVerify(exactly = 0) { mlkit.recognizeWithBoxes(bitmap) }
        coVerify(exactly = 0) { tesseract.recognize(any()) }
    }

    @Test
    fun `short MLKit text triggers Tesseract and merges`() = runBlocking {
        val mlkit = mockk<MlKitOcrEngine>()
        coEvery { mlkit.recognizeBoxed(bitmap) } returns BoxedOcrResult("hi", listOf(span("hi")), "MLKIT")

        val tesseract = mockk<TesseractOcrEngine>()
        every { tesseract.isReady() } returns true
        coEvery { tesseract.recognizeBoxed(bitmap) } returns BoxedOcrResult(
            "Flipkart SAVE50 01 Jun 2026", listOf(span("Flipkart")), "TESSERACT"
        )

        val coordinator = OcrCoordinator(mlkit, tesseract, OcrFallbackPredicates.DEFAULT_CHAIN)

        coordinator.recognizeWithBoxes(bitmap)
        coVerify(exactly = 1) { tesseract.recognizeBoxed(any()) }
    }

    @Test
    fun `accepted text is reconstructed from normalized spans not engine text`() = runBlocking {
        val mlkit = mockk<MlKitOcrEngine>()
        coEvery { mlkit.recognizeBoxed(bitmap) } returns BoxedOcrResult(
            "UNTRUSTED ENGINE TEXT",
            listOf(span("  SAVE50   "), span("expires")),
            "MLKIT"
        )
        val coordinator = OcrCoordinator(mlkit, mockk(), emptyList())

        val result = coordinator.recognizeBoxed(bitmap)

        assertFalse(result.text.contains("UNTRUSTED"))
        assertTrue(result.text.contains("SAVE50"))
        assertEquals(OcrAttemptOutcome.SUCCESS_WITH_RESULT, result.attempt.outcome)
    }

    @Test
    fun `primary suspended engine times out with typed attempt`() = runBlocking {
        val mlkit = mockk<MlKitOcrEngine>()
        coEvery { mlkit.recognizeBoxed(bitmap) } coAnswers {
            delay(1_000)
            BoxedOcrResult("late", listOf(span("late")), "MLKIT")
        }
        val coordinator = OcrCoordinator(
            mlkit,
            mockk(),
            emptyList(),
            primaryTimeoutMs = 5L
        )

        try {
            coordinator.recognizeBoxed(bitmap)
            fail("Expected typed OCR timeout")
        } catch (error: OcrAttemptException) {
            assertEquals(OcrAttemptOutcome.TIMEOUT, error.attempt.outcome)
            assertTrue(error.attempt.latencyMs >= 0L)
        }
    }

    @Test
    fun `fallback suspended engine times out but canonical primary evidence remains accepted`() = runBlocking {
        val mlkit = mockk<MlKitOcrEngine>()
        coEvery { mlkit.recognizeBoxed(bitmap) } returns BoxedOcrResult(
            "ignored", listOf(span("hi")), "MLKIT"
        )
        val tesseract = mockk<TesseractOcrEngine>()
        every { tesseract.isReady() } returns true
        coEvery { tesseract.recognizeBoxed(bitmap) } coAnswers {
            delay(1_000)
            BoxedOcrResult("late", listOf(span("late")), "TESSERACT")
        }
        val coordinator = OcrCoordinator(
            mlkit,
            tesseract,
            OcrFallbackPredicates.DEFAULT_CHAIN,
            fallbackTimeoutMs = 5L
        )

        val result = coordinator.recognizeBoxed(bitmap)

        assertEquals("hi", result.text)
        assertEquals(OcrAttemptOutcome.SUCCESS_WITH_RESULT, result.attempt.outcome)
        assertEquals(OcrAttemptOutcome.TIMEOUT, result.attempt.engines.last().outcome)
    }

    @Test
    fun `fallback readiness timeout records timeout and never invokes recognition`() = runBlocking {
        val mlkit = mockk<MlKitOcrEngine>()
        coEvery { mlkit.recognizeBoxed(bitmap) } returns BoxedOcrResult("ignored", listOf(span("hi")), "MLKIT")
        val tesseract = mockk<TesseractOcrEngine>()
        every { tesseract.isReady() } returns false
        coEvery { tesseract.ensureReady() } coAnswers { delay(1_000); true }
        val coordinator = OcrCoordinator(
            mlkit, tesseract, OcrFallbackPredicates.DEFAULT_CHAIN, fallbackTimeoutMs = 5L
        )

        val result = coordinator.recognizeBoxed(bitmap)

        assertEquals(OcrAttemptOutcome.TIMEOUT, result.attempt.engines.last().outcome)
        coVerify(exactly = 0) { tesseract.recognizeBoxed(any()) }
    }

    @Test
    fun `fallback readiness cancellation is typed rethrown and never invokes recognition`() = runBlocking {
        val mlkit = mockk<MlKitOcrEngine>()
        coEvery { mlkit.recognizeBoxed(bitmap) } returns BoxedOcrResult("ignored", listOf(span("hi")), "MLKIT")
        val tesseract = mockk<TesseractOcrEngine>()
        every { tesseract.isReady() } returns false
        coEvery { tesseract.ensureReady() } coAnswers { delay(10_000); true }
        val coordinator = OcrCoordinator(
            mlkit, tesseract, OcrFallbackPredicates.DEFAULT_CHAIN, fallbackTimeoutMs = 20_000L
        )
        var captured: Throwable? = null
        val job = async {
            try {
                coordinator.recognizeBoxed(bitmap)
            } catch (error: Throwable) {
                captured = error
                throw error
            }
        }
        delay(1)
        job.cancelAndJoin()

        assertTrue(captured is OcrAttemptCancellationException)
        assertEquals(
            OcrAttemptOutcome.CANCELLED,
            (captured as OcrAttemptCancellationException).ocrAttempt.engines.last().outcome
        )
        coVerify(exactly = 0) { tesseract.recognizeBoxed(any()) }
    }

    @Test
    fun `unavailable Tesseract is circuit broken across repeated fallbacks`() = runBlocking {
        val mlkit = mockk<MlKitOcrEngine>()
        coEvery { mlkit.recognizeBoxed(bitmap) } returns BoxedOcrResult("hi", listOf(span("hi")), "MLKIT")

        val tesseract = mockk<TesseractOcrEngine>()
        every { tesseract.isReady() } returns false
        coEvery { tesseract.ensureReady() } returns false
        val telemetry = mockk<com.example.coupontracker.util.ExtractionTelemetryService>(relaxed = true)
        val coordinator = OcrCoordinator(
            mlkit,
            tesseract,
            OcrFallbackPredicates.DEFAULT_CHAIN,
            telemetry
        )

        repeat(2) { coordinator.recognizeWithBoxes(bitmap) }

        coVerify(exactly = 0) { tesseract.recognizeBoxed(any()) }
        coVerify(exactly = 1) { tesseract.ensureReady() }
        verify(exactly = 1) {
            telemetry.recordOcrFallbackFailure(any(), "EngineUnavailable")
        }
    }

    @Test
    fun `isReady is true if MLKit is ready`() {
        val mlkit = mockk<MlKitOcrEngine>().also { every { it.isReady() } returns true }
        val tesseract = mockk<TesseractOcrEngine>().also { every { it.isReady() } returns false }
        val coordinator = OcrCoordinator(mlkit, tesseract, emptyList())
        assertTrue(coordinator.isReady())
    }
}
