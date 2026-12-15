package com.example.coupontracker.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.googlecode.tesseract.android.TessBaseAPI
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin

/**
 * Tesseract-based OCR engine implementation
 * Fully offline, no network dependencies
 */
@Singleton
class TesseractOcrEngine @Inject constructor(
    @ApplicationContext private val context: Context
) : OcrEngine {
    
    companion object {
        private const val TAG = "TesseractOcrEngine"
        private const val TESSDATA_DIR = "tessdata"
        private const val LANG = "eng"
        private const val TRAINED_DATA_FILE = "$LANG.traineddata"
        private const val SENTINEL_FILE = "eng.traineddata.version"
        // Tess-two 9.1.0 bundles Tesseract 3.05, which needs the legacy English model.
        private const val TRAINED_DATA_VERSION = "tessdata-3.04.00-eng"
        private const val TRAINED_DATA_CHECKSUM = "c0515c9f1e0c79e1069fcc05c2b2f6a6841fb5e1082d695db160333c1154f06d"
        // Shared lock for thread-safe initialization
        private val initLock = Any()
        private val processHealthGate = TesseractHealthGate(maxInitFailures = 1)
    }

    private var tessBaseAPI: TessBaseAPI? = null
    private val recognitionMutex = Mutex()
    private val tessDataDir = File(context.filesDir, TESSDATA_DIR)
    private val tessDataInstaller = TessDataInstaller(
        assetOpener = { context.assets.open("$TESSDATA_DIR/$TRAINED_DATA_FILE") },
        tessDataDir = tessDataDir,
        trainedDataFilename = TRAINED_DATA_FILE,
        sentinelFilename = SENTINEL_FILE,
        expectedChecksum = TRAINED_DATA_CHECKSUM,
        expectedVersion = TRAINED_DATA_VERSION,
        logger = TessDataInstaller.Logger(
            debug = { message -> Log.d(TAG, message) },
            info = { message -> Log.i(TAG, message) },
            warn = { message -> Log.w(TAG, message) },
            error = { message, throwable -> Log.e(TAG, message, throwable) }
        )
    )
    private val nativeLogDir = File(context.filesDir, "tesseract")
    private val nativeLogFile = File(nativeLogDir, "native.log")
    @Volatile
    private var lastInitStats: InitStats = InitStats()
    private var initAttemptCounter: Int = 0
    @Volatile
    private var isInitialized = false

    @Synchronized
    private fun initializeTesseract(): Boolean {
        if (isInitialized) {
            Log.d(TAG, "Already initialized, skipping")
            return true
        }
        if (!processHealthGate.shouldAttemptInitialization()) {
            val health = processHealthGate.status()
            lastInitStats = InitStats(
                attempt = initAttemptCounter,
                success = false,
                errorMessage = health.unhealthyReason,
                disabledByHealthGate = true
            )
            Log.w(TAG, "Tesseract disabled after init failure: ${health.unhealthyReason}")
            return false
        }

        val attemptNumber = ++initAttemptCounter
        var installResult: TessDataInstaller.Result? = null

        try {
            Log.d(TAG, "🔧 Initializing Tesseract OCR [attempt=$attemptNumber, thread=${Thread.currentThread().name}]")

            installResult = tessDataInstaller.installIfNeeded()
            Log.d(
                TAG,
                "eng.traineddata ready (copied=${installResult.copied}, checksum=${installResult.installedChecksum})"
            )

            prepareNativeLogFile()

            val dataPath = context.filesDir.absolutePath
            tessBaseAPI = TessBaseAPI().apply {
                setDebug(true)
                val success = init(dataPath, LANG)
                if (!success) {
                    val errorMsg = "Tesseract init() returned false for attempt $attemptNumber"
                    Log.e(TAG, errorMsg)
                    throw IllegalStateException(errorMsg)
                }

                try {
                    setVariable("debug_file", nativeLogFile.absolutePath)
                } catch (ignored: Exception) {
                    Log.w(TAG, "Unable to set debug_file for native logging", ignored)
                }

                pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                Log.d(TAG, "✅ Tesseract initialized successfully [PSM: PSM_AUTO]")
            }

            isInitialized = true
            lastInitStats = InitStats(
                attempt = attemptNumber,
                success = true,
                assetChecksum = installResult.assetChecksum,
                installedChecksum = installResult.installedChecksum,
                copiedTrainedData = installResult.copied,
                nativeLogTail = readNativeLogTail()
            )
            processHealthGate.recordSuccess()
            return true
        } catch (e: Exception) {
            val nativeTail = readNativeLogTail()
            processHealthGate.recordInitFailure(e.message)
            lastInitStats = InitStats(
                attempt = attemptNumber,
                success = false,
                assetChecksum = installResult?.assetChecksum,
                installedChecksum = installResult?.installedChecksum,
                copiedTrainedData = installResult?.copied ?: false,
                errorMessage = e.message,
                nativeLogTail = nativeTail,
                disabledByHealthGate = !processHealthGate.status().healthy
            )
            Log.e(TAG, "❌ Failed to initialize Tesseract - will use ML Kit as fallback", e)
            nativeTail?.let { Log.e(TAG, "Native log tail:\n$it") }
            tessBaseAPI?.end()
            tessBaseAPI = null
            isInitialized = false
            return false
        }
    }

    override suspend fun recognize(bitmap: Bitmap): String = recognizeBoxed(bitmap).text
    
    override suspend fun recognizeWithBoxes(bitmap: Bitmap): List<OcrTextSpan> =
        recognizeBoxed(bitmap).spans

    override suspend fun recognizeBoxed(bitmap: Bitmap): BoxedOcrResult = recognitionMutex.withLock {
        recognizeWords(bitmap)
    }

    suspend fun recognizeWord(bitmap: Bitmap, bounds: Rect, angleDegrees: Float): String? = recognitionMutex.withLock {
        withContext(Dispatchers.Default) {
            val source = Rect(bounds)
            if (!source.intersect(0, 0, bitmap.width, bitmap.height) ||
                source.height() < 4 || source.width() !in 4..(source.height() * 24)
            ) return@withContext null
            // A white border and a fixed glyph height keep word segmentation off the page layout path.
            val height = 96
            val width = source.width() * height / source.height()
            val rotation = angleDegrees.takeIf { it.isFinite() && abs(it) <= 25f } ?: 0f
            val turnPadding = ceil(width * abs(sin(Math.toRadians(rotation.toDouble()))) / 2).toInt()
            val padding = 16 + turnPadding
            val api = requireApiOnce()
            val word = Bitmap.createBitmap(width + 2 * padding, height + 2 * padding, Bitmap.Config.ARGB_8888)
            try {
                word.eraseColor(Color.WHITE)
                Canvas(word).apply {
                    rotate(-rotation, word.width / 2f, word.height / 2f)
                    drawBitmap(
                        bitmap, source, Rect(padding, padding, padding + width, padding + height),
                        Paint(Paint.FILTER_BITMAP_FLAG)
                    )
                }
                api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_WORD
                api.setImage(word)
                api.getUTF8Text()?.trim()
            } finally {
                runCatching { api.clear() }
                runCatching { api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO }
                word.recycle()
            }
        }
    }

    private suspend fun recognizeWords(bitmap: Bitmap): BoxedOcrResult = withContext(Dispatchers.Default) {
        val api = try {
            requireApiOnce()
        } catch (e: Exception) {
            Log.e(TAG, "Unable to obtain Tesseract instance", e)
            throw e
        }

        return@withContext try {
            api.setImage(bitmap)
            // Setting an image clears results. Trigger recognition before requesting its iterator.
            if (api.getUTF8Text().isNullOrBlank()) {
                return@withContext BoxedOcrResult("", emptyList(), "TESSERACT")
            }
            val iterator = api.resultIterator
            if (iterator == null) {
                Log.w(TAG, "Tesseract result iterator unavailable")
                return@withContext BoxedOcrResult("", emptyList(), "TESSERACT")
            }

            val spans = mutableListOf<OcrTextSpan>()
            val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
            try {
                iterator.begin()
                do {
                    val text = iterator.getUTF8Text(level)?.trim().orEmpty()
                    val box = iterator.getBoundingRect(level)
                    if (text.isNotBlank() && box.width() > 0 && box.height() > 0) {
                        spans.add(
                            OcrTextSpan(
                                text = text,
                                boundingBox = Rect(box.left, box.top, box.right, box.bottom),
                                confidence = (iterator.confidence(level) / 100f).coerceIn(0f, 1f)
                            )
                        )
                    }
                } while (iterator.next(level))
            } finally {
                iterator.delete()
            }

            Log.d(TAG, "Extracted ${spans.size} boxed text spans")
            BoxedOcrResult(
                BoundedOcrTextReconstructor.reconstruct(spans),
                spans,
                "TESSERACT"
            )
        } catch (e: Exception) {
            Log.e(TAG, "OCR bounding box extraction failed", e)
            BoxedOcrResult("", emptyList(), "TESSERACT")
        } finally {
            runCatching { api.clear() }
        }
    }
    
    override fun isReady(): Boolean = isInitialized && tessBaseAPI != null

    suspend fun ensureReady(): Boolean = withContext(Dispatchers.IO) {
        synchronized(initLock) {
            tessBaseAPI != null ||
                processHealthGate.shouldAttemptInitialization() && initializeTesseract()
        }
    }
    
    override fun release() {
        tessBaseAPI?.end()
        tessBaseAPI = null
        isInitialized = false
        Log.d(TAG, "Tesseract resources released")
    }

    fun lastInitializationStats(): InitStats = lastInitStats

    private suspend fun requireApiOnce(): TessBaseAPI {
        tessBaseAPI?.let { return it }
        withContext(Dispatchers.IO) {
            synchronized(initLock) {
                if (!isInitialized && processHealthGate.shouldAttemptInitialization()) {
                    initializeTesseract()
                }
            }
        }
        tessBaseAPI?.let { return it }
        val health = processHealthGate.status()
        if (!health.healthy) {
            throw IllegalStateException("Tesseract OCR disabled after initialization failure: ${health.unhealthyReason}")
        }
        throw IllegalStateException("Tesseract OCR is unavailable")
    }

    private fun prepareNativeLogFile() {
        nativeLogDir.mkdirs()
        if (nativeLogFile.exists()) {
            try {
                nativeLogFile.writeText("")
            } catch (io: IOException) {
                Log.w(TAG, "Unable to clear native log file", io)
            }
        }
    }

    private fun readNativeLogTail(maxChars: Int = 1200): String? {
        if (!nativeLogFile.exists() || nativeLogFile.length() == 0L) {
            return null
        }
        return try {
            val content = nativeLogFile.readText()
            if (content.length <= maxChars) content else content.takeLast(maxChars)
        } catch (io: IOException) {
            Log.w(TAG, "Unable to read native log file", io)
            null
        }
    }

    data class InitStats(
        val attempt: Int = 0,
        val success: Boolean = false,
        val assetChecksum: String? = null,
        val installedChecksum: String? = null,
        val copiedTrainedData: Boolean = false,
        val errorMessage: String? = null,
        val nativeLogTail: String? = null,
        val disabledByHealthGate: Boolean = false,
        val timestampMs: Long = System.currentTimeMillis()
    )
}
