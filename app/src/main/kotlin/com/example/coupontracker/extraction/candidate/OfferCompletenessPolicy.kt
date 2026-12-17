package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.couponprototype.OcrLine
import com.example.couponprototype.ReviewPriceBand
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import kotlinx.coroutines.CancellationException

/** A complete review block must be reproducible from one contiguous group of crop rows. */
internal object OfferCompletenessPolicy {
    data class Block(val text: String, val refs: List<CandidateOcrSpanRef>, val truncated: Boolean) {
        val reviewText: String get() = if (truncated && text.endsWith("..."))
            text.dropLast(3).trimEnd() + " ..." else text
    }

    private val price = Regex("""(?i)\b(?:worth|at(?: just)?|for|only|won(?=\s+\d+\s+off\b))\s+([^\s\p{N}\p{Sc}]?([0-9]{2,6}))(?=\s|$)""")

    private fun priceSlot(rows: List<OcrLine>) = price.findAll(rows.joinToString(" ") { it.text }).singleOrNull()

    private val award = Regex("""(?i)^you(?:['’]ve| have)? won\b""")

    /** Recover a single price-bearing award even when its merchant caption was unreadable. */
    fun awardRows(lines: List<OcrLine>, available: Set<Int>): List<Int> {
        val start = lines.indices.singleOrNull { award.containsMatchIn(lines[it].text) } ?: return emptyList()
        val anchor = lines[start].bounds
        // A side logo may be interleaved in OCR order. Only follow the award column.
        val column = (start..lines.lastIndex).filter { index ->
            val box = lines[index].bounds
            box.right > anchor.left && box.left < anchor.right
        }
        val rows = mutableListOf<Int>()
        for ((position, index) in column.withIndex()) {
            val line = lines[index]
            if (index !in available || CouponOcrRoleClassifier.isOfferExcluded(line.text) ||
                CouponOcrRoleClassifier.redemptionAction(line.text) != null ||
                CandidateCropFieldResolver.hasExpiryLine(line.text)) return emptyList()
            if (index > start) {
                val above = lines[rows.last()].bounds
                if (line.bounds.top - above.bottom !in 0..maxOf(line.bounds.height(), above.height()) ||
                    line.bounds.left >= above.right || line.bounds.right <= above.left) return emptyList()
            }
            rows += index
            val next = column.getOrNull(position + 1)?.let(lines::get) ?: return emptyList()
            val gap = next.bounds.top - line.bounds.bottom
            if (gap < 0) return emptyList()
            if (gap > line.bounds.height() || CouponOcrRoleClassifier.isOfferExcluded(next.text)) {
                return if (priceSlot(rows.map(lines::get)) != null) rows else emptyList()
            }
        }
        return emptyList()
    }

