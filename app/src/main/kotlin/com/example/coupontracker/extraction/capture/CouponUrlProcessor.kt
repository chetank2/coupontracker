package com.example.coupontracker.extraction.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.util.ExtractionLogBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class CouponUrlProcessor(
    private val context: Context
) {
    suspend fun process(
        urlString: String,
        processBitmap: suspend (Bitmap) -> Coupon,
        processPdfUri: suspend (Uri) -> Coupon
    ): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing coupon from URL: $urlString")
                ExtractionLogBuffer.appendInfo(TAG, "Processing coupon from URL: $urlString")

                val url = URL(urlString)
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.connect()

                val contentType = connection.contentType ?: ""

                when {
                    contentType.startsWith("image/") -> {
                        val inputStream = connection.inputStream
                        val bitmap = BitmapFactory.decodeStream(inputStream)
                        inputStream.close()
                        connection.disconnect()

                        processBitmap(bitmap)
                    }
                    contentType.startsWith("application/pdf") -> {
                        val inputStream = connection.inputStream
                        val tempFile = createTempFile(TEMP_FILE_SUFFIX_PDF)

                        FileOutputStream(tempFile).use { output ->
                            inputStream.copyTo(output)
                        }

                        inputStream.close()
                        connection.disconnect()

                        val pdfUri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            tempFile
                        )

                        processPdfUri(pdfUri)
                    }
                    else -> {
                        val code = extractCouponCodeFromUrl(urlString)
                        if (code != null) {
                            Coupon(
                                storeName = extractDomainFromUrl(urlString),
                                description = "Coupon from URL",
                                redeemCode = code,
                                imageUri = null,
                                status = Coupon.Status.ACTIVE
                            )
                        } else {
                            throw IOException("Unsupported content type: $contentType")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from URL", e)
                throw e
            }
        }
    }

    private fun createTempFile(suffix: String): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File.createTempFile(TEMP_FILE_PREFIX + timeStamp, suffix, context.cacheDir)
    }

    private fun extractCouponCodeFromUrl(url: String): String? {
        val patterns = listOf(
            Regex("[?&]code=([^&]+)"),
            Regex("[?&]coupon=([^&]+)"),
            Regex("[?&]voucher=([^&]+)"),
            Regex("[?&]promo=([^&]+)"),
            Regex("/coupon/([^/]+)"),
            Regex("/voucher/([^/]+)")
        )

        for (pattern in patterns) {
            val matchResult = pattern.find(url)
            if (matchResult != null && matchResult.groupValues.size > 1) {
                return matchResult.groupValues[1]
            }
        }

        return null
    }

    private fun extractDomainFromUrl(url: String): String {
        return try {
            val uri = java.net.URI(url)
            val domain = uri.host ?: return Coupon.Defaults.UNKNOWN_STORE

            if (domain.startsWith("www.")) {
                domain.substring(4)
            } else {
                domain
            }
        } catch (e: Exception) {
            Coupon.Defaults.UNKNOWN_STORE
        }
    }

    private companion object {
        private const val TAG = "CouponUrlProcessor"
        private const val TEMP_FILE_PREFIX = "coupon_"
        private const val TEMP_FILE_SUFFIX_PDF = ".pdf"
    }
}
