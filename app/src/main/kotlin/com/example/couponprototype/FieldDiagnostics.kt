package com.example.couponprototype

import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject

internal enum class FieldDiagnosticState { SUPPORTED, NO_VALUE_EMITTED, UNRESOLVED }

/**
 * Revision 66: typed positive absence of a printed expiry. NO_VALUE_EMITTED alone only means no ML Kit line
 * matched; NOT_PRINTED is set only by [CandidateCropFieldParser.provePrintedExpiryAbsence] on a TRUSTED crop.
 */
internal enum class ExpiryState { NOT_PRINTED }

internal enum class FieldFailureReason {
    EXPIRY_AMBIGUOUS,
    /** Revision 76: the ML Kit expiry holds a clock with no exact same-row Tesseract read of that clock. */
    EXPIRY_TIME_UNCONFIRMED,
    CODE_AMBIGUOUS,
    CODE_UNREADABLE,
    CODE_DISAGREEMENT,
    DESCRIPTION_MISSING,
    DESCRIPTION_INVALID,
    DESCRIPTION_CURRENCY_UNREAD,
    DESCRIPTION_DISAGREEMENT,
    DESCRIPTION_AMOUNT_DISAGREEMENT,
    DESCRIPTION_LINE_UNSUPPORTED,
    DESCRIPTION_CONFUSABLE_GLYPH,
    DESCRIPTION_TRAILING_INK,
    DESCRIPTION_CASE_GEOMETRY,
    DESCRIPTION_CONTINUATION_UNPROVEN,
    DESCRIPTION_WRAP_PREDECESSOR,
    DESCRIPTION_WRAP_SUCCESSOR,
    DESCRIPTION_HEADER_ECHO,
    /** Revision 70: review-only; the description carries an [AmountDispute] and no value. */
    DESCRIPTION_AMOUNT_AMBIGUOUS,
    STORE_ANCHOR_MISSING,
    STORE_AMBIGUOUS,
    STORE_MISSING,
    STORE_INVALID,
    STORE_DISAGREEMENT,
    STORE_IDENTITY_UNCONFIRMED
}

internal enum class OcrEvidenceKind {
    MLKIT_LINE,
    TESSERACT_LINE,
    TESSERACT_FULL_TEXT,
    PIXEL_CURRENCY_VETO,
    PIXEL_CURRENCY_RECOVERY,
    PIXEL_TRAILING_INK,
    /**
     * Spatial: one ML Kit confusable code glyph (`0`, `5` or letter `O`, in [OcrEvidenceRef.text]) proven by
     * same-token glyph geometry.
     */
    PIXEL_GLYPH_PROOF,
    /**
     * Spatial: one disputed letter of a description word (the letter in [OcrEvidenceRef.text]) confirmed as
     * ML Kit's read by same-crop reference glyphs (Revision 60).
     */
    PIXEL_LETTER_PROOF,
    /** Non-spatial: names one fired description withholding veto (W1..W8) in [OcrEvidenceRef.text]. */
    WITHHOLDING_VETO
}

internal data class OcrEvidenceRef(
    val kind: OcrEvidenceKind,
    val text: String? = null,
    val bounds: Rect? = null,
    val lineIndex: Int? = null
) {
    init {
        val spatial = kind != OcrEvidenceKind.TESSERACT_FULL_TEXT && kind != OcrEvidenceKind.WITHHOLDING_VETO
        require(!spatial || bounds != null)
        require(spatial || bounds == null)
        require(kind != OcrEvidenceKind.WITHHOLDING_VETO || (text != null && text.matches(Regex("W[1-8]"))))
        require(kind != OcrEvidenceKind.PIXEL_GLYPH_PROOF || text == "0" || text == "5" || text == "O")
        require(kind != OcrEvidenceKind.PIXEL_LETTER_PROOF || (text != null && text.length == 1 && text[0].isLetter()))
        require(bounds == null || (bounds.left >= 0 && bounds.top >= 0 &&
            bounds.width() > 0 && bounds.height() > 0))
    }

    fun json(): JSONObject = JSONObject()
        .put("kind", kind.name)
        .put("text", text ?: JSONObject.NULL)
        .put("bounds", bounds?.json() ?: JSONObject.NULL)
        .put("line_index", lineIndex ?: JSONObject.NULL)
}

