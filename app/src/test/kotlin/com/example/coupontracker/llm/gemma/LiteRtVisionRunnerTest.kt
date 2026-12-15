package com.example.coupontracker.llm.gemma

import android.graphics.Bitmap
import com.example.coupontracker.model.VisionModelFiles
import java.io.ByteArrayOutputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiteRtVisionRunnerTest {
    @get:Rule val storage = TemporaryFolder()
    private val first = "a".repeat(64) + ".litertlm"
    private val second = "b".repeat(64) + ".litertlm"
    private val json = LiteRtVisionReply.JSON
    private val probe = LiteRtVisionReply.IMAGE_PROBE

    private fun image(width: Int = 32): ByteArray {
        val bitmap = Bitmap.createBitmap(width, 32, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
        bitmap.recycle()
        return bytes.toByteArray()
    }

    private fun install(name: String) {
        val file = VisionModelFiles.model(storage.root, name)
        file.parentFile!!.mkdirs()
        file.writeText("example")
    }

    @Test
    fun forwardsImageAndPromptOnEveryCallAndDisposesBeforeModelSwitch() {
        install(first)
        install(second)
        val image = image()
        val calls = mutableListOf<String>()
        val runner = LiteRtVisionRunner(storage.root) { file, cache ->
            assertEquals(VisionModelFiles.cache(storage.root, file.name), cache)
            assertTrue(cache.isDirectory)
            calls += "open ${file.name.first()}"
            object : LiteRtImageSession {
                override fun generate(png: ByteArray, prompt: String, outputTokens: Int): String {
                    assertSame(image, png)
                    assertEquals(12, outputTokens)
                    calls += prompt
                    return " answer "
                }

                override fun close() { calls += "close" }
            }
        }
        runner.use {
            assertEquals("answer", it.infer(first, image, "one", probe, 12))
            it.infer(first, image, "two", LiteRtVisionReply.OFFER_LINE, 12)
            it.infer(second, image, "three", probe, 12)
        }
        runner.close()
        assertEquals(listOf("open a", "one", "two", "close", "open b", "three", "close"), calls)
    }

    @Test
    fun releaseIsDigestScopedAndNoOpWhenIdle() {
        install(first)
        val actions = mutableListOf<String>()
        val runner = LiteRtVisionRunner(storage.root) { _, _ ->
            actions += "open"
            object : LiteRtImageSession {
                override fun generate(png: ByteArray, prompt: String, outputTokens: Int) = "yes"
                override fun close() { actions += "close" }
            }
        }
        runner.closeIfCurrent(first)
        runner.infer(first, image(), "read", probe, 2)
        assertThrows(IllegalArgumentException::class.java) { runner.closeIfCurrent("../$first") }
        runner.closeIfCurrent(second)
        runner.infer(first, image(), "read", probe, 2)
        runner.closeIfCurrent(first)
        runner.closeIfCurrent(first)
        assertEquals(listOf("open", "close"), actions)
    }

    @Test
    fun refusesMalformedAndOversizedImagesAndRequestsBeforeNativeOpen() {
        val runner = LiteRtVisionRunner(storage.root) { _, _ -> error("Unexpected open") }
        val valid = image()
        assertThrows(IllegalArgumentException::class.java) { runner.infer(first, valid, "read", json, 20) }
        install(first)
        for (png in listOf(byteArrayOf(1), ByteArray(LiteRtVisionRunner.MAX_IMAGE_BYTES + 1), image(513))) {
            assertThrows(IllegalArgumentException::class.java) { runner.infer(first, png, "read", json, 20) }
        }
        assertThrows(IllegalArgumentException::class.java) { runner.infer(first, valid, "à".repeat(4100), json, 20) }
        assertThrows(IllegalArgumentException::class.java) { runner.infer(first, valid, "read", probe, 33) }
        assertThrows(IllegalArgumentException::class.java) { LiteRtVisionRequest(first, "read", json, 0) }
        assertThrows(IllegalArgumentException::class.java) { LiteRtVisionRequest(first, "read", json, 12, 513) }
    }

    @Test
    fun plainLinesAndJsonAreBoundedDistinctProtocols() {
        assertEquals("{}", json.parse(" {} "))
        for (raw in listOf("{}", "one\ntwo", "a\u0000b", "\u001C20% off", " ", "a".repeat(257))) {
            assertThrows(IllegalArgumentException::class.java) { LiteRtVisionReply.OFFER_LINE.parse(raw) }
        }
        assertThrows(IllegalArgumentException::class.java) { probe.parse("a".repeat(65)) }
        for (raw in listOf("red", "{", "{foo}", "{}{}", "{} trailing", " ".repeat(16384) + "{}")) {
            assertThrows(IllegalArgumentException::class.java) { json.parse(raw) }
        }
    }

    @Test
    fun nativeFailureOrCancellationRetiresTheEngineWithoutRetrying() {
        install(first)
        val png = image()
        for (failure in listOf(UnsatisfiedLinkError(), OutOfMemoryError(), CancellationException())) {
            var closes = 0
            val runner = LiteRtVisionRunner(storage.root) { _, _ ->
                object : LiteRtImageSession {
                    override fun generate(png: ByteArray, prompt: String, outputTokens: Int): String = throw failure
                    override fun close() { closes++ }
                }
            }
            val thrown = runCatching { runner.infer(first, png, "read", json, 12) }.exceptionOrNull()
            assertSame(failure, thrown)
            runner.close()
            assertEquals(1, closes)
        }
    }
}
