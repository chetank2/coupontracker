package com.example.couponprototype

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal data class BoundedAmountRereadCapture(
    val scale: Int,
    val mlkitText: String,
    val tesseractAutoText: String,
    val tesseractSparseText: String
)

internal data class BoundedAmountSupport(
    val lineIndex: Int,
    val lineBounds: Rect,
    val originalText: String,
    val amount: String,
    val captures: List<BoundedAmountRereadCapture>,
    val fusedGlyph: FusedAmountGlyph? = null,
    val paddedForContinuation: Boolean = false,
    val positionedCurrencyWitness: OcrLine? = null,
    val absorbedGlyph: AbsorbedCurrencyGlyph? = null
)

internal data class FusedAmountGlyph(val bounds: Rect, val amount: String)

internal data class AbsorbedCurrencyGlyph(val bounds: Rect, val amountRange: IntRange, val nativeAmount: OcrLine)

internal data class FocusedStoreRead(val mlkit: List<OcrLine>, val tesseract: List<OcrLine>)

internal data class ReviewPriceBand(val bounds: Rect, val tokenLeft: Int, val previous: Rect?)

internal class CropOcr(private val context: Context) {
    /** Isolate the digits only after segmenting the mark. Require agreement at both scales with
     * the crop's original digit sequence (a fused prefix is excluded only by the measured run count). */
    suspend fun confirmedAmount(bitmap: Bitmap, slot: DisputedAmount): OcrEvidenceRef? {
        if (maxOf(slot.amountBounds.width(), slot.amountBounds.height()) > 1900 / 3) return null
        val mark = GlyphEvidence.confirmedRupee(bitmap, slot) ?: return null
        val bounds = Rect(slot.amountBounds).apply { left = mark.right }
        val target = slot.reads.first().text.takeLast(slot.digitTemplate.length)
        if (!target.all(Char::isDigit)) return null
        if (slot.reads.first().text != target && slot.reads.last().text.drop(1) != target) return null
        return confirmedDigits(bitmap, bounds, target)
    }

    /** Focused award review has the original token. Never remove or substitute a digit. */
    suspend fun reviewPrice(bitmap: Bitmap, window: ReviewPriceBand, digits: String): String? {
        val box = window.bounds
        if (!box.fitsInside(bitmap.width, bitmap.height) || maxOf(box.width(), box.height()) > 1900 / 3 ||
            digits.isEmpty() || !digits.all(Char::isDigit)) return null
        val bounds = GlyphEvidence.priceWindow(bitmap, window)
        val mark = GlyphEvidence.confirmedRupee(bitmap, bounds, digits.length + 1)
            ?: GlyphEvidence.reviewRupee(bitmap, bounds) ?: return null
        return withOwnedBand(bitmap, Rect(bounds).apply { left = mark.right }) { band ->
            withWhiteMargin(band) { padded ->
                if (maxOf(padded.width, padded.height) > 1900 / 3) return@withOwnedBand null
                currentCoroutineContext().ensureActive()
                val line = recognizeTesseract(padded, TessBaseAPI.PageSegMode.PSM_SINGLE_LINE, 2f)
                currentCoroutineContext().ensureActive()
                val word = recognizeTesseract(padded, TessBaseAPI.PageSegMode.PSM_SINGLE_WORD, 3f)
                agreedPrice(digits, line, word)
            }
        }
    }

    /** Only a measured run count permits stripping a fused first digit. */
    suspend fun reviewAmount(bitmap: Bitmap, bounds: Rect, original: String): String? {
        if (original.isEmpty() || !original.all(Char::isDigit) ||
            maxOf(bounds.width(), bounds.height()) > 1900 / 3) return null
        val measured = listOf(original.length + 1, original.length).mapNotNull { count ->
            GlyphEvidence.confirmedRupee(bitmap, bounds, count)?.let { it to count }
        }.singleOrNull()
        val mark = measured?.first ?: GlyphEvidence.reviewRupee(bitmap, bounds) ?: return null
        val band = Rect(bounds).apply { left = mark.right }
        if (measured != null) {
            val separated = original.takeLast(measured.second - 1)
            if (confirmedDigits(bitmap, band, separated) != null) return "₹$separated"
        }
        val digits = original
        return withOwnedBand(bitmap, band) { image ->
            withWhiteMargin(image) { padded ->
                if (mlkit(padded).lines.singleOrNull()?.text != digits) return@withOwnedBand null
                for (mode in listOf(TessBaseAPI.PageSegMode.PSM_SINGLE_WORD, TessBaseAPI.PageSegMode.PSM_SINGLE_LINE)) {
                    currentCoroutineContext().ensureActive()
                    val read = recognizeTesseract(padded, mode, 3f)
                    if (read.fullText.isBlank()) continue
                    return@withOwnedBand "₹$digits".takeIf {
                        read.fullText.trim() == digits && read.lines.singleOrNull()?.text == digits
                    }
                }
                null
            }
        }
    }

    private inline fun <T> withWhiteMargin(image: Bitmap, read: (Bitmap) -> T): T {
        // Blank padding gives the recognizers a margin without borrowing pixels from adjacent text.
        val pad = image.height
        val padded = Bitmap.createBitmap(image.width + 2 * pad, image.height + 2 * pad, Bitmap.Config.ARGB_8888)
        try {
            Canvas(padded).apply {
                drawColor(android.graphics.Color.WHITE)
                drawBitmap(image, pad.toFloat(), pad.toFloat(), null)
            }
            return read(padded)
        } finally {
            padded.recycle()
        }
    }

