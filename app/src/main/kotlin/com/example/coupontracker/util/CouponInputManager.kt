package com.example.coupontracker.util

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.extraction.TextBlock
import com.example.coupontracker.extraction.capture.CaptureOwnershipGate
import com.example.coupontracker.extraction.capture.CaptureOwnershipGateDecision
import com.example.coupontracker.extraction.capture.OcrFirstCouponExtractor
import com.example.coupontracker.extraction.MultiCouponExtractionService
import com.example.coupontracker.extraction.MultiCouponExtractionService.CouponWithConfidence
import com.example.coupontracker.extraction.MultiCouponExtractionService.MultiCouponResult
import com.example.coupontracker.ml.ScreenshotClassifier
import com.example.coupontracker.ocr.MlKitOcrEngine
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.coroutines.resume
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
    private val ocrFirstCouponExtractor: OcrFirstCouponExtractor
) {

    companion object {
        private const val TAG = "CouponInputManager"
        private const val TEMP_FILE_PREFIX = "coupon_"
        private const val TEMP_FILE_SUFFIX_IMAGE = ".jpg"
        private const val TEMP_FILE_SUFFIX_PDF = ".pdf"
        private const val SCREENSHOTS_FOLDER = "Screenshots"
        private const val MULTI_COUPON_THRESHOLD = 2 // Minimum coupons to trigger multi-extraction
        private const val MULTI_COUPON_PREVIEW_PACKAGE = "com.example.coupontracker.ui.activity.MultiCouponSelectionActivity"
        private const val MULTI_COUPON_SESSION_LIMIT = 10
    }
    private val contentResolver: ContentResolver = context.contentResolver
    private val uriPersistenceManager = UriPersistenceManager(context)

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
    
    // Screenshot classifier for multi-coupon detection
    private val screenshotClassifier by lazy {
        ScreenshotClassifier()
    }

    
    // Quick OCR engine for screenshot classification
    private val quickOcrEngine by lazy {
        MlKitOcrEngine(context)
    }

    private val captureOwnershipGate by lazy {
        CaptureOwnershipGate()
    }

    private fun handleMultiCouponResult(
        multiResult: MultiCouponResult,
        captureTimestamp: Date?,
        sourceImageUri: String?
    ): Coupon? {
        if (multiResult.coupons.isEmpty()) {
            Log.w(TAG, "Multi-coupon result contained no coupons")
            return null
        }

        val bestCoupon = multiResult.coupons.maxByOrNull { it.confidence } ?: return null

        val coupon = bestCoupon.coupon
        return coupon.copy(
            createdAt = captureTimestamp ?: coupon.createdAt,
            updatedAt = Date()
        )
    }
    
    private var screenshotObserver: ContentObserver? = null

    // Barcode scanner options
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

    @Synchronized
    private fun obtainBarcodeScanner(): BarcodeScanner {
        val existing = barcodeScanner
        if (existing != null) {
            return existing
        }
        val fresh = BarcodeScanning.getClient(barcodeOptions)
        barcodeScanner = fresh
        return fresh
    }

    /**
     * Process an image URI and extract coupon information
     * @param imageUri The URI of the image to process
     * @return The extracted coupon information
     */
    suspend fun processCouponFromImageUri(imageUri: Uri): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing coupon from image URI: $imageUri")
                ExtractionLogBuffer.appendInfo(TAG, "Processing coupon from image URI: $imageUri")

                // Check if this is a PDF
                if (isPdfFile(imageUri)) {
                    return@withContext processPdfUri(imageUri)
                }

                // Extract capture timestamp before processing
                val captureTimestamp = ImageMetadataExtractor.extractCaptureTimestamp(context, imageUri)
                if (captureTimestamp != null) {
                    Log.d(TAG, "Extracted capture timestamp: $captureTimestamp")
                } else {
                    Log.w(TAG, "No capture timestamp found, using fallback")
                    ExtractionLogBuffer.appendWarning(TAG, "No capture timestamp found, using fallback")
                }
                
                // Process as a regular image with capture timestamp
                val bitmap = loadBitmapFromUri(imageUri)
                return@withContext processCouponFromBitmap(bitmap, captureTimestamp)
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from image URI", e)
                ExtractionLogBuffer.appendError(TAG, "Error processing coupon from image URI", e)
                throw e
            }
        }
    }

    /**
     * Process an image URI, persist it to app storage, and extract coupon information
     * @param imageUri The URI of the image to process
     * @return The extracted coupon information with persisted image URI
     */
    suspend fun processCouponFromImageUriWithPersistence(imageUri: Uri): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing and persisting coupon from image URI: $imageUri")
                ExtractionLogBuffer.appendInfo(TAG, "Persisting coupon from image URI: $imageUri")

                // First persist the URI to app storage
                val persistedUri = uriPersistenceManager.persistUri(imageUri)
                if (persistedUri == null) {
                    Log.w(TAG, "Failed to persist URI, using original: $imageUri")
                    ExtractionLogBuffer.appendWarning(TAG, "Failed to persist URI, using original: $imageUri")
                } else {
                    ExtractionLogBuffer.appendInfo(TAG, "Persisted image URI: $persistedUri")
                }

                // Process the coupon (use original URI for processing)
                val coupon = processCouponFromImageUri(imageUri)

                // Return coupon with persisted URI
                return@withContext coupon.copy(
                    imageUri = (persistedUri ?: imageUri).toString()
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from image URI with persistence", e)
                ExtractionLogBuffer.appendError(TAG, "Error processing coupon from image URI with persistence", e)
                throw e
            }
        }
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
                
                // Quick OCR scan for multi-coupon detection
            val quickOcrText = try {
                quickOcrEngine.recognize(bitmap)
            } catch (e: Exception) {
                Log.w(TAG, "Quick OCR failed for multi-coupon detection: ${e.message}")
                ExtractionLogBuffer.appendWarning(TAG, "Quick OCR failed for multi-coupon detection: ${e.message}")
                ""
            }

                val quickOcrBlocks = recognizeQuickOcrBlocks(bitmap)

                val classification = screenshotClassifier.classify(bitmap, quickOcrText)
                Log.d(TAG, "Screenshot classification: type=${classification.type}, confidence=${classification.confidence}")
                ExtractionLogBuffer.appendInfo(TAG, "Screenshot classification: type=${classification.type}, confidence=${classification.confidence}")

                routeMultiCouponBitmapIfNeeded(
                    bitmap = bitmap,
                    quickOcrText = quickOcrText,
                    classification = classification,
                    captureTimestamp = captureTimestamp
                )?.let { routedCoupon ->
                    return@withContext routedCoupon
                }

                when (val gateDecision = captureOwnershipGate.evaluate(quickOcrText, classification)) {
                    CaptureOwnershipGateDecision.Allow -> Unit
                    is CaptureOwnershipGateDecision.BlockFullImageExtraction -> {
                        tryOwnedForegroundExtraction(
                            bitmap = bitmap,
                            quickOcrText = quickOcrText,
                            quickOcrBlocks = quickOcrBlocks,
                            captureTimestamp = captureTimestamp
                        )?.let { ownedCoupon ->
                            return@withContext ownedCoupon
                        }
                        Log.d(TAG, "Blocking full-image OCR because capture ownership is not proven: ${gateDecision.reason}")
                        ExtractionLogBuffer.appendInfo(
                            TAG,
                            "Capture ownership gate blocked full-image OCR: ${gateDecision.reason}"
                        )
                        return@withContext createMultiCouponImportReviewCoupon(
                            reason = gateDecision.reason,
                            rawOcrText = quickOcrText,
                            captureTimestamp = captureTimestamp
                        )
                    }
                }

                // Try to scan for barcodes first
                val barcodeResult = scanForBarcodes(bitmap)
                if (barcodeResult != null) {
                    Log.d(TAG, "Barcode detected: ${barcodeResult.rawValue}")
                    ExtractionLogBuffer.appendInfo(TAG, "Barcode detected: ${barcodeResult.rawValue}")

                    // If it's a URL, try to process it
                    if (barcodeResult.valueType == Barcode.TYPE_URL) {
                        val url = barcodeResult.url?.url
                        if (url != null) {
                            try {
                                return@withContext processCouponFromUrl(url)
                            } catch (e: Exception) {
                                Log.e(TAG, "Failed to process URL from barcode, continuing with image processing", e)
                                ExtractionLogBuffer.appendError(TAG, "Failed to process URL from barcode", e)
                            }
                        }
                    }

                    // If it's a text value, it might be a coupon code
                    if (barcodeResult.valueType == Barcode.TYPE_TEXT) {
                        val code = barcodeResult.rawValue
                        if (!code.isNullOrBlank()) {
                            // Create a basic coupon with just the code
                            return@withContext Coupon(
                                storeName = com.example.coupontracker.data.model.Coupon.Defaults.UNKNOWN_STORE,
                                description = "Scanned from QR code",
                                redeemCode = code,
                                imageUri = null,
                                status = com.example.coupontracker.data.model.Coupon.Status.ACTIVE
                            )
                        }
                    }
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

    private suspend fun routeMultiCouponBitmapIfNeeded(
        bitmap: Bitmap,
        quickOcrText: String,
        classification: ScreenshotClassifier.ClassificationResult,
        captureTimestamp: Date?
    ): Coupon? {
        val singleCouponOverride = screenshotClassifier.isLikelySingleCoupon(quickOcrText)
        if (singleCouponOverride && classification.type == ScreenshotClassifier.ScreenshotType.MULTI_COUPON_APP) {
            Log.d(TAG, "Single-coupon override triggered despite MULTI_COUPON_APP classification")
            ExtractionLogBuffer.appendInfo(TAG, "Single-coupon override: forcing single pipeline")
        }

        if (classification.type != ScreenshotClassifier.ScreenshotType.MULTI_COUPON_APP || singleCouponOverride) {
            return null
        }

        val indicatorCount = (classification.indicators["couponIndicatorCount"] as? Int) ?: 0
        val uniqueIndicatorCount = (classification.indicators["couponIndicatorUniqueCount"] as? Int) ?: 0
        val hasMetadata = classification.indicators["hasScreenshotMetadata"] as? Boolean ?: false
        val appName = (classification.indicators["appName"] as? String)?.lowercase()
            ?.takeIf { it.isNotBlank() && it != "unknown" }
        val codeCount = (classification.indicators["codeCount"] as? Int) ?: 0
        val sectionMarkerCount = (classification.indicators["sectionMarkerCount"] as? Int) ?: 0
        val ctaTokenCount = (classification.indicators["ctaTokenCount"] as? Int) ?: 0
        val uniqueCodeCount = (classification.indicators["uniqueCodeCount"] as? Int) ?: 0

        val strongSingleSignals = codeCount <= 1 &&
            uniqueCodeCount <= 1 &&
            sectionMarkerCount <= 2 &&
            ctaTokenCount >= 1
        val shouldAttemptMulti = !strongSingleSignals &&
            uniqueIndicatorCount >= 4 &&
            indicatorCount >= 7 &&
            classification.confidence >= 0.9f &&
            (hasMetadata || appName != null)

        if (!shouldAttemptMulti) {
            Log.d(
                TAG,
                "Blocking full-image OCR for suspected multi-coupon input: uniqueIndicators=$uniqueIndicatorCount, " +
                    "totalIndicators=$indicatorCount, codes=$codeCount, ctaTokens=$ctaTokenCount, " +
                    "confidence=${classification.confidence}"
            )
            ExtractionLogBuffer.appendInfo(
                TAG,
                "Multi-coupon suspected; blocked full-image OCR (unique=$uniqueIndicatorCount, " +
                    "total=$indicatorCount, codes=$codeCount, ctas=$ctaTokenCount, confidence=${classification.confidence})"
            )
            return createMultiCouponImportReviewCoupon(
                reason = "multi_suspected_below_extraction_threshold",
                rawOcrText = quickOcrText,
                captureTimestamp = captureTimestamp
            )
        }

        Log.d(TAG, "🚨 Multi-coupon screenshot detected (indicator hits=$indicatorCount, unique=$uniqueIndicatorCount)")
        ExtractionLogBuffer.appendInfo(TAG, "Multi-coupon screenshot detected (indicator hits=$indicatorCount, unique=$uniqueIndicatorCount)")

        val multiResult = multiCouponExtractionService?.let { service ->
            runCatching {
                service.extractMultipleCoupons(
                    bitmap = bitmap,
                    imageUri = null,
                    captureTimestamp = captureTimestamp,
                    allowProgressiveFallback = false
                )
            }.getOrElse { error ->
                Log.e(TAG, "Multi-coupon extraction failed; blocking full-image OCR", error)
                ExtractionLogBuffer.appendError(TAG, "Multi-coupon extraction failed", error)
                null
            }
        }

        if (multiResult == null || multiResult.coupons.isEmpty()) {
            Log.w(TAG, "⚠️ Multi-coupon extraction returned no coupons; blocking full-image OCR")
            ExtractionLogBuffer.appendWarning(TAG, "Multi-coupon extraction returned no coupons")
            return createMultiCouponImportReviewCoupon(
                reason = if (multiResult == null) {
                    "multi_extraction_failed_or_unavailable"
                } else {
                    "multi_extraction_returned_no_coupons"
                },
                rawOcrText = quickOcrText,
                captureTimestamp = captureTimestamp
            )
        }

        val extractedCount = multiResult.coupons.size
        val detectedCount = multiResult.totalDetected
        Log.d(TAG, "✅ Multi-coupon extraction succeeded: extracted $extractedCount coupon(s), detected=$detectedCount")
        ExtractionLogBuffer.appendInfo(TAG, "Multi-coupon extraction succeeded: extracted $extractedCount coupon(s), detected=$detectedCount")

        return if (extractedCount >= 2 || detectedCount >= 2) {
            handleMultiCouponResult(
                multiResult = multiResult,
                captureTimestamp = captureTimestamp,
                sourceImageUri = null
            )
        } else {
            Log.d(TAG, "Multi-coupon pipeline produced a single coupon; reusing extracted result")
            ExtractionLogBuffer.appendInfo(TAG, "Multi-coupon pipeline produced a single coupon; reusing result")

            val singleResult = multiResult.coupons.first()
            CouponPostProcessor.refine(
                coupon = singleResult.coupon,
                context = CouponFixContext(
                    ocrText = quickOcrText.takeIf { it.isNotBlank() },
                    captureTimestamp = captureTimestamp
                )
            )
        }
    }

    private suspend fun recognizeQuickOcrBlocks(bitmap: Bitmap): List<TextBlock> {
        return runCatching {
            quickOcrEngine.recognizeWithBoxes(bitmap).map { span ->
                TextBlock(
                    text = span.text,
                    bounds = RectF(span.boundingBox),
                    confidence = span.confidence
                )
            }
        }.getOrElse { error ->
            Log.w(TAG, "Quick OCR boxes failed for ownership gate: ${error.message}")
            ExtractionLogBuffer.appendWarning(TAG, "Quick OCR boxes failed for ownership gate: ${error.message}")
            emptyList()
        }
    }

    private suspend fun tryOwnedForegroundExtraction(
        bitmap: Bitmap,
        quickOcrText: String,
        quickOcrBlocks: List<TextBlock>,
        captureTimestamp: Date?
    ): Coupon? {
        if (quickOcrText.isBlank() || quickOcrBlocks.isEmpty()) return null
        val extraction = runCatching {
            ocrFirstCouponExtractor.extractFromOcr(
                bitmap = bitmap,
                ocrText = quickOcrText,
                ocrBlocks = quickOcrBlocks,
                imageUri = null,
                captureTimestamp = captureTimestamp
            )
        }.getOrElse { error ->
            Log.w(TAG, "Owned foreground extraction failed before safe block: ${error.message}")
            ExtractionLogBuffer.appendWarning(TAG, "Owned foreground extraction failed before safe block: ${error.message}")
            return null
        }
        val runPath = extraction.coupon.extractionRunPath.orEmpty()
        if (!extraction.success || !runPath.startsWith("owned_ocr_")) {
            return null
        }
        Log.d(TAG, "Owned foreground extraction succeeded before full-image block: $runPath")
        ExtractionLogBuffer.appendInfo(TAG, "Owned foreground extraction succeeded before full-image block: $runPath")
        return extraction.coupon
    }

    /**
     * Process a PDF file and extract coupon information from the first page
     * @param pdfUri The URI of the PDF file
     * @return The extracted coupon information
     */
    suspend fun processPdfUri(pdfUri: Uri): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing coupon from PDF: $pdfUri")

                val parcelFileDescriptor = contentResolver.openFileDescriptor(pdfUri, "r")
                    ?: throw IOException("Cannot open PDF file")

                val pdfRenderer = PdfRenderer(parcelFileDescriptor)

                // Process the first page
                if (pdfRenderer.pageCount > 0) {
                    val page = pdfRenderer.openPage(0)

                    // Create bitmap of appropriate size
                    val bitmap = Bitmap.createBitmap(
                        page.width, page.height, Bitmap.Config.ARGB_8888
                    )

                    // Render the page to the bitmap
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    // Close the page
                    page.close()

                    // Process the bitmap
                    val coupon = processCouponFromBitmap(bitmap, null) // PDF doesn't have capture timestamp

                    // Close the renderer
                    pdfRenderer.close()
                    parcelFileDescriptor.close()

                    return@withContext coupon
                } else {
                    pdfRenderer.close()
                    parcelFileDescriptor.close()
                    throw IOException("PDF has no pages")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from PDF", e)
                throw e
            }
        }
    }

    /**
     * Process a URL and extract coupon information
     * @param urlString The URL to process
     * @return The extracted coupon information
     */
    suspend fun processCouponFromUrl(urlString: String): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing coupon from URL: $urlString")
                ExtractionLogBuffer.appendInfo(TAG, "Processing coupon from URL: $urlString")

                // Download the content from the URL
                val url = URL(urlString)
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.connect()

                val contentType = connection.contentType ?: ""

                when {
                    contentType.startsWith("image/") -> {
                        // Process as image
                        val inputStream = connection.inputStream
                        val bitmap = BitmapFactory.decodeStream(inputStream)
                        inputStream.close()
                        connection.disconnect()

                        return@withContext processCouponFromBitmap(bitmap, null) // URL-based image doesn't have capture timestamp
                    }
                    contentType.startsWith("application/pdf") -> {
                        // Download PDF to temporary file
                        val inputStream = connection.inputStream
                        val tempFile = createTempFile(TEMP_FILE_SUFFIX_PDF)

                        FileOutputStream(tempFile).use { output ->
                            inputStream.copyTo(output)
                        }

                        inputStream.close()
                        connection.disconnect()

                        // Process the PDF
                        val pdfUri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            tempFile
                        )

                        return@withContext processPdfUri(pdfUri)
                    }
                    else -> {
                        // Try to extract coupon code from URL
                        val code = extractCouponCodeFromUrl(urlString)
                        if (code != null) {
                        return@withContext Coupon(
                            storeName = extractDomainFromUrl(urlString),
                            description = "Coupon from URL",
                            redeemCode = code,
                            imageUri = null,
                            status = com.example.coupontracker.data.model.Coupon.Status.ACTIVE
                        )
                        }

                        throw IOException("Unsupported content type: $contentType")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing coupon from URL", e)
                throw e
            }
        }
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
        return withContext(Dispatchers.IO) {
            val results = mutableListOf<Coupon>()

            for (uri in imageUris) {
                try {
                    val coupon = processCouponFromImageUri(uri)
                    results.add(coupon)
                } catch (e: Exception) {
                    Log.e(TAG, "Error processing image in batch: $uri", e)
                    // Continue with next image
                }
            }

            return@withContext results
        }
    }

    /**
     * Process multiple images in batch mode with URI persistence
     * @param imageUris List of image URIs to process
     * @return List of extracted coupon information with persisted image URIs
     */
    suspend fun processCouponsInBatchWithPersistence(imageUris: List<Uri>): List<Coupon> {
        return withContext(Dispatchers.IO) {
            val results = mutableListOf<Coupon>()

            for (uri in imageUris) {
                try {
                    val coupon = processCouponFromImageUriWithPersistence(uri)
                    results.add(coupon)
                } catch (e: Exception) {
                    Log.e(TAG, "Error processing image in batch with persistence: $uri", e)
                    // Continue with next image
                }
            }

            return@withContext results
        }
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
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                when {
                    intent.type?.startsWith("image/") == true -> {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    intent.type == "application/pdf" -> {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    intent.type == "text/plain" -> {
                        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                        if (!text.isNullOrBlank()) {
                            // If it's a URL, try to download it
                            if (text.startsWith("http://") || text.startsWith("https://")) {
                                null // Process URL directly in the ViewModel
                            } else {
                                null // Process text directly in the ViewModel
                            }
                        } else {
                            null
                        }
                    }
                    else -> null
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                if (intent.type?.startsWith("image/") == true) {
                    val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                    uris?.firstOrNull()
                } else {
                    null
                }
            }
            else -> null
        }
    }

    /**
     * Get the text from an intent
     * @param intent The intent to extract text from
     * @return The text or null if not found
     */
    fun getTextFromIntent(intent: Intent): String? {
        return if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else {
            null
        }
    }

    /**
     * Get multiple image URIs from an intent
     * @param intent The intent to extract URIs from
     * @return List of URIs or empty list if not found
     */
    fun getMultipleImagesFromIntent(intent: Intent): List<Uri> {
        return if (intent.action == Intent.ACTION_SEND_MULTIPLE &&
                  intent.type?.startsWith("image/") == true) {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList()
        } else {
            emptyList()
        }
    }

    /**
     * Scan a bitmap for barcodes
     * @param bitmap The bitmap to scan
     * @return The first barcode found, or null if none
     */
    private suspend fun scanForBarcodes(bitmap: Bitmap): Barcode? {
        return suspendCancellableCoroutine { continuation ->
            try {
                val image = InputImage.fromBitmap(bitmap, 0)

                val scanner = obtainBarcodeScanner()

                scanner.process(image)
                    .addOnSuccessListener { barcodes ->
                        if (barcodes.isNotEmpty()) {
                            continuation.resume(barcodes[0])
                        } else {
                            continuation.resume(null)
                        }
                    }
                    .addOnFailureListener { e ->
                        Log.e(TAG, "Barcode scanning failed", e)
                        if (e is com.google.mlkit.common.MlKitException && e.message?.contains("detector is already closed", ignoreCase = true) == true) {
                            synchronized(this@CouponInputManager) {
                                barcodeScanner?.close()
                                barcodeScanner = null
                            }
                        }
                        continuation.resume(null)
                    }

                continuation.invokeOnCancellation {
                    // Clean up resources if needed
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error scanning for barcodes", e)
                continuation.resume(null)
            }
        }
    }

    /**
     * Load a bitmap from a URI
     * @param uri The URI to load
     * @return The loaded bitmap
     */
    private fun loadBitmapFromUri(uri: Uri): Bitmap {
        val bitmap = contentResolver.openInputStream(uri)?.use { inputStream ->
            BitmapFactory.decodeStream(inputStream)
        } ?: throw IOException("Could not open input stream for URI: $uri")

        if (bitmap == null) {
            throw IOException("Could not decode bitmap from URI: $uri")
        }

        return bitmap
    }

    /**
     * Check if a URI points to a PDF file
     * @param uri The URI to check
     * @return True if it's a PDF, false otherwise
     */
    private fun isPdfFile(uri: Uri): Boolean {
        val mimeType = getMimeType(uri)
        return mimeType == "application/pdf"
    }

    /**
     * Get the MIME type of a URI
     * @param uri The URI to check
     * @return The MIME type or null if unknown
     */
    private fun getMimeType(uri: Uri): String? {
        return if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            contentResolver.getType(uri)
        } else {
            val fileExtension = MimeTypeMap.getFileExtensionFromUrl(uri.toString())
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileExtension.lowercase(Locale.ROOT))
        }
    }

    /**
     * Create a temporary file
     * @param suffix The file suffix
     * @return The created file
     */
    private fun createTempFile(suffix: String): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val storageDir = context.cacheDir
        return File.createTempFile(
            TEMP_FILE_PREFIX + timeStamp,
            suffix,
            storageDir
        )
    }

    /**
     * Extract a coupon code from a URL
     * @param url The URL to extract from
     * @return The coupon code or null if not found
     */
    private fun extractCouponCodeFromUrl(url: String): String? {
        // Common URL patterns for coupon codes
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

    /**
     * Extract domain name from a URL
     * @param url The URL to extract from
     * @return The domain name
     */
    private fun extractDomainFromUrl(url: String): String {
        return try {
            val uri = java.net.URI(url)
            val domain = uri.host ?: return com.example.coupontracker.data.model.Coupon.Defaults.UNKNOWN_STORE

            // Remove www. prefix if present
            if (domain.startsWith("www.")) {
                domain.substring(4)
            } else {
                domain
            }
        } catch (e: Exception) {
            com.example.coupontracker.data.model.Coupon.Defaults.UNKNOWN_STORE
        }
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
        synchronized(this) {
            barcodeScanner?.close()
            barcodeScanner = null
        }
        imageProcessor.cleanup()
    }
}
