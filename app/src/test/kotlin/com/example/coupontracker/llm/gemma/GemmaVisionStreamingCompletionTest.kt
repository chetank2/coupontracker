package com.example.coupontracker.llm.gemma

import com.example.couponprototype.FieldReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser

class GemmaVisionStreamingCompletionTest {
    @Test fun customReplyWaitsForSettlementOrCleanTerminatorAndStopsInvalidStreams() {
        val kind = GemmaVisionRequestKind.FIELD_SPAN_LABELING
        val stream = GemmaVisionProgressState(kind, FieldReply.NUMBER)
        stream.onProgress(" 1", false)
        assertEquals(null, stream.snapshot().decision)
        stream.onProgress("2\n", false)
        assertEquals(GemmaVisionStreamingCompletion.Decision.Complete("12", null, true), stream.snapshot().decision)
        assertEquals(GemmaVisionStreamingCompletion.Decision.Complete("2", null, false),
            GemmaVisionStreamingCompletion(kind, FieldReply.NUMBER).accept("2", done = true))
        for (bad in listOf("-1", "1. ", "Answer:", "2\n1", "0".repeat(17), "01")) {
            val invalid = GemmaVisionProgressState(kind, FieldReply.NUMBER)
            invalid.onProgress(bad, false)
            assertTrue(invalid.snapshot().decision is GemmaVisionStreamingCompletion.Decision.Fail)
        }
        val tooLong = GemmaVisionProgressState(kind, FieldReply.JSON)
        tooLong.onProgress(" ".repeat(512), false)
        tooLong.onProgress("{}", true)
        assertEquals(512, tooLong.snapshot().response.length)
        assertEquals(GemmaVisionStreamingCompletion.Decision.Fail(GemmaVisionGenerationFailureCode.OUTPUT_LIMIT),
            tooLong.snapshot().decision)
        val split = GemmaVisionStreamingCompletion(kind, FieldReply.NUMBER)
        assertEquals(GemmaVisionStreamingCompletion.Decision.Continue, split.accept("2\r", false))
        assertEquals(GemmaVisionStreamingCompletion.Decision.Complete("2", null, true), split.accept("\n", false))
    }

    @Test
    fun `json request waits for native completion before accepting exact envelope`() {
        val completion = GemmaVisionStreamingCompletion(
            GemmaVisionRequestKind.ROUGH_LAYOUT
        )

        assertEquals(
            GemmaVisionStreamingCompletion.Decision.Continue,
            completion.accept("{\"v\":1,", done = false)
        )
        assertEquals(
            GemmaVisionStreamingCompletion.Decision.Continue,
            completion.accept("\"s\":[]}", done = false)
        )
        val result = completion.accept("", done = true)

        assertTrue(result is GemmaVisionStreamingCompletion.Decision.Complete)
        result as GemmaVisionStreamingCompletion.Decision.Complete
        assertFalse(result.early)
        assertEquals(StrictJsonEnvelopeFraming.DIRECT, result.framing)
        assertEquals("{\"v\":1,\"s\":[]}", result.response)
    }

    @Test
    fun `fenced json waits for closing fence before completion`() {
        val completion = GemmaVisionStreamingCompletion(
            GemmaVisionRequestKind.FIELD_SPAN_LABELING
        )

        assertEquals(
            GemmaVisionStreamingCompletion.Decision.Continue,
            completion.accept("```json\n{\"v\":1}\n", done = false)
        )
        assertEquals(
            GemmaVisionStreamingCompletion.Decision.Continue,
            completion.accept("```", done = false)
        )
        val result = completion.accept("", done = true) as
            GemmaVisionStreamingCompletion.Decision.Complete
        assertEquals(StrictJsonEnvelopeFraming.JSON_FENCE, result.framing)
        assertEquals("{\"v\":1}", result.response)
    }

    @Test
    fun `a fence split across native chunks is not rejected early`() {
        val completion = GemmaVisionStreamingCompletion(GemmaVisionRequestKind.MEASURED_CLASSIFICATION)

        assertEquals(GemmaVisionStreamingCompletion.Decision.Continue, completion.accept("`", done = false))
        assertEquals(GemmaVisionStreamingCompletion.Decision.Continue, completion.accept("`", done = false))
        val result = completion.accept("`json\n{\"v\":2,\"p\":[]}\n```", done = true)
            as GemmaVisionStreamingCompletion.Decision.Complete
        assertEquals("{\"v\":2,\"p\":[]}", result.response)

        val invalid = GemmaVisionStreamingCompletion(GemmaVisionRequestKind.MEASURED_CLASSIFICATION)
            .accept("``", done = true) as GemmaVisionStreamingCompletion.Decision.Fail
        assertEquals(GemmaVisionGenerationFailureCode.FRAMING_INVALID, invalid.code)
    }