    /** A second segmentation for a whole labelled token, never used for automatic agreement. */
    fun reviewCode(bitmap: Bitmap, bounds: Rect, expected: String): List<String> =
        withOwnedBand(bitmap, bounds) { band ->
            val alternate = recognizeTesseract(band, TessBaseAPI.PageSegMode.PSM_SINGLE_WORD, 3f)
            val primary = mlkit(band).lines.singleOrNull()?.text
            val words = listOfNotNull(primary, alternate.fullText.trim()).mapNotNull(RedeemCodeOcrProbe::parseToken).distinct()
            if (primary != expected || alternate.fullText.trim() != expected) return@withOwnedBand words
            val (index, glyph) = GlyphEvidence.isolatedOval(band, expected) ?: return@withOwnedBand words
            val option = withOwnedBand(band, glyph) { isolated ->
                withWhiteMargin(isolated) { padded ->
                    val readings = listOf(1f, 3f).map { scale ->
                        recognizeTesseract(padded, TessBaseAPI.PageSegMode.PSM_SINGLE_CHAR, scale).fullText.trim()
                    }
                    readings.distinct().singleOrNull()?.singleOrNull()
                        ?.takeIf { it in "O0" && it != expected[index] }
                        ?.let { expected.replaceRange(index, index + 1, it.toString()) }
                }
            }
            words + listOfNotNull(option)
        }.orEmpty()

