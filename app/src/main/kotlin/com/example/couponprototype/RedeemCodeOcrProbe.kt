package com.example.couponprototype

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.ceil
import org.json.JSONArray
import org.json.JSONObject

internal class RedeemCodeOcrProbe {
    internal data class TokenRegion(
        val line: Rect,
        val token: Rect,
        val leftNeighbor: Rect?,
        val rightNeighbor: Rect?,
        val leftMidpoint: Int?,
        val rightMidpoint: Int?,
        val finalCell: Rect
    )

    internal data class Decision(val status: RedeemCodeProbeStatus, val token: String?)

    internal data class SymbolCapture(
        val status: RedeemCodeSymbolCaptureStatus,
        val issues: List<RedeemCodeProbeSymbolIssue>,
        val symbols: List<RedeemCodeProbeSymbolEvidence>
    )

    companion object {
        internal const val TOKEN_WHITELIST =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._/+"
        private val CODE_LABEL = Regex(
            """^(?:(?:redeem|promo|voucher|coupon)\s+)?code\s*[:：]\s*""",
            RegexOption.IGNORE_CASE
        )
        internal val EXPLICIT_NO_CODE = Regex("""^NO\s+CODE\s+NEEDED$""")
        private val TOKEN = Regex("^[A-Za-z0-9._/+\\-]{3,64}$")
        private val TOKEN_CHARACTERS = TOKEN_WHITELIST.toSet()

        internal fun isCodeLabel(text: String): Boolean = CODE_LABEL.containsMatchIn(text)

        internal fun parseToken(raw: String): String? {
            val trimmed = raw.trim()
            return trimmed.takeIf { TOKEN.matches(it) && CODE_LABEL.find(it) == null }
        }

        internal fun captureSymbols(
            read: RedeemCodeProbeRawRead,
            outputWidth: Int,
            outputHeight: Int,
            finalCell: Rect,
            parsedToken: String?
        ): SymbolCapture {
            val issues = mutableListOf<RedeemCodeProbeSymbolIssue>()
            val iteratorUnavailable =
                (!read.symbolIteratorAvailable &&
                    (read.text.isNotBlank() || read.symbols.isNotEmpty())) ||
                    (read.text.isNotBlank() && read.symbols.isEmpty())
            if (iteratorUnavailable) {
                issues += RedeemCodeProbeSymbolIssue(
                    null,
                    RedeemCodeSymbolIssueCode.SYMBOL_ITERATOR_UNAVAILABLE
                )
            }
            val evidence = read.symbols.mapIndexed { index, symbol ->
                fun issue(code: RedeemCodeSymbolIssueCode) {
                    issues += RedeemCodeProbeSymbolIssue(index, code)
                }
                val codePointCount = symbol.text.codePointCount(0, symbol.text.length)
                if (codePointCount == 0) issue(RedeemCodeSymbolIssueCode.EMPTY_SYMBOL_TEXT)
                if (codePointCount > 1) {
                    issue(RedeemCodeSymbolIssueCode.MULTI_CODE_POINT_SYMBOL_TEXT)
                }
                val confidence = symbol.confidenceNative
                when {
                    confidence == null ->
                        issue(RedeemCodeSymbolIssueCode.SYMBOL_CONFIDENCE_UNAVAILABLE)
                    !confidence.isFinite() ->
                        issue(RedeemCodeSymbolIssueCode.SYMBOL_CONFIDENCE_NON_FINITE)
                    confidence < symbol.confidenceScale.minimum ||
                        confidence > symbol.confidenceScale.maximum ->
                        issue(RedeemCodeSymbolIssueCode.SYMBOL_CONFIDENCE_OUT_OF_RANGE)
                }
                val outputBounds = symbol.boundsOutput
                if (outputBounds == null) {
                    issue(RedeemCodeSymbolIssueCode.MISSING_SYMBOL_BOUNDS)
                } else {
                    if (outputBounds.width() <= 0 || outputBounds.height() <= 0) {
                        issue(RedeemCodeSymbolIssueCode.NON_POSITIVE_SYMBOL_BOUNDS)
                    }
                    if (outputBounds.left < 0 || outputBounds.top < 0 ||
                        outputBounds.right > outputWidth || outputBounds.bottom > outputHeight
                    ) {
                        issue(RedeemCodeSymbolIssueCode.SYMBOL_BOUNDS_OUT_OF_OUTPUT)
                    }
                }
                val mappedCandidate = outputBounds
                    ?.takeIf { outputWidth > 0 && outputHeight > 0 }
                    ?.let {
                        Rect(
                            finalCell.left +
                                it.left.toLong().times(finalCell.width()).div(outputWidth).toInt(),
                            finalCell.top +
                                it.top.toLong().times(finalCell.height()).div(outputHeight).toInt(),
                            finalCell.left +
                                it.right.toLong().times(finalCell.width()).div(outputWidth).toInt(),
                            finalCell.top +
                                it.bottom.toLong().times(finalCell.height()).div(outputHeight).toInt()
                        )
                    }
                val mapped = mappedCandidate?.takeIf {
                    it.width() > 0 && it.height() > 0 &&
                        it.left >= finalCell.left && it.top >= finalCell.top &&
                        it.right <= finalCell.right && it.bottom <= finalCell.bottom
                }
                if (mapped == null) {
                    issue(RedeemCodeSymbolIssueCode.SYMBOL_BOUNDS_MAPPING_FAILED)
                }
                RedeemCodeProbeSymbolEvidence(
                    text = symbol.text,
                    boundsOutput = outputBounds?.let(::Rect),
                    boundsFinalCell = mapped,
                    confidenceNative = confidence,
                    confidenceScale = symbol.confidenceScale
                )
            }
            if (parsedToken != null && read.symbols.joinToString("") { it.text } != parsedToken) {
                issues += RedeemCodeProbeSymbolIssue(
                    null,
                    RedeemCodeSymbolIssueCode.SYMBOL_SEQUENCE_MISMATCH
                )
            }
            return SymbolCapture(
                status = if (issues.isEmpty()) {
                    RedeemCodeSymbolCaptureStatus.COMPLETE
                } else {
                    RedeemCodeSymbolCaptureStatus.INCOMPLETE
                },
                issues = issues,
                symbols = evidence
            )
        }

        internal fun noLabelStatus(
            mlkitLines: List<OcrLine>,
            tesseractRawText: String
        ): RedeemCodeProbeStatus {
            val mlkitExplicit = mlkitLines.count { EXPLICIT_NO_CODE.matches(it.text) } == 1
            val tesseractExplicit = tesseractRawText.lineSequence()
                .any { EXPLICIT_NO_CODE.matches(it.trim()) }
            return if (mlkitExplicit && tesseractExplicit) {
                RedeemCodeProbeStatus.EXPLICIT_NO_CODE_TEXT_OBSERVED
            } else {
                RedeemCodeProbeStatus.CODE_LABEL_NOT_OBSERVED
            }
        }

        internal fun codeLabelStatus(lines: List<OcrLine>): RedeemCodeProbeStatus? = when (
            lines.count { CODE_LABEL.containsMatchIn(it.text) }
        ) {
            0 -> RedeemCodeProbeStatus.CODE_LABEL_NOT_OBSERVED
            1 -> null
            else -> RedeemCodeProbeStatus.CODE_LABEL_AMBIGUOUS
        }

        internal fun tokenRegion(line: OcrLine, width: Int, height: Int): TokenRegion? {
            val label = CODE_LABEL.find(line.text) ?: return null
            val suffixStart = label.range.last + 1
            var runStart = suffixStart
            while (runStart < line.text.length && line.text[runStart].isWhitespace()) runStart++
            if (runStart >= line.text.length || line.text[runStart] !in TOKEN_CHARACTERS) return null
            var runEnd = runStart
            while (runEnd < line.text.length && line.text[runEnd] in TOKEN_CHARACTERS) runEnd++
            val run = runStart until runEnd

            val suffixSymbols = line.symbols.filter { symbol ->
                symbol.range.first >= run.first && symbol.range.last <= run.last
            }
            val symbolsComplete = run.all { index ->
                suffixSymbols.any { index in it.range }
            }
            val elements = elementRanges(line)
            val tokenBounds = if (symbolsComplete) {
                union(suffixSymbols.map(OcrSymbol::bounds))
            } else {
                elements.singleOrNull { it.range == run }?.bounds?.let(::Rect)
            } ?: return null
            if (tokenBounds.width() <= 0 || tokenBounds.height() <= 0) return null

            val geometry = line.symbols.map { RangeGeometry(it.range, it.bounds) } + elements
            val leftNeighbor = geometry
                .filter { it.range.last < run.first }
                .maxWithOrNull(compareBy<RangeGeometry>({ it.range.last }, { -it.bounds.width() }))
                ?.bounds
                ?.let(::Rect)
            val rightNeighbor = geometry
                .filter { it.range.first > run.last }
                .minWithOrNull(compareBy<RangeGeometry>({ it.range.first }, { it.bounds.width() }))
                ?.bounds
                ?.let(::Rect)
            val desiredPadding = maxOf(1, tokenBounds.height() / 2)
            val leftGap = leftNeighbor?.let { tokenBounds.left - it.right }
            val rightGap = rightNeighbor?.let { it.left - tokenBounds.right }
            val leftPadding = when {
                leftGap == null -> desiredPadding
                leftGap <= 0 -> 0
                else -> minOf(desiredPadding, leftGap / 2)
            }
            val rightPadding = when {
                rightGap == null -> desiredPadding
                rightGap <= 0 -> 0
                else -> minOf(desiredPadding, rightGap / 2)
            }
            val leftMidpoint = leftGap?.let {
                if (it <= 0) tokenBounds.left else tokenBounds.left - it / 2
            }
            val rightMidpoint = rightGap?.let {
                if (it <= 0) tokenBounds.right else tokenBounds.right + it / 2
            }
            val finalCell = Rect(
                (tokenBounds.left - leftPadding).coerceAtLeast(0),
                (tokenBounds.top - desiredPadding).coerceAtLeast(0),
                (tokenBounds.right + rightPadding).coerceAtMost(width),
                (tokenBounds.bottom + desiredPadding).coerceAtMost(height)
            )
            if (finalCell.width() <= 0 || finalCell.height() <= 0) return null
            return TokenRegion(
                Rect(line.bounds),
                tokenBounds,
                leftNeighbor,
                rightNeighbor,
                leftMidpoint,
                rightMidpoint,
                finalCell
            )
        }

        internal fun decide(observations: List<RedeemCodeProbeObservation>): Decision {
            val qualifiedTokens = observations
                .filter { it.parsedToken != null }
                .groupBy { requireNotNull(it.parsedToken) }
                .mapNotNull { (token, tokenObservations) ->
                    val mlkit = tokenObservations.filter { it.engine == CropOcr.MLKIT_ID }
                    val tesseract = tokenObservations.filter {
                        it.engine == CropOcr.TESSERACT_ID
                    }
                    val accepted =
                        mlkit.map(RedeemCodeProbeObservation::variant).distinct().size >= 2 &&
                            tesseract.size >= 4 &&
                            tesseract.mapNotNull(RedeemCodeProbeObservation::pageMode).toSet() ==
                                RedeemCodeProbePageMode.entries.toSet() &&
                            tesseract.map(RedeemCodeProbeObservation::variant).distinct().size >= 2
                    token.takeIf { accepted }
                }
            return if (qualifiedTokens.size == 1) {
                Decision(RedeemCodeProbeStatus.EXACT_EVIDENCE_CANDIDATE, qualifiedTokens.single())
            } else {
                Decision(RedeemCodeProbeStatus.CODE_EVIDENCE_UNRESOLVED, null)
            }
        }

        internal fun percentile(histogram: IntArray, count: Int, percent: Int): Int {
            val target = ceil(count * percent / 100.0).toInt().coerceAtLeast(1)
            var seen = 0
            histogram.forEachIndexed { value, frequency ->
                seen += frequency
                if (seen >= target) return value
            }
            return 255
        }

        internal fun otsuThreshold(histogram: IntArray, count: Int): Int {
            var totalSum = 0L
            histogram.forEachIndexed { value, frequency -> totalSum += value.toLong() * frequency }
            var backgroundWeight = 0L
            var backgroundSum = 0L
            var bestVariance = -1.0
            var threshold = 0
            for (value in 0..255) {
                backgroundWeight += histogram[value]
                if (backgroundWeight == 0L) continue
                val foregroundWeight = count.toLong() - backgroundWeight
                if (foregroundWeight == 0L) break
                backgroundSum += value.toLong() * histogram[value]
                val backgroundMean = backgroundSum.toDouble() / backgroundWeight
                val foregroundMean = (totalSum - backgroundSum).toDouble() / foregroundWeight
                val difference = backgroundMean - foregroundMean
                val variance = backgroundWeight * foregroundWeight * difference * difference
                if (variance > bestVariance) {
                    bestVariance = variance
                    threshold = value
                }
            }
            return threshold
        }

        internal fun histogram(values: IntArray): IntArray = IntArray(256).also { result ->
            values.forEach { result[it]++ }
        }

        internal fun pixelSha256(bitmap: Bitmap): String {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val bytes = ByteBuffer.allocate(8 + pixels.size * Int.SIZE_BYTES)
                .putInt(bitmap.width)
                .putInt(bitmap.height)
            pixels.forEach(bytes::putInt)
            return MessageDigest.getInstance("SHA-256").digest(bytes.array())
                .joinToString("") { "%02x".format(it) }
        }

        private fun luminance(color: Int): Int =
            (Color.red(color) * 77 + Color.green(color) * 150 + Color.blue(color) * 29) shr 8

        private fun gray(value: Int): Int = Color.rgb(value, value, value)

        private fun union(bounds: List<Rect>): Rect? {
            if (bounds.isEmpty()) return null
            return Rect(bounds.first()).also { box -> bounds.drop(1).forEach(box::union) }
        }

        private data class RangeGeometry(val range: IntRange, val bounds: Rect)

        private fun elementRanges(line: OcrLine): List<RangeGeometry> {
            var cursor = 0
            return line.tokens.mapNotNull { token ->
                val start = line.text.indexOf(token.text, cursor)
                if (start < 0) null else {
                    cursor = start + token.text.length
                    RangeGeometry(start until cursor, token.bounds)
                }
            }
        }

        private fun Rect.offset(parent: Rect): Rect = Rect(
            left + parent.left,
            top + parent.top,
            right + parent.left,
            bottom + parent.top
        )
    }
}
