package com.example.couponprototype

import android.graphics.Rect

/** Expands OCR presentation forms for comparison without changing captured text. */
internal fun expandPresentationLigatures(value: String) = value
    .replace("ﬀ", "ff")
    .replace("ﬁ", "fi")
    .replace("ﬂ", "fl")
    .replace("ﬃ", "ffi")
    .replace("ﬄ", "ffl")
    .replace("ﬅ", "st")
    .replace("ﬆ", "st")

/** Withholding vetoes in their fixed evaluation order; the first fired veto is the reported reason. */
internal enum class DescriptionVeto(val reason: FieldFailureReason) {
    W1(FieldFailureReason.DESCRIPTION_LINE_UNSUPPORTED),
    W2(FieldFailureReason.DESCRIPTION_CONFUSABLE_GLYPH),
    W3(FieldFailureReason.DESCRIPTION_TRAILING_INK),
    W4(FieldFailureReason.DESCRIPTION_CASE_GEOMETRY),
    W5(FieldFailureReason.DESCRIPTION_CONTINUATION_UNPROVEN),
    W6(FieldFailureReason.DESCRIPTION_WRAP_PREDECESSOR),
    W7(FieldFailureReason.DESCRIPTION_WRAP_SUCCESSOR),
    W8(FieldFailureReason.DESCRIPTION_HEADER_ECHO)
}

internal class FiredDescriptionVeto(val veto: DescriptionVeto, val evidence: List<OcrEvidenceRef>)

internal class DescriptionWithholdingVerdict(val fired: List<FiredDescriptionVeto>) {
    val reason: FieldFailureReason? get() = fired.firstOrNull()?.veto?.reason
    val evidence: List<OcrEvidenceRef> get() = fired.flatMap(FiredDescriptionVeto::evidence)
}

/**
 * Null-only withholding gate over a description the parser has already selected. It never edits,
 * extends or trims the emitted text or its line span: it can only withhold the value when the
 * selected lines lack structural support evidence. Each veto is independent; all fired vetoes are
 * recorded and the first one in W1..W8 order is the typed failure reason.
 *
 * Role predicates ([isControl], [isOffer]) are the parser's own existing line classes, so this gate
 * adds no vocabulary. [trailingInk] is a pixel probe that returns the bounds of ink right of a line
 * that no ML Kit line box explains; [caseGeometry] is a pixel probe for letters whose inked height
 * contradicts their emitted case (both veto-only, never text). Every fired veto adds a non-spatial
 * WITHHOLDING_VETO evidence ref naming it.
 */
internal object DescriptionWithholdingGate {
    /** W3: ink must start within this many line heights right of the final emitted line. */
    const val TRAILING_INK_REACH = 1.0
    /** W4: an emitted capital inked shorter than this fraction of the token's cap height is lower case. */
    const val UPPER_CASE_MIN_HEIGHT = 0.85
    /** W4: an emitted lower-case letter inked taller than this fraction of the cap height is upper case. */
    const val LOWER_CASE_MAX_HEIGHT = 0.95
    /** W4: ink is measured from this many line heights above the line box down to its bottom (none below). */
    const val CASE_TOP_EXPANSION = 0.15
    /** W5: the existing offer-span vertical gap, in first emitted line heights. */
    const val CONTINUATION_GAP = 2
    /** W6/W7: soft-wrap gap, in anchor line heights. */
    const val WRAP_GAP = 0.9
    const val MIN_HEIGHT_RATIO = 0.75
    const val MAX_HEIGHT_RATIO = 1.33
    /** W6: role-study header boundary; narrower (centred header) predecessors are not wrap evidence. */
    const val PREDECESSOR_MIN_WIDTH = 0.8

    const val CASE_BY_SIZE = "cosvwxz"
    /** W4: capitals that are never height references (case-by-size letters plus descending J/Q). */
    const val NON_REFERENCE_CAPITALS = "JQ"
    private val LETTER_RUN = Regex("""\p{L}+""")
    private val WHITESPACE = Regex("""\s+""")

