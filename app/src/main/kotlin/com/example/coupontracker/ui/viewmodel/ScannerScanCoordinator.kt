package com.example.coupontracker.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.coupontracker.domain.usecase.ExtractCouponUseCase
import com.example.coupontracker.domain.usecase.SingleScanExtractionRequest
import com.example.coupontracker.domain.usecase.SingleScanRouteEvent
import com.example.coupontracker.ml.TwoStageDetector
import com.example.coupontracker.util.AnalyticsTracker
import com.example.coupontracker.util.BitmapManager
import com.example.coupontracker.util.ExtractionConfig
import com.example.coupontracker.util.ImageMetadataExtractor
import com.example.coupontracker.util.MultiEngineOCR
import com.example.coupontracker.util.UriPersistenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.Locale

internal class ScannerScanCoordinator(
    private val context: Context,
    private val bitmapManager: BitmapManager,
    private val analyticsTracker: AnalyticsTracker,
    private val uriPersistenceManager: UriPersistenceManager,
    private val extractCouponUseCase: ExtractCouponUseCase,
    private val multiEngineOCR: MultiEngineOCR,
    private val detectorProvider: () -> TwoStageDetector?,
    private val detectorInitErrorMessageProvider: () -> String?,
    private val postExtractionOrchestrator: ScannerPostExtractionOrchestrator,
    private val setUiState: (ScannerUiState) -> Unit
) {
    suspend fun scanImage(imageUri: Uri, persistImmediately: Boolean) {
        var bitmap: Bitmap? = null
        var bitmapHandedToUi = false
        try {
            setUiState(ScannerUiState.Scanning())

            val strategy = ExtractionConfig.getStrategy()
            Log.d(TAG, "Starting scan with strategy: ${strategy.name} for: $imageUri")

            analyticsTracker.trackEvent(
                AnalyticsTracker.EVENT_CAPTURE_STARTED,
                mapOf(
                    "strategy" to strategy.name.lowercase(Locale.getDefault()),
                    "persist_mode" to if (persistImmediately) "immediate" else "review"
                )
            )

            bitmap = loadBitmapFromUri(imageUri) ?: run {
                setUiState(ScannerUiState.Error("Could not load image"))
                return
            }

            bitmapHandedToUi = routeDetectedCouponCrops(
                imageUri = imageUri,
                bitmap = bitmap,
                persistImmediately = persistImmediately
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error in enhanced scanning", e)
            setUiState(ScannerUiState.Error("Error processing image: ${e.message}"))

            analyticsTracker.trackEvent(
                AnalyticsTracker.EVENT_CAPTURE_FAILED,
                mapOf("reason" to (e.message ?: "unknown_error"))
            )
        } finally {
            bitmap?.takeUnless { bitmapHandedToUi }?.let { bm ->
                bitmapManager.releaseBitmap(bm)
                Log.d(TAG, "Released original bitmap for: $imageUri")
            }
        }
    }

    private suspend fun routeDetectedCouponCrops(
        imageUri: Uri,
        bitmap: Bitmap,
        persistImmediately: Boolean
    ): Boolean {
        val detector = detectorProvider()
        if (detector == null) {
            Log.w(
                TAG,
                "Single scan crop-first routing unavailable: " +
                    (detectorInitErrorMessageProvider() ?: "detector not initialized")
            )
        }
        val captureTimestamp = ImageMetadataExtractor.extractCaptureTimestamp(context, imageUri)
        val persistedUri = uriPersistenceManager.persistUri(imageUri)
        val finalImageUri = (persistedUri ?: imageUri).toString()
        val routeStartTime = System.currentTimeMillis()

        val outcome = extractCouponUseCase.routeSingleScan(
            SingleScanExtractionRequest(
                bitmap = bitmap,
                imageUri = finalImageUri,
                captureTimestamp = captureTimestamp,
                detectorAvailable = detector != null,
                detectCouponCrops = { image ->
                    withContext(Dispatchers.IO) {
                        detector?.detectMultiCoupons(image).orEmpty()
                    }.also { couponInstances ->
                        Log.d(TAG, "Single scan crop-first detection found ${couponInstances.size} coupon(s)")
                    }
                },
                processFullImageOcr = { image ->
                    multiEngineOCR.processImage(image)
                }
            )
        )

        logRouteEvents(outcome.events)

        return postExtractionOrchestrator.handleOutcome(
            outcome = outcome,
            originalBitmap = bitmap,
            imageUri = imageUri,
            persistImmediately = persistImmediately,
            captureTimestamp = captureTimestamp,
            routeStartTime = routeStartTime
        )
    }

    private suspend fun logRouteEvents(events: List<SingleScanRouteEvent>) {
        val strategy = ExtractionConfig.getStrategy()
        events.forEach { event ->
            val normalizedExecuted = event.executedStrategy.lowercase(Locale.getDefault())
            val baseMessage = "Strategy[$STRATEGY_SURFACE_SINGLE]: requested=${strategy.name}, executed=$normalizedExecuted"
            val fullMessage = if (!event.reason.isNullOrBlank()) {
                "$baseMessage, reason=${event.reason}"
            } else {
                baseMessage
            }

            Log.i(TAG, fullMessage)
            analyticsTracker.trackStrategyExecution(
                STRATEGY_SURFACE_SINGLE,
                strategy,
                normalizedExecuted,
                event.reason
            )

            if (!strategy.name.equals(normalizedExecuted, ignoreCase = true) && !event.reason.isNullOrBlank()) {
                analyticsTracker.trackStrategyFallback(
                    STRATEGY_SURFACE_SINGLE,
                    strategy,
                    normalizedExecuted,
                    event.reason
                )
            }
        }
    }

    private suspend fun loadBitmapFromUri(uri: Uri): Bitmap? {
        return withContext(Dispatchers.IO) {
            try {
                val inputStream: InputStream? = context.contentResolver.openInputStream(uri)
                val bitmap = BitmapFactory.decodeStream(inputStream)

                bitmap?.let { bitmapManager.trackBitmap(it) }

                val memStats = bitmapManager.getMemoryStats()
                Log.d(
                    TAG,
                    "Bitmap loaded: ${bitmap?.width}x${bitmap?.height}, " +
                        "Active bitmaps: ${memStats.activeBitmapCount}, " +
                        "Memory usage: ${String.format("%.2f", memStats.totalBytesMB)} MB " +
                        "(${String.format("%.1f", memStats.pixelBudgetUsage * 100)}% of budget)"
                )

                bitmap
            } catch (e: Exception) {
                Log.e(TAG, "Error loading bitmap from URI", e)
                null
            }
        }
    }

    private companion object {
        private const val TAG = "ScannerScanCoordinator"
        private const val STRATEGY_SURFACE_SINGLE = "single_capture"
    }
}
