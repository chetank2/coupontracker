package com.example.coupontracker.extraction.capture

import android.graphics.Bitmap
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.util.ExtractionLogBuffer
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

internal class CouponBarcodeProcessor {
    private val barcodeOptions = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(
            Barcode.FORMAT_QR_CODE,
            Barcode.FORMAT_AZTEC,
            Barcode.FORMAT_DATA_MATRIX,
            Barcode.FORMAT_PDF417
        )
        .build()

    @Volatile
    private var barcodeScanner: BarcodeScanner? = null

    suspend fun process(
        bitmap: Bitmap,
        processUrl: suspend (String) -> Coupon
    ): Coupon? {
        val barcode = scan(bitmap) ?: return null
        Log.d(TAG, "Barcode detected: ${barcode.rawValue}")
        ExtractionLogBuffer.appendInfo(TAG, "Barcode detected: ${barcode.rawValue}")

        if (barcode.valueType == Barcode.TYPE_URL) {
            val url = barcode.url?.url
            if (url != null) {
                try {
                    return processUrl(url)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to process URL from barcode, continuing with image processing", e)
                    ExtractionLogBuffer.appendError(TAG, "Failed to process URL from barcode", e)
                }
            }
        }

        if (barcode.valueType == Barcode.TYPE_TEXT) {
            val code = barcode.rawValue
            if (!code.isNullOrBlank()) {
                return Coupon(
                    storeName = Coupon.Defaults.UNKNOWN_STORE,
                    description = "Scanned from QR code",
                    redeemCode = code,
                    imageUri = null,
                    status = Coupon.Status.ACTIVE
                )
            }
        }

        return null
    }

    fun cleanup() {
        synchronized(this) {
            barcodeScanner?.close()
            barcodeScanner = null
        }
    }

    @Synchronized
    private fun obtainBarcodeScanner(): BarcodeScanner {
        val existing = barcodeScanner
        if (existing != null) return existing
        val fresh = BarcodeScanning.getClient(barcodeOptions)
        barcodeScanner = fresh
        return fresh
    }

    private suspend fun scan(bitmap: Bitmap): Barcode? {
        return suspendCancellableCoroutine { continuation ->
            try {
                val image = InputImage.fromBitmap(bitmap, 0)
                val scanner = obtainBarcodeScanner()

                scanner.process(image)
                    .addOnSuccessListener { barcodes ->
                        continuation.resume(barcodes.firstOrNull())
                    }
                    .addOnFailureListener { e ->
                        Log.e(TAG, "Barcode scanning failed", e)
                        if (
                            e is com.google.mlkit.common.MlKitException &&
                            e.message?.contains("detector is already closed", ignoreCase = true) == true
                        ) {
                            cleanup()
                        }
                        continuation.resume(null)
                    }

                continuation.invokeOnCancellation {
                    // Scanner is reused across calls and cleaned up by owner lifecycle.
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error scanning for barcodes", e)
                continuation.resume(null)
            }
        }
    }

    private companion object {
        private const val TAG = "CouponBarcodeProcessor"
    }
}
