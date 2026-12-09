package com.example.coupontracker.llm.gemma

import android.content.Context
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream

/** Creates a request-scoped, read-only image artifact for the remote Gemma process. */
internal class GemmaVisionArtifactStore(context: Context) {
    private val directory = File(context.cacheDir, DIRECTORY_NAME)

    fun create(bitmap: Bitmap, maxImageEdge: Int, requestId: Long): Artifact {
        require(maxImageEdge > 0) { "maxImageEdge must be positive" }
        check(directory.exists() || directory.mkdirs()) {
            "Could not create Gemma request artifact directory"
        }
        val scaled = bitmap.scaledToMaxEdge(maxImageEdge)
        val file = File(directory, "request-$requestId.png")
        try {
            FileOutputStream(file).use { output ->
                check(scaled.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "Could not encode Gemma request image"
                }
                output.fd.sync()
            }
            return Artifact(
                descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY),
                file = file
            )
        } catch (error: Throwable) {
            file.delete()
            throw error
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    internal data class Artifact(
        val descriptor: ParcelFileDescriptor,
        val file: File
    ) {
        fun closeDescriptor() = runCatching { descriptor.close() }.getOrNull()
        fun delete() = file.delete()
    }

    companion object {
        private const val DIRECTORY_NAME = "gemma-vision-requests"

        internal fun targetSize(width: Int, height: Int, maxImageEdge: Int): Pair<Int, Int> {
            require(width > 0 && height > 0 && maxImageEdge > 0)
            val longest = maxOf(width, height)
            if (longest <= maxImageEdge) return width to height
            val scale = maxImageEdge.toFloat() / longest.toFloat()
            return (width * scale).toInt().coerceAtLeast(1) to
                (height * scale).toInt().coerceAtLeast(1)
        }

        private fun Bitmap.scaledToMaxEdge(maxImageEdge: Int): Bitmap {
            val (targetWidth, targetHeight) = targetSize(width, height, maxImageEdge)
            if (targetWidth == width && targetHeight == height) return this
            return Bitmap.createScaledBitmap(this, targetWidth, targetHeight, true)
        }
    }
}