    fun constants(): Map<String, Any> = linkedMapOf(
        "trailing_ink_reach_h" to TRAILING_INK_REACH,
        "upper_case_min_height" to UPPER_CASE_MIN_HEIGHT,
        "lower_case_max_height" to LOWER_CASE_MAX_HEIGHT,
        "continuation_gap_h" to CONTINUATION_GAP,
        "wrap_gap_h" to WRAP_GAP,
        "min_height_ratio" to MIN_HEIGHT_RATIO,
        "max_height_ratio" to MAX_HEIGHT_RATIO,
        "predecessor_min_width" to PREDECESSOR_MIN_WIDTH,
        "case_by_size_letters" to CASE_BY_SIZE,
        "non_reference_capitals" to NON_REFERENCE_CAPITALS,
        "case_top_expansion_h" to CASE_TOP_EXPANSION,
        "trailing_ink_coverage" to "ML Kit line boxes only; overlapping Tesseract boxes recorded as evidence",
        "continuation_order" to "next by top among lines overlapping the emitted block's horizontal span",
        "header_echo" to "ML Kit line not intersecting any emitted line box"
    )

    /**
     * @param lines every ML Kit line of the crop, sorted by (top, left)
     * @param emitted the selected description lines, in emission order
     * @param continuation the appended continuation line, if any
     * @param value the exact description value the parser would emit
     * @param cropHeight the crop's pixel height; when supplied, W7 also fires if the final line's
     *   successor slot is cut by the crop edge (see [successorSlotCut]). Null keeps the visible-successor test only.
     */
    fun evaluate(
        lines: List<OcrLine>,
        emitted: List<OcrLine>,
        continuation: OcrLine?,
        value: String,
        tesseract: OcrRead,
        isControl: (String) -> Boolean,
        isOffer: (String) -> Boolean,
        trailingInk: (OcrLine, List<Rect>) -> Rect? = { _, _ -> null },
        caseGeometry: (OcrLine) -> Boolean = { false },
        cropHeight: Int? = null
    ): DescriptionWithholdingVerdict {
        require(emitted.isNotEmpty())
        val segments = emitted + listOfNotNull(continuation)
        val fired = mutableListOf<FiredDescriptionVeto>()
        fun fire(veto: DescriptionVeto, evidence: List<OcrEvidenceRef>) {
            fired += FiredDescriptionVeto(veto, listOf(OcrEvidenceRef(OcrEvidenceKind.WITHHOLDING_VETO, veto.name)) + evidence)
        }

        segments.filterNot { exactPhrase(tesseract.fullText, it.text) }
            .takeIf { it.isNotEmpty() }
            ?.let { fire(DescriptionVeto.W1, refs(lines, it) + fullText(tesseract)) }

        if (LETTER_RUN.findAll(value).any { confusable(it.value) }) {
            fire(DescriptionVeto.W2, refs(lines, segments.filter { line ->
                LETTER_RUN.findAll(line.text).any { confusable(it.value) }
            }.ifEmpty { segments }))
        }

        val final = segments.last()
        trailingInk(final, lines.map { Rect(it.bounds) })?.let { ink ->
            val tesseractOverlap = tesseract.lines.filter { Rect.intersects(it.bounds, ink) }.map { line ->
                OcrEvidenceRef(
                    OcrEvidenceKind.TESSERACT_LINE,
                    line.text,
                    Rect(line.bounds),
                    tesseract.lines.indexOf(line).takeIf { it >= 0 }
                )
            }
            fire(DescriptionVeto.W3, listOf(OcrEvidenceRef(OcrEvidenceKind.PIXEL_TRAILING_INK, bounds = Rect(ink))) + tesseractOverlap)
        }

        segments.filter(caseGeometry).takeIf { it.isNotEmpty() }
            ?.let { fire(DescriptionVeto.W4, refs(lines, it)) }

        if (continuation != null && !continuationProven(lines, emitted, continuation)) {
            fire(DescriptionVeto.W5, refs(lines, listOf(continuation)))
        }

        wrapPredecessors(lines, segments, emitted.first(), isControl)
            .takeIf { it.isNotEmpty() }?.let { fire(DescriptionVeto.W6, refs(lines, it)) }

        val successors = wrapSuccessors(lines, segments, final, isControl, isOffer)
        if (successors.isNotEmpty()) {
            fire(DescriptionVeto.W7, refs(lines, successors))
        } else if (cropHeight != null && successorSlotCut(final, cropHeight)) {
            fire(DescriptionVeto.W7, refs(lines, listOf(final)))
        }

        val echoes = lines.filter { line ->
            segments.none { it === line || Rect.intersects(it.bounds, line.bounds) } && sameText(line.text, value)
        }
        if (echoes.isNotEmpty()) fire(DescriptionVeto.W8, refs(lines, echoes))
        return DescriptionWithholdingVerdict(fired)
    }

