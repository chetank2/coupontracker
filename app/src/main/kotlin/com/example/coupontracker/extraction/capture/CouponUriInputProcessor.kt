package com.example.coupontracker.extraction.capture

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import android.webkit.MimeTypeMap
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.util.ExtractionLogBuffer
import com.example.coupontracker.util.ImageMetadataExtractor
import com.example.coupontracker.util.UriPersistenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Date
import java.util.Locale

internal class CouponUriInputProcessor(
    private val context: Context,
    private val processBitmap: suspend (Bitmap, Date?, Boolean) -> Coupon
) {
    private val contentResolver: ContentResolver = context.contentResolver
    private val uriPersistenceManager = UriPersistenceManager(context)

    suspend fun processImageUri(
        imageUri: Uri,
        allowModelAssistance: Boolean = true
    ): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing coupon from image URI: $imageUri")
                ExtractionLogBuffer.appendInfo(TAG, "Processing coupon from image URI: $imageUri")

                if (isPdfFile(imageUri)) {
                    return@withContext processPdfUri(imageUri, allowModelAssistance)
                }

                val captureTimestamp = ImageMetadataExtractor.extractCaptureTimestamp(context, imageUri)
                if (captureTimestamp != null) {
                    Log.d(TAG, "Extracted capture timestamp: $captureTimestamp")
                } else {
                    Log.w(TAG, "No capture timestamp found, using fallback")
                    ExtractionLogBuffer.appendWarning(TAG, "No capture timestamp found, using fallback")
                }

                processBitmap(loadBitmapFromUri(imageUri), captureTimestamp, allowModelAssistance)
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from image URI", e)
                ExtractionLogBuffer.appendError(TAG, "Error processing coupon from image URI", e)
                throw e
            }
        }
    }

    suspend fun processImageUriWithPersistence(
        imageUri: Uri,
        allowModelAssistance: Boolean = true
    ): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing and persisting coupon from image URI: $imageUri")
                ExtractionLogBuffer.appendInfo(TAG, "Persisting coupon from image URI: $imageUri")

                val persistedUri = uriPersistenceManager.persistUri(imageUri)
                if (persistedUri == null) {
                    Log.w(TAG, "Failed to persist URI, using original: $imageUri")
                    ExtractionLogBuffer.appendWarning(TAG, "Failed to persist URI, using original: $imageUri")
                } else {
                    ExtractionLogBuffer.appendInfo(TAG, "Persisted image URI: $persistedUri")
                }

                processImageUri(imageUri, allowModelAssistance).copy(
                    imageUri = (persistedUri ?: imageUri).toString()
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from image URI with persistence", e)
                ExtractionLogBuffer.appendError(TAG, "Error processing coupon from image URI with persistence", e)
                throw e
            }
        }
    }

    suspend fun processPdfUri(
        pdfUri: Uri,
        allowModelAssistance: Boolean = true
    ): Coupon {
        return withContext(Dispatchers.IO) {
            val bitmap = renderFirstPdfPage(pdfUri)
            try {
                processBitmap(bitmap, null, allowModelAssistance)
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    fun renderFirstPdfPage(pdfUri: Uri): Bitmap {
            var descriptor: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            return try {
                Log.d(TAG, "Processing coupon from PDF: $pdfUri")

                descriptor = contentResolver.openFileDescriptor(pdfUri, "r")
                    ?: throw IOException("Cannot open PDF file")
                renderer = PdfRenderer(descriptor)

                if (renderer.pageCount <= 0) {
                    throw IOException("PDF has no pages")
                }

                val page = renderer.openPage(0)
                val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()

                bitmap
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from PDF", e)
                throw e
            } finally {
                renderer?.close()
                descriptor?.close()
            }
    }

    suspend fun processBatch(imageUris: List<Uri>, persist: Boolean): List<Coupon> {
        return withContext(Dispatchers.IO) {
            val results = mutableListOf<Coupon>()
            for (uri in imageUris) {
                try {
                    val coupon = if (persist) {
                        processImageUriWithPersistence(uri)
                    } else {
                        processImageUri(uri)
                    }
                    results.add(coupon)
                } catch (e: Exception) {
                    val label = if (persist) "image in batch with persistence" else "image in batch"
                    Log.e(TAG, "Error processing $label: $uri", e)
                }
            }
            results
        }
    }

    private fun loadBitmapFromUri(uri: Uri): Bitmap {
        val bitmap = contentResolver.openInputStream(uri)?.use { inputStream ->
            BitmapFactory.decodeStream(inputStream)
        } ?: throw IOException("Could not open input stream for URI: $uri")

        if (bitmap == null) {
            throw IOException("Could not decode bitmap from URI: $uri")
        }

        return bitmap
    }

    private fun isPdfFile(uri: Uri): Boolean {
        return getMimeType(uri) == "application/pdf"
    }

    private fun getMimeType(uri: Uri): String? {
        return if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            contentResolver.getType(uri)
        } else {
            val fileExtension = MimeTypeMap.getFileExtensionFromUrl(uri.toString())
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileExtension.lowercase(Locale.ROOT))
        }
    }

    private companion object {
        private const val TAG = "CouponUriInputProcessor"
    }
}
