package com.example.coupontracker.model

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Process
import android.util.AtomicFile
import com.example.coupontracker.extraction.model.VisionCapabilityCheck
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.network.SecureModelDownloader
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class VisionCapability(val layout: Boolean, val fields: Boolean) {
    OFFER_ONLY(false, false), LAYOUT(true, false), FIELDS(false, true), LAYOUT_AND_FIELDS(true, true)
}

data class CouponVisionModel(
    val filename: String, val bytes: Long, val capability: VisionCapability, val selected: Boolean
)

data class VisionSelection(
    val installed: CouponVisionModel? = null,
    val broken: Boolean = false,
    val generation: String = UUID.randomUUID().toString()
) {
    val active get() = installed?.takeIf { it.selected }
    val custom get() = active != null || broken
    val identity get() = if (custom) "LITERT_VISION" else "GEMMA_VISION"
}

/** Publishes only a verified selection. Admission never waits for setup. */
@Singleton
class CouponVisionModelStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloader: SecureModelDownloader,
    private val runtime: GemmaVisionRuntime
) {
    private val base = context.noBackupFilesDir
    private val root get() = VisionModelFiles.directory(base)
    private val manifest get() = AtomicFile(File(root, "selection.json"))
    private val setup = Mutex()
    @Volatile private var verified: Pair<String, Long>? = null
    @Volatile var selection = read()
        private set

    private fun read(): VisionSelection = runCatching {
        if (!manifest.baseFile.exists() && !File(root, "selection.json.bak").exists()) return VisionSelection()
        val json = JSONObject(manifest.readFully().decodeToString())
        if (json.length() == 0) return VisionSelection()
        val name = json.getString("filename")
        VisionModelFiles.requireName(name)
        val bytes = json.getLong("bytes")
        require(bytes in 8..CouponModelInput.MAX_BYTES)
        VisionSelection(CouponVisionModel(
            name, bytes, VisionCapability.valueOf(json.getString("role")), json.getBoolean("selected")
        ))
    }.getOrElse { VisionSelection(broken = true) }

    private fun publish(model: CouponVisionModel?) {
        val json = JSONObject()
        if (model != null) {
            json.put("filename", model.filename).put("bytes", model.bytes)
                .put("role", model.capability.name).put("selected", model.selected)
        }
        val target = manifest
        val output = target.startWrite()
        try {
            output.write(json.toString().toByteArray())
            output.fd.sync()
            target.finishWrite(output)
        } catch (error: Throwable) {
            target.failWrite(output)
            throw error
        }
        selection = VisionSelection(model)
    }

    /** Verify immutable bytes on cold use, recheck identity and file metadata on every admission and return. */
    internal suspend fun current(snapshot: VisionSelection): Boolean {
        if (snapshot != selection || snapshot.broken || setup.isLocked) return false
        val model = snapshot.active ?: return true
        return withContext(Dispatchers.IO) {
            try {
                val file = VisionModelFiles.model(base, model.filename)
                if (!file.isFile || file.length() != model.bytes) return@withContext false
                val stamp = model.filename to file.lastModified()
                if (verified != stamp) {
                    if (!matches(file, model.filename)) return@withContext false
                    verified = stamp
                }
                selection == snapshot && !setup.isLocked && file.lastModified() == stamp.second
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                false
            }
        }
    }

    private suspend fun matches(file: File, name: String): Boolean {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it) } == name.substringBefore('.')
    }

    suspend fun add(
        url: String, uri: Uri?, checksum: String, role: VisionCapability, progress: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val consume: suspend (InputStream, Long, String) -> Unit = { stream, size, name ->
            install(stream, size, name, checksum, role, progress)
        }
        if (uri == null) downloader.streamCouponModel(url.trim(), consume)
        else CouponModelInput.document(context, uri, consume)
    }

    internal suspend fun install(
        input: InputStream, size: Long, name: String, checksum: String,
        role: VisionCapability, progress: (String) -> Unit
    ) = setup.withLock {
        checkDevice()
        checkModelInput(name.endsWith(".litertlm", ignoreCase = true)) { "Choose a .litertlm vision model." }
        checkModelInput(size == -1L || size in 8..CouponModelInput.MAX_BYTES) { "Choose a model up to 4 GiB." }
        val expected = checksum.trim().lowercase()
        checkModelInput(expected.isEmpty() || expected.matches(Regex("[0-9a-f]{64}"))) { "Check the SHA-256 checksum." }
        check(root.isDirectory || root.mkdirs())
        val staged = File.createTempFile("incoming-", ".part", root)
        val previous = selection.installed
        var pending: File? = null
        try {
            val digest = CouponModelInput.copy(input, staged, size, progress, reserveCache = true)
            checkModelInput(expected.isEmpty() || expected == digest) { "Checksum mismatch. Check the model source." }
            val header = ByteArray(8)
            checkModelInput(staged.inputStream().use { it.read(header) } == 8 && header.decodeToString() == "LITERTLM") {
                "This file is not a LiteRT-LM model."
            }
            currentCoroutineContext().ensureActive()
            val file = VisionModelFiles.model(base, "$digest.litertlm")
            if (!file.exists()) {
                check(staged.renameTo(file))
            } else {
                check(file.isFile && file.length() == staged.length() && matches(file, file.name))
            }
            pending = file
            probeAndActivate(file, role, progress)
            pending = null
            if (previous != null && previous.filename != file.name) retire(previous.filename, delete = true)
        } finally {
            staged.delete()
            pending?.let { retire(it.name, delete = it.name != previous?.filename) }
        }
    }

    suspend fun recheck(role: VisionCapability, progress: (String) -> Unit) = withContext(Dispatchers.IO) {
        setup.withLock {
            checkDevice()
            val model = requireNotNull(selection.installed)
            val file = VisionModelFiles.model(base, model.filename)
            checkModelInput(file.isFile && file.length() == model.bytes && matches(file, model.filename)) {
                "The installed file has changed. Import it again."
            }
            try {
                probeAndActivate(file, role, progress)
            } catch (failure: Throwable) {
                retire(file.name, delete = false)
                throw failure
            }
        }
    }

    private fun checkDevice() {
        checkModelInput(Process.is64Bit() && Build.SUPPORTED_64_BIT_ABIS.firstOrNull() in setOf("arm64-v8a", "x86_64")) {
            "This device cannot run the vision reader."
        }
    }

    private suspend fun probeAndActivate(file: File, role: VisionCapability, progress: (String) -> Unit) {
        checkModelInput(root.usableSpace > file.length() + 64 * CouponModelInput.MIB) {
            "Free up storage for the vision model cache."
        }
        progress("Checking sample images on this device…")
        VisionCapabilityCheck(runtime, file.name).verify(role)
        currentCoroutineContext().ensureActive()
        publish(CouponVisionModel(file.name, file.length(), role, selected = true))
        verified = file.name to file.lastModified()
    }

    suspend fun useDefault(remove: Boolean) = withContext(Dispatchers.IO) {
        setup.withLock {
            val previous = selection.installed
            publish(previous?.copy(selected = false))
            if (previous != null) {
                val released = retire(previous.filename, delete = remove)
                if (remove) {
                    checkModelInput(released) { "Switched to the default reader. Try removing the model again." }
                    publish(null)
                }
            }
        }
    }

    private suspend fun retire(name: String, delete: Boolean): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        // A timeout leaves the private files alone. The native engine can still be using them.
        runCatching {
            if (!runtime.releaseLiteRt(name)) return@runCatching false
            if (!delete) return@runCatching true
            val cache = VisionModelFiles.cache(base, name)
            cache.listFiles()?.forEach { if (it.canonicalFile == it && it.isFile) it.delete() }
            if (cache.exists() && !cache.delete()) return@runCatching false
            val model = VisionModelFiles.model(base, name)
            !model.exists() || model.delete()
        }.getOrDefault(false)
    }
}