/**
 * Revision 67: why an UNRESOLVED redeem code carries a [CodeDispute]. ENGINE_DISAGREEMENT: the ML Kit code
 * token and a same-row positioned Tesseract read have equal length and differ in 1 to 2 positions (any
 * characters). CONFUSABLE_UNPROVEN: both engines read the same token and its `O`/`0` positions are not
 * proven by the glyph proof.
 */
internal enum class CodeDisputeKind { ENGINE_DISAGREEMENT, CONFUSABLE_UNPROVEN }

internal data class CodeDisputeRead(val engine: String, val text: String) {
    init {
        require(engine == "MLKIT" || engine == "TESSERACT")
        require(text.isNotEmpty())
    }

    fun json(): JSONObject = JSONObject().put("engine", engine).put("text", text)
}

/** One disputed character: [candidates] in sorted order (no preference); [glyphBounds] in crop pixels. */
internal data class CodeDisputePosition(val index: Int, val candidates: List<Char>, val glyphBounds: Rect? = null) {
    fun json(): JSONObject = JSONObject()
        .put("index", index)
        .put("candidates", JSONArray(candidates.map(Char::toString)))
        .put("glyph_bounds", glyphBounds?.json() ?: JSONObject.NULL)
}

/**
 * Revision 67: review-only payload for a disputed redeem-code character. It never chooses a character:
 * [template] holds the agreed characters and `?` at each disputed index, the field stays UNRESOLVED,
 * and the device never writes a suggestion. [source] and [tokenRange] (the token's character range in
 * the source ML Kit line text) are not serialised; they let the pipeline add glyph boxes from the crop.
 */
