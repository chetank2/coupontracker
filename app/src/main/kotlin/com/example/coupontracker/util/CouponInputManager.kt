package com.example.coupontracker.util

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.processing.CouponProcessingResult
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.domain.policy.CouponProductVisibilityPolicy
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.extraction.capture.CouponBarcodeProcessor
import com.example.coupontracker.extraction.capture.CouponBitmapPreflightProcessor
import com.example.coupontracker.extraction.capture.CouponBitmapPreflightResult
import com.example.coupontracker.extraction.capture.CouponUriInputProcessor
import com.example.coupontracker.extraction.capture.CouponUrlProcessor
import com.example.coupontracker.extraction.capture.OcrFirstCouponExtractor
import com.example.coupontracker.extraction.capture.NoTrustedCouponExtractionException
import com.example.coupontracker.extraction.MultiCouponExtractionService
import com.example.coupontracker.extraction.MultiCouponExtractionService.CouponWithConfidence
import com.example.coupontracker.domain.usecase.PreSaveVisualOwnershipUseCase
import com.example.coupontracker.ml.ScreenshotClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.util.Date
import java.util.Locale
import java.util.UUID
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

sealed interface CouponImageIntakeResult {
    data class LegacyCoupon(val coupon: Coupon) : CouponImageIntakeResult
    data object NoCoupon : CouponImageIntakeResult
    data class CandidateSession(
        val processing: CouponProcessingResult
    ) : CouponImageIntakeResult
}

internal enum class CandidateIntakeRoute {
    LEGACY_ONLY,
    LEGACY_THEN_SHADOW,
    CANDIDATE_ONLY
}

internal fun candidateIntakeRoute(
    configuredMode: CandidatePipelineMode,
    effectiveMode: CandidatePipelineMode
): CandidateIntakeRoute = when {
    configuredMode == CandidatePipelineMode.OFF || effectiveMode == CandidatePipelineMode.OFF ->
        CandidateIntakeRoute.LEGACY_ONLY
    effectiveMode.isAuthoritative -> CandidateIntakeRoute.CANDIDATE_ONLY
    else -> CandidateIntakeRoute.LEGACY_THEN_SHADOW
}

internal fun CandidateIntakeRoute.allowsForegroundModelAssistance(): Boolean =
    this != CandidateIntakeRoute.LEGACY_THEN_SHADOW

/**
 * Manager class for handling various coupon input methods
 */
