package com.example.couponprototype

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.ceil

/** Detects a printed currency glyph that ML Kit did not read; text recovery requires independent OCR proof. */
internal object GlyphEvidence {
    private data class Mask(val box: Rect, val pixels: BooleanArray)

    internal data class CurrencyGlyphObservation(
        val glyphBounds: Rect,
        val nextInkBounds: Rect,
        val digitBounds: Rect,
        val rupeeScore: Float,
        val nearestAlternative: Char,
        val nearestAlternativeScore: Float
    )

    private val templates by lazy { glyphTemplates("₹17IRF4") }

    /** Compare a segmented mark with foreign currencies as well as digit/letter lookalikes. */
    private val amountTemplates by lazy { glyphTemplates("₹$£€¥0123456789IRFTZ") }

    fun confirmedRupee(bitmap: Bitmap, slot: DisputedAmount): Rect? {
        return confirmedRupee(bitmap, slot.amountBounds, slot.expectedInkRuns, slot.currencyGlyphBounds)
    }

    fun confirmedRupee(bitmap: Bitmap, bounds: Rect, count: Int, expected: Rect? = null): Rect? {
        if (count < 2) return null
        val measured = amountInkBoxes(bitmap, bounds, count) ?: return null
        if (expected != null && expected != measured.first()) return null
        val runs = glyphMasks(bitmap, bounds)
        if (runs.size != count) return null
        val mark = runs.first()
        if (mark.box != measured.first() || mark.box.right >= runs[1].box.left) return null
        return rupeeMark(mark)
    }

    /** Trim only a narrow intrusion connected to ink inside the previous word. */
    fun priceWindow(bitmap: Bitmap, window: ReviewPriceBand): Rect {
        val bounds = window.bounds
        val previous = window.previous ?: return bounds
        val gap = maxOf(2, bounds.height() / 6)
        if (previous.right > bounds.left || previous.right <= 0 ||
            bounds.left - previous.right > gap || window.tokenLeft <= bounds.left ||
            previous.top >= bounds.bottom || previous.bottom <= bounds.top) return bounds
        val left = previous.right - 1
        val width = minOf(window.tokenLeft - left, bounds.left - left + 2 * gap)
        if (width <= gap) return bounds
        val pixels = IntArray(width * bounds.height())
        bitmap.getPixels(pixels, 0, width, left, bounds.top, width, bounds.height())
        val light = pixels.map { (Color.red(it) * 3 + Color.green(it) * 6 + Color.blue(it)) / 10 }
        val background = light.maxOrNull() ?: return bounds
        if (background < 175) return bounds
        fun ink(x: Int, y: Int) = light[y * width + x] < background - 85
        val start = maxOf(previous.top - bounds.top, 0)
        val end = minOf(previous.bottom - bounds.top, bounds.height())
        val overhang = (1 until width).firstOrNull { x -> (0 until bounds.height()).none { y -> ink(x, y) } }
            ?: return bounds
        if (left + overhang - bounds.left !in 1..gap || overhang + gap > width ||
            (start until end).none { y -> (0 until overhang).all { x -> ink(x, y) } } ||
            (overhang until overhang + gap).any { x -> (0 until bounds.height()).any { y -> ink(x, y) } }
        ) return bounds
        return Rect(left + overhang, bounds.top, bounds.right, bounds.bottom)
    }

    /** Only the leading sign must be separate. Touching digits are read as a whole by OCR. */
    fun reviewRupee(bitmap: Bitmap, bounds: Rect): Rect? {
        val runs = glyphMasks(bitmap, bounds)
        if (runs.size < 2 || runs.first().box.left <= bounds.left ||
            runs.first().box.right >= runs[1].box.left || runs.last().box.right >= bounds.right) return null
        return rupeeMark(runs.first())
    }

    private fun rupeeMark(mark: Mask): Rect? {
        val distances = scores(mark, amountTemplates)
        val rupee = distances.getValue('₹')
        val competitor = distances.filterKeys { it != '₹' }.values.minOrNull() ?: return null
        // Keep the existing currency detector's maximum distance and separation margin.
        return mark.box.takeIf { rupee < 0.22f && competitor - rupee > 0.08f }
    }