internal data class CodeDispute(
    val kind: CodeDisputeKind,
    val reads: List<CodeDisputeRead>,
    val template: String,
    val positions: List<CodeDisputePosition>,
    val codeBounds: Rect,
    val source: OcrLine? = null,
    val tokenRange: IntRange? = null
) {
    init {
        require(reads.size >= 2 && reads.first().engine == "MLKIT" && reads.drop(1).all { it.engine == "TESSERACT" })
        require(reads.all { it.text.length == template.length })
        val indices = positions.map { it.index }
        require(indices.isNotEmpty() && indices == indices.distinct().sorted())
        require(indices.all { it in template.indices })
        require(template.indices.all { (template[it] == DISPUTED) == (it in indices) })
        require(template.indices.filter { it !in indices }.all { i -> reads.all { it.text[i] == template[i] } })
        positions.forEach { position ->
            val read = reads.map { it.text[position.index] }.toSet()
            when (kind) {
                CodeDisputeKind.ENGINE_DISAGREEMENT -> require(position.candidates == read.sorted() && read.size >= 2)
                CodeDisputeKind.CONFUSABLE_UNPROVEN ->
                    require(position.candidates == CONFUSABLE_O0 && read.size == 1 && read.single() in CONFUSABLE_O0)
            }
            position.glyphBounds?.let { require(codeBounds.contains(it) && it.width() > 0 && it.height() > 0) }
        }
        require(kind != CodeDisputeKind.ENGINE_DISAGREEMENT || indices.size <= MAX_ENGINE_DISPUTED)
        require(kind != CodeDisputeKind.CONFUSABLE_UNPROVEN ||
            indices == reads.first().text.indices.filter { reads.first().text[it] in CONFUSABLE_O0 })
        require(codeBounds.left >= 0 && codeBounds.top >= 0 && codeBounds.width() > 0 && codeBounds.height() > 0)
        require((source == null) == (tokenRange == null))
    }

    fun json(): JSONObject = JSONObject()
        .put("low_confidence", true)
        .put("kind", kind.name)
        .put("reads", JSONArray(reads.map(CodeDisputeRead::json)))
        .put("template", template)
        .put("positions", JSONArray(positions.map(CodeDisputePosition::json)))
        .put("code_bounds", codeBounds.json())
        .put("editable", true)
        .put("suggestion", JSONObject.NULL)

    /** Adds the glyph box of each disputed index that [boxes] measured inside [codeBounds]; never reads text. */
    fun withGlyphBounds(boxes: (OcrLine, IntRange, Set<Int>) -> Map<Int, Rect>?): CodeDispute {
        val line = source ?: return this
        val range = tokenRange ?: return this
        val measured = boxes(line, range, positions.map { it.index }.toSet()) ?: return this
        return copy(positions = positions.map { position ->
            position.copy(glyphBounds = measured[position.index]?.takeIf {
                codeBounds.contains(it) && it.width() > 0 && it.height() > 0
            })
        })
    }

    companion object {
        const val DISPUTED = '?'
        const val MAX_ENGINE_DISPUTED = 2
        val CONFUSABLE_O0 = listOf('0', 'O')

        /**
         * ENGINE_DISAGREEMENT payload, or null unless every read has the ML Kit token's length and the reads
         * differ from it in 1 to [MAX_ENGINE_DISPUTED] positions. Distinct Tesseract texts are kept in order.
         */
        fun engineDisagreement(
            mlkitToken: String,
            tesseractTexts: List<String>,
            codeBounds: Rect,
            source: OcrLine?,
            tokenRange: IntRange?
        ): CodeDispute? {
            if (!usable(codeBounds)) return null
            val texts = tesseractTexts.distinct()
            if (texts.isEmpty() || texts.any { it.length != mlkitToken.length }) return null
            val disputed = mlkitToken.indices.filter { i -> texts.any { it[i] != mlkitToken[i] } }
            if (disputed.isEmpty() || disputed.size > MAX_ENGINE_DISPUTED) return null
            if ((listOf(mlkitToken) + texts).any { DISPUTED in it }) return null
            val reads = listOf(CodeDisputeRead("MLKIT", mlkitToken)) + texts.map { CodeDisputeRead("TESSERACT", it) }
            return CodeDispute(
                CodeDisputeKind.ENGINE_DISAGREEMENT,
                reads,
                template(mlkitToken, disputed),
                disputed.map { i ->
                    CodeDisputePosition(i, (listOf(mlkitToken[i]) + texts.map { it[i] }).distinct().sorted())
                },
                Rect(codeBounds),
                source,
                tokenRange
            )
        }

        /** CONFUSABLE_UNPROVEN payload for a token both engines read identically, or null without `O`/`0`. */
        fun confusableUnproven(
            token: String,
            codeBounds: Rect,
            source: OcrLine?,
            tokenRange: IntRange?
        ): CodeDispute? {
            val disputed = token.indices.filter { token[it] in CONFUSABLE_O0 }
            if (disputed.isEmpty() || DISPUTED in token || !usable(codeBounds)) return null
            return CodeDispute(
                CodeDisputeKind.CONFUSABLE_UNPROVEN,
                listOf(CodeDisputeRead("MLKIT", token), CodeDisputeRead("TESSERACT", token)),
                template(token, disputed),
                disputed.map { CodeDisputePosition(it, CONFUSABLE_O0) },
                Rect(codeBounds),
                source,
                tokenRange
            )
        }

        private fun usable(bounds: Rect) =
            bounds.left >= 0 && bounds.top >= 0 && bounds.width() > 0 && bounds.height() > 0

        private fun template(token: String, disputed: List<Int>): String =
            String(CharArray(token.length) { if (it in disputed) DISPUTED else token[it] })
    }
}