    suspend fun reread(
        lines: List<OcrLine>, rows: List<Int>, width: Int, height: Int,
        read: suspend (ReviewPriceBand, String) -> String?
    ): String? {
        val selected = rows.map { lines[it] }
        val match = priceSlot(selected) ?: return null
        val token = match.groupValues[1]
        val digits = match.groupValues[2]
        val line = selected.singleOrNull { row -> row.tokens.any { it.text == token } } ?: return null
        val word = line.tokens.singleOrNull { it.text == token } ?: return null
        val bounds = Rect(word.bounds)
        if (bounds.isEmpty || !line.bounds.contains(bounds)) return null
        val index = line.tokens.indexOf(word)
        val previous = line.tokens.getOrNull(index - 1)
        val next = line.tokens.getOrNull(index + 1)
        // At the end of a row an OCR box can end inside the last numeral.
        val margin = bounds.height() / 2
        bounds.right = minOf(width, bounds.right + margin, next?.bounds?.left ?: width)
        bounds.left = maxOf(0, bounds.left - bounds.height(), previous?.bounds?.right ?: 0)
        if (!Rect(0, 0, width, height).contains(bounds) ||
            lines.any { it !== line && Rect.intersects(bounds, it.bounds) } ||
            line.tokens.any { it !== word && Rect.intersects(bounds, it.bounds) }) return null
        val value = try {
            read(ReviewPriceBand(bounds, word.bounds.left, previous?.bounds), digits)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (value != "₹$digits") return null
        return selected.joinToString(" ") { it.text }.replaceRange(requireNotNull(match.groups[1]).range, value)
    }

    /** A repeated digit can be two real characters or two engines boxing one glyph.
     * Never collapse it by string similarity. Only a fresh matching line is a hint. */
    suspend fun repeatedDigitHint(
        block: Block, refs: List<CandidateOcrSpanRef>, width: Int, height: Int,
        read: suspend (Rect, String) -> String?
    ): ReviewReading? {
        val words = block.refs
        val lines = BoundedOcrTextReconstructor.lines(words.map(CandidateOcrSpanRef::toBoxedSpan))
        val (line, pair) = lines.flatMap { row ->
            row.spanIndexes.zipWithNext().filter { (a, b) ->
                words[a].text.singleOrNull()?.isDigit() == true && words[a].text == words[b].text
            }.map { row to it }
        }.singleOrNull() ?: return null
        val digit = words[pair.first].text
        val box = Rect(line.bounds)
        val pad = box.height() / 8
        box.inset(-pad, -pad)
        val row = line.spanIndexes.map(words::get)
        if (!Rect(0, 0, width, height).contains(box) || refs.any {
                it !in row && Rect.intersects(box, Rect(it.left, it.top, it.right, it.bottom))
            }) return null
        val fresh = read(box, digit) ?: return null
        val expected = row.filterNot { it == words[pair.second] }.joinToString(" ") { it.text }
        if (fresh != expected) return null
        val text = lines.joinToString(" ") { if (it === line) fresh else it.text }
        return ReviewReading("OFFER", text, words.map { it.id })
    }

    fun find(
        refs: List<CandidateOcrSpanRef>, width: Int, code: String?, captionBottom: Int?, reviewGrid: Boolean = false
    ): Block? {
        // A border stroke can share a baseline with the first offer line. Keep every
        // price, sign and digit. Exclude only isolated edge fragments outside the body.
        val body = refs.filter { it.top > 0 && it.text.length > 1 }
        val first = body.minOfOrNull { it.top } ?: return null
        val words = refs.filterNot {
            it.top == 0 && it.text.length == 1 && it.text.single() !in "%#-/" &&
                (it.text.single().isLetter() || it.text.single().category in setOf(
                    CharCategory.DASH_PUNCTUATION, CharCategory.INITIAL_QUOTE_PUNCTUATION, CharCategory.OTHER_PUNCTUATION
                )) && (it.bottom < first || it.left == 0 || it.right == width)
        }
        val lines = BoundedOcrTextReconstructor.lines(words.map(CandidateOcrSpanRef::toBoxedSpan))
        val end = lines.indexOfFirst { Regex("""(?i)\bcode\s*[:#]""").containsMatchIn(it.text) }
        val rows = when {
            captionBottom != null -> lines.filter { it.bounds.top >= captionBottom }
            end > 0 && words.size < refs.size -> lines.take(end)
            reviewGrid && end < 0 -> {
                // Some grids have no detector-supplied caption box. The only complete
                // offer must follow an adjacent text label and run to the cell bottom.
                val start = lines.indices.singleOrNull { i ->
                    CandidateCropFieldResolver.resolve(lines[i].text, code).offer == lines[i].text
                } ?: return null
                val label = lines.getOrNull(start - 1) ?: return null
                val firstLine = lines[start]
                val height = maxOf(label.bounds.height(), firstLine.bounds.height())
                if (firstLine.bounds.top - label.bounds.bottom !in 0..height * 2 ||
                    kotlin.math.abs(label.bounds.left - firstLine.bounds.left) > height ||
                    label.text.none(Char::isLetter) || CouponOcrRoleClassifier.isOfferExcluded(label.text)) return null
                lines.drop(start)
            }
            else -> return null
        }
        if (rows.isEmpty() || rows.any { CouponOcrRoleClassifier.isOfferExcluded(it.text) ||
                CouponOcrRoleClassifier.redemptionAction(it.text) != null ||
                CandidateCropFieldResolver.hasExpiryLine(it.text) }) return null
        if (rows.zipWithNext().any { (a, b) ->
                val height = maxOf(a.bounds.height(), b.bounds.height())
                b.bounds.top - a.bounds.bottom > height || kotlin.math.abs(a.bounds.left - b.bounds.left) > height
            }) return null
        val text = rows.joinToString(" ") { it.text }
        val truncated = reviewGrid && (text.endsWith("...") || text.endsWith('…'))
        val crop = rows.joinToString("\n") { it.text }
        if (CandidateCropFieldResolver.resolve(crop, code).offer != text ||
            !truncated && !CandidateCropFieldResolver.isCompleteOffer(text, crop) ||
            CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(text, code)) return null
        return Block(text, rows.flatMap { row -> row.spanIndexes.map(words::get) }, truncated)
    }
}