    private suspend fun confirmedDigits(bitmap: Bitmap, bounds: Rect, target: String): OcrEvidenceRef? =
        withOwnedBand(bitmap, bounds) { band ->
            for (scale in 2..3) {
                currentCoroutineContext().ensureActive()
                val scaled = Bitmap.createScaledBitmap(band, band.width * scale, band.height * scale, true)
                try {
                    val read = rawConfigurationTesseract(scaled, RawTesseractPageMode.SPARSE_TEXT)
                    if (read.fullText.trim() != target || read.words.singleOrNull()?.text?.trim() != target) {
                        return@withOwnedBand null
                    }
                } finally {
                    scaled.recycle()
                }
            }
            OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, target, bounds)
        }

    fun boundedAmountReread(
        bitmap: Bitmap,
        lineIndex: Int,
        line: OcrLine,
        lines: List<OcrLine>,
        tesseract: List<OcrLine>,
        observation: GlyphEvidence.CurrencyGlyphObservation?,
        paddedForContinuation: Boolean = false,
        absorbedGlyph: AbsorbedCurrencyGlyph? = null
    ): BoundedAmountSupport? {
        val applicable = observation?.takeUnless { paddedForContinuation || absorbedGlyph != null }
            ?.let { fusedAmountGlyph(line, it, tesseract) }
        val bandBounds = if (applicable != null || paddedForContinuation || absorbedGlyph != null) {
            fusedAmountBand(line, lines, bitmap.width, bitmap.height)
        } else null
        if ((paddedForContinuation || absorbedGlyph != null) && bandBounds == null) return null
        val fused = applicable?.takeIf { bandBounds != null }
        val bounds = bandBounds ?: line.bounds
        return withOwnedBand(bitmap, bounds) { band ->
            val masked = (absorbedGlyph?.bounds ?: fused?.bounds)?.let {
                val glyph = Rect(it).apply { offset(-bounds.left, -bounds.top) }
                val background = (0 until band.width).groupingBy { x -> band.getPixel(x, 0) }
                    .eachCount().maxByOrNull { entry -> entry.value }?.key
                    ?: return@withOwnedBand null
                band.copy(Bitmap.Config.ARGB_8888, true)?.also { copy ->
                    Canvas(copy).drawRect(glyph, Paint().apply { color = background })
                } ?: return@withOwnedBand null
            }
            try {
                val tessBand = if (absorbedGlyph == null) band else requireNotNull(masked)
                val captures = BOUNDED_AMOUNT_SCALES.map { scale ->
                    val scaled = Bitmap.createScaledBitmap(tessBand, band.width * scale, band.height * scale, true)
                    val mlkitInput = if (absorbedGlyph == null && masked != null) {
                        Bitmap.createScaledBitmap(masked, masked.width * scale, masked.height * scale, true)
                    } else scaled
                    try {
                        BoundedAmountRereadCapture(
                            scale = scale,
                            mlkitText = rawMlKit(mlkitInput).fullText,
                            tesseractAutoText = rawConfigurationTesseract(
                                scaled,
                                RawTesseractPageMode.AUTO
                            ).fullText,
                            tesseractSparseText = rawConfigurationTesseract(
                                scaled,
                                RawTesseractPageMode.SPARSE_TEXT
                            ).fullText
                        )
                    } finally {
                        if (mlkitInput !== scaled) mlkitInput.recycle()
                        scaled.recycle()
                    }
                }
                evaluateBoundedAmountReread(
                    lineIndex, line, captures, fused, paddedForContinuation, observation, tesseract, absorbedGlyph
                )
            } finally {
                masked?.recycle()
            }
        }
    }

    fun boundedPositionedReread(
        parent: OwnedCrop,
        label: OcrLine,
        lines: List<OcrLine>,
        leftHint: Rect? = null
    ): OcrLine? {
        val bitmap = parent.bitmap
        val bounds = boundedPositionedBand(label, lines, bitmap.width, bitmap.height, leftHint) ?: return null
        return try {
            withOwnedBand(bitmap, bounds) { band ->
                val row = rawTesseract(band).lines.filter { it.text.isNotBlank() }.singleOrNull()
                    ?: return@withOwnedBand null
                val box = row.bounds ?: return@withOwnedBand null
                if (!box.fitsInside(band.width, band.height)) return@withOwnedBand null
                OcrLine(
                    row.text.trim(),
                    Rect(box).apply { offset(bounds.left, bounds.top) },
                    row.confidence
                )
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    /** Require both fresh engines to see the same full row and the same boxed digit. */
    fun reviewOfferLine(bitmap: Bitmap, bounds: Rect, digit: String): String? =
        withOwnedBand(bitmap, bounds) { band ->
            val line = mlkit(band).lines.singleOrNull() ?: return@withOwnedBand null
            val token = line.tokens.singleOrNull { it.text == digit } ?: return@withOwnedBand null
            val alternate = recognizeTesseract(band, TessBaseAPI.PageSegMode.PSM_SINGLE_LINE, 2f)
            val other = alternate.lines.singleOrNull { it.text == digit } ?: return@withOwnedBand null
            line.text.takeIf {
                it == alternate.fullText.trim() && token.bounds.fitsInside(band.width, band.height) &&
                    other.bounds.fitsInside(band.width, band.height) && Rect.intersects(token.bounds, other.bounds)
            }
        }

    private inline fun <T> withOwnedBand(bitmap: Bitmap, bounds: Rect, read: (Bitmap) -> T?): T? {
        if (!bounds.fitsInside(bitmap.width, bitmap.height)) return null
        val band = Bitmap.createBitmap(bitmap, bounds.left, bounds.top, bounds.width(), bounds.height())
        return try {
            read(band)
        } finally {
            if (band !== bitmap) band.recycle()
        }
    }

    fun boundedLogoReread(parent: OwnedCrop, bounds: Rect): List<List<OcrLine>>? = try {
        withOwnedBand(parent.bitmap, bounds) { band ->
            val capture = rawMlKit(band)
            if (capture.blocks.size != 2) return@withOwnedBand null
            val lines = capture.lines.groupBy(RawOcrNode::blockIndex)
            if (lines.keys != setOf(0, 1)) return@withOwnedBand null
            capture.blocks.mapIndexed { index, block ->
                val rows = lines.getValue(index)
                if (block.blockIndex != index || rows.joinToString("\n", transform = RawOcrNode::text) != block.text) {
                    return@withOwnedBand null
                }
                rows.mapIndexed { rowIndex, row ->
                    val box = row.bounds ?: return@withOwnedBand null
                    if (row.lineIndex != rowIndex || !box.fitsInside(band.width, band.height)) {
                        return@withOwnedBand null
                    }
                    OcrLine(row.text, Rect(box).apply { offset(bounds.left, bounds.top) }, row.confidence)
                }
            }
        }
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        null
    } catch (_: Exception) {
        null
    }

    fun focusedStoreReread(parent: OwnedCrop, bounds: Rect, mode: RawTesseractPageMode): FocusedStoreRead? = try {
        withOwnedBand(parent.bitmap, bounds) { band ->
            // Limit the 3× pass to a strip inside the existing Tesseract image budget.
            val scale = 3
            if (maxOf(band.width, band.height) > 1900 / scale) return@withOwnedBand null
            val scaled = Bitmap.createScaledBitmap(band, band.width * scale, band.height * scale, true)
            try {
                fun positioned(capture: RawOcrEngineCapture): List<OcrLine> {
                    val rows = if (mode == RawTesseractPageMode.AUTO) capture.lines else capture.words
                    return rows.mapNotNull { node ->
                        val box = node.bounds ?: return@mapNotNull null
                        val text = node.text.trim()
                        if (text.isBlank() || !box.fitsInside(scaled.width, scaled.height)) return@mapNotNull null
                        OcrLine(
                            text,
                            Rect(
                                bounds.left + box.left / scale,
                                bounds.top + box.top / scale,
                                bounds.left + (box.right + scale - 1) / scale,
                                bounds.top + (box.bottom + scale - 1) / scale
                            ),
                            node.confidence ?: 0f
                        )
                    }
                }
                FocusedStoreRead(
                    positioned(rawMlKit(scaled)),
                    positioned(rawConfigurationTesseract(scaled, mode))
                )
            } finally {
                if (scaled !== band) scaled.recycle()
            }
        }
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        null
    } catch (_: Exception) {
        null
    }

    fun rawMlKit(bitmap: Bitmap): RawOcrEngineCapture {
        val loadStarted = SystemClock.elapsedRealtime()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val loadMs = SystemClock.elapsedRealtime() - loadStarted
        val inferenceStarted = SystemClock.elapsedRealtime()
        return try {
            val result = Tasks.await(
                recognizer.process(InputImage.fromBitmap(bitmap, 0)),
                25,
                TimeUnit.SECONDS
            )
            val blocks = mutableListOf<RawOcrNode>()
            val lines = mutableListOf<RawOcrNode>()
            val words = mutableListOf<RawOcrNode>()
            val symbols = mutableListOf<RawOcrNode>()
            result.textBlocks.forEachIndexed { blockIndex, block ->
                blocks += RawOcrNode(block.text, block.boundingBox, null, blockIndex)
                block.lines.forEachIndexed { lineIndex, line ->
                    lines += RawOcrNode(
                        line.text, line.boundingBox, line.confidence, blockIndex, lineIndex
                    )
                    line.elements.forEachIndexed { wordIndex, word ->
                        words += RawOcrNode(
                            word.text,
                            word.boundingBox,
                            word.confidence,
                            blockIndex,
                            lineIndex,
                            wordIndex
                        )
                        word.symbols.forEach { symbol ->
                            symbols += RawOcrNode(
                                symbol.text,
                                symbol.boundingBox,
                                symbol.confidence,
                                blockIndex,
                                lineIndex,
                                wordIndex
                            )
                        }
                    }
                }
            }
            RawOcrEngineCapture(
                engineId = "mlkit-latin",
                version = "16.0.0",
                configuration = org.json.JSONObject()
                    .put("input", "owned_crop_pixels")
                    .put("rotation_degrees", 0)
                    .put("preprocessing", "none"),
                verificationMs = null,
                loadMs = loadMs,
                inferenceMs = SystemClock.elapsedRealtime() - inferenceStarted,
                fullText = result.text,
                blocks = blocks,
                lines = lines,
                words = words,
                symbols = symbols
            )
        } finally {
            recognizer.close()
        }
    }

    fun rawTesseract(bitmap: Bitmap): RawOcrEngineCapture {
        val verificationStarted = SystemClock.elapsedRealtime()
        val dataRoot = ensureTessData()
        val verificationMs = SystemClock.elapsedRealtime() - verificationStarted
        val loadStarted = SystemClock.elapsedRealtime()
        val api = TessBaseAPI()
        check(api.init(dataRoot.absolutePath, "eng")) { "Tesseract init failed" }
        api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
        val loadMs = SystemClock.elapsedRealtime() - loadStarted
        val inferenceStarted = SystemClock.elapsedRealtime()
        return try {
            api.setImage(bitmap)
            val fullText = api.utF8Text.orEmpty()
            val iterator = api.resultIterator
            val lines = mutableListOf<RawOcrNode>()
            val words = mutableListOf<RawOcrNode>()
            if (iterator != null) {
                try {
                    iterator.begin()
                    var lineIndex = 0
                    do {
                        lines += RawOcrNode(
                            iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE).orEmpty(),
                            iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE),
                            iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE),
                            lineIndex = lineIndex++
                        )
                    } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE))
                    iterator.begin()
                    var wordIndex = 0
                    do {
                        words += RawOcrNode(
                            iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD).orEmpty(),
                            iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD),
                            iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD),
                            wordIndex = wordIndex++
                        )
                    } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
                } finally {
                    iterator.delete()
                }
            }
            RawOcrEngineCapture(
                engineId = "tess-two",
                version = "9.1.0",
                configuration = org.json.JSONObject()
                    .put("input", "owned_crop_pixels")
                    .put("language", "eng")
                    .put("page_mode", "PSM_AUTO")
                    .put("preprocessing", "none")
                    .put("traineddata_sha256", TESSDATA_SHA256),
                verificationMs = verificationMs,
                loadMs = loadMs,
                inferenceMs = SystemClock.elapsedRealtime() - inferenceStarted,
                fullText = fullText,
                blocks = emptyList(),
                lines = lines,
                words = words,
                symbols = emptyList()
            )
        } finally {
            runCatching { api.clear() }
            api.end()
        }
    }

    fun rawConfigurationTesseract(
        bitmap: Bitmap,
        pageMode: RawTesseractPageMode
    ): RawOcrEngineCapture {
        if (pageMode == RawTesseractPageMode.AUTO) {
            return rawTesseract(bitmap)
        }
        val verificationStarted = SystemClock.elapsedRealtime()
        val dataRoot = ensureTessData()
        val verificationMs = SystemClock.elapsedRealtime() - verificationStarted
        val loadStarted = SystemClock.elapsedRealtime()
        val api = TessBaseAPI()
        check(api.init(dataRoot.absolutePath, "eng")) { "Tesseract init failed" }
        api.pageSegMode = pageMode.value
        val loadMs = SystemClock.elapsedRealtime() - loadStarted
        val inferenceStarted = SystemClock.elapsedRealtime()
        return try {
            api.setImage(bitmap)
            val fullText = api.utF8Text.orEmpty()
            val iterator = api.resultIterator
            val lines = mutableListOf<RawOcrNode>()
            val words = mutableListOf<RawOcrNode>()
            if (iterator != null) {
                try {
                    iterator.begin()
                    var lineIndex = 0
                    do {
                        lines += RawOcrNode(
                            iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)
                                .orEmpty(),
                            iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE),
                            iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE),
                            lineIndex = lineIndex++
                        )
                    } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE))
                    iterator.begin()
                    var wordIndex = 0
                    do {
                        words += RawOcrNode(
                            iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD).orEmpty(),
                            iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD),
                            iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD),
                            wordIndex = wordIndex++
                        )
                    } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
                } finally {
                    iterator.delete()
                }
            }
            RawOcrEngineCapture(
                engineId = "tess-two",
                version = "9.1.0",
                configuration = org.json.JSONObject()
                    .put("input", "owned_crop_pixels")
                    .put("language", "eng")
                    .put("page_mode", pageMode.label)
                    .put("preprocessing", "none")
                    .put("traineddata_sha256", TESSDATA_SHA256),
                verificationMs = verificationMs,
                loadMs = loadMs,
                inferenceMs = SystemClock.elapsedRealtime() - inferenceStarted,
                fullText = fullText,
                blocks = emptyList(),
                lines = lines,
                words = words,
                symbols = emptyList()
            )
        } finally {
            runCatching { api.clear() }
            api.end()
        }
    }

    fun probeMlKit(bitmap: Bitmap): RedeemCodeProbeRawRead {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val started = SystemClock.elapsedRealtime()
        return try {
            val result = Tasks.await(
                recognizer.process(InputImage.fromBitmap(bitmap, 0)),
                25,
                TimeUnit.SECONDS
            )
            val symbols = result.textBlocks.flatMap { block ->
                block.lines.flatMap { line ->
                    line.elements.flatMap { element ->
                        element.symbols.map { symbol ->
                            RedeemCodeProbeRawSymbol(
                                text = symbol.text,
                                boundsOutput = symbol.boundingBox?.let(::Rect),
                                confidenceNative = symbol.confidence,
                                confidenceScale =
                                    RedeemCodeProbeConfidenceScale.MLKIT_ZERO_TO_ONE
                            )
                        }
                    }
                }
            }
            RedeemCodeProbeRawRead(result.text, SystemClock.elapsedRealtime() - started, symbols)
        } finally {
            recognizer.close()
        }
    }

    fun probeTesseract(
        bitmap: Bitmap,
        pageMode: RedeemCodeProbePageMode,
        whitelist: String
    ): RedeemCodeProbeRawRead {
        val dataRoot = ensureTessData()
        val api = TessBaseAPI()
        check(api.init(dataRoot.absolutePath, "eng")) { "Tesseract init failed" }
        api.pageSegMode = when (pageMode) {
            RedeemCodeProbePageMode.SINGLE_WORD -> TessBaseAPI.PageSegMode.PSM_SINGLE_WORD
            RedeemCodeProbePageMode.SINGLE_LINE -> TessBaseAPI.PageSegMode.PSM_SINGLE_LINE
        }
        check(api.setVariable("tessedit_char_whitelist", whitelist)) {
            "Tesseract whitelist configuration failed"
        }
        val started = SystemClock.elapsedRealtime()
        return try {
            api.setImage(bitmap)
            val text = api.utF8Text.orEmpty()
            val elapsedMs = SystemClock.elapsedRealtime() - started
            val symbols = mutableListOf<RedeemCodeProbeRawSymbol>()
            val iterator = api.resultIterator
            if (iterator != null) {
                try {
                    val level = TessBaseAPI.PageIteratorLevel.RIL_SYMBOL
                    iterator.begin()
                    do {
                        symbols += RedeemCodeProbeRawSymbol(
                            text = iterator.getUTF8Text(level).orEmpty(),
                            boundsOutput = iterator.getBoundingRect(level)?.let(::Rect),
                            confidenceNative = iterator.confidence(level),
                            confidenceScale =
                                RedeemCodeProbeConfidenceScale.TESSERACT_ZERO_TO_HUNDRED
                        )
                    } while (iterator.next(level))
                } finally {
                    iterator.delete()
                }
            }
            RedeemCodeProbeRawRead(
                text,
                elapsedMs,
                symbols,
                symbolIteratorAvailable = iterator != null
            )
        } finally {
            runCatching { api.clear() }
            api.end()
        }
    }

    fun mlkit(bitmap: Bitmap): OcrRead {
        val factor = minOf(2f, 1900f / maxOf(bitmap.width, bitmap.height)).coerceAtLeast(1f)
        val input = if (factor == 1f) bitmap else Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * factor).toInt(),
            (bitmap.height * factor).toInt(),
            true
        )
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val result = Tasks.await(
                recognizer.process(InputImage.fromBitmap(input, 0)),
                25,
                TimeUnit.SECONDS
            )
            OcrRead(
                engine = MLKIT_ID,
                lines = result.textBlocks.flatMapIndexed { blockIndex, block ->
                    block.lines.mapNotNull { line: Text.Line ->
                        val rawBox = line.boundingBox ?: return@mapNotNull null
                        val box = mlkitBoxInBitmap(rawBox, factor, bitmap.width, bitmap.height)
                        line.text.trim().takeIf(String::isNotBlank)?.let {
                            val tokens = line.elements.mapNotNull elementLoop@ { element ->
                                val elementBox = element.boundingBox ?: return@elementLoop null
                                val scaledBox = mlkitBoxInBitmap(elementBox, factor, bitmap.width, bitmap.height)
                                OcrToken(element.text, scaledBox)
                            }
                            var cursor = 0
                            val symbols = line.elements.flatMap { element -> element.symbols }.mapNotNull { symbol ->
                                val symbolBox = symbol.boundingBox ?: return@mapNotNull null
                                val start = it.indexOf(symbol.text, cursor).takeIf { index -> index >= 0 }
                                    ?: return@mapNotNull null
                                cursor = start + symbol.text.length
                                val scaledBox = mlkitBoxInBitmap(symbolBox, factor, bitmap.width, bitmap.height)
                                OcrSymbol(symbol.text, scaledBox, start until cursor)
                            }
                            OcrLine(it, box, line.confidence, blockIndex, tokens, symbols)
                        }
                    }
                }.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            )
        } finally {
            recognizer.close()
            if (input !== bitmap) input.recycle()
        }
    }

    fun tesseract(bitmap: Bitmap, mlkit: OcrRead): OcrRead {
        val base = recognizeTesseract(bitmap, TessBaseAPI.PageSegMode.PSM_AUTO, 2f)
        val label = Regex("""(?i)^(?:(?:redeem|promo|voucher|coupon)\s+)?code\s*[:：]\s*""")
        val codeLine = mlkit.lines.singleOrNull { label.containsMatchIn(it.text) } ?: return base
        val prefix = label.find(codeLine.text)?.value.orEmpty()
        val height = codeLine.bounds.height().coerceAtLeast(1)
        val exactToken = codeLine.tokens.firstOrNull {
            !label.containsMatchIn(it.text) && it.text.any(Char::isLetterOrDigit)
        }
        val tokenStart = exactToken?.bounds?.left ?: (codeLine.bounds.left +
            (codeLine.bounds.width() * prefix.length.toFloat() / codeLine.text.length.coerceAtLeast(1) * 0.9f).toInt())
        val tokenEnd = exactToken?.bounds?.right ?: codeLine.bounds.right
        val box = Rect(
            (tokenStart - height / 2).coerceAtLeast(0),
            (codeLine.bounds.top - height).coerceAtLeast(0),
            (tokenEnd + height / 2).coerceAtMost(bitmap.width),
            (codeLine.bounds.bottom + height).coerceAtMost(bitmap.height)
        )
        if (box.width() <= 0 || box.height() <= 0) return base
        val band = Bitmap.createBitmap(bitmap, box.left, box.top, box.width(), box.height())
        val retry = try {
            recognizeTesseract(band, TessBaseAPI.PageSegMode.PSM_SINGLE_WORD, 4f)
        } finally {
            band.recycle()
        }
        val translated = retry.lines.map { line ->
            line.copy(bounds = Rect(
                line.bounds.left + box.left,
                line.bounds.top + box.top,
                line.bounds.right + box.left,
                line.bounds.bottom + box.top
            ))
        }
        return OcrRead(
            TESSERACT_ID,
            (base.lines + translated).sortedWith(compareBy({ it.bounds.top }, { it.bounds.left })),
            listOf(base.fullText, retry.fullText).filter(String::isNotBlank).joinToString("\n")
        )
    }

    private fun recognizeTesseract(bitmap: Bitmap, pageMode: Int, maxScale: Float): OcrRead {
        val dataRoot = ensureTessData()
        val factor = minOf(maxScale, 1900f / maxOf(bitmap.width, bitmap.height)).coerceAtLeast(1f)
        val input = if (factor == 1f) bitmap else Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * factor).toInt(),
            (bitmap.height * factor).toInt(),
            true
        )
        val api = TessBaseAPI()
        check(api.init(dataRoot.absolutePath, "eng")) { "Tesseract init failed" }
        api.pageSegMode = pageMode
        return try {
            api.setImage(input)
            val recognized = api.utF8Text.orEmpty()
            val iterator = api.resultIterator ?: return OcrRead(TESSERACT_ID, emptyList(), "")
            val lines = mutableListOf<OcrLine>()
            val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
            try {
                iterator.begin()
                do {
                    val text = iterator.getUTF8Text(level)?.trim().orEmpty()
                    val rawBox = iterator.getBoundingRect(level)
                    val box = if (factor == 1f) rawBox else Rect(
                        (rawBox.left / factor).toInt(),
                        (rawBox.top / factor).toInt(),
                        (rawBox.right / factor).toInt(),
                        (rawBox.bottom / factor).toInt()
                    )
                    if (text.isNotBlank() && box.width() > 0 && box.height() > 0) {
                        lines += OcrLine(
                            text,
                            Rect(box.left, box.top, box.right, box.bottom),
                            (iterator.confidence(level) / 100f).coerceIn(0f, 1f)
                        )
                    }
                } while (iterator.next(level))
            } finally {
                iterator.delete()
            }
            OcrRead(
                TESSERACT_ID,
                lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left })),
                recognized.ifBlank { lines.joinToString(" ") { it.text } }
            )
        } finally {
            runCatching { api.clear() }
            api.end()
            if (input !== bitmap) input.recycle()
        }
    }

    private fun ensureTessData(): File = synchronized(CropOcr::class.java) {
        val root = File(context.filesDir, "tesseract")
        val folder = File(root, "tessdata")
        val destination = File(folder, "eng.traineddata")
        if (!folder.isDirectory && !folder.mkdirs()) error("Unable to create tessdata directory")
        val valid = destination.isFile && sha256(destination) == TESSDATA_SHA256
        if (!valid) {
            val temporary = File(folder, "eng.traineddata.tmp")
            context.assets.open("tessdata/eng.traineddata").use { input ->
                temporary.outputStream().use(input::copyTo)
            }
            check(sha256(temporary) == TESSDATA_SHA256) { "Tesseract asset checksum mismatch" }
            if (destination.exists() && !destination.delete()) error("Unable to replace tessdata")
            check(temporary.renameTo(destination)) { "Unable to install tessdata" }
        }
        return root
    }

    companion object {
        internal fun agreedPrice(digits: String, line: OcrRead, word: OcrRead): String? =
            "₹$digits".takeIf {
                digits.isNotEmpty() && digits.all(Char::isDigit) && listOf(line, word).all { read ->
                    read.fullText.trim() == digits && read.lines.singleOrNull()?.text == digits
                }
            }

        /**
         * R75: maps an ML Kit box from the (possibly upscaled) recognizer input back to the bitmap that was
         * read and clamps it to that bitmap's `[0,width]×[0,height]`. ML Kit can report a box that extends
         * past its input; coordinates outside the bitmap are meaningless, so they are clamped at ingestion
         * instead of being carried into crop evidence. A box already inside the bitmap is returned unchanged.
         */
        internal fun mlkitBoxInBitmap(raw: Rect, factor: Float, width: Int, height: Int): Rect {
            val left = if (factor == 1f) raw.left else (raw.left / factor).toInt()
            val top = if (factor == 1f) raw.top else (raw.top / factor).toInt()
            val right = if (factor == 1f) raw.right else (raw.right / factor).toInt()
            val bottom = if (factor == 1f) raw.bottom else (raw.bottom / factor).toInt()
            return Rect(
                left.coerceIn(0, width),
                top.coerceIn(0, height),
                right.coerceIn(0, width),
                bottom.coerceIn(0, height)
            )
        }

        private val BOUNDED_AMOUNT_SCALES = listOf(2, 4, 6)
        // Match the existing genuine-pixel strip without shifting or resampling the label.
        private const val POSITIONED_REREAD_BAND_HEIGHT_PX = 80

        internal fun boundedPositionedBand(
            label: OcrLine,
            lines: List<OcrLine>,
            width: Int,
            height: Int,
            leftHint: Rect? = null
        ): Rect? {
            val line = label.bounds
            if (!line.fitsInside(width, height)) return null
            if (leftHint != null && (!leftHint.fitsInside(width, height) || !Rect.intersects(line, leftHint) ||
                    leftHint.left >= line.left || leftHint.right > line.right ||
                    leftHint.top < line.top || leftHint.bottom > line.bottom)
            ) return null
            val extraHeight = (POSITIONED_REREAD_BAND_HEIGHT_PX - line.height()).coerceAtLeast(0)
            val topPadding = extraHeight / 2
            val band = Rect(
                leftHint?.left ?: line.left, line.top - topPadding, line.right, line.bottom + extraHeight - topPadding
            )
            return band.takeIf {
                it.fitsInside(width, height) && lines.none { other ->
                    other !== label && Rect.intersects(other.bounds, band)
                }
            }
        }

        internal fun boundedLogoBand(
            stack: List<OcrLine>,
            lines: List<OcrLine>,
            width: Int,
            height: Int
        ): Rect? {
            if (stack.size != 3 || stack.any { !it.bounds.fitsInside(width, height) }) return null
            val union = Rect(stack[0].bounds)
            stack.drop(1).forEach { union.union(it.bounds) }
            val band = if (union.height() >= POSITIONED_REREAD_BAND_HEIGHT_PX) union else {
                val top = union.centerY() - POSITIONED_REREAD_BAND_HEIGHT_PX / 2
                Rect(union.left, top, union.right, top + POSITIONED_REREAD_BAND_HEIGHT_PX)
            }
            return band.takeIf {
                it.fitsInside(width, height) && lines.none { line ->
                    line !in stack && Rect.intersects(line.bounds, band)
                }
            }
        }

        private fun Rect.fitsInside(width: Int, height: Int): Boolean =
            left >= 0 && top >= 0 && right <= width && bottom <= height && !isEmpty
        private val AMOUNT = Regex("""(?<![\d,])\d(?:[\d,]*\d)?(?![\d,])""")
        private val ADJACENT_CURRENCY = Regex("""[₹§?]\s*$""")
        const val MLKIT_ID = "mlkit-latin:16.0.0"
        const val TESSERACT_ID = "tess-two:9.1.0"
        const val TESSDATA_SHA256 = "c0515c9f1e0c79e1069fcc05c2b2f6a6841fb5e1082d695db160333c1154f06d"

        fun sha256(file: File): String = MessageDigest.getInstance("SHA-256")
            .digest(file.readBytes()).joinToString("") { "%02x".format(it) }

        internal fun fusedAmountGlyph(
            line: OcrLine,
            observation: GlyphEvidence.CurrencyGlyphObservation,
            tesseract: List<OcrLine>,
            sourceRange: IntRange? = null
        ): FusedAmountGlyph? {
            val amount = amountMatches(line.text).singleOrNull { sourceRange == null || it.range == sourceRange }
                ?: return null
            val first = amount.range.first
            val glyph = observation.glyphBounds
            if (amount.value.length < 2 || amount.value[1] !in '0'..'9' ||
                glyph.isEmpty || !line.bounds.contains(glyph) ||
                glyph.right > minOf(observation.nextInkBounds.left, observation.digitBounds.left)
            ) return null
            val leading = line.symbols.singleOrNull {
                it.range == first..first && it.text == amount.value[0].toString() &&
                    glyph.contains(it.bounds.centerX(), it.bounds.centerY())
            } ?: return null
            if (line.symbols.none {
                    it.range == (first + 1)..(first + 1) &&
                        it.text == amount.value[1].toString() && it.bounds == observation.digitBounds
                } || line.symbols.any { it !== leading && Rect.intersects(it.bounds, glyph) }
            ) return null
            val suffix = amount.value.drop(1)
            val witness = Regex("""^[§?]\s*${Regex.escape(suffix)}$""")
            if (tesseract.count {
                    witness.matches(it.text.trim()) && Rect.intersects(it.bounds, glyph) &&
                        Rect.intersects(it.bounds, observation.digitBounds)
                } != 1
            ) return null
            return FusedAmountGlyph(Rect(glyph), suffix)
        }

        internal fun fusedAmountBand(
            line: OcrLine,
            lines: List<OcrLine>,
            width: Int,
            height: Int
        ): Rect? {
            val box = line.bounds
            if (!box.fitsInside(width, height)) return null
            val padding = box.height() / 2
            val left = (box.left - padding).coerceAtLeast(0)
            val right = (box.right + padding).coerceAtMost(width)
            val neighbors = lines.filter { it !== line && it.bounds.left < right && it.bounds.right > left }
            val above = neighbors.map { it.bounds.bottom }.filter { it <= box.top }.maxOrNull() ?: 0
            val below = neighbors.map { it.bounds.top }.filter { it >= box.bottom }.minOrNull() ?: height
            return Rect(
                left, maxOf(box.top - padding, (above + box.top) / 2),
                right, minOf(box.bottom + padding, (below + box.bottom) / 2)
            ).takeUnless { band -> lines.any { it !== line && Rect.intersects(it.bounds, band) } }
        }

        internal fun evaluateBoundedAmountReread(
            lineIndex: Int,
            line: OcrLine,
            captures: List<BoundedAmountRereadCapture>,
            fusedGlyph: FusedAmountGlyph? = null,
            paddedForContinuation: Boolean = false,
            currencyObservation: GlyphEvidence.CurrencyGlyphObservation? = null,
            originalTesseract: List<OcrLine> = emptyList(),
            absorbedGlyph: AbsorbedCurrencyGlyph? = null
        ): BoundedAmountSupport? {
            if (paddedForContinuation && fusedGlyph != null) return null
            if (lineIndex < 0 || captures.map { it.scale } != BOUNDED_AMOUNT_SCALES) return null
            if (absorbedGlyph != null) {
                if (paddedForContinuation || fusedGlyph != null) return null
                val amount = amountMatches(line.text).singleOrNull { it.range == absorbedGlyph.amountRange } ?: return null
                val original = collapseAmountWhitespace(line.text)
                if (captures.any { read ->
                        listOf(read.mlkitText, read.tesseractAutoText, read.tesseractSparseText).any {
                            collapseAmountWhitespace(it) != original
                        }
                    }
                ) return null
                return BoundedAmountSupport(
                    lineIndex, Rect(line.bounds), line.text, amount.value, captures, absorbedGlyph = absorbedGlyph
                )
            }
            val channels = listOf<(BoundedAmountRereadCapture) -> String>(
                { it.mlkitText },
                { it.tesseractAutoText },
                { it.tesseractSparseText }
            )
            val observations = channels.map { select ->
                captures.mapNotNull { capture ->
                    amountObservation(select(capture))?.let { observation -> capture.scale to observation }
                }
            }
            val supportedByChannel = observations.map { reads ->
                reads.groupingBy { it.second.amount }.eachCount().filterValues { it >= 2 }.keys
            }
            if (supportedByChannel.any { it.size != 1 }) return null
            val amount = supportedByChannel.map { it.single() }.distinct().singleOrNull() ?: return null
            val qualifying = observations.flatten().filter { it.second.amount == amount }
            if (qualifying.size < 6) return null
            var positionedWitness: OcrLine? = null
            if (fusedGlyph == null) {
                val surroundings = qualifying.map { it.second.surrounding }.distinct()
                if (!paddedForContinuation) {
                    if (surroundings.size != 1 || surroundings.single().split(' ').count { it.isNotBlank() } < 3) {
                        return null
                    }
                } else {
                    val original = amountObservation(line.text) ?: return null
                    if (amount != original.amount || original.surrounding.count { it == ' ' } < 2 ||
                        observations.flatten().any { (_, read) -> read.amount != amount }
                    ) return null
                    val tessReads = observations.drop(1)
                    val strict = surroundings.singleOrNull() == original.surrounding &&
                        tessReads.all { reads -> reads.count { (_, read) -> read.currency in setOf('§', '?') } >= 2 }
                    if (!strict) {
                        if (observations.any { reads ->
                                reads.size != captures.size ||
                                    reads.count { (_, read) -> read.surrounding == original.surrounding } < 2
                            } || tessReads.any { reads ->
                                reads.none { (_, read) ->
                                    read.surrounding == original.surrounding && read.currency in setOf('§', '?')
                                }
                            }
                        ) return null
                        positionedWitness = positionedAmountWitness(
                            line, currencyObservation ?: return null, originalTesseract
                        ) ?: return null
                    }
                }
            } else {
                val original = amountObservation(line.text)?.surrounding ?: return null
                if (amount != fusedGlyph.amount || original.count { it == ' ' } < 2) return null

                // Extra reads can drift in spacing. They cannot add text or contribute a vote.
                val originalCharacters = original.replace(" ", "")
                if (observations.flatten().any { (_, read) ->
                        read.amount != amount || read.surrounding.replace(" ", "") != originalCharacters
                    }
                ) return null
                if (observations.withIndex().any { (channel, reads) ->
                        reads.count { (_, read) ->
                            read.surrounding == original && (channel == 0 || read.currency in setOf('§', '?'))
                        } < 2
                    }
                ) return null
            }
            return BoundedAmountSupport(
                lineIndex = lineIndex,
                lineBounds = Rect(line.bounds),
                originalText = line.text,
                amount = amount,
                captures = captures,
                fusedGlyph = fusedGlyph,
                paddedForContinuation = paddedForContinuation,
                positionedCurrencyWitness = positionedWitness
            )
        }

        private fun positionedAmountWitness(
            line: OcrLine,
            observation: GlyphEvidence.CurrencyGlyphObservation,
            tesseract: List<OcrLine>
        ): OcrLine? {
            val amount = amountMatches(line.text).singleOrNull() ?: return null
            val glyph = observation.glyphBounds
            val digit = observation.digitBounds
            if (glyph.isEmpty || digit.isEmpty || !line.bounds.contains(glyph) || !line.bounds.contains(digit) ||
                glyph.right > digit.left || line.symbols.singleOrNull {
                    it.range.first == amount.range.first && it.text == amount.value.first().toString() && it.bounds == digit
                } == null
            ) return null
            val rowCurrency = tesseract.filter { token ->
                val verticalOverlap = minOf(line.bounds.bottom, token.bounds.bottom) -
                    maxOf(line.bounds.top, token.bounds.top)
                token.bounds.left < line.bounds.right && line.bounds.left < token.bounds.right &&
                    verticalOverlap > 0 && verticalOverlap * 2 >= minOf(line.bounds.height(), token.bounds.height()) &&
                    token.text.any { it in "₹\$€£¥§?" }
            }.singleOrNull() ?: return null
            return rowCurrency.takeIf {
                Regex("""^[§?]\s*${Regex.escape(amount.value)}$""").matches(it.text.trim()) &&
                    Rect.intersects(it.bounds, glyph) && Rect.intersects(it.bounds, digit)
            }
        }

        internal fun collapseAmountWhitespace(text: String): String =
            text.trim().replace(Regex("""\s+"""), " ")

        internal fun boundedAmountEvidenceTexts(support: BoundedAmountSupport): List<String> {
            if (support.absorbedGlyph != null) return emptyList()
            val original = amountObservation(support.originalText)
            return support.captures.flatMap {
                listOf(it.mlkitText, it.tesseractAutoText, it.tesseractSparseText)
            }.filter { text ->
                if (support.positionedCurrencyWitness == null) text.isNotBlank() else {
                    val read = amountObservation(text)
                    read != null && read.amount == support.amount && read.surrounding == original?.surrounding
                }
            }
        }

        private data class AmountObservation(val amount: String, val surrounding: String, val currency: Char?)

        private fun amountMatches(text: String): List<MatchResult> = AMOUNT.findAll(text).filterNot {
            text.substring(it.range.last + 1).trimStart().startsWith('%')
        }.toList()

        private fun amountObservation(raw: String): AmountObservation? {
            val text = raw.replace(Regex("""\s+"""), " ").trim()
            val selected = amountMatches(text).singleOrNull() ?: return null
            val rawPrefix = text.substring(0, selected.range.first)
            val currency = ADJACENT_CURRENCY.find(rawPrefix)?.value?.first()
            val prefix = rawPrefix.replace(ADJACENT_CURRENCY, "")
            val surrounding = expandPresentationLigatures(
                prefix + " " + text.substring(selected.range.last + 1)
            )
                .lowercase()
                .replace(Regex("""[^\p{L}\d]+"""), " ")
                .trim()
                .replace(Regex(" +"), " ")
            return AmountObservation(selected.value, surrounding, currency)
        }

    }
}