    /**
     * W1: exact case-sensitive phrase; whitespace and presentation ligatures are canonicalized,
     * boundaries apply at alphanumeric edges.
     */
    internal fun exactPhrase(haystack: String, phrase: String): Boolean {
        val needle = w1Canonical(phrase)
        if (needle.isEmpty()) return false
        val before = if (needle.first().isLetterOrDigit()) "(?<![\\p{L}\\d])" else ""
        val after = if (needle.last().isLetterOrDigit()) "(?![\\p{L}\\d])" else ""
        return Regex(before + Regex.escape(needle) + after).containsMatchIn(w1Canonical(haystack))
    }

    private fun w1Canonical(value: String) = expandPresentationLigatures(canonical(value))

    private fun canonical(value: String) = value.replace(WHITESPACE, " ").trim()

    /** W2: a non-initial I/l whose swapped reading is an equally valid token shape is unreadable. */
    internal fun confusable(token: String): Boolean = token.indices.drop(1).any { index ->
        val glyph = token[index]
        if (glyph != 'I' && glyph != 'l') return@any false
        val swapped = token.substring(0, index) + (if (glyph == 'I') 'l' else 'I') + token.substring(index + 1)
        validShape(token) && validShape(swapped)
    }

    private fun validShape(token: String): Boolean =
        token.all(Char::isUpperCase) || token.all(Char::isLowerCase) ||
            (token.first().isUpperCase() && token.drop(1).all(Char::isLowerCase))

    /**
     * W5: a continuation is the very next line in reading order, within the existing offer-span gap,
     * and not in the action-row slot (bottom-most line) or the slot directly above it, which the
     * accepted unlabelled-code role geometry assigns to codes and CTAs.
     */
    private fun continuationProven(lines: List<OcrLine>, emitted: List<OcrLine>, continuation: OcrLine): Boolean {
        val last = emitted.last()
        if (nextInDescriptionColumn(lines, emitted, descriptionColumn(emitted)) !== continuation) return false
        if (continuation.bounds.top - last.bounds.bottom > CONTINUATION_GAP * height(emitted.first())) return false
        val maxBottom = lines.maxOf { it.bounds.bottom }
        val bottomRow = lines.filter { it.bounds.bottom == maxBottom }
        if (bottomRow.any { it === continuation }) return false
        val actionTop = bottomRow.minOf { it.bounds.top }
        val above = lines.filter { line -> bottomRow.none { it === line } && line.bounds.bottom <= actionTop }
        val directlyAbove = above.maxOfOrNull { it.bounds.bottom }
            ?.let { bottom -> above.filter { it.bounds.bottom == bottom } }.orEmpty()
        return directlyAbove.none { it === continuation }
    }

    internal fun descriptionColumn(emitted: List<OcrLine>): Rect {
        val last = emitted.last().bounds
        return Rect(emitted.minOf { it.bounds.left }, last.top, emitted.maxOf { it.bounds.right }, last.bottom)
    }

    internal fun nextInDescriptionColumn(lines: List<OcrLine>, emitted: List<OcrLine>, column: Rect): OcrLine? {
        val last = emitted.last()
        return lines.firstOrNull { line ->
            emitted.none { it === line } && line.bounds.top >= last.bounds.centerY() &&
                overlapsHorizontally(line.bounds, column)
        }
    }

    /**
     * W6 wrap evidence: the lines of [anchor]'s nearest-above slot (see [wrapPredecessorSlot]) that are
     * not controls, sit within the soft-wrap gap, have a similar height and are at least
     * [PREDECESSOR_MIN_WIDTH] of the anchor's width. The parser's wrapped-headline start uses this same
     * predicate, so the selector and the gate share one wrap geometry.
     */
    internal fun wrapPredecessors(
        lines: List<OcrLine>,
        segments: List<OcrLine>,
        anchor: OcrLine,
        isControl: (String) -> Boolean
    ): List<OcrLine> = wrapPredecessorSlot(lines, segments, anchor).filter { predecessor ->
        !isControl(predecessor.text) &&
            anchor.bounds.top - predecessor.bounds.bottom <= WRAP_GAP * height(anchor) &&
            heightRatio(predecessor, anchor) in MIN_HEIGHT_RATIO..MAX_HEIGHT_RATIO &&
            predecessor.bounds.width() >= PREDECESSOR_MIN_WIDTH * anchor.bounds.width()
    }