/**
 * Revision 70: why a description amount slot is disputed. CURRENCY_UNPROVEN: both engines read the same
 * digits and at least one reads a non-`₹` mark attached to them. AMOUNT_DISAGREEMENT: equal-length digits
 * that differ in 1 to [AmountDispute.MAX_DISPUTED_DIGITS] positions.
 */
internal enum class AmountDisputeKind { CURRENCY_UNPROVEN, AMOUNT_DISAGREEMENT }

/** One disputed digit of an amount: [candidates] sorted (no preference); [glyphBounds] in crop pixels. */
internal data class AmountDigitPosition(val index: Int, val candidates: List<String>, val glyphBounds: Rect? = null) {
    fun json(): JSONObject = JSONObject()
        .put("index", index)
        .put("candidates", JSONArray(candidates))
        .put("glyph_bounds", glyphBounds?.json() ?: JSONObject.NULL)
}

/**
 * Revision 70: one amount slot `{slot}` of an [AmountDispute] template. [currencyCandidates] are sorted
 * and carry no preference: `""` (no symbol), `₹`, every explicit sign an engine read, and a fused ML Kit
 * lead digit. [digitTemplate] holds the agreed digits and `?` at each disputed index. Nothing is chosen.
 */
internal data class DisputedAmount(
    val slot: Int,
    val kind: AmountDisputeKind,
    val lineBounds: Rect,
    val amountBounds: Rect,
    val reads: List<CodeDisputeRead>,
    val currencyCandidates: List<String>,
    val digitTemplate: String,
    val positions: List<AmountDigitPosition>,
    val currencyGlyphBounds: Rect? = null
) {
    init {
        require(slot >= 1)
        require(reads.size == 2 && reads[0].engine == "MLKIT" && reads[1].engine == "TESSERACT")
        require(currencyCandidates == currencyCandidates.distinct().sorted())
        require("" in currencyCandidates && AmountDispute.RUPEE in currencyCandidates)
        require(currencyCandidates.all {
            it.isEmpty() || it == AmountDispute.RUPEE || it in AmountDispute.FOREIGN_SIGNS ||
                (it.length == 1 && it[0] in AmountDispute.FUSED_LEADS)
        })
        require(digitTemplate.matches(Regex("""[\d?][\d,?]*""")))
        val indices = positions.map { it.index }
        require(indices == indices.distinct().sorted())
        require(digitTemplate.indices.all { (digitTemplate[it] == AmountDispute.DISPUTED) == (it in indices) })
        positions.forEach { position ->
            require(position.candidates.size >= 2 && position.candidates == position.candidates.distinct().sorted())
            require(position.candidates.all { it.length == 1 && it[0].isDigit() })
            position.glyphBounds?.let { require(amountBounds.contains(it) && it.width() > 0 && it.height() > 0) }
        }
        when (kind) {
            AmountDisputeKind.CURRENCY_UNPROVEN -> require(positions.isEmpty())
            AmountDisputeKind.AMOUNT_DISAGREEMENT -> require(positions.size in 1..AmountDispute.MAX_DISPUTED_DIGITS)
        }
        require(usableBox(lineBounds) && usableBox(amountBounds))
        currencyGlyphBounds?.let { require(amountBounds.contains(it) && it.width() > 0 && it.height() > 0) }
    }

    fun json(): JSONObject = JSONObject()
        .put("slot", slot)
        .put("kind", kind.name)
        .put("line_bounds", lineBounds.json())
        .put("amount_bounds", amountBounds.json())
        .put("reads", JSONArray(reads.map(CodeDisputeRead::json)))
        .put("currency", JSONObject()
            .put("candidates", JSONArray(currencyCandidates))
            .put("glyph_bounds", currencyGlyphBounds?.json() ?: JSONObject.NULL))
        .put("digits", JSONObject()
            .put("template", digitTemplate)
            .put("positions", JSONArray(positions.map(AmountDigitPosition::json))))

    /** Ink runs the printed amount must segment into: the mark plus every digit-template character. */
    val expectedInkRuns: Int get() = 1 + digitTemplate.length

    private fun usableBox(box: Rect) = box.left >= 0 && box.top >= 0 && box.width() > 0 && box.height() > 0
}

