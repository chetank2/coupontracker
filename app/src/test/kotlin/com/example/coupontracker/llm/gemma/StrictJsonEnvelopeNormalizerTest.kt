package com.example.coupontracker.llm.gemma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrictJsonEnvelopeNormalizerTest {
    @Test
    fun `accepts direct json and canonicalizes supported empty fences`() {
        val json = """{"v":1,"items":[]}"""
        val direct = StrictJsonEnvelopeNormalizer.inspect("  $json  ")
        val jsonFence = StrictJsonEnvelopeNormalizer.inspect("```json\n$json\n```")
        val plainFence = StrictJsonEnvelopeNormalizer.inspect("```\n$json\n```")

        assertComplete(direct, json, StrictJsonEnvelopeFraming.DIRECT)
        assertComplete(jsonFence, json, StrictJsonEnvelopeFraming.JSON_FENCE)
        assertComplete(plainFence, json, StrictJsonEnvelopeFraming.PLAIN_FENCE)
    }

    @Test
    fun `rejects prose suffix concatenation and unsupported fence framing`() {
        val json = """{"v":1}"""
        listOf(
            "Here is JSON: $json",
            "$json trailing",
            "$json$json",
            "```kotlin\n$json\n```",
            "```json\n$json\n``` trailing"
        ).forEach { raw ->
            val result = StrictJsonEnvelopeNormalizer.inspect(raw)
            assertEquals(
                StrictJsonEnvelopeFailure.FRAMING_INVALID,
                (result as StrictJsonEnvelopeResult.Rejected).failure
            )
        }
    }

    @Test
    fun `rejects balanced malformed syntax and keeps incomplete structure pending`() {
        val malformed = StrictJsonEnvelopeNormalizer.inspect("""{"v":}""")
        val incomplete = StrictJsonEnvelopeNormalizer.inspect("""{"v":1""")

        assertEquals(
            StrictJsonEnvelopeFailure.SYNTAX_INVALID,
            (malformed as StrictJsonEnvelopeResult.Rejected).failure
        )
        assertTrue(incomplete is StrictJsonEnvelopeResult.Incomplete)
    }

    @Test
    fun `rejects every lenient org json form and ambiguous duplicate keys`() {
        listOf(
            "{v:1}",
            "{'v':1}",
            "{\"v\":1,}",
            "{\"v\":/*comment*/1}",
            "{\"v\"=1}",
            "{\"v\";1}",
            "{\"v\":NaN}",
            "{\"v\":Infinity}",
            "{\"v\":0x10}",
            "{\"v\":+1}",
            "{\"v\":01}",
            "{\"v\":1.}",
            "{\"v\":.1}",
            "{\"v\":\"\\x41\"}",
            "{\"v\":\"line\nbreak\"}",
            "{\"v\":1,\"v\":2}"
        ).forEach { raw ->
            val result = StrictJsonEnvelopeNormalizer.inspect(raw)
            assertEquals(
                "raw=$raw",
                StrictJsonEnvelopeFailure.SYNTAX_INVALID,
                (result as StrictJsonEnvelopeResult.Rejected).failure
            )
        }
    }

    @Test
    fun `accepts strict nested values numbers escapes and surrogate pairs`() {
        val json =
            "{\"items\":[true,false,null,-12,0,1.25,6.02e23]," +
                "\"escaped\":\"\\\"\\\\\\/\\b\\f\\n\\r\\t\"," +
                "\"emoji\":\"\\uD83D\\uDE00\"}"

        assertComplete(
            StrictJsonEnvelopeNormalizer.inspect(json),
            json,
            StrictJsonEnvelopeFraming.DIRECT
        )
    }

    @Test
    fun `rejects non ascii digits in every numeric position and unicode escape`() {
        listOf(
            "{\"v\":\u0661}",
            "{\"v\":\uFF11}",
            "{\"v\":1.\u0661}",
            "{\"v\":1.\uFF11}",
            "{\"v\":1e\u0661}",
            "{\"v\":1e\uFF11}",
            "{\"v\":\"\\u\u0660\u0660\u0664\u0661\"}",
            "{\"v\":\"\\u\uFF10\uFF10\uFF14\uFF11\"}"
        ).forEach { raw ->
            val result = StrictJsonEnvelopeNormalizer.inspect(raw)
            assertEquals(
                "raw=$raw",
                StrictJsonEnvelopeFailure.SYNTAX_INVALID,
                (result as StrictJsonEnvelopeResult.Rejected).failure
            )
        }
    }

    @Test
    fun `enforces explicit input length boundary`() {
        val fixedChars = "{\"v\":\"".length + "\"}".length
        val atBoundary =
            "{\"v\":\"" + "a".repeat(StrictJsonEnvelopeNormalizer.MAX_JSON_CHARS - fixedChars) + "\"}"
        val beyondBoundary =
            "{\"v\":\"" + "a".repeat(StrictJsonEnvelopeNormalizer.MAX_JSON_CHARS - fixedChars + 1) + "\"}"

        assertEquals(StrictJsonEnvelopeNormalizer.MAX_JSON_CHARS, atBoundary.length)
        assertTrue(StrictJsonEnvelopeNormalizer.inspect(atBoundary) is StrictJsonEnvelopeResult.Complete)
        assertEquals(
            StrictJsonEnvelopeFailure.SYNTAX_INVALID,
            (StrictJsonEnvelopeNormalizer.inspect(beyondBoundary) as
                StrictJsonEnvelopeResult.Rejected).failure
        )
    }

    @Test
    fun `enforces nesting boundary without stack overflow`() {
        fun nested(depth: Int): String = buildString {
            append("{\"v\":")
            repeat(depth - 1) { append('[') }
            append('0')
            repeat(depth - 1) { append(']') }
            append('}')
        }
        val atBoundary = nested(StrictJsonEnvelopeNormalizer.MAX_NESTING_DEPTH)
        val beyondBoundary = nested(StrictJsonEnvelopeNormalizer.MAX_NESTING_DEPTH + 1)
        val extreme = nested(1_000)

        assertTrue(StrictJsonEnvelopeNormalizer.inspect(atBoundary) is StrictJsonEnvelopeResult.Complete)
        assertEquals(
            StrictJsonEnvelopeFailure.SYNTAX_INVALID,
            (StrictJsonEnvelopeNormalizer.inspect(beyondBoundary) as
                StrictJsonEnvelopeResult.Rejected).failure
        )
        val extremeResult = runCatching { StrictJsonEnvelopeNormalizer.inspect(extreme) }
        assertTrue(extremeResult.isSuccess)
        assertEquals(
            StrictJsonEnvelopeFailure.SYNTAX_INVALID,
            (extremeResult.getOrThrow() as StrictJsonEnvelopeResult.Rejected).failure
        )
    }

    private fun assertComplete(
        result: StrictJsonEnvelopeResult,
        json: String,
        framing: StrictJsonEnvelopeFraming
    ) {
        result as StrictJsonEnvelopeResult.Complete
        assertEquals(json, result.canonicalJson)
        assertEquals(framing, result.framing)
    }
}
