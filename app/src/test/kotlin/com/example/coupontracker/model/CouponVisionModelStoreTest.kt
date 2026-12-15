package com.example.coupontracker.model

import android.content.Context
import android.graphics.Bitmap
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.LiteRtVisionReply
import com.example.coupontracker.llm.gemma.LiteRtVisionRequest
import com.example.coupontracker.network.SecureModelDownloader
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CouponVisionModelStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val runtime = mockk<GemmaVisionRuntime>()
    private val base get() = context.noBackupFilesDir
    private fun store() = CouponVisionModelStore(context, SecureModelDownloader(context), runtime)
    private val role = VisionCapability.OFFER_ONLY
    private val sample = "LITERTLM-test"

    @Before fun setUp() {
        ShadowBuild.setSupported64BitAbis(arrayOf("arm64-v8a"))
        mockkStatic(Process::class)
        every { Process.is64Bit() } returns true
        coEvery { runtime.releaseLiteRt(any()) } returns true
    }

    @After fun restore() = unmockkStatic(Process::class)

    private suspend fun CouponVisionModelStore.load(content: String = sample, checksum: String = "") =
        install(content.byteInputStream(), content.length.toLong(), "private.litertlm", checksum, role) {}

    private fun accept() {
        coEvery { runtime.inferLiteRt(any(), any(), any(), any()) } returnsMany
            listOf("25% off", " 40% off ", "Invented 10% off")
    }

    @Test fun validatesBeforeAnyNativeRequest() = runBlocking {
        val slot = store()
        for (bad in listOf("", "BADMODELheader", "1234TFL3text")) {
            assertTrue(runCatching { slot.load(bad) }.exceptionOrNull() is ModelInputException)
        }
        assertTrue(runCatching { slot.load(checksum = "a".repeat(64)) }.isFailure)
        assertTrue(runCatching { slot.install(sample.byteInputStream(), 5_000_000_000L, "x.litertlm", "", role) {} }.isFailure)
        assertTrue(runCatching { slot.install(sample.byteInputStream(), -1, "x.task", "", role) {} }.isFailure)
        every { Process.is64Bit() } returns false
        assertTrue(runCatching { slot.load() }.isFailure)
        assertNull(slot.selection.active)
        coVerify(exactly = 0) { runtime.inferLiteRt(any(), any(), any(), any()) }
    }

    @Test fun installsOnlyAfterPixelControlsAndRemovesOnlyOwnedFiles() = runBlocking {
        val prompts = mutableListOf<String>()
        val hashes = mutableSetOf<Int>()
        val slot = store()
        coEvery { runtime.inferLiteRt(any(), any(), any(), any()) } coAnswers {
            assertNull(slot.selection.active)
            val image = arg<Bitmap>(0)
            val pixels = IntArray(512 * 384)
            image.getPixels(pixels, 0, 512, 0, 0, 512, 384)
            hashes += pixels.contentHashCode()
            val request = arg<LiteRtVisionRequest>(1)
            assertEquals(LiteRtVisionReply.OFFER_LINE, request.reply)
            prompts += request.prompt
            listOf("25% off", "40% off", "$10")[prompts.lastIndex]
        }
        slot.load()
        val original = slot.selection
        assertEquals(3, hashes.size)
        assertEquals(1, prompts.distinct().size)
        val name = requireNotNull(original.active).filename
        val installed = VisionModelFiles.model(base, name)
        val cache = VisionModelFiles.cache(base, name).apply { mkdirs() }
        File(cache, "weights").writeText("cached")
        val other = File(installed.parentFile, "unrelated").apply { writeText("untouched") }
        val cold = store()
        assertEquals(original.active, cold.selection.active)
        assertTrue(cold.current(cold.selection))
        cold.useDefault(false)
        assertFalse(cold.selection.custom)
        assertTrue(installed.isFile)
        accept()
        cold.recheck(role) {}
        assertTrue(cold.selection.custom)
        assertFalse(cold.current(original))
        cold.useDefault(true)
        assertFalse(installed.exists())
        assertFalse(cache.exists())
        assertTrue(other.isFile)
        assertFalse(store().selection.custom)
        coVerify(exactly = 2) { runtime.releaseLiteRt(name) }
    }

    @Test fun failedReplacementAndCancellationKeepPriorChoiceButRetireFailedEngine() = runBlocking {
        val slot = store()
        accept()
        slot.load()
        val previous = slot.selection
        val first = requireNotNull(previous.active).filename
        var failedName = ""
        coEvery { runtime.inferLiteRt(any(), any(), any(), any()) } coAnswers {
            failedName = arg<LiteRtVisionRequest>(1).filename
            "25% off"
        }
        assertTrue(runCatching { slot.load(sample + "2") }.exceptionOrNull() is ModelInputException)
        assertNotEquals(first, failedName)
        assertFalse(VisionModelFiles.model(base, failedName).exists())
        coVerify(exactly = 1) { runtime.releaseLiteRt(failedName) }
        coEvery { runtime.inferLiteRt(any(), any(), any(), any()) } throws CancellationException()
        assertTrue(runCatching { slot.load(sample + "3") }.exceptionOrNull() is CancellationException)
        assertEquals(previous, slot.selection)
        assertEquals(previous.installed, store().selection.installed)
        assertTrue(slot.current(previous))
        assertTrue(VisionModelFiles.directory(base).listFiles()!!.none { it.extension == "part" })
        val bytes = VisionModelFiles.model(base, first)
        bytes.writeText("X" + sample.drop(1))
        val restarted = store()
        assertTrue(restarted.selection.custom)
        assertFalse(restarted.current(restarted.selection))
    }

    @Test fun uncertainDisposalDefersFileDeletion() = runBlocking {
        val slot = store()
        accept()
        slot.load()
        val name = requireNotNull(slot.selection.active).filename
        coEvery { runtime.releaseLiteRt(name) } returns false
        assertTrue(runCatching { slot.useDefault(true) }.exceptionOrNull() is ModelInputException)
        assertFalse(slot.selection.custom)
        assertEquals(name, store().selection.installed?.filename)
        assertTrue(VisionModelFiles.model(base, name).isFile)
    }
}