/**
 * Revision 70: review-only payload of a description whose amounts the engines dispute. [template] is the
 * engine-agreed text with `{1}`..`{n}` for the amounts; the field stays UNRESOLVED, no value and no `₹`
 * is written, and the device never writes a suggestion.
 */
internal data class AmountDispute(val template: String, val amounts: List<DisputedAmount>) {
    init {
        require(amounts.size in 1..MAX_SLOTS)
        require(amounts.map { it.slot } == (1..amounts.size).toList())
        require(template.isNotBlank())
        require(SLOT.findAll(template).map { it.groupValues[1].toInt() }.toList() == (1..amounts.size).toList())
        require(SLOT.replace(template, "").none { it == '{' || it == '}' })
    }

    fun json(): JSONObject = JSONObject()
        .put("low_confidence", true)
        .put("field", "description")
        .put("template", template)
        .put("amounts", JSONArray(amounts.map(DisputedAmount::json)))
        .put("editable", true)
        .put("suggestion", JSONObject.NULL)

    /**
     * Adds the mark and disputed-digit boxes of each slot from [boxes] (segmentation only: the boxes of
     * [DisputedAmount.expectedInkRuns] runs inside the amount bounds, or null). Never reads or writes text.
     */
    fun withGlyphBounds(boxes: (Rect, Int) -> List<Rect>?): AmountDispute = copy(amounts = amounts.map { amount ->
        val measured = boxes(amount.amountBounds, amount.expectedInkRuns)
            ?.takeIf { runs -> runs.size == amount.expectedInkRuns && runs.all { amount.amountBounds.contains(it) && !it.isEmpty } }
            ?: return@map amount
        amount.copy(
            currencyGlyphBounds = measured[0],
            positions = amount.positions.map { it.copy(glyphBounds = measured[1 + it.index]) }
        )
    })

    companion object {
        const val DISPUTED = '?'
        const val RUPEE = "₹"
        const val MAX_SLOTS = 2
        const val MAX_DISPUTED_DIGITS = 2
        val FOREIGN_SIGNS = setOf("$", "€", "£", "¥")
        val FUSED_LEADS = setOf('7', 'I', 'R', 'T', 'Z')
        private val SLOT = Regex("""\{(\d+)\}""")
    }
}

internal data class FieldDiagnostic(
    val state: FieldDiagnosticState,
    val value: String? = null,
    val failure: FieldFailureReason? = null,
    val evidence: List<OcrEvidenceRef> = emptyList(),
    /** Revision 67: only on an UNRESOLVED code (CODE_DISAGREEMENT or CODE_AMBIGUOUS); review-only. */
    val dispute: CodeDispute? = null,
    /** Revision 70: only on an UNRESOLVED description with DESCRIPTION_AMOUNT_AMBIGUOUS; review-only. */
    val amountDispute: AmountDispute? = null
) {
    init {
        require((amountDispute != null) == (failure == FieldFailureReason.DESCRIPTION_AMOUNT_AMBIGUOUS))
        require(amountDispute == null || (state == FieldDiagnosticState.UNRESOLVED && dispute == null))
        require(dispute == null || (state == FieldDiagnosticState.UNRESOLVED &&
            (failure == FieldFailureReason.CODE_DISAGREEMENT || failure == FieldFailureReason.CODE_AMBIGUOUS)))
        when (state) {
            FieldDiagnosticState.SUPPORTED -> {
                require(!value.isNullOrBlank())
                require(failure == null)
                require(evidence.isNotEmpty())
            }
            FieldDiagnosticState.NO_VALUE_EMITTED -> {
                require(value == null)
                require(failure == null)
            }
            FieldDiagnosticState.UNRESOLVED -> {
                require(value == null)
                require(failure != null)
            }
        }
    }

    fun json(): JSONObject = JSONObject()
        .put("state", state.name)
        .put("value", value ?: JSONObject.NULL)
        .put("failure", failure?.name ?: JSONObject.NULL)
        .put("evidence", JSONArray(evidence.map(OcrEvidenceRef::json)))
        .also { json -> dispute?.let { json.put("dispute", it.json()) } }
        .also { json -> amountDispute?.let { json.put("dispute", it.json()) } }
}