    /**
     * W7 wrap evidence: the lines of [final]'s nearest-below slot (see [wrapSuccessorSlot]) that are not
     * controls, sit within the soft-wrap gap, have a similar height and read as an offer. The parser's
     * proven wrap successor (Revision 43) uses this same predicate, so the selector and the gate share
     * one successor geometry.
     */
    internal fun wrapSuccessors(
        lines: List<OcrLine>,
        segments: List<OcrLine>,
        final: OcrLine,
        isControl: (String) -> Boolean,
        isOffer: (String) -> Boolean
    ): List<OcrLine> = wrapSuccessorSlot(lines, segments, final).filter { successor ->
        !isControl(successor.text) &&
            successor.bounds.top - final.bounds.bottom <= WRAP_GAP * height(final) &&
            heightRatio(successor, final) in MIN_HEIGHT_RATIO..MAX_HEIGHT_RATIO &&
            isOffer(successor.text)
    }

    /** Every non-segment line whose top is the highest top below [final]'s centre in its horizontal span. */
    internal fun wrapSuccessorSlot(lines: List<OcrLine>, segments: List<OcrLine>, final: OcrLine): List<OcrLine> =
        nearestBelow(lines, segments, final)

    /**
     * W7 crop edge: the slot where a qualifying successor would sit (within [WRAP_GAP] below [final],
     * at least [MIN_HEIGHT_RATIO] of its height) ends past the crop's bottom edge, so the absence of a
     * successor is unobservable rather than proven. Uses only W7's own constants.
     */
    internal fun successorSlotCut(final: OcrLine, cropHeight: Int): Boolean =
        cropHeight < final.bounds.bottom + (WRAP_GAP + MIN_HEIGHT_RATIO) * height(final)

    /** Every non-segment line whose bottom is the lowest bottom above [anchor]'s centre in its horizontal span. */
    internal fun wrapPredecessorSlot(lines: List<OcrLine>, segments: List<OcrLine>, anchor: OcrLine): List<OcrLine> =
        nearestAbove(lines, segments, anchor)

    private fun nearestAbove(lines: List<OcrLine>, segments: List<OcrLine>, anchor: OcrLine): List<OcrLine> {
        val above = lines.filter { line ->
            segments.none { it === line } && line.bounds.bottom <= anchor.bounds.centerY() &&
                overlapsHorizontally(line.bounds, anchor.bounds)
        }
        val bottom = above.maxOfOrNull { it.bounds.bottom } ?: return emptyList()
        return above.filter { it.bounds.bottom == bottom }
    }

    private fun nearestBelow(lines: List<OcrLine>, segments: List<OcrLine>, last: OcrLine): List<OcrLine> {
        val below = lines.filter { line ->
            segments.none { it === line } && line.bounds.top >= last.bounds.centerY() &&
                overlapsHorizontally(line.bounds, last.bounds)
        }
        val top = below.minOfOrNull { it.bounds.top } ?: return emptyList()
        return below.filter { it.bounds.top == top }
    }

    private fun overlapsHorizontally(first: Rect, second: Rect) =
        first.left < second.right && second.left < first.right

    private fun height(line: OcrLine) = line.bounds.height().coerceAtLeast(1)

    private fun heightRatio(line: OcrLine, anchor: OcrLine) = line.bounds.height().toDouble() / height(anchor)

    private fun sameText(first: String, second: String) =
        canonical(first).isNotEmpty() && canonical(first).equals(canonical(second), ignoreCase = true)

    private fun refs(lines: List<OcrLine>, selected: List<OcrLine>) = selected.distinct().map { line ->
        OcrEvidenceRef(
            OcrEvidenceKind.MLKIT_LINE,
            line.text,
            Rect(line.bounds),
            lines.indexOfFirst { it === line }.takeIf { it >= 0 }
        )
    }

    private fun fullText(read: OcrRead) = OcrEvidenceRef(OcrEvidenceKind.TESSERACT_FULL_TEXT, text = read.fullText)
}
