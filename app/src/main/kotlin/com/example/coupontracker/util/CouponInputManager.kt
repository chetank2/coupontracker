package com.example.coupontracker.util

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.extraction.capture.CouponBarcodeProcessor
import com.example.coupontracker.extraction.capture.CouponBitmapPreflightProcessor
import com.example.coupontracker.extraction.capture.CouponBitmapPreflightResult
import com.example.coupontracker.extraction.capture.CouponIntentInputReader
import com.example.coupontracker.extraction.capture.CouponUriInputProcessor
import com.example.coupontracker.extraction.capture.CouponUrlProcessor
import com.example.coupontracker.extraction.capture.OcrFirstCouponExtractor
import com.example.coupontracker.extraction.MultiCouponExtractionService
import com.example.coupontracker.extraction.MultiCouponExtractionService.CouponWithConfidence
import com.example.coupontracker.domain.usecase.PreSaveVisualOwnershipUseCase
import com.example.coupontracker.ml.ScreenshotClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.coroutines.resumeWithException

internal const val EXPIRY_FALLBACK_TOLERANCE_MS = 5_000L

internal fun normalizeExpiryDate(extractedExpiry: Date?, captureTimestamp: Date?): Date? {
    if (extractedExpiry == null) {
        return null
    }

    captureTimestamp?.let { timestamp ->
        if (areWithinTolerance(extractedExpiry, timestamp)) {
            return null
        }
    }

    if (captureTimestamp == null) {
        val now = Date()
        if (areWithinTolerance(extractedExpiry, now)) {
            return null
        }
    }

    return extractedExpiry
}

private fun areWithinTolerance(first: Date, second: Date): Boolean {
    return abs(first.time - second.time) <= EXPIRY_FALLBACK_TOLERANCE_MS
}

private fun formatCurrency(amount: Double): String {
    val rounded = if (amount % 1.0 == 0.0) {
        amount.toLong().toString()
    } else {
        String.format(Locale.US, "%.2f", amount)
    }
    return "₹$rounded"
}

private fun buildDescriptionFromInfo(info: CouponInfo): String {
    val segments = linkedSetOf<String>()

    if (info.description.isNotBlank()) {
        segments += info.description.trim()
    }

    info.cashbackDetail?.takeIf { it.isNotBlank() }?.let { detail ->
        val formatted = DescriptionUtils.formatCashbackDetail(detail) ?: detail.trim()
        segments += formatted
    }

    info.minimumPurchase?.takeIf { it > 0 }?.let {
        segments += "Minimum purchase: ${formatCurrency(it)}"
    }

    info.maximumDiscount?.takeIf { it > 0 }?.let {
        segments += "Maximum discount: ${formatCurrency(it)}"
    }

    info.category?.takeIf { it.isNotBlank() }?.let {
        segments += "Category: ${it.trim()}"
    }

    info.paymentMethod?.takeIf { it.isNotBlank() }?.let {
        segments += "Payment method: ${it.trim()}"
    }

    info.platformType?.takeIf { it.isNotBlank() }?.let {
        segments += "Platform: ${it.trim()}"
    }

    info.usageLimit?.takeIf { it > 0 }?.let {
        segments += "Usage limit: $it"
    }

    info.rating?.takeIf { it.isNotBlank() }?.let {
        segments += "Rating: ${it.trim()}"
    }

    info.status?.takeIf { it.isNotBlank() && !it.equals(com.example.coupontracker.data.model.Coupon.Status.ACTIVE, ignoreCase = true) }?.let {
        segments += "Status: ${it.trim()}"
    }

    if (segments.isEmpty()) {
        return "No description"
    }

    return segments.joinToString(separator = "\n")
}

internal fun createMultiCouponImportReviewCoupon(
    reason: String,
    rawOcrText: String,
    captureTimestamp: Date?
): Coupon {
    return Coupon(
        storeName = Coupon.Defaults.UNKNOWN_STORE,
        description = "Multiple coupons could not be isolated",
        redeemCode = null,
        imageUri = null,
        status = Coupon.Status.ACTIVE,
        needsAttention = true,
        storeNameSource = "multi_coupon_import_review",
        storeNameEvidence = emptyList(),
        extractionQualityScore = 0,
        extractionConfidenceBreakdown = mapOf("layout" to 0f),
        extractionStage = "MULTI_COUPON_IMPORT_REVIEW",
        extractionRunPath = "coupon_input_manager -> multi_coupon_review",
        extractionTimestamp = captureTimestamp,
        cleanupStatus = Coupon.CleanupStatus.FAILED,
        cleanupError = "Multi-coupon image needs crop selection before full-image OCR. reason=$reason",
        rawOcrText = rawOcrText.takeIf { it.isNotBlank() },
        extractionSource = "MULTI_COUPON_IMPORT_REVIEW",
        codeState = Coupon.CodeState.UNKNOWN,
        expiryState = Coupon.ExpiryState.UNKNOWN,
        layoutState = Coupon.LayoutState.LOW_CONFIDENCE,
        debugVisionEvidence = "multi_coupon_import_review; reason=$reason"
    )
}

