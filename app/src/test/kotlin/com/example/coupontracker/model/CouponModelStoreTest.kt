package com.example.coupontracker.model

import com.example.couponprototype.CouponFieldRequest
import com.example.couponprototype.FieldReply
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.network.SecureModelDownloader
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CouponModelStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val runtime = mockk<GemmaVisionRuntime>()
    private fun store() = CouponModelStore(context, SecureModelDownloader(context), runtime)
    private val bin = "1234TFL3text".toByteArray()
    private val success = "2"
    private val request = CouponFieldRequest(FieldReply.NUMBER, "request")

    private suspend fun CouponModelStore.load(bytes: ByteArray = bin, name: String = "demo.bin") =
        install(bytes.inputStream(), bytes.size.toLong(), name, "") {}

    @Test fun checksContainerSizeAndHashBeforeProbe() {
        val slot = store()
        for (bytes in listOf(byteArrayOf(), "<html>sign in</html>".toByteArray(), "GGUF".toByteArray())) {
            assertThrows(ModelInputException::class.java) { runBlocking { slot.load(bytes) } }
        }
        for (size in listOf(5_000_000_000, 1, 1000, bin.size.toLong())) {
            assertThrows(ModelInputException::class.java) {
                runBlocking { slot.install(bin.inputStream(), size, "demo.bin", "0".repeat(64)) {} }
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            CouponModelStore.modelFile(context.noBackupFilesDir, "../files/gemma/model.bin")
        }
        coVerify(exactly = 0) { runtime.labelText(any(), any(), any()) }
        assertNull(store().installed)
    }

    @Test fun constantAndWrongSecondAnswersCannotActivate() = runBlocking {
        val slot = store()
        for (bad in listOf("2", "0", "1. Because ...", "01")) {
            coEvery { runtime.labelText(any(), any(), any()) } returnsMany listOf("2", bad)
            assertThrows(ModelInputException::class.java) { runBlocking { slot.load() } }
            assertNull(store().installed)
        }
    }

    @Test fun testBeforeReplacementAndPreserveSelectionOnFailure() = runBlocking {
        val slot = store()
        coEvery { runtime.labelText(any(), any(), any()) } returnsMany listOf(success, "1")
        slot.load()
        val active = requireNotNull(slot.installed)
        assertTrue(active.selected)
        assertEquals(active, store().installed)
        coEvery { runtime.labelText(any(), any(), any()) } returns """{"store":["foreign:1"]}"""
        assertThrows(ModelInputException::class.java) { runBlocking { slot.load(bin + 1) } }
        coEvery { runtime.labelText(any(), any(), any()) } throws CancellationException("Cancelled")
        assertThrows(CancellationException::class.java) { runBlocking { slot.load(bin + 2) } }
        assertEquals(active, store().installed)
        val file = CouponModelStore.modelFile(context.noBackupFilesDir, active.filename)
        assertArrayEquals(bin, file.readBytes())
        assertEquals(setOf(active.filename, "selection.json"), file.parentFile!!.list()!!.toSet())
        slot.select(false)
        assertFalse(store().installed!!.selected)
        assertNull(slot.suggest(active, request) { fail() })
        slot.select(true)
        assertEquals(active, store().installed)
        slot.remove()
        assertNull(store().installed)
        assertFalse(file.exists())
    }

    @Test fun taskProbeSerializesSelectionAndMissingFileCannotBeUsed() = runBlocking {
        val slot = store()
        val bytes = ByteArrayOutputStream().apply {
            write(ByteArray(4))
            ZipOutputStream(this).use { zip ->
                for (name in listOf("TF_LITE_PREFILL_DECODE", "TOKENIZER_MODEL")) {
                    zip.putNextEntry(ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = bin.size.toLong()
                        crc = java.util.zip.CRC32().apply { update(bin) }.value
                    })
                    zip.write(bin)
                    zip.closeEntry()
                }
            }
        }.toByteArray()
        coEvery { runtime.labelText(any(), any(), any()) } returnsMany listOf(success, "1")
        for (bad in listOf(bytes.drop(4).toByteArray(), bytes.copyOf(70))) {
            assertThrows(ModelInputException::class.java) { runBlocking { slot.load(bad, "reader.task") } }
        }
        // Real MediaPipe bundles also zero-align entries between local payloads.
        val offset = 4 + 30 + "TF_LITE_PREFILL_DECODE".length + bin.size
        val padded = bytes.copyOf(offset) + ByteArray(3) + bytes.copyOfRange(offset, bytes.size)
        slot.load(padded, "reader.task")
        val active = requireNotNull(slot.installed)
        assertNull(slot.suggest(active, request.copy(format = FieldReply.JSON)) { fail("Unsupported protocol") })
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        coEvery { runtime.labelText(active.filename, request, any()) } coAnswers {
            entered.complete(Unit)
            resume.await()
            success
        }
        val running = async { slot.suggest(active, request) {} }
        entered.await()
        assertNull(slot.suggest(active, request) {})
        resume.complete(Unit)
        assertEquals(success, running.await())
        assertTrue(CouponModelStore.modelFile(context.noBackupFilesDir, active.filename).delete())
        assertNull(slot.suggest(active, request) {})
        assertNull(store().installed)
    }
}
