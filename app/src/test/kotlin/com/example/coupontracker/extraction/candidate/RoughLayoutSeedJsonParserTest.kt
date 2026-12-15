package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFails

class RoughLayoutSeedJsonParserTest {
    private val parser = RoughLayoutSeedJsonParser()

    @Test
    fun `strict parser accepts bounded normalized non-owning seeds`() {
        val parsed = parser.parse("""{"v":2,"s":[[5,10,45,40],[52,20,95,80]]}""")

        assertEquals(listOf("S1", "S2"), parsed.seeds.map { it.seedId })
        assertEquals(NormalizedBounds(0.05, 0.10, 0.45, 0.40), parsed.seeds.first().normalizedBounds)
        assertTrue(parsed.diagnostics.contains("seed_count=2"))
    }

    @Test
    fun `empty bounded result remains a safe successful empty response`() {
        assertTrue(parser.parse("""{"v":2,"s":[]}""").seeds.isEmpty())
    }

    @Test
    fun `parser accepts one object in an otherwise empty supported fence`() {
        assertTrue(parser.parse("""```json
            {"v":2,"s":[]}
            ```""".trimIndent()).seeds.isEmpty())
        assertTrue(parser.parse("""```
            {"v":2,"s":[]}
            ```""".trimIndent()).seeds.isEmpty())
    }

    @Test
    fun `typed malformed envelope exposes metadata without response content`() {
        val secret = "MERCHANT_SECRET_CODE"
        val failure = runCatching { parser.parse("prefix $secret ${seed()}") }.exceptionOrNull()

        assertTrue(failure is RoughLayoutSeedParseException)
        val typed = failure as RoughLayoutSeedParseException
        assertEquals(VisualDiagnosticOutcome.MALFORMED, typed.code)
        assertEquals(RoughLayoutSeedEnvelope.INVALID, typed.envelope)
        assertEquals(RoughLayoutSeedParseStage.ENVELOPE, typed.stage)
        assertTrue(typed.byteCount > 0)
        assertTrue(!typed.message.orEmpty().contains(secret))
    }

    @Test
    fun `parser rejects prose trailing content multiple objects and invalid fences`() {
        assertFails { parser.parse("${seed()} trailing") }
        assertFails { parser.parse("${seed()} ${seed()}") }
        assertFails { parser.parse("```json\n${seed()}") }
        assertFails { parser.parse("```xml\n${seed()}\n```") }
        assertFails { parser.parse("```json\n${seed()}\n``` trailing") }
    }

    @Test
    fun `parser rejects text fields unknown keys and nonnumeric coordinates`() {
        assertFails { parser.parse("""{"v":2,"s":[[5,10,45,40]],"merchant":"bad"}""") }
        assertFails { parser.parse("""{"v":2,"s":[["5",10,45,40]]}""") }
        assertFails { parser.parse("""{"v":2,"s":[[5,10,45,40,70]]}""") }
        assertFails { parser.parse("""{"v":1,"s":[]}""") }
    }

    @Test
    fun `parser rejects invalid bounds near-full and duplicate geometry`() {
        assertFails { parser.parse("""{"v":2,"s":[[-1,10,45,40]]}""") }
        assertFails { parser.parse("""{"v":2,"s":[[5,10,5,40]]}""") }
        assertFails { parser.parse("""{"v":2,"s":[[1,1,99,99]]}""") }

    }

    @Test
    fun `parser rejects excess count and oversized response`() {
        val rows = (1..9).joinToString(",") { index -> "[$index,10,45,40]" }
        assertFails { parser.parse("""{"v":2,"s":[$rows]}""") }
        assertFails { parser.parse(" ".repeat(4_097) + seed()) }
    }

    @Test
    fun `valid search seed survives duplicate and unsafe neighboring hints`() {
        val parsed = parser.parse("""{"v":2,"s":[[5.5,10,45,40],[5.5,10,45,40],[0,0,100,100]]}""")
        assertEquals(NormalizedBounds(0.055, 0.10, 0.45, 0.40), parsed.seeds.single().normalizedBounds)
        assertTrue(parsed.diagnostics.contains("seed_rejections=DUPLICATE,NEAR_FULL_IMAGE"))
        val error = runCatching { parser.parse("""{"v":2,"s":[[0,0,100,100]]}""") }
            .exceptionOrNull() as RoughLayoutSeedParseException
        assertEquals("NEAR_FULL_IMAGE", error.reason)
    }

    @Test
    fun `marked requests reject the entire response on stale wrong axis or fractional choices`() {
        val current = RoughLayoutEdgeMarkers(listOf(12, 88), listOf(32, 68))
        val valid = "[12,32,88,68]"
        fun reply(rows: String) = """{"v":2,"s":[$rows]}"""
        assertEquals(1, parser.parse(reply("$valid,$valid"), current).seeds.size)
        assertTrue(parser.parse(reply(""), current).seeds.isEmpty())
        for (invalid in listOf("[10,10,90,90]", "[12,33,88,68]", "[32,12,88,68]",
            "[12,32.2,88,68]", "[12,32.0000000000000001,88,68]", "[12,null,88,68]", "[12,32,88]")) {
            val error = assertFails { parser.parse(reply("$valid,$invalid"), current) }
            assertTrue(error is RoughLayoutSeedParseException)
            assertEquals(RoughLayoutSeedParseStage.SCHEMA, (error as RoughLayoutSeedParseException).stage)
        }
        assertFails { parser.parse(reply(valid), current.copy(y = listOf(21, 79))) }
        assertFails { parser.parse(reply("[1,1,99,99]"), RoughLayoutEdgeMarkers(listOf(1, 99), listOf(1, 99))) }
    }

    private fun seed(): String = """{"v":2,"s":[[5,10,45,40]]}"""
}