    private fun glyphTemplates(characters: String) =
        characters.associateWith { character ->
            listOf(
                Typeface.create("sans-serif", Typeface.NORMAL),
                Typeface.create("sans-serif", Typeface.BOLD),
                Typeface.create("sans-serif-black", Typeface.NORMAL)
            ).mapNotNull { face ->
                val render = Bitmap.createBitmap(104, 104, Bitmap.Config.ARGB_8888)
                try {
                    Canvas(render).apply {
                        drawColor(Color.WHITE)
                        drawText(character.toString(), 10f, 86f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.BLACK
                            textSize = 78f
                            typeface = face
                        })
                    }
                    glyphMasks(render, Rect(0, 0, 104, 104)).singleOrNull()
                } finally {
                    render.recycle()
                }
            }
        }

    /**
     * Returns true when the pixels show a currency glyph before a digit that ML Kit did not read as `₹`
     * (no symbol, the digit itself, `@`, or a fused `7`/`I`/`R`). It never returns or rewrites text: the
     * caller may only withhold a value on this signal.
     */
    fun unreadCurrency(bitmap: Bitmap, line: OcrLine): Boolean =
        currencyObservations(bitmap, line).isNotEmpty()

    /** Bounded detail for the exact evidence consumed by [unreadCurrency] and strict parser recovery. */
    fun currencyObservations(bitmap: Bitmap, line: OcrLine): List<CurrencyGlyphObservation> {
        if (line.symbols.isEmpty() || line.text.none(Char::isDigit) ||
            Regex("""(?i)^(?:(?:redeem|promo|voucher|coupon)\s+)?code\s*[:：]""").containsMatchIn(line.text) ||
            CouponRegionDetector.EXPIRY.containsMatchIn(line.text) || '₹' in line.text
        ) return emptyList()

        val masks = glyphMasks(bitmap, line.bounds)
        val observations = mutableListOf<CurrencyGlyphObservation>()
        for ((ink, next) in masks.zipWithNext()) {
            if (next.box.left - ink.box.right > ink.box.height() / 2) continue
            val scores = scores(ink)
            val rupeeScore = scores.getValue('₹')
            val alternative = scores.filterKeys { it != '₹' }.minByOrNull { it.value } ?: continue
            if (rupeeScore >= 0.22f || alternative.value - rupeeScore <= 0.08f) continue
            val digit = line.symbols.filter { it.text.singleOrNull()?.isDigit() == true && it.bounds.centerX() >= ink.box.right }
                .minByOrNull { abs(next.box.centerX() - it.bounds.centerX()) } ?: continue
            if (abs(next.box.centerX() - digit.bounds.centerX()) > next.box.width()) continue
            val label = line.symbols.firstOrNull { ink.box.centerX() in it.bounds.left until it.bounds.right }
            val offset = digit.range.first
            val unread = label == null || label == digit || label.text == "@" ||
                label.text in setOf("7", "I", "R") && label.range.last + 1 == offset
            if (unread) observations += CurrencyGlyphObservation(
                Rect(ink.box),
                Rect(next.box),
                Rect(digit.bounds),
                rupeeScore,
                alternative.key,
                alternative.value
            )
        }
        return observations
    }

    /**
     * Returns the bounds of an ink component that starts within [DescriptionWithholdingGate.TRAILING_INK_REACH]
     * line heights right of [line], lies inside the line's vertical band, does not touch the crop border, and
     * is not covered by any OCR line box in [covered] — printed content (such as an ellipsis) that no engine
     * read. Polarity-agnostic: ink is any pixel far from the window's median luminance. Veto-only; it never
     * returns or rewrites text.
     */
    fun unexplainedTrailingInk(bitmap: Bitmap, line: OcrLine, covered: List<Rect>): Rect? {
        val height = line.bounds.height()
        if (height <= 0) return null
        val reach = (DescriptionWithholdingGate.TRAILING_INK_REACH * height).toInt()
        val window = Rect(line.bounds.right - height, line.bounds.top - height / 2,
            line.bounds.right + 2 * reach, line.bounds.bottom + height / 2)
        if (!window.intersect(0, 0, bitmap.width, bitmap.height) || window.isEmpty) return null
        val width = window.width()
        val rows = window.height()
        val pixels = IntArray(width * rows)
        bitmap.getPixels(pixels, 0, width, window.left, window.top, width, rows)
        val values = pixels.map { (Color.red(it) * 3 + Color.green(it) * 6 + Color.blue(it)) / 10 }
        val background = values.sorted()[values.size / 2]
        val ink = BooleanArray(values.size) { abs(values[it] - background) >= TRAILING_INK_CONTRAST }
        val seen = BooleanArray(values.size)
        for (start in values.indices) {
            if (!ink[start] || seen[start]) continue
            seen[start] = true
            val queue = ArrayDeque(listOf(start))
            var count = 0
            var left = width; var top = rows; var right = -1; var bottom = -1
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                val x = index % width
                val y = index / width
                count++
                left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y)
                for ((nx, ny) in listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) {
                    if (nx !in 0 until width || ny !in 0 until rows) continue
                    val next = ny * width + nx
                    if (ink[next] && !seen[next]) { seen[next] = true; queue.addLast(next) }
                }
            }
            val box = Rect(window.left + left, window.top + top, window.left + right + 1, window.top + bottom + 1)
            val touchesWindow = left == 0 || top == 0 || right == width - 1 || bottom == rows - 1
            if (count < TRAILING_INK_MIN_PIXELS || touchesWindow) continue
            if (box.left < line.bounds.right || box.left > line.bounds.right + reach) continue
            if (box.top < line.bounds.top || box.bottom > line.bounds.bottom) continue
            if (covered.any { Rect.intersects(it, box) }) continue
            return box
        }
        return null
    }

    /**
     * W4 pixel probe. ML Kit symbol boxes span the whole line height, so they only locate glyphs: each
     * symbol is measured on the inked column run that contains its centre (skipped unless that run owns
     * exactly one symbol centre). Per whitespace token, baseline = median ink bottom of unambiguous
     * capitals and cap height = baseline - their median ink top; ink is searched from
     * [DescriptionWithholdingGate.CASE_TOP_EXPANSION] line heights above the box down to its bottom.
     * True when a case-by-size letter's inked height contradicts its emitted case. Tokens without a
     * reference capital and letters without measurable ink never veto. Never returns text.
     */
    fun caseGeometryContradicts(bitmap: Bitmap, line: OcrLine): Boolean {
        val height = line.bounds.height()
        if (height <= 0 || line.symbols.isEmpty()) return false
        val box = Rect(line.bounds)
        if (!box.intersect(0, 0, bitmap.width, bitmap.height) || box.isEmpty) return false
        val top = maxOf(0, line.bounds.top - (DescriptionWithholdingGate.CASE_TOP_EXPANSION * height).toInt())
        val bottom = minOf(bitmap.height, line.bounds.bottom)
        val left = maxOf(0, line.bounds.left - 2)
        val right = minOf(bitmap.width, line.bounds.right + 2)
        val width = right - left
        val rows = bottom - top
        if (width <= 0 || rows <= 0) return false
        val pixels = IntArray(width * rows)
        bitmap.getPixels(pixels, 0, width, left, top, width, rows)
        fun luminance(x: Int, y: Int) = pixels[(y - top) * width + (x - left)].let {
            (Color.red(it) * 3 + Color.green(it) * 6 + Color.blue(it)) / 10
        }
        val background = (box.top until box.bottom).flatMap { y -> (box.left until box.right).map { x -> luminance(x, y) } }
            .sorted().let { it[it.size / 2] }
        fun ink(x: Int, y: Int) = abs(luminance(x, y) - background) >= TRAILING_INK_CONTRAST
        val columns = (left until right).filter { x -> (box.top until box.bottom).any { y -> ink(x, y) } }
        val runs = mutableListOf<IntRange>()
        for (x in columns) {
            val last = runs.lastOrNull()
            if (last != null && x - last.last <= 1) runs[runs.size - 1] = last.first..x else runs += x..x
        }
        fun owned(symbol: OcrSymbol): IntRange? {
            val run = runs.singleOrNull { symbol.bounds.centerX() in it } ?: return null
            return run.takeIf { line.symbols.count { it.bounds.centerX() in run } == 1 }
        }
        fun measure(symbol: OcrSymbol): Pair<Int, Int>? {
            val run = owned(symbol) ?: return null
            val inked = (top until bottom).filter { y -> run.any { x -> ink(x, y) } }
            return if (inked.isEmpty()) null else inked.first() to inked.last()
        }
        fun median(values: List<Int>): Double = values.sorted().let {
            if (it.size % 2 == 1) it[it.size / 2].toDouble() else (it[it.size / 2 - 1] + it[it.size / 2]) / 2.0
        }
        return Regex("""\S+""").findAll(line.text).any { token ->
            val glyphs = line.symbols.filter { symbol ->
                symbol.text.length == 1 && symbol.text[0].isLetter() &&
                    symbol.range.first >= token.range.first && symbol.range.last <= token.range.last
            }
            val caseBySize = glyphs.filter { it.text[0].lowercaseChar() in DescriptionWithholdingGate.CASE_BY_SIZE }
            val references = glyphs.filter {
                it.text[0].isUpperCase() && it.text[0].lowercaseChar() !in DescriptionWithholdingGate.CASE_BY_SIZE &&
                    it.text[0] !in DescriptionWithholdingGate.NON_REFERENCE_CAPITALS
            }.mapNotNull(::measure)
            if (caseBySize.isEmpty() || references.isEmpty()) return@any false
            val baseline = median(references.map { it.second })
            val capHeight = baseline - median(references.map { it.first })
            if (capHeight <= 0) return@any false
            caseBySize.any { symbol ->
                val inked = measure(symbol) ?: return@any false
                val letterHeight = baseline - inked.first
                if (symbol.text[0].isUpperCase()) letterHeight < DescriptionWithholdingGate.UPPER_CASE_MIN_HEIGHT * capHeight
                else letterHeight > DescriptionWithholdingGate.LOWER_CASE_MAX_HEIGHT * capHeight
            }
        }
    }

    /**
     * One ML Kit confusable code glyph (`0`, `5` or letter `O`) at token [index] confirmed by [codeDigitProofs];
     * [glyphBounds] are crop pixels.
     */
    internal data class CodeDigitProof(val index: Int, val digit: Char, val glyphBounds: Rect)

    /**
     * One-sided pixel proof for confusable ML Kit code glyphs. [token] is the code's character range in
     * [line] text and [positions] are indices into that token. Returns one proof per position, or null
     * when any position fails. Only `0`, `5` and letter `O` can be proven; letter `S` never is.
     *
     * Measurement region: the line box padded by max(2, height / 4) px, on a light background (the
     * [glyphMasks] precondition and ink rule). Glyphs are located by label-anchored ink-run order
     * (Revision 57); ML Kit symbol boxes are never used, because they drift by up to half a glyph along
     * long codes. The proof abstains unless:
     * - the left-to-right ink column runs of the whole line number exactly the non-whitespace characters
     *   of [line] text (merged, split or stray glyphs abstain);
     * - only run 0, a label glyph, touches the region edge, and only the left edge (a clipped label glyph
     *   is still one glyph; a clipped token glyph never is);
     * - the last non-whitespace character before [token] is `:` and its run is two separate marks
     *   (non-contiguous inked rows) no wider than half its ink height. This anchors the label/token
     *   boundary; a line without a colon label abstains.
     * Token character k is then the k-th run after the colon. A glyph is measured only when its ink does
     * not touch the region's top or bottom (a clipped glyph measures narrower), its inked rows are
     * contiguous, and it is at least [CODE_GLYPH_MIN_HEIGHT] px tall.
     * - `0`: ink width <= [CODE_ZERO_MAX_ROUND_CAPITAL_RATIO] x the widest same-token `C`/`G`/`Q` outside
     *   [positions]. At least one reference is required, every reference must be measurable, and each
     *   reference's ink height must be within 15% of the zero's. Digit 0 is a narrow oval; letter O is at
     *   least as wide as C/G/Q, and a monospace face (all equal) abstains.
     * - `O` (Revision 56): the same references, and ink width >= [CODE_LETTER_O_MIN_ROUND_CAPITAL_RATIO] x
     *   the widest reference AND width / height >= [CODE_LETTER_O_MIN_ASPECT]. Letter O is the widest round
     *   capital and about as wide as tall; a zero is a narrow oval in every face, so ratios between the two
     *   cuts abstain and a tall narrow glyph (a monospace zero) never proves as O.
     * - `0` and `O` without any same-token `C`/`G`/`Q` outside [positions] (Revision 59, mutual contrast):
     *   proven only together, when [positions] holds at least one glyph read `O` and one read `0`, every
     *   such glyph is measurable, every `O` has width / height >= [CODE_LETTER_O_MIN_ASPECT], and every `0`
     *   is within 15% of each `O`'s ink height and no wider than [CODE_ZERO_MAX_ROUND_CAPITAL_RATIO] x each
     *   `O`'s width. The letter is as wide as tall and the zero is a narrower oval of the same height; a
     *   face whose zero is as wide as its `O`, swapped labels, or a request with only one of the two kinds
     *   abstains. When a `C`/`G`/`Q` reference exists the two rules above apply unchanged.
     * - `5`: flat top bar. Top-band fill (top ceil(0.12 h) rows, full width) >= [CODE_FIVE_MIN_TOP_FILL]
     *   AND top-right fill (columns from 0.8 w, top ceil(0.15 h) rows) >= [CODE_FIVE_MIN_TOP_RIGHT_FILL].
     * Never returns or rewrites text.
     */
    private class CodeLineInkRuns(
        val region: Rect,
        val width: Int,
        val rows: Int,
        private val values: IntArray,
        private val threshold: Int,
        val runs: List<IntRange>
    ) {
        fun ink(x: Int, y: Int) = values[y * width + x] < threshold
    }

    /** Review only. Projected columns can touch even when their ink is disconnected. */
    fun isolatedOval(bitmap: Bitmap, text: String): Pair<Int, Rect>? {
        val index = text.indices.singleOrNull { text[it] in "O0" } ?: return null
        val w = bitmap.width
        val h = bitmap.height
        if (w > 1900 || h > 256 || text.length !in 4..64) return null
        val mask = codeLineInkRuns(bitmap, OcrLine(text, Rect(0, 0, w, h))) ?: return null
        val pending = IntArray(w * h)
        val unseen = BooleanArray(w * h) { mask.ink(it % w, it / w) }
        val boxes = mutableListOf<Rect>()
        for (start in unseen.indices) {
            if (!unseen[start]) continue
            if (boxes.size == text.length) return null
            val box = Rect()
            var size = 1
            pending[0] = start
            unseen[start] = false
            while (size > 0) {
                val p = pending[--size]
                val x = p % w
                val y = p / w
                box.union(x, y, x + 1, y + 1)
                for (row in maxOf(0, y - 1)..minOf(h - 1, y + 1)) {
                    for (col in maxOf(0, x - 1)..minOf(w - 1, x + 1)) {
                        val n = row * w + col
                        if (unseen[n]) {
                            unseen[n] = false
                            pending[size++] = n
                        }
                    }
                }
            }
            boxes += box
        }
        if (boxes.size != text.length) return null
        boxes.sortBy { it.left }
        if (boxes.zipWithNext().any { (a, b) -> a.right > b.left }) return null
        val tallest = boxes.maxOf { it.height() }
        if (boxes.indices.any { (text[it] == '-') != (boxes[it].height() * 2 < tallest) }) return null
        val glyph = boxes[index]
        if (glyph.left == 0 || glyph.top == 0 || glyph.right == w || glyph.bottom == h) return null
        return index to glyph
    }

    /** The [codeDigitProofs] measurement region and its left-to-right ink column runs (no classification). */
    private fun codeLineInkRuns(bitmap: Bitmap, line: OcrLine): CodeLineInkRuns? {
        val lineHeight = line.bounds.height()
        val pad = maxOf(CODE_GLYPH_MIN_PAD, lineHeight / 4)
        val region = Rect(line.bounds.left - pad, line.bounds.top - pad, line.bounds.right + pad, line.bounds.bottom + pad)
        if (!region.intersect(0, 0, bitmap.width, bitmap.height) || region.isEmpty) return null
        val width = region.width()
        val rows = region.height()
        val pixels = IntArray(width * rows)
        bitmap.getPixels(pixels, 0, width, region.left, region.top, width, rows)
        val values = IntArray(pixels.size) {
            (Color.red(pixels[it]) * 3 + Color.green(pixels[it]) * 6 + Color.blue(pixels[it])) / 10
        }
        val background = values.maxOrNull() ?: return null
        if (background < 175 || background - (values.minOrNull() ?: background) < 55) return null
        val threshold = background - 85
        fun ink(x: Int, y: Int) = values[y * width + x] < threshold
        val runs = mutableListOf<IntRange>()
        for (x in 0 until width) {
            if ((0 until rows).count { y -> ink(x, y) } < 2) continue
            val last = runs.lastOrNull()
            if (last != null && x - last.last <= 1) runs[runs.size - 1] = last.first..x else runs += x..x
        }
        return CodeLineInkRuns(region, width, rows, values, threshold, runs)
    }

    /**
     * Revision 67, review highlight only: the crop-pixel box of each requested token character, from the
     * same ink-run segmentation as [codeDigitProofs]. [token] is the code's character range in [line] text
     * and [positions] are token indices. Null when the run count does not equal the line's non-whitespace
     * character count or the token holds whitespace; a position whose run touches the region edge or has no
     * ink is left out. It never classifies a glyph and never returns text.
     */
    fun glyphBoxes(bitmap: Bitmap, line: OcrLine, token: IntRange, positions: Set<Int>): Map<Int, Rect>? {
        if (positions.isEmpty() || line.bounds.height() <= 0 || token.isEmpty() || token.first < 0 ||
            token.last >= line.text.length
        ) return null
        val segmentation = codeLineInkRuns(bitmap, line) ?: return null
        val characters = line.text.indices.filterNot { line.text[it].isWhitespace() }
        if (segmentation.runs.size != characters.size || token.any { line.text[it].isWhitespace() }) return null
        val start = characters.indexOf(token.first)
        if (start < 0) return null
        return positions.filter { it in 0 until token.count() }.mapNotNull { index ->
            val run = segmentation.runs[start + index]
            if (run.first == 0 || run.last == segmentation.width - 1) return@mapNotNull null
            val inked = (0 until segmentation.rows).filter { y -> run.any { x -> segmentation.ink(x, y) } }
            if (inked.isEmpty()) return@mapNotNull null
            index to Rect(
                segmentation.region.left + run.first,
                segmentation.region.top + inked.first(),
                segmentation.region.left + run.last + 1,
                segmentation.region.top + inked.last() + 1
            )
        }.toMap()
    }

    /**
     * Revision 70, review highlight only: the crop-pixel boxes of the left-to-right ink column runs inside
     * [amountBounds] (the Tesseract amount token), with the same luminance threshold and run rule as
     * [glyphBoxes]. Null unless exactly [expected] runs exist (the mark plus every amount character). It
     * never classifies a glyph and never returns text.
     */
    fun amountInkBoxes(bitmap: Bitmap, amountBounds: Rect, expected: Int): List<Rect>? {
        if (expected <= 0) return null
        val region = Rect(amountBounds)
        if (!region.intersect(0, 0, bitmap.width, bitmap.height) || region.isEmpty || region != amountBounds) return null
        val width = region.width()
        val rows = region.height()
        val pixels = IntArray(width * rows)
        bitmap.getPixels(pixels, 0, width, region.left, region.top, width, rows)
        val values = IntArray(pixels.size) {
            (Color.red(pixels[it]) * 3 + Color.green(pixels[it]) * 6 + Color.blue(pixels[it])) / 10
        }
        val background = values.maxOrNull() ?: return null
        if (background < 175 || background - (values.minOrNull() ?: background) < 55) return null
        val threshold = background - 85
        fun ink(x: Int, y: Int) = values[y * width + x] < threshold
        val runs = mutableListOf<IntRange>()
        for (x in 0 until width) {
            if ((0 until rows).count { y -> ink(x, y) } < 2) continue
            val last = runs.lastOrNull()
            if (last != null && x - last.last <= 1) runs[runs.size - 1] = last.first..x else runs += x..x
        }
        if (runs.size != expected) return null
        return runs.map { run ->
            val inked = (0 until rows).filter { y -> run.any { x -> ink(x, y) } }
            Rect(region.left + run.first, region.top + inked.first(), region.left + run.last + 1, region.top + inked.last() + 1)
        }
    }

    fun codeDigitProofs(bitmap: Bitmap, line: OcrLine, token: IntRange, positions: Set<Int>): List<CodeDigitProof>? {
        val lineHeight = line.bounds.height()
        if (positions.isEmpty() || lineHeight <= 0 || token.isEmpty() || token.last >= line.text.length) return null
        val segmentation = codeLineInkRuns(bitmap, line) ?: return null
        val region = segmentation.region
        val width = segmentation.width
        val rows = segmentation.rows
        val runs = segmentation.runs
        fun ink(x: Int, y: Int) = segmentation.ink(x, y)
        val characters = line.text.indices.filterNot { line.text[it].isWhitespace() }
        if (runs.size != characters.size || token.any { line.text[it].isWhitespace() }) return null
        val labelCount = characters.indexOf(token.first)
        if (labelCount < 1) return null
        if (runs.withIndex().any { (k, run) -> run.last == width - 1 || run.first == 0 && k != 0 }) return null
        fun inkedRows(run: IntRange) = (0 until rows).filter { y -> run.any { x -> ink(x, y) } }
        if (line.text[characters[labelCount - 1]] != ':') return null
        val colonRun = runs[labelCount - 1]
        val colonRows = inkedRows(colonRun)
        if (colonRows.isEmpty() || colonRows.last() - colonRows.first() + 1 == colonRows.size) return null
        if (colonRun.count() > 0.5 * (colonRows.last() - colonRows.first() + 1)) return null
        fun measure(tokenIndex: Int): Rect? {
            val run = runs.getOrNull(labelCount + tokenIndex) ?: return null
            val inked = inkedRows(run)
            if (inked.isEmpty() || inked.first() == 0 || inked.last() == rows - 1) return null
            if (inked.last() - inked.first() + 1 != inked.size) return null
            val glyph = Rect(region.left + run.first, region.top + inked.first(), region.left + run.last + 1,
                region.top + inked.last() + 1)
            return glyph.takeIf { it.height() >= CODE_GLYPH_MIN_HEIGHT }
        }
        fun fill(left: Int, top: Int, right: Int, bottom: Int): Double {
            var count = 0
            for (x in left until right) for (y in top until bottom) if (ink(x - region.left, y - region.top)) count++
            return count.toDouble() / ((right - left) * (bottom - top))
        }
        val hasRoundCapitalReference =
            (0 until token.count()).any { it !in positions && line.text[token.first + it] in "CGQ" }
        // Revision 59: without a C/G/Q reference, the requested letters O and zeros prove each other or abstain.
        val mutualContrast by lazy(LazyThreadSafetyMode.NONE) {
            val requested = positions.filter { it in 0 until token.count() }
            val letters = requested.filter { line.text[token.first + it] == 'O' }.map { measure(it) }
            val zeros = requested.filter { line.text[token.first + it] == '0' }.map { measure(it) }
            letters.isNotEmpty() && zeros.isNotEmpty() && letters.all { letter ->
                letter != null && letter.width().toDouble() / letter.height() >= CODE_LETTER_O_MIN_ASPECT &&
                    zeros.all { zero ->
                        zero != null &&
                            abs(zero.height() - letter.height()) <= CODE_REFERENCE_HEIGHT_TOLERANCE * letter.height() &&
                            zero.width().toDouble() / letter.width() <= CODE_ZERO_MAX_ROUND_CAPITAL_RATIO
                    }
            }
        }
        return positions.sorted().map { index ->
            if (index !in 0 until token.count()) return null
            val digit = line.text[token.first + index]
            if (digit !in "05O") return null
            val glyph = measure(index) ?: return null
            val w = glyph.width()
            val h = glyph.height()
            fun widestReference(): Int? {
                val references = (0 until token.count()).filter { it !in positions && line.text[token.first + it] in "CGQ" }
                if (references.isEmpty()) return null
                return references.maxOf { reference ->
                    val box = measure(reference) ?: return null
                    if (abs(box.height() - h) > CODE_REFERENCE_HEIGHT_TOLERANCE * h) return null
                    box.width()
                }
            }
            if (digit in "0O" && !hasRoundCapitalReference) {
                if (!mutualContrast) return null
            } else if (digit == '0') {
                val widest = widestReference() ?: return null
                if (w.toDouble() / widest > CODE_ZERO_MAX_ROUND_CAPITAL_RATIO) return null
            } else if (digit == 'O') {
                val widest = widestReference() ?: return null
                if (w.toDouble() / widest < CODE_LETTER_O_MIN_ROUND_CAPITAL_RATIO) return null
                if (w.toDouble() / h < CODE_LETTER_O_MIN_ASPECT) return null
            } else {
                val topRows = ceil(0.12 * h).toInt()
                val cornerRows = ceil(0.15 * h).toInt()
                val cornerLeft = glyph.left + (0.8 * w).toInt()
                if (cornerLeft >= glyph.right) return null
                val topFill = fill(glyph.left, glyph.top, glyph.right, glyph.top + topRows)
                val cornerFill = fill(cornerLeft, glyph.top, glyph.right, glyph.top + cornerRows)
                if (topFill < CODE_FIVE_MIN_TOP_FILL || cornerFill < CODE_FIVE_MIN_TOP_RIGHT_FILL) return null
            }
            CodeDigitProof(index, digit, glyph)
        }
    }

    /**
     * A letter-fused amount prefix at [prefixIndex] proven to be the same printed glyph as an already
     * recovered `₹` in the same crop ([referenceBounds]); [shapeDistance] is the 14x20 sample-grid XOR.
     */
    internal data class FusedCurrencyProof(
        val prefixIndex: Int,
        val glyphBounds: Rect,
        val referenceBounds: Rect,
        val shapeDistance: Float
    )

    /**
     * Revision 43 pixel proof for a letter ML Kit fused into an amount (`T4,999`): the prefix ink is the
     * same glyph as [referenceGlyph], the `₹` already recovered by the three-leg recovery on
     * [referenceLine] of the same crop. It never uses a cross-crop or font reference and never returns text.
     * Abstains unless:
     * - the text at [prefixIndex] is one letter followed by a digit, at the start of a whitespace token;
     * - re-masking [referenceLine] yields a mask whose box equals [referenceGlyph] exactly;
     * - the ink runs of [line] (the [glyphMasks] runs; ML Kit symbol boxes are never used, Revision 57)
     *   number exactly the non-whitespace characters, the prefix ink is the run at the letter's
     *   non-whitespace ordinal, the next run starts within half the prefix ink height, and the prefix ink
     *   does not touch the bitmap edge or overlap the reference glyph;
     * - width and height are each within [FUSED_CURRENCY_SIZE_TOLERANCE] px of the reference, and the
     *   sample-grid XOR is at most [FUSED_CURRENCY_MAX_SHAPE_DISTANCE].
     */
    fun fusedCurrencyProof(
        bitmap: Bitmap,
        line: OcrLine,
        prefixIndex: Int,
        referenceLine: OcrLine,
        referenceGlyph: Rect
    ): FusedCurrencyProof? {
        val text = line.text
        if (prefixIndex !in text.indices || !text[prefixIndex].isLetter() ||
            text.getOrNull(prefixIndex + 1)?.isDigit() != true ||
            prefixIndex > 0 && !text[prefixIndex - 1].isWhitespace()
        ) return null
        val reference = glyphMasks(bitmap, referenceLine.bounds).singleOrNull { it.box == referenceGlyph } ?: return null
        val masks = glyphMasks(bitmap, line.bounds)
        val characters = text.indices.filterNot { text[it].isWhitespace() }
        if (masks.size != characters.size) return null
        val ordinal = characters.indexOf(prefixIndex)
        val ink = masks.getOrNull(ordinal) ?: return null
        val next = masks.getOrNull(ordinal + 1) ?: return null
        if (next.box.left - ink.box.right > ink.box.height() / 2) return null
        if (ink.box.left <= 0 || ink.box.top <= 0 || ink.box.right >= bitmap.width || ink.box.bottom >= bitmap.height) {
            return null
        }
        if (Rect.intersects(ink.box, reference.box)) return null
        if (abs(ink.box.width() - reference.box.width()) > FUSED_CURRENCY_SIZE_TOLERANCE ||
            abs(ink.box.height() - reference.box.height()) > FUSED_CURRENCY_SIZE_TOLERANCE
        ) return null
        val distance = ink.pixels.indices.count { ink.pixels[it] != reference.pixels[it] }.toFloat() / ink.pixels.size
        if (distance > FUSED_CURRENCY_MAX_SHAPE_DISTANCE) return null
        return FusedCurrencyProof(prefixIndex, Rect(ink.box), Rect(reference.box), distance)
    }

    /**
     * One word as both engines locate it: the ML Kit [line] that holds it, the positioned Tesseract token
     * [box] on that line's row (crop pixels), and the word [text] as ML Kit reads it (letters only).
     */
    internal data class LetterWord(val line: OcrLine, val box: Rect, val text: String)

    /**
     * One disputed letter at word [index] confirmed as the ML Kit [letter] by [letterReferenceProofs].
     * [sameDistance] is the largest sample-grid XOR to a same-letter reference, [otherDistance] the smallest
     * to a reference of the letter Tesseract claims.
     */
    internal data class LetterReferenceProof(
        val index: Int,
        val letter: Char,
        val glyphBounds: Rect,
        val sameDistance: Float,
        val otherDistance: Float
    )

    /**
     * Revision 60 same-crop reference-glyph proof for a letter-level disagreement inside one word.
     * [disputed] is the word as ML Kit reads it and [claimed] the same-length word Tesseract reads in
     * [LetterWord.box]. [references] are words both engines read identically in the same crop. For every
     * position where the two reads differ, the printed glyph must be the same glyph as the crop's agreed
     * examples of the ML Kit letter and a different glyph from its agreed examples of the Tesseract letter.
     * Pure pixels: no font, template or cross-crop reference, and it never returns or rewrites text.
     *
     * Glyphs of a word are the [glyphMasks] ink runs of its line that lie inside its box widened by
     * [LETTER_WORD_BOX_PAD] px; the run count must equal the word length (the disputed word abstains
     * otherwise, a reference word is skipped). Labelled reference glyphs are the glyphs of [references]
     * plus the agreed positions of the disputed word. The proof abstains unless, for every differing
     * position with ML Kit letter x and Tesseract letter y:
     * - the disputed glyph does not touch its line box top or bottom;
     * - at least one x reference and one y reference have its size within [LETTER_REFERENCE_SIZE_TOLERANCE]
     *   px in width and height (other sizes are not comparable and are ignored), and none of those touches
     *   its own line box top or bottom;
     * - the glyph is at most [LETTER_REFERENCE_MAX_SAME_DISTANCE] from every such x reference and at least
     *   [LETTER_REFERENCE_MIN_OTHER_DISTANCE] from every such y reference (14x20 sample-grid XOR);
     * - every such x reference is at least [LETTER_REFERENCE_MIN_OTHER_DISTANCE] from every such y
     *   reference, so a face that draws the two letters alike abstains.
     */
    fun letterReferenceProofs(
        bitmap: Bitmap,
        disputed: LetterWord,
        claimed: String,
        references: List<LetterWord>
    ): List<LetterReferenceProof>? {
        val word = disputed.text
        if (word.isEmpty() || word.length != claimed.length || !word.all(Char::isLetter) || !claimed.all(Char::isLetter)) {
            return null
        }
        val positions = word.indices.filter { word[it] != claimed[it] }
        if (positions.isEmpty()) return null
        class Labelled(val letter: Char, val mask: Mask, val touchesLine: Boolean)
        val lineMasks = mutableMapOf<Rect, List<Mask>>()
        fun labelled(target: LetterWord): List<Labelled>? {
            val lineBox = Rect(target.line.bounds)
            if (!lineBox.intersect(0, 0, bitmap.width, bitmap.height) || lineBox.isEmpty) return null
            val masks = lineMasks.getOrPut(lineBox) { glyphMasks(bitmap, lineBox) }.filter {
                it.box.left >= target.box.left - LETTER_WORD_BOX_PAD && it.box.right <= target.box.right + LETTER_WORD_BOX_PAD
            }
            if (masks.size != target.text.length) return null
            return masks.mapIndexed { index, mask ->
                Labelled(target.text[index], mask, mask.box.top <= lineBox.top || mask.box.bottom >= lineBox.bottom)
            }
        }
        val own = labelled(disputed) ?: return null
        val disputedBoxes = positions.map { own[it].mask.box }
        val pool = own.filterIndexed { index, _ -> index !in positions } +
            references.filter { it.text.isNotEmpty() && it.text.all(Char::isLetter) }.flatMap { labelled(it).orEmpty() }
                .filter { reference -> disputedBoxes.none { Rect.intersects(it, reference.mask.box) } }
        fun distance(first: Mask, second: Mask) =
            first.pixels.indices.count { first.pixels[it] != second.pixels[it] }.toFloat() / first.pixels.size
        return positions.map { index ->
            val glyph = own[index]
            if (glyph.touchesLine) return null
            fun comparable(letter: Char) = pool.filter {
                it.letter == letter &&
                    abs(it.mask.box.width() - glyph.mask.box.width()) <= LETTER_REFERENCE_SIZE_TOLERANCE &&
                    abs(it.mask.box.height() - glyph.mask.box.height()) <= LETTER_REFERENCE_SIZE_TOLERANCE
            }
            val same = comparable(word[index])
            val other = comparable(claimed[index])
            if (same.isEmpty() || other.isEmpty() || (same + other).any { it.touchesLine }) return null
            val sameDistance = same.maxOf { distance(glyph.mask, it.mask) }
            val otherDistance = other.minOf { distance(glyph.mask, it.mask) }
            if (sameDistance > LETTER_REFERENCE_MAX_SAME_DISTANCE || otherDistance < LETTER_REFERENCE_MIN_OTHER_DISTANCE) {
                return null
            }
            if (same.any { x -> other.any { y -> distance(x.mask, y.mask) < LETTER_REFERENCE_MIN_OTHER_DISTANCE } }) {
                return null
            }
            LetterReferenceProof(index, word[index], Rect(glyph.mask.box), sameDistance, otherDistance)
        }
    }

    internal const val FUSED_CURRENCY_MAX_SHAPE_DISTANCE = 0.05f
    internal const val FUSED_CURRENCY_SIZE_TOLERANCE = 1

    /** Same-glyph cut: the existing same-crop glyph-equality cut (Revision 43). */
    internal const val LETTER_REFERENCE_MAX_SAME_DISTANCE = FUSED_CURRENCY_MAX_SHAPE_DISTANCE
    internal const val LETTER_REFERENCE_MIN_OTHER_DISTANCE = 0.10f
    internal const val LETTER_REFERENCE_SIZE_TOLERANCE = 1
    internal const val LETTER_WORD_BOX_PAD = 2

    internal const val CODE_ZERO_MAX_ROUND_CAPITAL_RATIO = 0.90
    internal const val CODE_LETTER_O_MIN_ROUND_CAPITAL_RATIO = 1.04
    internal const val CODE_LETTER_O_MIN_ASPECT = 0.95
    internal const val CODE_FIVE_MIN_TOP_FILL = 0.70
    internal const val CODE_FIVE_MIN_TOP_RIGHT_FILL = 0.50
    internal const val CODE_GLYPH_MIN_HEIGHT = 16
    private const val CODE_GLYPH_MIN_PAD = 2
    private const val CODE_REFERENCE_HEIGHT_TOLERANCE = 0.15

    private const val TRAILING_INK_CONTRAST = 85
    private const val TRAILING_INK_MIN_PIXELS = 3

    private fun scores(observed: Mask, alphabet: Map<Char, List<Mask>> = templates): Map<Char, Float> =
        alphabet.mapValues { (_, candidates) ->
            candidates.minOfOrNull { template ->
                val difference = observed.pixels.indices.count { observed.pixels[it] != template.pixels[it] }
                difference.toFloat() / observed.pixels.size +
                    abs(observed.box.width().toFloat() / observed.box.height() -
                        template.box.width().toFloat() / template.box.height()) * 0.25f
            } ?: 1f
        }

    private fun glyphMasks(bitmap: Bitmap, proposed: Rect): List<Mask> {
        val box = Rect(proposed)
        if (!box.intersect(0, 0, bitmap.width, bitmap.height) || box.isEmpty) return emptyList()
        val pixels = IntArray(box.width() * box.height())
        bitmap.getPixels(pixels, 0, box.width(), box.left, box.top, box.width(), box.height())
        val values = pixels.map { (Color.red(it) * 3 + Color.green(it) * 6 + Color.blue(it)) / 10 }
        val background = values.maxOrNull() ?: return emptyList()
        if (background < 175 || background - (values.minOrNull() ?: background) < 55) return emptyList()
        val width = box.width()
        val height = box.height()
        val threshold = background - 85
        fun ink(x: Int, y: Int) = values[y * width + x] < threshold
        val columns = BooleanArray(width) { x -> (0 until height).count { y -> ink(x, y) } >= 2 }
        val result = mutableListOf<Mask>()
        var left = 0
        while (left < width) {
            if (!columns[left]) { left++; continue }
            var right = left + 1
            while (right < width && columns[right]) right++
            val activeRows = (0 until height).filter { y -> (left until right).any { x -> ink(x, y) } }
            if (activeRows.isNotEmpty()) {
                val top = activeRows.first()
                val bottom = activeRows.last() + 1
                if (right - left >= 2 && bottom - top >= 6) {
                    val shape = BooleanArray(14 * 20) { index ->
                        val x = left + (((index % 14) * 2 + 1) * (right - left) / 28)
                        val y = top + (((index / 14) * 2 + 1) * (bottom - top) / 40)
                        ink(x, y)
                    }
                    result += Mask(Rect(box.left + left, box.top + top, box.left + right, box.top + bottom), shape)
                }
            }
            left = right
        }
        return result
    }
}
