package com.example.coupontracker.model

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal object CouponModelInput {
    const val MIB = 1024L * 1024
    const val MAX_BYTES = 4096 * MIB

    suspend fun document(context: Context, uri: Uri, read: suspend (InputStream, Long, String) -> Unit) {
        checkModelInput(uri.scheme == "content") { "Choose a document from Files." }
        val resolver = context.contentResolver
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val (name, bytes) = resolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val size = cursor.getColumnIndex(OpenableColumns.SIZE)
            cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) to
                if (size < 0 || cursor.isNull(size)) -1L else cursor.getLong(size)
        } ?: throw IOException("Cannot open document")
        resolver.openInputStream(uri)?.use { read(it, bytes, name) }
            ?: throw IOException("Cannot read document")
    }

    suspend fun copy(input: InputStream, target: File, size: Long, progress: (String) -> Unit, reserveCache: Boolean = false): String {
        val root = requireNotNull(target.parentFile)
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        var total = 0L
        var reportAt = 0L
        target.outputStream().use { output ->
            while (true) {
                currentCoroutineContext().ensureActive()
                if (total >= reportAt) {
                    val reserve = if (reserveCache) maxOf(total, size) else 0L
                    checkModelInput(root.usableSpace > (size - total).coerceAtLeast(0) + reserve + 64 * MIB) {
                        "Free up storage before installing this model."
                    }
                    progress("Copied " + total / MIB + " MiB")
                    reportAt = total + 4 * MIB
                }
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                checkModelInput(total <= MAX_BYTES && (size < 0 || total <= size)) { "Model exceeds the expected size." }
                output.write(buffer, 0, count)
                hash.update(buffer, 0, count)
            }
            output.fd.sync()
        }
        checkModelInput(total > 0 && (size < 0 || total == size)) { "Incomplete model. Retry the download." }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }
}