    @Test
    fun `unfinished json fails structurally only when native marks done`() {
        val completion = GemmaVisionStreamingCompletion(
            GemmaVisionRequestKind.MEASURED_CLASSIFICATION
        )

        assertEquals(
            GemmaVisionStreamingCompletion.Decision.Continue,
            completion.accept("{\"v\":2", done = false)
        )
        val result = completion.accept("", done = true)

        assertEquals(
            GemmaVisionGenerationFailureCode.TRUNCATED,
            (result as GemmaVisionStreamingCompletion.Decision.Fail).code
        )
    }

    @Test
    fun `health stays non json and completes only when native generation finishes`() {
        val completion = GemmaVisionStreamingCompletion(
            GemmaVisionRequestKind.HEALTH
        )

        assertEquals(
            GemmaVisionStreamingCompletion.Decision.Continue,
            completion.accept("READY", done = false)
        )
        assertTrue(
            completion.accept("", done = true) is
                GemmaVisionStreamingCompletion.Decision.Complete
        )
    }

    @Test
    fun `callback state only accumulates structure and never throws`() {
        val progress = GemmaVisionProgressState(GemmaVisionRequestKind.ROUGH_LAYOUT)

        val callback = runCatching {
            progress.onProgress(Any(), Any())
            progress.onProgress("{\"v\":1,", false)
            progress.onProgress("\"s\":[]}", true)
        }

        assertTrue(callback.isSuccess)
        assertTrue(progress.snapshot().decision is GemmaVisionStreamingCompletion.Decision.Complete)
    }

    @Test
    fun `post settlement token policy enforces request output limit`() {
        val failure = runCatching {
            GemmaVisionPostSettlementOutputPolicy.enforce(
                requestKind = GemmaVisionRequestKind.ROUGH_LAYOUT,
                promptTokens = 100,
                outputTokens = 433,
                maxOutputTokens = 432,
                contextCapacityTokens = 1536
            )
        }.exceptionOrNull()

        assertTrue(failure is GemmaVisionGenerationException)
        val typed = failure as GemmaVisionGenerationException
        assertEquals(
            GemmaVisionGenerationFailureCode.OUTPUT_LIMIT,
            typed.code
        )
        assertEquals(432, typed.maxOutputTokens)
    }

    @Test
    fun `fenced field stream canonicalizes into strict parser end to end`() {
        val json = """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"NOT_VISIBLE","cv":false,"es":"NOT_VISIBLE","ev":false,"conf":0.8,"sr":["S1"],"dr":["S2"],"cr":[],"er":[]}"""
        val completion = GemmaVisionStreamingCompletion(
            GemmaVisionRequestKind.FIELD_SPAN_LABELING
        )

        assertEquals(
            GemmaVisionStreamingCompletion.Decision.Continue,
            completion.accept("```json\n${json.take(60)}", done = false)
        )
        val result = completion.accept(
            json.drop(60) + "\n```",
            done = true
        ) as GemmaVisionStreamingCompletion.Decision.Complete
        val parsed = VisionFieldJsonParser().parseStrictFieldLabels(result.response)

        assertEquals(StrictJsonEnvelopeFraming.JSON_FENCE, result.framing)
        assertEquals(json, result.response)
        assertEquals("COMPLETE", parsed.layoutState)
        assertEquals(listOf("S1"), parsed.roleSpanIds.store)
        assertEquals(listOf("S2"), parsed.roleSpanIds.offer)
    }

    @Test
    fun `stream completion rejects suffix and balanced malformed syntax with typed codes`() {
        val suffix = GemmaVisionStreamingCompletion(
            GemmaVisionRequestKind.FIELD_SPAN_LABELING
        ).accept("{\"v\":1} trailing", done = true)
        val malformed = GemmaVisionStreamingCompletion(
            GemmaVisionRequestKind.FIELD_SPAN_LABELING
        ).accept("{\"v\":}", done = true)

        assertEquals(
            GemmaVisionGenerationFailureCode.FRAMING_INVALID,
            (suffix as GemmaVisionStreamingCompletion.Decision.Fail).code
        )
        assertEquals(
            GemmaVisionGenerationFailureCode.JSON_SYNTAX_INVALID,
            (malformed as GemmaVisionStreamingCompletion.Decision.Fail).code
        )
    }
}