/**
 * Manager class for handling various coupon input methods
 */
class CouponInputManager(
    private val context: Context,
    private val imageProcessor: ImageProcessor,
    private val multiCouponExtractionService: MultiCouponExtractionService?,
    private val ocrFirstCouponExtractor: OcrFirstCouponExtractor,
    private val preSaveVisualOwnershipUseCase: PreSaveVisualOwnershipUseCase
) {

    companion object {
        private const val TAG = "CouponInputManager"
        private const val SCREENSHOTS_FOLDER = "Screenshots"
        private const val MULTI_COUPON_THRESHOLD = 2 // Minimum coupons to trigger multi-extraction
        private const val MULTI_COUPON_PREVIEW_PACKAGE = "com.example.coupontracker.ui.activity.MultiCouponSelectionActivity"
        private const val MULTI_COUPON_SESSION_LIMIT = 10
    }
    private val contentResolver: ContentResolver = context.contentResolver
    private val uriInputProcessor by lazy {
        CouponUriInputProcessor(context) { bitmap, captureTimestamp ->
            processCouponFromBitmap(bitmap, captureTimestamp)
        }
    }
    private val urlProcessor by lazy { CouponUrlProcessor(context) }
    private val intentInputReader by lazy { CouponIntentInputReader() }

    data class PendingMultiCouponResult(
        val sessionId: String,
        val screenshotType: ScreenshotClassifier.ScreenshotType,
        val totalDetected: Int,
        val totalExtracted: Int,
        val totalFiltered: Int,
        val coupons: List<CouponWithConfidence>,
        val sourceImageUri: String?,
        val captureTimestamp: Date?
    )

    private val multiCouponSessions = LinkedHashMap<String, PendingMultiCouponResult>()
    private val sessionIdBySourceUri = ConcurrentHashMap<String, String>()
    
    private val bitmapPreflightProcessor by lazy {
        CouponBitmapPreflightProcessor(
            context = context,
            multiCouponExtractionService = multiCouponExtractionService,
            ocrFirstCouponExtractor = ocrFirstCouponExtractor,
            preSaveVisualOwnershipUseCase = preSaveVisualOwnershipUseCase
        )
    }
    private val barcodeProcessor by lazy { CouponBarcodeProcessor() }
    
    private var screenshotObserver: ContentObserver? = null

    /**
     * Process an image URI and extract coupon information
     * @param imageUri The URI of the image to process
     * @return The extracted coupon information
     */
    suspend fun processCouponFromImageUri(imageUri: Uri): Coupon {
        return uriInputProcessor.processImageUri(imageUri)
    }

    /**
     * Process an image URI, persist it to app storage, and extract coupon information
     * @param imageUri The URI of the image to process
     * @return The extracted coupon information with persisted image URI
     */
    suspend fun processCouponFromImageUriWithPersistence(imageUri: Uri): Coupon {
        return uriInputProcessor.processImageUriWithPersistence(imageUri)
    }

    /**
     * Process a bitmap and extract coupon information
     * @param bitmap The bitmap to process
     * @param captureTimestamp The timestamp when the image was captured (for relative date calculations)
     * @return The extracted coupon information
     */
    suspend fun processCouponFromBitmap(bitmap: Bitmap, captureTimestamp: Date? = null): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing coupon from bitmap")
                ExtractionLogBuffer.appendInfo(TAG, "Processing coupon from bitmap")

                when (
                    val preflight = bitmapPreflightProcessor.process(
                        bitmap = bitmap,
                        imageUri = null,
                        captureTimestamp = captureTimestamp
                    )
                ) {
                    CouponBitmapPreflightResult.Continue -> Unit
                    is CouponBitmapPreflightResult.CouponReady -> return@withContext preflight.coupon
                }

                barcodeProcessor.process(bitmap, ::processCouponFromUrl)?.let { barcodeCoupon ->
                    return@withContext barcodeCoupon
                }

                val extraction = ocrFirstCouponExtractor.extract(
                    bitmap = bitmap,
                    imageUri = null,
                    captureTimestamp = captureTimestamp
                )
                ExtractionLogBuffer.appendInfo(
                    TAG,
                    "OCR-first extractor returned coupon: store='${extraction.coupon.storeName}', confidence=${extraction.confidence}"
                )
                return@withContext extraction.coupon
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from bitmap", e)
                ExtractionLogBuffer.appendError(TAG, "Error processing coupon from bitmap", e)
                throw e
            }
        }
    }

    /**
     * Process a PDF file and extract coupon information from the first page
     * @param pdfUri The URI of the PDF file
     * @return The extracted coupon information
     */
    suspend fun processPdfUri(pdfUri: Uri): Coupon {
        return uriInputProcessor.processPdfUri(pdfUri)
    }

    /**
     * Process a URL and extract coupon information
     * @param urlString The URL to process
     * @return The extracted coupon information
     */
    suspend fun processCouponFromUrl(urlString: String): Coupon {
        return urlProcessor.process(
            urlString = urlString,
            processBitmap = { bitmap -> processCouponFromBitmap(bitmap, null) },
            processPdfUri = { uri -> processPdfUri(uri) }
        )
    }

    /**
     * Process text input (like a coupon code)
     * @param text The text to process
     * @return The extracted coupon information
     */
    suspend fun processCouponFromText(text: String): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing coupon from text: $text")

                // Check if it's a URL
                if (text.startsWith("http://") || text.startsWith("https://")) {
                    return@withContext processCouponFromUrl(text)
                }

                // Otherwise, treat as a coupon code
                return@withContext Coupon(
                    storeName = com.example.coupontracker.data.model.Coupon.Defaults.UNKNOWN_STORE,
                    description = "Manual entry",
                    redeemCode = text,
                    imageUri = null,
                    status = com.example.coupontracker.data.model.Coupon.Status.ACTIVE
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from text", e)
                throw e
            }
        }
    }

    /**
     * Process multiple images in batch mode
     * @param imageUris List of image URIs to process
     * @return List of extracted coupon information
     */
    suspend fun processCouponsInBatch(imageUris: List<Uri>): List<Coupon> {
        return uriInputProcessor.processBatch(imageUris, persist = false)
    }

    /**
     * Process multiple images in batch mode with URI persistence
     * @param imageUris List of image URIs to process
     * @return List of extracted coupon information with persisted image URIs
     */
    suspend fun processCouponsInBatchWithPersistence(imageUris: List<Uri>): List<Coupon> {
        return uriInputProcessor.processBatch(imageUris, persist = true)
    }

    /**
     * Start monitoring for new screenshots
     * @param onScreenshotTaken Callback when a screenshot is taken
     */
    fun startScreenshotMonitoring(onScreenshotTaken: (Uri) -> Unit) {
        // Stop any existing observer
        stopScreenshotMonitoring()

        val contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

        screenshotObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)

                uri?.let {
                    // Check if this is a screenshot
                    val projection = arrayOf(
                        MediaStore.Images.Media.DISPLAY_NAME,
                        MediaStore.Images.Media.RELATIVE_PATH
                    )

                    contentResolver.query(
                        it,
                        projection,
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val pathIndex = cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                            if (pathIndex >= 0) {
                                val path = cursor.getString(pathIndex)
                                if (path.contains(SCREENSHOTS_FOLDER, ignoreCase = true)) {
                                    // This is a screenshot
                                    onScreenshotTaken(it)
                                }
                            }
                        }
                    }
                }
            }
        }

        contentResolver.registerContentObserver(
            contentUri,
            true,
            screenshotObserver!!
        )

        Log.d(TAG, "Started screenshot monitoring")
    }

    /**
     * Stop monitoring for screenshots
     */
    fun stopScreenshotMonitoring() {
        screenshotObserver?.let {
            contentResolver.unregisterContentObserver(it)
            screenshotObserver = null
            Log.d(TAG, "Stopped screenshot monitoring")
        }
    }

    /**
     * Handle an intent that might contain a coupon
     * @param intent The intent to handle
     * @return The URI of the coupon image/PDF, or null if not found
     */
    fun handleIntent(intent: Intent): Uri? {
        return intentInputReader.handleIntent(intent)
    }

    /**
     * Get the text from an intent
     * @param intent The intent to extract text from
     * @return The text or null if not found
     */
    fun getTextFromIntent(intent: Intent): String? {
        return intentInputReader.getTextFromIntent(intent)
    }

    /**
     * Get multiple image URIs from an intent
     * @param intent The intent to extract URIs from
     * @return List of URIs or empty list if not found
     */
    fun getMultipleImagesFromIntent(intent: Intent): List<Uri> {
        return intentInputReader.getMultipleImagesFromIntent(intent)
    }

    /**
     * Convert a stored [Coupon] into a [CouponInfo] snapshot for form prefilling.
     */
    fun toCouponInfo(coupon: Coupon): CouponInfo {
        val cashbackDetail = DescriptionUtils.extractCashbackLine(coupon.description)
        val discountType = when {
            cashbackDetail?.contains("%") == true -> "PERCENTAGE"
            cashbackDetail?.any { it.isDigit() } == true -> "AMOUNT"
            else -> null
        }

        return CouponInfo(
            storeName = coupon.storeName,
            description = coupon.description,
            expiryDate = coupon.expiryDate,
            cashbackDetail = cashbackDetail,
            redeemCode = coupon.redeemCode,
            category = coupon.category,
            rating = coupon.rating,
            status = coupon.status,
            discountType = discountType,
            minimumPurchase = coupon.minimumPurchase,
            maximumDiscount = coupon.maximumDiscount,
            paymentMethod = coupon.paymentMethod,
            platformType = coupon.platformType,
            usageLimit = coupon.usageLimit
        )
    }

    /**
     * Clean up resources
     */
    fun cleanup() {
        stopScreenshotMonitoring()
        barcodeProcessor.cleanup()
        imageProcessor.cleanup()
    }
}