class CouponInputManager(
    private val context: Context,
    private val imageProcessor: ImageProcessor,
    private val multiCouponExtractionService: MultiCouponExtractionService?,
    private val ocrFirstCouponExtractor: OcrFirstCouponExtractor,
    private val preSaveVisualOwnershipUseCase: PreSaveVisualOwnershipUseCase,
    private val processingSessionDao: CouponProcessingSessionDao,
    private val couponProcessingCoordinator: CouponProcessingCoordinator,
    private val candidatePipelineModeProvider: CandidatePipelineModeProvider,
    private val mediaIntakeOrchestrator: com.example.coupontracker.data.processing.CouponMediaIntakeOrchestrator
) {

    companion object {
        private const val TAG = "CouponInputManager"
        private const val SCREENSHOTS_FOLDER = "Screenshots"
        private const val MULTI_COUPON_THRESHOLD = 2 // Minimum coupons to trigger multi-extraction
        private const val MULTI_COUPON_SESSION_LIMIT = 10
        private const val LEGACY_PIPELINE_VERSION = "legacy-v1"
        private const val STATUS_RUNNING = "RUNNING"
        private const val STATUS_EXTRACTED = "EXTRACTED"
        private const val STATUS_FAILED = "FAILED"
    }
    private val contentResolver: ContentResolver = context.contentResolver
    private val uriInputProcessor by lazy {
        CouponUriInputProcessor(context) { bitmap, captureTimestamp, allowModelAssistance ->
            processCouponFromBitmap(bitmap, captureTimestamp, allowModelAssistance)
        }
    }
    private val urlProcessor by lazy { CouponUrlProcessor(context) }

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
        return when (
            val result = processImageIntake(
                imageUri = imageUri,
                sourceType = SourceType.IMAGE_URI,
                persistLegacyImage = false
            )
        ) {
            is CouponImageIntakeResult.LegacyCoupon -> result.coupon
            is CouponImageIntakeResult.CandidateSession -> error(
                "Candidate session ${result.processing.sessionId} owns this authoritative intake"
            )
            CouponImageIntakeResult.NoCoupon -> error("No trusted coupon was extracted")
        }
    }

    /**
     * Process an image URI, persist it to app storage, and extract coupon information
     * @param imageUri The URI of the image to process
     * @return The extracted coupon information with persisted image URI
     */
    suspend fun processCouponFromImageUriWithPersistence(imageUri: Uri): Coupon {
        return when (
            val result = processImageIntake(
                imageUri = imageUri,
                sourceType = SourceType.IMAGE_URI,
                persistLegacyImage = true
            )
        ) {
            is CouponImageIntakeResult.LegacyCoupon -> result.coupon
            is CouponImageIntakeResult.CandidateSession -> error(
                "Candidate session ${result.processing.sessionId} owns this authoritative intake"
            )
            CouponImageIntakeResult.NoCoupon -> error("No trusted coupon was extracted")
        }
    }

    suspend fun processImageIntake(
        imageUri: Uri,
        sourceType: SourceType,
        persistLegacyImage: Boolean = true
    ): CouponImageIntakeResult {
        val mode = candidatePipelineModeProvider.current()
        val route = candidateIntakeRoute(
            configuredMode = mode,
            effectiveMode = candidatePipelineModeProvider.effectiveCurrent()
        )
        if (route == CandidateIntakeRoute.CANDIDATE_ONLY) {
            val submission = mediaIntakeOrchestrator.prepare(
                listOf(com.example.coupontracker.data.processing.CouponMediaInput(imageUri, sourceType))
            )
            val candidateSession = mediaIntakeOrchestrator.processClaimed(submission.batchId).single()
            return CouponImageIntakeResult.CandidateSession(
                candidateSession
            )
        }

        return try {
            val legacyCoupon = try {
                processLegacyImage(
                    imageUri = imageUri,
                    persistImage = persistLegacyImage,
                    sourceType = sourceType,
                    mode = mode,
                    allowModelAssistance = route.allowsForegroundModelAssistance()
                )
            } catch (blocked: NoTrustedCouponExtractionException) {
                Log.i(TAG, "Intake completed without a coupon: ${blocked.message}")
                return CouponImageIntakeResult.NoCoupon
            }
            if (CouponProductVisibilityPolicy.isUserCoupon(legacyCoupon)) {
                CouponImageIntakeResult.LegacyCoupon(legacyCoupon)
            } else {
                CouponImageIntakeResult.NoCoupon
            }
        } finally {
            // Shadow diagnostics must never enter the single-device Gemma queue ahead of
            // the user-facing legacy writer. Starting shadow after the foreground result
            // preserves comparison coverage without making capture wait behind itself.
            if (route == CandidateIntakeRoute.LEGACY_THEN_SHADOW) {
                val submission = mediaIntakeOrchestrator.prepare(
                    listOf(com.example.coupontracker.data.processing.CouponMediaInput(imageUri, sourceType))
                )
                mediaIntakeOrchestrator.processClaimed(submission.batchId)
            }
        }
    }

    private suspend fun processLegacyImage(
        imageUri: Uri,
        persistImage: Boolean,
        sourceType: SourceType,
        mode: CandidatePipelineMode,
        allowModelAssistance: Boolean
    ): Coupon {
        val now = System.currentTimeMillis()
        val session = CouponProcessingSession(
            sessionId = UUID.randomUUID().toString(),
            sourceUri = imageUri.toString(),
            sourceType = sourceType.name,
            status = STATUS_RUNNING,
            pipelineVersion = LEGACY_PIPELINE_VERSION,
            configuredMode = mode.name,
            effectiveMode = mode.name,
            rolloutMode = mode.name,
            lastCompletedStage = "LEGACY_EXTRACTION",
            totalItems = 1,
            metadataJson = "{\"intake\":\"coupon_input_manager\"}",
            createdAt = now,
            updatedAt = now
        )
        val sessionRecorded = runCatching { processingSessionDao.insert(session) }
            .onFailure { error ->
                Log.w(TAG, "Processing-session recording failed; continuing intake", error)
            }
            .isSuccess
        Log.i(
            TAG,
            "COUPON_INTAKE_ROUTE sessionId=${session.sessionId} sourceType=${sourceType.name} " +
                "configuredMode=${mode.name} effectiveMode=${mode.name} " +
                "pipelineVersion=$LEGACY_PIPELINE_VERSION route=LEGACY"
        )
        return try {
            val coupon = if (persistImage) {
                uriInputProcessor.processImageUriWithPersistence(imageUri, allowModelAssistance)
            } else {
                uriInputProcessor.processImageUri(imageUri, allowModelAssistance)
            }
            val completedAt = System.currentTimeMillis()
            if (sessionRecorded) {
                runCatching {
                    processingSessionDao.update(
                        session.copy(
                            status = STATUS_EXTRACTED,
                            processedItems = 1,
                            persistedCouponCount = 0,
                            metadataJson = "{\"intake\":\"coupon_input_manager\",\"couponPersisted\":false}",
                            updatedAt = completedAt,
                            completedAt = completedAt
                        )
                    )
                }.onFailure { error ->
                    Log.w(TAG, "Processing-session completion recording failed", error)
                }
            }
            coupon
        } catch (error: Throwable) {
            val completedAt = System.currentTimeMillis()
            if (sessionRecorded) {
                runCatching {
                    processingSessionDao.update(
                        session.copy(status = STATUS_FAILED, failureReason = error.message?.take(500), updatedAt = completedAt, completedAt = completedAt)
                    )
                }.onFailure { sessionError ->
                    Log.w(TAG, "Processing-session failure recording failed", sessionError)
                }
            }
            throw error
        }
    }

    /**
     * Shared candidate-first adapter for scanner, gallery, Smart Capture,
     * share, batch, and rendered PDF-page inputs. OFF does no candidate work;
     * SHADOW and authoritative modes return a durable session immediately.
     */
    suspend fun startCandidateProcessing(
        sourceUri: Uri,
        sourceType: SourceType
    ): CouponProcessingResult? {
        val mode = candidatePipelineModeProvider.current()
        if (mode == CandidatePipelineMode.OFF) return null
        val submission = mediaIntakeOrchestrator.prepare(
            listOf(com.example.coupontracker.data.processing.CouponMediaInput(sourceUri, sourceType))
        )
        return mediaIntakeOrchestrator.processClaimed(submission.batchId).single()
    }

    fun isCandidatePipelineAuthoritative(): Boolean =
        candidatePipelineModeProvider.effectiveCurrent().isAuthoritative

    fun observeCandidateProcessing(sessionId: String): Flow<CouponProcessingSnapshot> =
        couponProcessingCoordinator.observe(sessionId)

    /**
     * Process a bitmap and extract coupon information
     * @param bitmap The bitmap to process
     * @param captureTimestamp The timestamp when the image was captured (for relative date calculations)
     * @return The extracted coupon information
     */
    suspend fun processCouponFromBitmap(
        bitmap: Bitmap,
        captureTimestamp: Date? = null,
        allowModelAssistance: Boolean = true
    ): Coupon {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Processing coupon from bitmap")
                ExtractionLogBuffer.appendInfo(TAG, "Processing coupon from bitmap")

                when (
                    val preflight = bitmapPreflightProcessor.process(
                        bitmap = bitmap,
                        imageUri = null,
                        captureTimestamp = captureTimestamp,
                        allowModelAssistance = allowModelAssistance
                    )
                ) {
                    CouponBitmapPreflightResult.Continue -> Unit
                    is CouponBitmapPreflightResult.CouponReady -> return@withContext preflight.coupon
                    is CouponBitmapPreflightResult.Blocked -> throw NoTrustedCouponExtractionException(preflight.reason)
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

    suspend fun startPdfCandidateProcessingAll(
        pdfUri: Uri
    ): List<CouponProcessingResult> {
        val mode = candidatePipelineModeProvider.current()
        if (mode == CandidatePipelineMode.OFF) return emptyList()
        val submission = mediaIntakeOrchestrator.prepare(
            listOf(com.example.coupontracker.data.processing.CouponMediaInput(pdfUri, SourceType.PDF_PAGE))
        )
        return mediaIntakeOrchestrator.processClaimed(submission.batchId)
    }

    suspend fun startCandidateBatch(
        inputs: List<Pair<Uri, SourceType>>
    ): List<CouponProcessingResult> {
        val submission = mediaIntakeOrchestrator.prepare(
            inputs.map { (uri, source) ->
                com.example.coupontracker.data.processing.CouponMediaInput(uri, source)
            }
        )
        return mediaIntakeOrchestrator.processClaimed(submission.batchId)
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