internal data class CandidateFieldDiagnostics(
    val store: FieldDiagnostic,
    val description: FieldDiagnostic,
    val expiry: FieldDiagnostic,
    val redeemCode: FieldDiagnostic,
    val legacy: FieldParseResult,
    val redeemCodeState: RedeemCodeState? = null,
    val redeemCodeEvidenceText: String? = null,
    val expiryState: ExpiryState? = null
) {
    init {
        require(expiryState == null || expiry.state == FieldDiagnosticState.NO_VALUE_EMITTED)
        require(store.dispute == null && description.dispute == null && expiry.dispute == null)
        require(store.amountDispute == null && expiry.amountDispute == null && redeemCode.amountDispute == null)
        require(store.state != FieldDiagnosticState.NO_VALUE_EMITTED)
        require(description.state != FieldDiagnosticState.NO_VALUE_EMITTED)
        if (redeemCodeState == null) {
            require(redeemCodeEvidenceText == null)
        } else {
            require(redeemCode.state == FieldDiagnosticState.NO_VALUE_EMITTED)
            require(redeemCode.value == null && redeemCode.failure == null)
            require(redeemCode.evidence.any { it.kind == OcrEvidenceKind.MLKIT_LINE })
            when (redeemCodeState) {
                RedeemCodeState.NO_CODE_NEEDED -> {
                    require(redeemCodeEvidenceText == "NO CODE NEEDED")
                    require(redeemCode.evidence.any {
                        it.kind == OcrEvidenceKind.TESSERACT_LINE ||
                            it.kind == OcrEvidenceKind.TESSERACT_FULL_TEXT
                    })
                }
                RedeemCodeState.NOT_VISIBLE -> {
                    require(!redeemCodeEvidenceText.isNullOrBlank())
                    require(redeemCodeEvidenceText != "-")
                }
            }
        }
    }

    /** Revision 67: adds glyph boxes to the code's dispute payload; every field value and state is unchanged. */
    fun withCodeDisputeGlyphBounds(boxes: (OcrLine, IntRange, Set<Int>) -> Map<Int, Rect>?): CandidateFieldDiagnostics {
        val dispute = redeemCode.dispute ?: return this
        return copy(redeemCode = redeemCode.copy(dispute = dispute.withGlyphBounds(boxes)))
    }

    /** Revision 70: adds mark and digit boxes to the description's amount dispute; nothing else changes. */
    fun withAmountDisputeGlyphBounds(boxes: (Rect, Int) -> List<Rect>?): CandidateFieldDiagnostics {
        val dispute = description.amountDispute ?: return this
        return copy(description = description.copy(amountDispute = dispute.withGlyphBounds(boxes)))
    }

    private fun redeemCodeJson(): JSONObject = redeemCode.json()
        .put("code_state", redeemCodeState?.name ?: JSONObject.NULL)
        .put("evidence_text", redeemCodeEvidenceText ?: JSONObject.NULL)

    fun json(): JSONObject = JSONObject()
        .put("store", store.json())
        .put("description", description.json())
        .put("expiry", expiry.json().put("expiry_state", expiryState?.name ?: JSONObject.NULL))
        .put("redeem_code", redeemCodeJson())
        .put("legacy", JSONObject()
            .put("fields", legacy.fields?.json() ?: JSONObject.NULL)
            .put("failure", legacy.failure ?: JSONObject.NULL))
}
