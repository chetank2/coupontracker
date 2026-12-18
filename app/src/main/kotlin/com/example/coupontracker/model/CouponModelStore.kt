package com.example.coupontracker.model

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import com.example.couponprototype.CouponFieldHarness
import com.example.couponprototype.CouponFieldRequest
import com.example.couponprototype.FieldReply
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.network.SecureModelDownloader
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Only app-authored explanations can reach the UI. */
class ModelInputException(message: String) : IllegalArgumentException(message)

internal inline fun checkModelInput(valid: Boolean, message: () -> String) {
    if (!valid) throw ModelInputException(message())
}

data class CouponTextModel(val filename: String, val label: String, val bytes: Long, val selected: Boolean)

/** Private text slot. Gemma Vision has an independent installer and health state. */
@Singleton
class CouponModelStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloader: SecureModelDownloader,
    private val runtime: GemmaVisionRuntime
) {
    private val root = File(context.noBackupFilesDir, DIRECTORY)
    private val manifest = AtomicFile(File(root, "selection.json"))
    private val lock = Mutex()

    @Volatile
    var installed: CouponTextModel? = readSelection()
        private set

    private fun readSelection(): CouponTextModel? = runCatching {
        val json = JSONObject(manifest.readFully().decodeToString())
        val name = json.getString("filename")
        val file = modelFile(context.noBackupFilesDir, name)
        val bytes = json.getLong("bytes")
        require(file.isFile && file.length() == bytes && bytes in 1..MAX_BYTES)
        CouponTextModel(name, json.getString("label"), bytes, json.getBoolean("selected"))
    }.getOrNull()

    private fun publish(next: CouponTextModel?) {
        val json = JSONObject()
        if (next != null) {
            json.put("filename", next.filename).put("label", next.label)
                .put("bytes", next.bytes).put("selected", next.selected)
        }
        val stream = manifest.startWrite()
        try {
            stream.write(json.toString().toByteArray())
            manifest.finishWrite(stream)
        } catch (failure: Throwable) {
            manifest.failWrite(stream)
            throw failure
        }
        installed = next
    }

    suspend fun select(custom: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            val model = installed ?: return@withLock
            if (custom) check(readSelection() == model)
            publish(model.copy(selected = custom))
        }
    }

    suspend fun remove() = withContext(Dispatchers.IO) {
        lock.withLock {
            val previous = installed ?: return@withLock
            publish(null)
            val file = modelFile(context.noBackupFilesDir, previous.filename)
            if (file.exists() && !file.delete()) throw IOException("Removal failed")
        }
    }

    internal suspend fun suggest(
        model: CouponTextModel, request: CouponFieldRequest, onAdmitted: suspend () -> Unit
    ): String? {
        if (request.format != FieldReply.NUMBER || !lock.tryLock()) return null
        return try {
            if (!model.selected || installed != model || readSelection() != model) return null
            runtime.labelText(model.filename, request, onAdmitted)
        } finally {
            lock.unlock()
        }
    }

    suspend fun download(address: String, checksum: String, progress: (String) -> Unit) =
        withContext(Dispatchers.IO) {
            downloader.streamCouponModel(address.trim()) { stream, size, name ->
                install(stream, size, name, checksum, progress = progress)
            }
        }

    suspend fun importFile(uri: Uri, checksum: String, progress: (String) -> Unit) =
        withContext(Dispatchers.IO) {
            CouponModelInput.document(context, uri) { stream, bytes, name ->
                install(stream, bytes, name, checksum, progress)
            }
        }

    /** Previous selection stays intact across cancellation, interrupted copies and failed probes. */
    internal suspend fun install(
        input: InputStream, size: Long, name: String, checksum: String,
        progress: (String) -> Unit
    ): Unit = lock.withLock {
        val extension = name.substringAfterLast('.').lowercase()
        checkModelInput(extension == "task" || extension == "bin") { "Choose a MediaPipe .task or .bin model." }
        val expected = checksum.trim().lowercase()
        checkModelInput(expected.isEmpty() || expected.matches(Regex("[0-9a-f]{64}"))) {
            "Check the SHA-256 checksum."
        }
        checkModelInput(size == -1L || size in 1..MAX_BYTES) { "Choose a model up to 4 GiB." }
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Model storage unavailable")
        root.listFiles()?.filter {
            it.name != installed?.filename && (MODEL_NAME.matches(it.name) ||
                (it.name.startsWith("incoming-") && it.name.endsWith(".part")))
        }?.forEach { it.delete() }
        val staged = File.createTempFile("incoming-", ".part", root)
        var pending: File? = null
        try {
            val digest = CouponModelInput.copy(input, staged, size, progress)
            checkModelInput(expected.isEmpty() || expected == digest) { "Checksum mismatch. Check the model source." }
            checkContainer(staged, extension)
            currentCoroutineContext().ensureActive()
            val file = modelFile(context.noBackupFilesDir, "$digest.$extension")
            val previous = installed
            val bytes = staged.length()
            if (file.name != previous?.filename) {
                if (!staged.renameTo(file)) throw IOException("Cannot stage model")
                pending = file
            } else {
                check(file.isFile && file.length() == bytes)
            }
            progress("Checking model compatibility on this phone…")
            val sample = listOf("20% off", "Example Shop")
            for (lines in listOf(sample, sample.reversed())) {
                val probe = CouponFieldRequest(FieldReply.NUMBER, CouponFieldHarness.choicePrompt("store", lines))
                val answer = runtime.labelText(file.name, probe)
                checkModelInput(CouponFieldHarness.choice(answer, lines.indices.toList()) == lines.indexOf("Example Shop")) {
                    "Compatibility check failed. The model couldn’t identify the sample merchant. Try another instruction model."
                }
            }
            currentCoroutineContext().ensureActive()
            val label = name.substringBeforeLast('.').filter { !it.isISOControl() }.take(80).ifBlank { "Text model" }
            publish(CouponTextModel(file.name, label, bytes, selected = true))
            if (previous != null && previous.filename != file.name) File(root, previous.filename).delete()
        } finally {
            staged.delete()
            pending?.takeIf { it.name != installed?.filename }?.delete()
        }
    }

    private fun checkContainer(file: File, extension: String) {
        val header = ByteArray(8)
        val valid = file.inputStream().use { it.read(header) == header.size } && if (extension == "task") {
            header.take(4).all { it == 0.toByte() } && hasTaskComponents(file)
        } else {
            header.decodeToString(4, 8) == "TFL3"
        }
        checkModelInput(valid) { "Choose a MediaPipe text model file from a trusted publisher." }
    }

    // MediaPipe prepends four bytes to a STORED ZIP. Android ZipFile expects a header
    // at zero. Inspect bounded local headers only and seek over potentially large entries.
    private fun hasTaskComponents(file: File): Boolean = RandomAccessFile(file, "r").use { input ->
        input.seek(4)
        val required = mutableSetOf("TF_LITE_PREFILL_DECODE", "TOKENIZER_MODEL")
        val header = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
        repeat(16) {
            if (input.filePointer + header.capacity() > input.length()) return false
            input.readFully(header.array())
            if (header.getInt(0) != 0x04034b50 || header.getShort(6).toInt() and 9 != 0 ||
                header.getShort(8).toInt() != 0 || header.getInt(18) != header.getInt(22)) return false
            val bytes = header.getInt(18).toLong() and 0xffffffffL
            val nameSize = header.getShort(26).toInt() and 0xffff
            val extra = header.getShort(28).toInt() and 0xffff
            val next = input.filePointer + nameSize + extra + bytes
            if (bytes == 0L || nameSize !in 1..128 || next > input.length()) return false
            val name = ByteArray(nameSize).also { input.readFully(it) }.decodeToString()
            required.remove(name)
            if (required.isEmpty()) return true
            // MediaPipe may zero-align the next local header independently of ZIP entry lengths.
            input.seek(next)
            var offset = next
            while (offset < next + 4 && input.read() == 0) offset++
            input.seek(offset)
        }
        false
    }

    companion object {
        private const val DIRECTORY = "coupon-text-model"
        private const val MAX_BYTES = CouponModelInput.MAX_BYTES
        private val MODEL_NAME = Regex("[0-9a-f]{64}[.](task|bin)")

        internal fun modelFile(base: File, filename: String): File {
            require(MODEL_NAME.matches(filename))
            val file = File(File(base.canonicalFile, DIRECTORY), filename)
            require(file.canonicalFile == file)
            return file
        }
    }
}
