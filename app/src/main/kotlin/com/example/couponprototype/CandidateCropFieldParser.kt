package com.example.couponprototype

import android.graphics.Rect
import java.util.Locale
import kotlin.math.abs

/** Pixel probe: (line, prefix index, reference line, reference glyph) -> proof or null. */
internal typealias FusedCurrencyProofProbe = (OcrLine, Int, OcrLine, Rect) -> GlyphEvidence.FusedCurrencyProof?

/** The disputed word, the same-length word Tesseract reads in its box, and the crop's engine-agreed words. */
internal typealias LetterReferenceProbe =
    (GlyphEvidence.LetterWord, String, List<GlyphEvidence.LetterWord>) -> List<GlyphEvidence.LetterReferenceProof>?

internal data class FieldParseResult(
    val fields: CouponFields? = null,
    val failure: String? = null
)

internal object CandidateCropFieldParser {
    private enum class DescriptionPath { LEXICAL, STRICT_NO_CODE, LEGACY_NO_CODE }

    private data class CompleteTesseractExpiry(
        val value: String,
        val lines: List<OcrLine>
    )

    private data class RupeeRecovery(
        val value: String,
        val line: OcrLine,
        val tesseractLines: List<OcrLine>,
        val observations: List<GlyphEvidence.CurrencyGlyphObservation>,
        val echoedGlyph: GlyphEvidence.FusedCurrencyProof? = null
    )

    private data class AppliedBoundedAmountSupport(
        val mlkit: OcrRead,
        val tesseract: OcrRead,
        val lineIndex: Int,
        val line: OcrLine,
        val directAmountLine: OcrLine?,
        val absorbedGlyph: AbsorbedCurrencyGlyph?,
        val reference: BoundedCurrencyReference?
    )

    private data class BoundedCurrencyReference(val source: OcrLine, val glyph: Rect)

    private val CODE_LABEL = Regex(
        """^(?:(?:redeem|promo|voucher|coupon)\s+)?code\s*[:：]\s*""",
        RegexOption.IGNORE_CASE
    )
    private val CODE_TOKEN = Regex("""[\p{L}\d][\p{L}\d-]{2,63}""")
    private val BARE_CODE_LABEL = Regex(
        """^(?:(?:redeem|promo|voucher|coupon)\s+)?code\s*[:：]?$""",
        RegexOption.IGNORE_CASE
    )
    /** ML Kit digit to the only Tesseract letter it may be confused with in a labelled code. */
    private val CONFUSABLE_CODE_DIGITS = setOf('5' to 'S', '0' to 'O')
    private const val LETTER_WORD_MIN_LENGTH = 4
    private const val LETTER_WORD_MAX_DISPUTED = 2
    private const val LETTER_ROW_SLACK = 3
    private val OFFER = Regex(
        """(?:₹\s*\d|\d\s*%|\b\d+\s+at\s+\d+|\b\d+\s+OFF\b)|\b(?:free|cashback|bonus|up\s+to|upto|flat|buy\s+any)\b""",
        RegexOption.IGNORE_CASE
    )
    private val OFFER_DETAIL = Regex(
        """^(?:\d{1,3}\s*%\s+offer\s*,\s*)?(?:min\s+order\s*:\s*\S.*|minimum\s+order\s+\S.*)$""",
        RegexOption.IGNORE_CASE
    )
    private val ABOUT = Regex("""^About\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val NO_CODE = Regex("""^NO\s+CODE\s+NEEDED$""", RegexOption.IGNORE_CASE)
    private const val EXPLICIT_NO_CODE_TEXT = "NO CODE NEEDED"
    private const val EXPIRED_ACTION_TEXT = "ALREADY EXPIRED"
    private val TERMS_HEADER = Regex("""^terms and conditions$""", RegexOption.IGNORE_CASE)
    private const val DECIMAL_RATING = """\d[.,]\d{1,2}"""
    private val RATING_ONLY = Regex("""^\s*(?:[★☆*]\s*)?$DECIMAL_RATING\s*$""")
    private val FUSED_RATING_ECHO = Regex("""(.+?\S)($DECIMAL_RATING)""")
    private val MARKED_RATING_ECHO = Regex("""(.+?)\s+[★☆*]\s*($DECIMAL_RATING)""")
    private val FUSED_STAR_RATING_ROW = Regex("""(.*\S)\s+($DECIMAL_RATING)""")
    private val RATING_VALUE = Regex(DECIMAL_RATING)
    private val RATING_SUFFIX = Regex("""(?:^|\s)(?:[★☆*]\s*)?\d[.,]\d{1,2}\s*$""")
    private val TRAILING_MERCHANT_RATING = Regex("""\s+(?:[★☆*]\s*)?\d[.,]\d{1,2}\s*$""")
    private val SUPPORTED_RATING_ECHO_SUFFIX =
        Regex("""\s+(?:(?:[★☆*•·]|\p{So}|[tT])\s*)?\d[.,]\d{1,2}\s*$""")
    private val ENDS_IN_DECIMAL_RATING = Regex("""$DECIMAL_RATING\s*$""")
    /** Two or more single-spaced letters-only words, each starting with an upper-case letter. */
    private val CAPITALISED_PHRASE = Regex("""^\p{Lu}\p{L}*(?: \p{Lu}\p{L}*)+$""")
    private const val PHRASE_JOINERS = "-/&'’_"
    private val CONTINUATION_TEXT = Regex("""[\p{L}][\p{L} .&'-]{1,99}""")
    private val LOGO_GLYPH_PREFIX = Regex("""^[\p{Lu}]\s+.*""")
    private val LEADING_IDENTITY_GLYPHS = Regex("""^[^\p{L}\d]+""")
    private val TRAILING_IDENTITY_GLYPHS = Regex("""[^\p{L}\d]+$""")
    private val IDENTITY_TEXT = Regex("""^[\p{L}\d][\p{L}\d .&'_\-]*[\p{L}\d]$""")
    private val CODE_LIKE = Regex("""^(?=.*\p{L})(?=.*\d)[\p{L}\d-]{4,64}$""")
    private val LETTER_ONLY_CODE_PRESENCE = Regex("""^\p{Lu}{4,64}$""")
    /** The only same-row sibling texts of a terminal action that are footer controls (Revisions 51, 55). */
    private val FOOTER_CONTROL_TEXTS = setOf("details", "offer details")
    private val INLINE_CODE_LABEL = Regex("""\bcode\s*[:：]""", RegexOption.IGNORE_CASE)
    private val CODE_REVEAL_PROMPT = Regex("""\b(?:reveal|show|view|copy|see)\b.*\bcode\b""", RegexOption.IGNORE_CASE)
    private val EXPIRY_SPAN = Regex(
        """\b(?:already\s+expired|expires?\s+(?:today|tomorrow)|expires?\s+in\s+\d+\s+(?:minutes?|hours?|days?|weeks?|months?)|expires?\s+at\s+\d{1,2}:\d{2}(?:\s*[ap]\.?m\.?)?|(?:expires?(?:\s+on)?|valid\s+(?:until|till|through))\s+(?:(?:\d{1,2}(?:st|nd|rd|th)?\s+\p{L}{3,9}|\p{L}{3,9}\s+\d{1,2}(?:st|nd|rd|th)?)(?:,?\s+\d{4})?|\d{1,4}[./-]\d{1,2}[./-]\d{1,4})(?:(?:,\s*|\s+at\s+)\d{1,2}:\d{2}(?:\s*[ap]\.?m\.?)?)?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val RELATIVE_DURATION_WITH_O = Regex(
        """\b(expires?\s+in\s+)([\dOo]+)(\s+(?:minutes?|hours?|days?|weeks?|months?))\b""",
        RegexOption.IGNORE_CASE
    )
    private val COMPACT_DURATION = Regex("""\d{1,3}[dh]""")
    private const val EXPIRY_ABSENCE_MONTHS =
        "jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec|january|february|march|april|june|" +
            "july|august|september|october|november|december"
    /**
     * Revision 66 item 4: any generic expiry cue (cue word, compact duration, date or clock shape) in either
     * engine blocks [ExpiryState.NOT_PRINTED]. Generic English words only; no brand, ID or layout rule.
     */
    private val EXPIRY_ABSENCE_CUE_WORD = Regex(
        """expir|valid|\btill\b|until|\bends?\b|\bleft\b|\bdays?\b|\bhrs?\b|\bhours?\b|\bmins?\b|minutes?|today|tomorrow""",
        RegexOption.IGNORE_CASE
    )
    private val EXPIRY_ABSENCE_CUE_DURATION = Regex("""\b\d{1,3}\s?[dhm]\b""", RegexOption.IGNORE_CASE)
    private val EXPIRY_ABSENCE_CUE_DATE = Regex(
        """\b\d{1,2}(?:st|nd|rd|th)?\s+(?:$EXPIRY_ABSENCE_MONTHS)\b|\b(?:$EXPIRY_ABSENCE_MONTHS)\s+\d{1,2}\b|\b\d{1,4}[./-]\d{1,2}[./-]\d{1,4}\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXPIRY_ABSENCE_CUE_CLOCK = Regex("""\b\d{1,2}:\d{2}\b""")
    private const val EXPIRY_ABSENCE_MIN_TOKEN_ALNUM = 2
    private val ASCII_DIGIT_RUN = Regex("""[0-9]+""")
    private const val STORE_IDENTITY_FORBIDDEN = "%₹\$<>"

    private val CONFUSABLE_AMOUNT = Regex("""[¥§?“”]\s*(\d[\d,]*)""")
    private val DIGIT_RUN = Regex("""(?<![\d,])\d(?:[\d,]*\d)?""")
    private val LETTER_FUSED_AMOUNT = Regex("""(?<![\p{L}\d])\p{L}\d[\d,]*""")
    private val CURRENCY_RECOVERY_CONFLICTS = setOf('₹', '$', '€', '£', '¥', '§', '?', '“', '”', '\'', '"')

    /**
     * Parses deterministic fields from one crop. [unreadCurrency] withholds an unsupported printed
     * currency glyph. [currencyObservations] may restore only a pixel-proven `₹` whose amount and
     * surrounding line are independently supported by positioned Tesseract evidence.
     * [trailingInk] and [caseGeometry] are the same kind of veto-only pixel signals for unread ink right
     * of the final description line and for letters inked in the other case (see [DescriptionWithholdingGate]).
     */
    fun parse(
        mlkit: OcrRead,
        tesseract: OcrRead,
        cropWidth: Int,
        unreadCurrency: (OcrLine) -> Boolean = { false },
        trailingInk: (OcrLine, List<Rect>) -> Rect? = { _, _ -> null },
        caseGeometry: (OcrLine) -> Boolean = { false },
        unlabelledCode: FieldDiagnostic? = null,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation> = { emptyList() },
        boundedAmountSupport: BoundedAmountSupport? = null,
        codeDigitProof: (OcrLine, IntRange, Set<Int>) -> List<GlyphEvidence.CodeDigitProof>? = { _, _, _ -> null },
        cropHeight: Int? = null,
        fusedCurrencyProof: FusedCurrencyProofProbe = { _, _, _, _ -> null }
    ): FieldParseResult = parseWithBoundedAmountEvidence(
        mlkit,
        tesseract,
        cropWidth,
        unreadCurrency,
        trailingInk,
        caseGeometry,
        unlabelledCode,
        currencyObservations,
        boundedAmountSupport,
        null,
        codeDigitProof,
        cropHeight,
        fusedCurrencyProof
    )

    private fun parseWithBoundedAmountEvidence(
        mlkit: OcrRead,
        tesseract: OcrRead,
        cropWidth: Int,
        unreadCurrency: (OcrLine) -> Boolean,
        trailingInk: (OcrLine, List<Rect>) -> Rect?,
        caseGeometry: (OcrLine) -> Boolean,
        unlabelledCode: FieldDiagnostic?,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>,
        boundedAmountSupport: BoundedAmountSupport?,
        boundedAmountW1Support: AppliedBoundedAmountSupport?,
        codeDigitProof: (OcrLine, IntRange, Set<Int>) -> List<GlyphEvidence.CodeDigitProof>?,
        cropHeight: Int?,
        fusedCurrencyProof: FusedCurrencyProofProbe,
        confirmedWord: ConfirmedLetterWord? = null
    ): FieldParseResult {
        // Revisions 60 and 61: set only by [diagnostics] after the letter proof made the description SUPPORTED.
        // Its read replaces the Tesseract read for the verification of the selected description, and its store
        // read may serve the store rule under [confirmedWordStore]; nothing else sees it.
        val descriptionRead = confirmedWord?.read ?: tesseract
        if (boundedAmountSupport != null) {
            val baseline = parse(
                mlkit, tesseract, cropWidth, unreadCurrency, trailingInk, caseGeometry,
                unlabelledCode, currencyObservations, codeDigitProof = codeDigitProof,
                cropHeight = cropHeight, fusedCurrencyProof = fusedCurrencyProof
            )
            if (baseline.failure != amountRereadFailure(boundedAmountSupport).name) return baseline
            val adjusted = applyBoundedAmountSupport(
                mlkit, tesseract, boundedAmountSupport, cropWidth, currencyObservations
            ) ?: return baseline
            return parseWithBoundedAmountEvidence(
                adjusted.mlkit, adjusted.tesseract, cropWidth, unreadCurrency, trailingInk, caseGeometry,
                unlabelledCode, currencyObservations, null, adjusted, codeDigitProof, cropHeight,
                fusedCurrencyProof
            )
        }
        val lines = mlkit.lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val actionBounds = uniqueActionBounds(lines)
        val ctaY = actionBounds?.centerY() ?: Int.MAX_VALUE
        val expiry = lines.mapNotNull { expirySpan(it, tesseract.lines) }.distinct()
        if (expiry.size > 1) return FieldParseResult(failure = "EXPIRY_AMBIGUOUS")
        val expiryValue = expiry.singleOrNull()
        if (expiryValue != null && conflictingCompleteTesseractExpiries(expiryValue, tesseract.lines).isNotEmpty()) {
            return FieldParseResult(failure = "EXPIRY_AMBIGUOUS")
        }

        val codeLines = lines.filter { CODE_LABEL.containsMatchIn(it.text) }
        if (codeLines.size > 1) return FieldParseResult(failure = "CODE_AMBIGUOUS")
        val labelledToken = codeLines.singleOrNull()?.let { line ->
            labelledCodeToken(line) ?: return FieldParseResult(failure = "CODE_UNREADABLE")
        }
        val labelledCode = labelledToken?.first
        val code = labelledCode ?: acceptedUnlabelledCode(lines, unlabelledCode)?.value
        if (labelledToken != null) {
            labelledCodeProof(codeLines.single(), labelledToken.first, labelledToken.second, tesseract, codeDigitProof)
                .failure?.let { return FieldParseResult(failure = it.name) }
        } else if (code != null && hasVisuallyAmbiguousO0(code)) {
            return FieldParseResult(failure = "CODE_AMBIGUOUS")
        }

        val beforeCta = lines.filter {
            it.bounds.centerY() < ctaY &&
                CouponRegionDetector.EXPIRY.find(it.text) == null &&
                !CODE_LABEL.containsMatchIn(it.text) &&
                !it.text.matches(Regex("""^\s*(?:[★☆*]\s*)?\d[.,]\d{1,2}\s*$"""))
        }
        val storeLexicalOfferLine = beforeCta.firstOrNull {
            OFFER.containsMatchIn(offerRoleText(it, tesseract, currencyObservations))
        }
        val storeStrictNoCodeLine = if (storeLexicalOfferLine == null) {
            standaloneNoCodeDescription(lines, beforeCta, tesseract)
        } else null
        val storeLegacyNoCodeLine = beforeCta
            .takeIf { lines.any { line -> NO_CODE.matches(line.text) } }
            ?.getOrNull(1)
        val storeOfferLine = storeLexicalOfferLine ?: storeStrictNoCodeLine ?: storeLegacyNoCodeLine

        val descriptionBeforeCta = beforeTermsHeader(beforeCta)
        val descriptionScopeLines = linesBeforeTermsHeader(lines, beforeCta)
        val lexicalOfferLine = descriptionBeforeCta.firstOrNull {
            OFFER.containsMatchIn(offerRoleText(it, tesseract, currencyObservations))
        }
        val strictNoCodeLine = if (lexicalOfferLine == null) {
            standaloneNoCodeDescription(descriptionScopeLines, descriptionBeforeCta, tesseract)
        } else null
        val legacyNoCodeLine = descriptionBeforeCta
            .takeIf { descriptionScopeLines.any { line -> NO_CODE.matches(line.text) } }
            ?.getOrNull(1)
        val offerLine = lexicalOfferLine
            ?: strictNoCodeLine
            ?: legacyNoCodeLine
            ?: return FieldParseResult(failure = "DESCRIPTION_MISSING")
        val descriptionPath = when {
            lexicalOfferLine != null -> DescriptionPath.LEXICAL
            strictNoCodeLine != null -> DescriptionPath.STRICT_NO_CODE
            else -> DescriptionPath.LEGACY_NO_CODE
        }
        val detail = lines.any { ABOUT.matches(it.text) }
        val spanOfferLines = offerSpan(offerLine, descriptionBeforeCta, detail, cropWidth)
        val storeAnchorLine = storeLexicalOfferLine ?: storeLegacyNoCodeLine ?: storeOfferLine ?: offerLine
        val storeAnchorLast = storeOfferLine?.let { selected ->
            if (storeAnchorLine === selected) offerSpan(selected, beforeCta, detail, cropWidth).last() else {
                offerSpan(storeAnchorLine, beforeCta, detail, cropWidth).last()
            }
        } ?: spanOfferLines.last()
        val structuredDetail = descriptionScopeLines.dropWhile { it != offerLine }.drop(1).firstOrNull()
            ?.takeIf { line ->
                OFFER_DETAIL.matches(line.text.trim()) &&
                    line.bounds.top - offerLine.bounds.bottom <= offerLine.bounds.height() * 2 &&
                    abs(line.bounds.left - offerLine.bounds.left) <=
                    maxOf(offerLine.bounds.height() * 3, cropWidth / 3)
            }
        val fusedPair = if (descriptionPath == DescriptionPath.LEXICAL && structuredDetail == null) {
            proveFusedCurrencyPair(offerLine, tesseract, currencyObservations, fusedCurrencyProof)
        } else null
        val checkedWrap = withProvenWrapSuccessor(
            lines,
            descriptionBeforeCta,
            withWrappedHeadlineStart(
                lines, descriptionBeforeCta, spanOfferLines, descriptionPath, structuredDetail, tesseract, fusedPair
            ),
            descriptionPath,
            structuredDetail,
            tesseract,
            currencyObservations,
            fusedCurrencyProof,
            boundedAmountW1Support.takeIf { fusedPair == null }
        )
        val descriptionOfferLines = checkedWrap.lines
        val descriptionLines = structuredDetail?.let { listOf(offerLine, it) } ?: descriptionOfferLines
        val description = descriptionLines.joinToString(" ") { it.text }
            .replace(Regex("""\s+\*"""), "*")
            .trim()
            .replace(Regex("""\*+"""), "*")
        val continuationAction = continuationActionBounds(lines, descriptionLines.last(), descriptionPath, actionBounds)
        val legacyContinuation = continuationLine(
            lines,
            descriptionBeforeCta,
            descriptionOfferLines,
            description,
            tesseract,
            continuationAction,
            stopAtNoCode = false
        ).takeIf { structuredDetail == null }
        val markerStoppedContinuation = continuationLine(
            lines,
            descriptionBeforeCta,
            descriptionOfferLines,
            description,
            tesseract,
            continuationAction,
            stopAtNoCode = true
        ).takeIf { structuredDetail == null }
        val continuationLine = when (descriptionPath) {
            DescriptionPath.LEGACY_NO_CODE -> legacyContinuation
            DescriptionPath.STRICT_NO_CODE -> markerStoppedContinuation
            DescriptionPath.LEXICAL -> if (
                standaloneNoCodeBoundary(
                    lines,
                    markerStoppedContinuation ?: descriptionLines.last()
                ) == true
            ) markerStoppedContinuation else legacyContinuation
        }
        val rawDescription = listOfNotNull(description, continuationLine?.text?.trim()).joinToString(" ")
        val rupeeRecovery = applyFusedPair(rawDescription, descriptionLines, fusedPair) ?: recoverRupee(
            rawDescription,
            descriptionLines,
            descriptionRead,
            currencyObservations,
            allowTwoOnSelectedLine = true
        )
        val provenFused = provenFusedCurrencies(descriptionLines, rupeeRecovery, descriptionRead, fusedCurrencyProof) +
            listOfNotNull(checkedWrap.trailingPrice)
        val supportedDescription = withProvenCurrencies(rupeeRecovery?.value ?: rawDescription, provenFused)
        if (supportedDescription.length !in 4..450 || supportedDescription.none(Char::isLetter)) {
            return FieldParseResult(failure = "DESCRIPTION_INVALID")
        }
        currencyVetoAfterRecovery(
            supportedDescription, descriptionLines, descriptionRead, unreadCurrency, rupeeRecovery, boundedAmountW1Support
        )?.let { return FieldParseResult(failure = it) }
        if (wordSupport(supportedDescription, descriptionRead.fullText) < 0.45f) {
            return FieldParseResult(failure = "DESCRIPTION_DISAGREEMENT")
        }
        if (!amountsAgree(supportedDescription, descriptionRead.fullText)) {
            return FieldParseResult(failure = "DESCRIPTION_AMOUNT_DISAGREEMENT")
        }
        withholdingForCurrencyRecovery(
            lines,
            descriptionLines,
            continuationLine,
            supportedDescription,
            descriptionRead,
            trailingInk,
            caseGeometry,
            rupeeRecovery,
            boundedAmountW1Support,
            cropHeight,
            provenFused.map { it.line }
        )
            .reason?.let { return FieldParseResult(failure = it.name) }

        fun selectStoreWith(read: OcrRead) = selectStore(
            beforeCta,
            storeAnchorLine,
            lines,
            descriptionLines,
            supportedDescription,
            read,
            continuationLine
        )
        val rawStoreSelection = selectStoreWith(tesseract)
        val storeSelection = confirmedWordStore(rawStoreSelection, confirmedWord, ::selectStoreWith) ?: rawStoreSelection
        val store = storeSelection.value
            ?: return FieldParseResult(failure = requireNotNull(storeSelection.failure).name)

        return FieldParseResult(CouponFields(store, supportedDescription, expiryValue, code))
    }

    /**
     * Observability-only view of the same rules used by [parse]. Each field is resolved independently so
     * an earlier legacy failure cannot erase diagnostic evidence for a later field. This result has no
     * admission or persistence authority; [legacy] remains the exact aggregate parser result.
     */
    fun diagnostics(
        mlkit: OcrRead,
        tesseract: OcrRead,
        cropWidth: Int,
        unreadCurrency: (OcrLine) -> Boolean = { false },
        trailingInk: (OcrLine, List<Rect>) -> Rect? = { _, _ -> null },
        caseGeometry: (OcrLine) -> Boolean = { false },
        unlabelledCode: FieldDiagnostic? = null,
        allowPositiveCodeAbsence: Boolean = false,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation> = { emptyList() },
        boundedAmountSupport: BoundedAmountSupport? = null,
        codeDigitProof: (OcrLine, IntRange, Set<Int>) -> List<GlyphEvidence.CodeDigitProof>? = { _, _, _ -> null },
        cropHeight: Int? = null,
        fusedCurrencyProof: FusedCurrencyProofProbe = { _, _, _, _ -> null },
        letterReferenceProof: LetterReferenceProbe? = null
    ): CandidateFieldDiagnostics = diagnosticsWithBoundedAmountEvidence(
        mlkit,
        tesseract,
        cropWidth,
        unreadCurrency,
        trailingInk,
        caseGeometry,
        unlabelledCode,
        allowPositiveCodeAbsence,
        currencyObservations,
        boundedAmountSupport,
        null,
        codeDigitProof,
        cropHeight,
        fusedCurrencyProof,
        letterReferenceProof
    )

    private fun diagnosticsWithBoundedAmountEvidence(
        mlkit: OcrRead,
        tesseract: OcrRead,
        cropWidth: Int,
        unreadCurrency: (OcrLine) -> Boolean,
        trailingInk: (OcrLine, List<Rect>) -> Rect?,
        caseGeometry: (OcrLine) -> Boolean,
        unlabelledCode: FieldDiagnostic?,
        allowPositiveCodeAbsence: Boolean,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>,
        boundedAmountSupport: BoundedAmountSupport?,
        boundedAmountW1Support: AppliedBoundedAmountSupport?,
        codeDigitProof: (OcrLine, IntRange, Set<Int>) -> List<GlyphEvidence.CodeDigitProof>?,
        cropHeight: Int?,
        fusedCurrencyProof: FusedCurrencyProofProbe,
        letterReferenceProof: LetterReferenceProbe?
    ): CandidateFieldDiagnostics {
        if (boundedAmountSupport != null) {
            // The baseline keeps the letter proof so that it equals the first-pass result it stands for; the
            // amount-adjusted pass below never combines the two bounded proofs.
            val baseline = diagnostics(
                mlkit, tesseract, cropWidth, unreadCurrency, trailingInk, caseGeometry,
                unlabelledCode, allowPositiveCodeAbsence, currencyObservations, codeDigitProof = codeDigitProof,
                cropHeight = cropHeight, fusedCurrencyProof = fusedCurrencyProof,
                letterReferenceProof = letterReferenceProof
            )
            if (baseline.description.failure != amountRereadFailure(boundedAmountSupport)) return baseline
            val adjusted = applyBoundedAmountSupport(
                mlkit, tesseract, boundedAmountSupport, cropWidth, currencyObservations
            ) ?: return baseline
            return diagnosticsWithBoundedAmountEvidence(
                adjusted.mlkit, adjusted.tesseract, cropWidth, unreadCurrency, trailingInk, caseGeometry,
                unlabelledCode, allowPositiveCodeAbsence, currencyObservations, null, adjusted, codeDigitProof,
                cropHeight, fusedCurrencyProof, null
            )
        }
        val lines = mlkit.lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val ctaY = uniqueActionBounds(lines)?.centerY() ?: Int.MAX_VALUE
        val expiry = resolveExpiry(lines, tesseract)
        val structure = resolveDescriptionStructure(
            lines, ctaY, cropWidth, tesseract, currencyObservations, fusedCurrencyProof, boundedAmountW1Support
        )
        val selection = structure?.descriptionSelection
        val descriptionParts = selection?.let { describe(it, lines, tesseract) }
        val continuationLine = descriptionParts?.continuation
        fun describedWith(read: OcrRead) = if (selection == null || descriptionParts == null) {
            unresolved(FieldFailureReason.DESCRIPTION_MISSING)
        } else {
            resolveDescription(
                selection,
                descriptionParts,
                lines,
                read,
                unreadCurrency,
                trailingInk,
                caseGeometry,
                currencyObservations,
                boundedAmountW1Support,
                cropHeight,
                fusedCurrencyProof
            )
        }
        val firstDescription = describedWith(tesseract)
        // Revision 60: one description word whose disputed letters the pixels confirm. The lines, the
        // continuation and every other field are selected from the raw Tesseract read; only the
        // verification of the already selected description sees the reconciled full text, and the second
        // pass is kept only when it is SUPPORTED.
        val confirmedWord = if (letterReferenceProof != null && boundedAmountW1Support == null &&
            selection != null && firstDescription.failure == FieldFailureReason.DESCRIPTION_LINE_UNSUPPORTED
        ) {
            confirmedDescriptionWord(
                lines, selection.descriptionLines + listOfNotNull(continuationLine), tesseract, letterReferenceProof
            )
        } else null
        val confirmedDescription = confirmedWord?.let { word ->
            describedWith(word.read).takeIf { it.state == FieldDiagnosticState.SUPPORTED }?.let { second ->
                second.copy(
                    evidence = second.evidence.map {
                        if (it.kind == OcrEvidenceKind.TESSERACT_FULL_TEXT) fullTextRef(tesseract) else it
                    } + letterProofRefs(lines, word)
                )
            }
        }
        val description = confirmedDescription ?: firstDescription
        val confirmedForOtherFields = confirmedWord?.takeIf { confirmedDescription != null }
        // The description never reads the code result; it runs first so positive absence can
        // bound code-shaped header artwork by the verified description's top (Revision 35).
        val descriptionBounds = description.takeIf { it.state == FieldDiagnosticState.SUPPORTED }
            ?.evidence?.filter { it.kind == OcrEvidenceKind.MLKIT_LINE }?.mapNotNull { it.bounds }
        val descriptionTop = descriptionBounds?.minOfOrNull { it.top }
        val code = resolveCode(
            lines, tesseract, unlabelledCode, allowPositiveCodeAbsence, codeDigitProof, descriptionTop,
            descriptionBounds?.maxOfOrNull { it.bottom }
        )
        val store = resolveStore(structure, lines, tesseract, description, continuationLine, confirmedForOtherFields)
        return CandidateFieldDiagnostics(
            store = store,
            description = description,
            expiry = expiry,
            redeemCode = code.diagnostic,
            legacy = parseWithBoundedAmountEvidence(
                mlkit,
                tesseract,
                cropWidth,
                unreadCurrency,
                trailingInk,
                caseGeometry,
                unlabelledCode,
                currencyObservations,
                null,
                boundedAmountW1Support,
                codeDigitProof,
                cropHeight,
                fusedCurrencyProof,
                confirmedForOtherFields
            ),
            redeemCodeState = code.state,
            redeemCodeEvidenceText = code.evidenceText
        )
    }

    /** Revision 70: the review-only amount template of one crop, and its description evidence. */
    internal data class AmountReviewTemplate(val dispute: AmountDispute, val evidence: List<OcrEvidenceRef>)

    private class AmountRowToken(val text: String, val bounds: Rect?)

    private sealed class AmountSlotRead {
        class Slot(
            val kind: AmountDisputeKind,
            val mlkit: String,
            val tesseract: String,
            val currency: List<String>,
            val digits: String,
            val positions: List<AmountDigitPosition>
        ) : AmountSlotRead()
        object ProvenForeign : AmountSlotRead()
    }

    private class AmountSlotPair(val mlkitIndex: Int, val tesseract: AmountRowToken, val read: AmountSlotRead)

    private class AmountRow(
        val line: OcrLine,
        val mlkitTokens: List<String>,
        val tesseractTokens: List<AmountRowToken>,
        val slots: List<AmountSlotPair>
    )

    private val AMOUNT_REVIEW_ACTION_PHRASE = Regex(
        """^(?:(?:claim|redeem|join|buy|shop|book|use|order) now|view products|choose|already expired)""",
        RegexOption.IGNORE_CASE
    )
    private val AMOUNT_REVIEW_TOKEN = Regex("""^(\D{0,2}?)(\d[\d,]*)$""")
    private val AMOUNT_REVIEW_WORD_PREFIX = Regex("""\p{L}{2,}""")
    /** Arithmetic and joiner signs are never currency marks (`+150` keeps its sign as agreed text). */
    private val AMOUNT_REVIEW_JOINERS = setOf('+', '-', '–', '×', 'x')
    private val AMOUNT_REVIEW_SPACE = Regex("""\s+""")
    private val AMOUNT_REVIEW_LOCKED_NUMBER = Regex("""[+\-–]?\d[\d,]*""")
    private val AMOUNT_REVIEW_LOCK_JOINERS = setOf('+', '-', '–')

    /**
     * Revision 70 (Amendment 1), review-only: when the description is still DESCRIPTION_MISSING after every
     * reread and the expiry is SUPPORTED, the description becomes UNRESOLVED DESCRIPTION_AMOUNT_AMBIGUOUS
     * with an [AmountDispute] built by [amountReviewTemplate]; otherwise [diagnostics] is returned
     * unchanged. No value, no `₹`, no store and no legacy field changes. Called once, as the last TRUSTED
     * diagnostics step.
     */
    internal fun amountReviewDescription(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics,
        cropWidth: Int,
        cropHeight: Int
    ): CandidateFieldDiagnostics {
        val description = diagnostics.description
        if (description.state != FieldDiagnosticState.UNRESOLVED ||
            description.failure != FieldFailureReason.DESCRIPTION_MISSING ||
            diagnostics.expiry.state != FieldDiagnosticState.SUPPORTED
        ) return diagnostics
        // A payload that fails its own invariants is dropped: the diagnostics stay exactly as they were.
        val review = try {
            amountReviewTemplate(mlkit, tesseract, cropWidth, cropHeight)
        } catch (_: IllegalArgumentException) {
            null
        } ?: return diagnostics
        return diagnostics.copy(
            description = FieldDiagnostic(
                FieldDiagnosticState.UNRESOLVED,
                failure = FieldFailureReason.DESCRIPTION_AMOUNT_AMBIGUOUS,
                evidence = review.evidence,
                amountDispute = review.dispute
            )
        )
    }

    /**
     * Revision 70 (Amendment 1) review-only template builder. It never feeds an automatic description,
     * and it uses no `offerSpan`, R27 wrap, action-uniqueness or ML Kit block id.
     * 1. Header: exactly one ML Kit line matches [CouponRegionDetector.EXPIRY].
     * 2. Scope: the lines below the header, in reading order, up to the first structural row (a rating
     *    row, a line sharing a row with a rating-only line, a code label, or a line starting with an action
     *    phrase); without a structural row there is no payload.
     * 3. Anchor: the first scope line holding an amount slot (see [amountSlot]).
     * 4. Block: scope lines within one anchor height of the anchor's left edge, grown up and down while the
     *    vertical gap is at most the adjacent line's height.
     * 5. The block's first top is at least twice its height from the crop top (cut headline).
     * 6. On every block line, the ML Kit and positioned Tesseract tokens outside the slots are equal under
     *    [supportKey]; a proven foreign sign (both engines) rejects.
     * 7. Template = the block's ML Kit tokens, each slot replaced by `{n}`; 1..2 slots; no brace of its own.
     */
    internal fun amountReviewTemplate(
        mlkit: OcrRead,
        tesseract: OcrRead,
        cropWidth: Int,
        cropHeight: Int
    ): AmountReviewTemplate? {
        val lines = mlkit.lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val header = lines.filter { CouponRegionDetector.EXPIRY.containsMatchIn(it.text) }.singleOrNull() ?: return null
        val scope = mutableListOf<OcrLine>()
        var closed = false
        for (line in lines) {
            if (line.bounds.top <= header.bounds.bottom) continue
            if (isAmountReviewStructuralRow(line, lines)) {
                closed = true
                break
            }
            scope += line
        }
        if (!closed) return null
        val rows = scope.associateWith { amountRow(it, tesseract) }
        val anchor = scope.firstOrNull { rows.getValue(it).slots.isNotEmpty() } ?: return null
        val column = scope.filter { abs(it.bounds.left - anchor.bounds.left) <= anchor.bounds.height() }
        val anchorIndex = column.indexOf(anchor)
        val block = mutableListOf(anchor)
        var above = anchorIndex - 1
        while (above >= 0 && block.first().bounds.top - column[above].bounds.bottom <= block.first().bounds.height()) {
            block.add(0, column[above--])
        }
        var below = anchorIndex + 1
        while (below < column.size && column[below].bounds.top - block.last().bounds.bottom <= column[below].bounds.height()) {
            block += column[below++]
        }
        if (block.first().bounds.top < 2 * block.first().bounds.height()) return null

        return pairedAmounts(mlkit, tesseract, cropWidth, cropHeight, block, rows)
    }

    /** A currency veto already identifies the offer. Never search the rest of the crop for a price. */
    internal fun reviewAmounts(candidate: CandidateResult): AmountDispute? {
        val description = candidate.diagnostics.description
        val lines = description.evidence.filter { it.kind == OcrEvidenceKind.MLKIT_LINE }.map { ref ->
            candidate.mlkit.lines.getOrNull(ref.lineIndex ?: return null)?.takeIf {
                it.text == ref.text && it.bounds == ref.bounds
            } ?: return null
        }
        if (lines.isEmpty() || lines.distinctBy { it.bounds }.size != lines.size) return null
        val crop = candidate.proposal.bounds
        val paired = try {
            pairedAmounts(candidate.mlkit, candidate.tesseract, crop.width(), crop.height(), lines,
                lines.associateWith { amountRow(it, candidate.tesseract) })
        } catch (_: IllegalArgumentException) {
            null
        }?.dispute ?: return null
        if (description.amountDispute != null) {
            val recorded = description.amountDispute
            return recorded.takeIf {
                recorded.template == paired.template && recorded.amounts.map { amount ->
                    amount.copy(currencyGlyphBounds = null, positions = amount.positions.map { it.copy(glyphBounds = null) })
                } == paired.amounts
            }
        }
        val veto = description.evidence.filter { it.kind == OcrEvidenceKind.PIXEL_CURRENCY_VETO }
        return paired.takeIf {
            description.failure == FieldFailureReason.DESCRIPTION_CURRENCY_UNREAD &&
                veto.map { it.bounds }.toSet() == paired.amounts.map { it.lineBounds }.toSet()
        }
    }

    private fun pairedAmounts(
        mlkit: OcrRead, tesseract: OcrRead, cropWidth: Int, cropHeight: Int,
        block: List<OcrLine>, rows: Map<OcrLine, AmountRow>
    ): AmountReviewTemplate? {
        val parts = mutableListOf<String>()
        val amounts = mutableListOf<DisputedAmount>()
        val tesseractRefs = mutableListOf<OcrEvidenceRef>()
        for (line in block) {
            val row = rows.getValue(line)
            if (row.slots.any { it.read is AmountSlotRead.ProvenForeign }) return null
            val slotTokens = row.slots.map { it.tesseract }
            val mlkitRest = row.mlkitTokens.filterIndexed { index, _ -> row.slots.none { it.mlkitIndex == index } }
            val tesseractRest = row.tesseractTokens.filter { token -> slotTokens.none { it === token } }
            if (supportKey(mlkitRest.joinToString(" ")) != supportKey(tesseractRest.joinToString(" ") { it.text })) {
                return null
            }
            if (mlkitRest.any { '{' in it || '}' in it }) return null
            row.mlkitTokens.forEachIndexed { index, token ->
                val pair = row.slots.firstOrNull { it.mlkitIndex == index }
                if (pair == null) {
                    parts += token
                    return@forEachIndexed
                }
                val slot = pair.read as AmountSlotRead.Slot
                val bounds = pair.tesseract.bounds ?: return null
                if (bounds.left < 0 || bounds.top < 0 || bounds.right > cropWidth || bounds.bottom > cropHeight ||
                    bounds.isEmpty
                ) return null
                if (amounts.size == AmountDispute.MAX_SLOTS) return null
                amounts += DisputedAmount(
                    amounts.size + 1,
                    slot.kind,
                    Rect(line.bounds),
                    Rect(bounds),
                    listOf(CodeDisputeRead("MLKIT", slot.mlkit), CodeDisputeRead("TESSERACT", slot.tesseract)),
                    slot.currency,
                    slot.digits,
                    slot.positions
                )
                parts += "{${amounts.size}}"
            }
            tesseract.lines.withIndex()
                .filter { (_, token) -> amountRowMember(line, token) }
                .sortedBy { it.value.bounds.left }
                .forEach { (index, token) ->
                    tesseractRefs += OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, token.text, Rect(token.bounds), index)
                }
        }
        if (amounts.isEmpty()) return null
        if (locksAmountShapedNumber(parts)) return null
        val mlkitRefs = block.map { line ->
            OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, line.text, Rect(line.bounds), mlkit.lines.indexOfFirst { it === line })
        }
        return AmountReviewTemplate(AmountDispute(parts.joinToString(" "), amounts), mlkitRefs + tesseractRefs)
    }

    /**
     * Revision 72: true when a locked (non-slot) template token is an amount-shaped bare number, which the
     * user could not correct in review. After trailing `,.;:)` is stripped, a token matching
     * `[+-–]?\d[\d,]*` is amount-shaped when it has a leading joiner, follows a joiner token, holds a comma,
     * or has 3 or more digits. A bare 1-2 digit count stays locked text.
     */
    private fun locksAmountShapedNumber(parts: List<String>): Boolean = parts.withIndex().any { (index, part) ->
        val token = part.trimEnd(',', '.', ';', ':', ')')
        AMOUNT_REVIEW_LOCKED_NUMBER.matches(token) && (
            token[0] in AMOUNT_REVIEW_LOCK_JOINERS ||
                parts.getOrNull(index - 1)?.let { it.length == 1 && it[0] in AMOUNT_REVIEW_LOCK_JOINERS } == true ||
                ',' in token ||
                token.count(Char::isDigit) >= 3
            )
    }

    private fun isAmountReviewStructuralRow(line: OcrLine, lines: List<OcrLine>): Boolean {
        val text = line.text.trim()
        return RATING_ONLY.matches(text) || RATING_SUFFIX.containsMatchIn(line.text) || FUSED_RATING_ECHO.matches(text) ||
            lines.any { it !== line && sameRow(it.bounds, line.bounds) && RATING_ONLY.matches(it.text.trim()) } ||
            CODE_LABEL.containsMatchIn(line.text) || AMOUNT_REVIEW_ACTION_PHRASE.containsMatchIn(text)
    }

    private fun amountRowMember(line: OcrLine, token: OcrLine): Boolean =
        sameRow(line.bounds, token.bounds) && horizontallyOverlaps(line.bounds, token.bounds)

    /**
     * The ML Kit tokens of [line], its positioned Tesseract tokens (same row, overlapping, left to right;
     * a multi-word Tesseract line contributes words without boxes) and the slots: digit-bearing tokens
     * paired by order, only when both engines hold the same number of them.
     */
    private fun amountRow(line: OcrLine, tesseract: OcrRead): AmountRow {
        val mlkitTokens = line.text.split(AMOUNT_REVIEW_SPACE).filter(String::isNotEmpty)
        val tesseractTokens = tesseract.lines.filter { amountRowMember(line, it) }
            .sortedBy { it.bounds.left }
            .flatMap { token ->
                val words = token.text.split(AMOUNT_REVIEW_SPACE).filter(String::isNotEmpty)
                if (words.size == 1) listOf(AmountRowToken(words.single(), Rect(token.bounds)))
                else words.map { AmountRowToken(it, null) }
            }
        val mlkitDigits = mlkitTokens.indices.filter { index -> mlkitTokens[index].any(Char::isDigit) }
        val tesseractDigits = tesseractTokens.filter { token -> token.text.any(Char::isDigit) }
        val slots = if (mlkitDigits.size != tesseractDigits.size) emptyList() else {
            mlkitDigits.zip(tesseractDigits).mapNotNull { (index, token) ->
                amountSlot(mlkitTokens[index], token.text)?.let { AmountSlotPair(index, token, it) }
            }
        }
        return AmountRow(line, mlkitTokens, tesseractTokens, slots)
    }

    /**
     * Revision 70 amount slot of one engine-paired token. A mark is a 1-2 character non-digit prefix that
     * is not a word of two letters, holds no `.` and no joiner sign. No slot when either engine reads `₹`,
     * when neither has a mark, or when the digits differ in length or in more than
     * [AmountDispute.MAX_DISPUTED_DIGITS] positions. Both engines reading the same explicit foreign sign is
     * a proven negative. An ML Kit fused lead (`7899` against `¥899`) is the mark when Tesseract has one.
     */
    private fun amountSlot(mlkitToken: String, tesseractToken: String): AmountSlotRead? {
        val mlkit = AMOUNT_REVIEW_TOKEN.matchEntire(mlkitToken) ?: return null
        val tesseract = AMOUNT_REVIEW_TOKEN.matchEntire(tesseractToken) ?: return null
        val mlkitMark = mlkit.groupValues[1]
        val tesseractMark = tesseract.groupValues[1]
        if (listOf(mlkitMark, tesseractMark).any { mark ->
                '.' in mark || AMOUNT_REVIEW_WORD_PREFIX.containsMatchIn(mark) || mark.any { it in AMOUNT_REVIEW_JOINERS }
            }
        ) return null
        if (AmountDispute.RUPEE in mlkitToken || AmountDispute.RUPEE in tesseractToken) return null
        if (mlkitMark.isEmpty() && tesseractMark.isEmpty()) return null
        if (mlkitMark.isNotEmpty() && mlkitMark == tesseractMark && mlkitMark in AmountDispute.FOREIGN_SIGNS) {
            return AmountSlotRead.ProvenForeign
        }
        var mlkitDigits = mlkit.groupValues[2]
        val tesseractDigits = tesseract.groupValues[2]
        var lead: String? = null
        if (mlkitMark.isEmpty() && tesseractMark.isNotEmpty() && mlkitDigits.length == tesseractDigits.length + 1 &&
            mlkitDigits[0] in AmountDispute.FUSED_LEADS && mlkitDigits.drop(1) == tesseractDigits
        ) {
            lead = mlkitDigits.take(1)
            mlkitDigits = mlkitDigits.drop(1)
        }
        if (mlkitDigits.length != tesseractDigits.length) return null
        val disputed = mlkitDigits.indices.filter { mlkitDigits[it] != tesseractDigits[it] }
        if (disputed.size > AmountDispute.MAX_DISPUTED_DIGITS) return null
        if (disputed.any { !mlkitDigits[it].isDigit() || !tesseractDigits[it].isDigit() }) return null
        val currency = (setOf("", AmountDispute.RUPEE) +
            setOf(mlkitMark, tesseractMark).filter { it in AmountDispute.FOREIGN_SIGNS } +
            listOfNotNull(lead)).sorted()
        return AmountSlotRead.Slot(
            if (disputed.isEmpty()) AmountDisputeKind.CURRENCY_UNPROVEN else AmountDisputeKind.AMOUNT_DISAGREEMENT,
            mlkitToken,
            tesseractToken,
            currency,
            mlkitDigits.indices.joinToString("") {
                if (it in disputed) AmountDispute.DISPUTED.toString() else mlkitDigits[it].toString()
            },
            disputed.map { AmountDigitPosition(it, listOf(mlkitDigits[it].toString(), tesseractDigits[it].toString()).sorted()) }
        )
    }

    internal fun boundedAmountRereadTarget(
        mlkit: OcrRead,
        diagnostics: CandidateFieldDiagnostics,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>
    ): Pair<Int, OcrLine>? {
        if (diagnostics.description.failure != FieldFailureReason.DESCRIPTION_CURRENCY_UNREAD) return null
        return mlkit.lines.withIndex().filter { (_, line) ->
            OFFER.containsMatchIn(line.text) &&
                nonPercentageAmounts(line.text).size == 1 &&
                currencyObservations(line).size == 1
        }.singleOrNull()?.let { it.index to it.value }
    }

    internal fun directAmountLineForPadding(
        mlkit: OcrRead,
        tesseract: OcrRead,
        cropWidth: Int,
        target: OcrLine,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>
    ): OcrLine? {
        val lines = mlkit.lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val ctaY = uniqueActionBounds(lines)?.centerY() ?: Int.MAX_VALUE
        val selected = resolveDescriptionStructure(lines, ctaY, cropWidth, tesseract, currencyObservations)
            ?.descriptionSelection?.descriptionLines ?: return null
        if (selected.size != 2 || selected.count { it === target } != 1) return null
        val other = selected.single { it !== target }
        val amount = nonPercentageAmounts(target.text).singleOrNull() ?: return null
        val observation = currencyObservations(target).singleOrNull() ?: return null
        if (hasCurrencyRecoveryConflict(target.text) || target.symbols.none {
                it.range.first == amount.range.first && it.text == amount.value.first().toString() &&
                    it.bounds == observation.digitBounds &&
                    observation.glyphBounds.centerX() < observation.digitBounds.centerX()
            }
        ) return null
        return other.takeIf { recoverRupee(it.text, listOf(it), tesseract, currencyObservations) != null }
    }

    private fun amountRereadFailure(support: BoundedAmountSupport): FieldFailureReason =
        if (support.absorbedGlyph == null) FieldFailureReason.DESCRIPTION_CURRENCY_UNREAD
        else FieldFailureReason.DESCRIPTION_MISSING

    internal fun absorbedCurrencyTarget(
        mlkit: OcrRead,
        tesseract: OcrRead,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>
    ): Pair<Int, AbsorbedCurrencyGlyph>? {
        val action = uniqueActionBounds(mlkit.lines) ?: return null
        val candidates = mlkit.lines.withIndex().mapNotNull { (index, line) ->
            if (line.bounds.bottom > action.top || isDescriptionControl(line.text) ||
                OFFER.containsMatchIn(line.text) || hasCurrencyRecoveryConflict(line.text)
            ) return@mapNotNull null
            val amounts = nonPercentageAmounts(line.text)
            if (amounts.size < 2) return@mapNotNull null
            val observation = currencyObservations(line).singleOrNull() ?: return@mapNotNull null
            val amount = amounts.singleOrNull { hasObservedFirstDigit(line, it, observation) } ?: return@mapNotNull null
            val range = amount.range
            val glyph = observation.glyphBounds
            val ink = observation.nextInkBounds
            val digit = observation.digitBounds
            if (glyph.isEmpty || ink.isEmpty || !line.bounds.contains(glyph) || !line.bounds.contains(ink) ||
                glyph.right >= ink.left || !Rect.intersects(digit, glyph) || !Rect.intersects(digit, ink) ||
                line.symbols.singleOrNull { it.range == range.first..range.first && it.bounds == digit &&
                    it.text == amount.value.first().toString() } == null ||
                !OFFER.containsMatchIn(line.text.replaceRange(range, "₹${amount.value}"))
            ) return@mapNotNull null
            Triple(index, amount, observation)
        }
        val (index, amount, observation) = candidates.singleOrNull() ?: return null
        val line = mlkit.lines[index]
        val row = positionedCurrencyRows(line, tesseract).singleOrNull() ?: return null
        val witness = row.singleOrNull {
            it.text.trim() == amount.value && Rect.intersects(it.bounds, observation.glyphBounds) &&
                Rect.intersects(it.bounds, observation.nextInkBounds)
        } ?: return null
        if (row.joinToString(" ") { it.text.trim() } != CropOcr.collapseAmountWhitespace(line.text)) return null
        return index to AbsorbedCurrencyGlyph(Rect(observation.glyphBounds), amount.range, witness)
    }

    private fun applyBoundedAmountSupport(
        mlkit: OcrRead,
        tesseract: OcrRead,
        support: BoundedAmountSupport,
        cropWidth: Int,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>
    ): AppliedBoundedAmountSupport? {
        val line = mlkit.lines.getOrNull(support.lineIndex) ?: return null
        val observation = currencyObservations(line).singleOrNull() ?: return null
        if (line.bounds != support.lineBounds || line.text != support.originalText ||
            (support.fusedGlyph != null && CropOcr.fusedAmountGlyph(line, observation, tesseract.lines) != support.fusedGlyph) ||
            (support.absorbedGlyph != null && absorbedCurrencyTarget(mlkit, tesseract, currencyObservations) !=
                (support.lineIndex to support.absorbedGlyph)) ||
            CropOcr.evaluateBoundedAmountReread(
                support.lineIndex, line, support.captures, support.fusedGlyph, support.paddedForContinuation,
                observation, tesseract.lines, support.absorbedGlyph
            ) != support
        ) return null
        val directAmountLine = if (support.paddedForContinuation) {
            directAmountLineForPadding(mlkit, tesseract, cropWidth, line, currencyObservations) ?: return null
        } else null
        val originalAmount = support.absorbedGlyph?.amountRange
            ?: nonPercentageAmounts(line.text).singleOrNull()?.range ?: return null
        val prefix = line.text.substring(0, originalAmount.first)
        if (prefix.trimEnd().lastOrNull() in CURRENCY_RECOVERY_CONFLICTS) return null
        val correctedText = line.text.replaceRange(originalAmount, "₹${support.amount}")
        val correctedLine = OcrLine(
            correctedText,
            Rect(line.bounds),
            line.confidence,
            line.block,
            line.tokens,
            line.symbols
        )
        val correctedLines = mlkit.lines.toMutableList().apply { set(support.lineIndex, correctedLine) }
        val rereadTexts = CropOcr.boundedAmountEvidenceTexts(support)
        val proofLines = rereadTexts.map { OcrLine(it, Rect(line.bounds)) }
        return AppliedBoundedAmountSupport(
            mlkit = OcrRead(mlkit.engine, correctedLines, correctedLines.joinToString("\n") { it.text }),
            tesseract = OcrRead(
                tesseract.engine,
                tesseract.lines + proofLines,
                (listOf(tesseract.fullText) + rereadTexts).filter(String::isNotBlank).joinToString("\n")
            ),
            lineIndex = support.lineIndex,
            line = correctedLine,
            directAmountLine = directAmountLine,
            absorbedGlyph = support.absorbedGlyph,
            reference = BoundedCurrencyReference(line, Rect(observation.glyphBounds)).takeIf {
                support.fusedGlyph == null && support.absorbedGlyph == null && !support.paddedForContinuation &&
                    support.amount == line.text.substring(originalAmount) &&
                    line.bounds.contains(observation.glyphBounds) && !observation.glyphBounds.isEmpty &&
                    observation.glyphBounds.right <= observation.nextInkBounds.left &&
                    Rect.intersects(observation.nextInkBounds, observation.digitBounds)
            }
        )
    }

    private fun nonPercentageAmounts(text: String): List<MatchResult> = DIGIT_RUN.findAll(text)
        .filterNot { match -> text.substring(match.range.last + 1).trimStart().startsWith('%') }
        .toList()

    /**
     * Test and evaluation view of the withholding gate over the description the parser selects
     * before the gate runs; null when no description line is selected. No emission authority.
     */
    internal fun descriptionWithholding(
        mlkit: OcrRead,
        tesseract: OcrRead,
        cropWidth: Int,
        trailingInk: (OcrLine, List<Rect>) -> Rect? = { _, _ -> null },
        caseGeometry: (OcrLine) -> Boolean = { false },
        cropHeight: Int? = null
    ): DescriptionWithholdingVerdict? {
        val lines = mlkit.lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val ctaY = uniqueActionBounds(lines)?.centerY() ?: Int.MAX_VALUE
        val selection = resolveDescriptionStructure(lines, ctaY, cropWidth, tesseract)?.descriptionSelection
            ?: return null
        val (description, continuation) = describe(selection, lines, tesseract)
        val value = listOfNotNull(description, continuation?.text?.trim()).joinToString(" ")
        return withholding(
            lines, selection.descriptionLines, continuation, value, tesseract, trailingInk, caseGeometry, cropHeight
        )
    }

    internal fun withholding(
        lines: List<OcrLine>,
        descriptionLines: List<OcrLine>,
        continuation: OcrLine?,
        value: String,
        tesseract: OcrRead,
        trailingInk: (OcrLine, List<Rect>) -> Rect?,
        caseGeometry: (OcrLine) -> Boolean = { false },
        cropHeight: Int? = null
    ): DescriptionWithholdingVerdict = DescriptionWithholdingGate.evaluate(
        lines,
        descriptionLines,
        continuation,
        value,
        tesseract,
        isControl = ::isDescriptionControl,
        isOffer = { text -> OFFER.containsMatchIn(text) },
        trailingInk = trailingInk,
        caseGeometry = caseGeometry,
        cropHeight = cropHeight
    )

    private data class DescriptionStructure(
        val beforeCta: List<OcrLine>,
        val storeOfferLines: List<OcrLine>,
        val storeAnchorLine: OcrLine,
        val storeAnchorLast: OcrLine,
        val descriptionSelection: DescriptionSelection?
    )

    private data class DescriptionSelection(
        val beforeCta: List<OcrLine>,
        val offerLines: List<OcrLine>,
        val descriptionLines: List<OcrLine>,
        val structuredDetail: OcrLine?,
        val path: DescriptionPath,
        val fusedPair: RupeeRecovery?,
        val trailingPrice: ProvenFusedCurrency?
    )

    private fun resolveExpiry(lines: List<OcrLine>, tesseract: OcrRead): FieldDiagnostic {
        val matches = lines.mapNotNull { line ->
            expirySpan(line, tesseract.lines)?.let { value -> line to value }
        }
        val values = matches.map { it.second }.distinct()
        if (values.size > 1) return unresolved(FieldFailureReason.EXPIRY_AMBIGUOUS, mlkitRefs(lines, matches.map { it.first }))
        val value = values.singleOrNull() ?: return FieldDiagnostic(FieldDiagnosticState.NO_VALUE_EMITTED)
        val source = matches.first { it.second == value }.first
        val conflicts = conflictingCompleteTesseractExpiries(value, tesseract.lines)
        if (conflicts.isNotEmpty()) {
            return unresolved(
                FieldFailureReason.EXPIRY_AMBIGUOUS,
                mlkitRefs(lines, listOf(source)) + conflicts.flatMap { conflict ->
                    tesseractRefs(tesseract, conflict.lines)
                }
            )
        }
        // Revision 76: a clock in the ML Kit expiry is verified only by an exact, digit-bounded Tesseract read of
        // the same clock on the same row. Otherwise the clock digits rest on one engine, and the field is left
        // for the user to type.
        val clocks = EXPIRY_ABSENCE_CUE_CLOCK.findAll(value).map { it.value }.toList()
        if (clocks.any { clock -> !hasSameRowTesseractClock(source, clock, tesseract.lines) }) {
            return unresolved(
                FieldFailureReason.EXPIRY_TIME_UNCONFIRMED,
                mlkitRefs(lines, listOf(source)) + tesseractSupport(tesseract, value)
            )
        }
        return supported(value, mlkitRefs(lines, listOf(source)) + tesseractSupport(tesseract, value))
    }

    private fun hasSameRowTesseractClock(source: OcrLine, clock: String, tesseractLines: List<OcrLine>): Boolean {
        val exactClock = Regex("(?<!\\d)${Regex.escape(clock)}(?!\\d)")
        return tesseractLines.any { proof -> sameRow(source.bounds, proof.bounds) && exactClock.containsMatchIn(proof.text) }
    }

    internal fun recoverBoundedExpiry(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics,
        reread: (OcrLine) -> OcrLine?
    ): CandidateFieldDiagnostics {
        if (diagnostics.expiry.state != FieldDiagnosticState.NO_VALUE_EMITTED) return diagnostics
        val label = mlkit.lines.singleOrNull { CouponRegionDetector.EXPIRY.containsMatchIn(it.text) }
            ?: return diagnostics
        val candidate = correctedDuration(label.text) ?: return diagnostics
        if (completeTesseractExpiries(tesseract.lines).isNotEmpty()) return diagnostics
        val proof = reread(label) ?: return diagnostics
        if (completeTesseractExpiry(proof.text) != candidate ||
            proof.text.replaceFirst(candidate, "").any(Char::isLetterOrDigit) ||
            proof.bounds.left >= label.bounds.right || label.bounds.left >= proof.bounds.right ||
            !uniqueSameRowTesseractProof(label, candidate, listOf(proof))
        ) return diagnostics
        return diagnostics.copy(
            expiry = supported(
                candidate,
                mlkitRefs(mlkit.lines, listOf(label)) +
                    OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, proof.text, Rect(proof.bounds))
            )
        )
    }

    /**
     * Revision 66: proves that a TRUSTED crop prints no expiry. The caller invokes it only for TRUSTED proposals,
     * after every bounded reread. Returns [diagnostics] unchanged unless all hold:
     * 2. expiry is NO_VALUE_EMITTED (never UNRESOLVED or SUPPORTED);
     * 3. store and description are SUPPORTED and the code is SUPPORTED or a typed absence;
     * 4. no expiry cue in any ML Kit line, Tesseract line or the Tesseract full text;
     * 5. every ML Kit line is a store/description/code evidence line, a terminal action, a footer control or a
     *    store echo;
     * 6. every Tesseract token with two or more alphanumerics is a substring of one explained ML Kit line.
     * Model text never participates.
     */
    internal fun provePrintedExpiryAbsence(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics
    ): CandidateFieldDiagnostics {
        if (diagnostics.expiry.state != FieldDiagnosticState.NO_VALUE_EMITTED) return diagnostics
        if (diagnostics.store.state != FieldDiagnosticState.SUPPORTED ||
            diagnostics.description.state != FieldDiagnosticState.SUPPORTED
        ) return diagnostics
        if (diagnostics.redeemCode.state != FieldDiagnosticState.SUPPORTED && diagnostics.redeemCodeState == null) {
            return diagnostics
        }
        val texts = mlkit.lines.map(OcrLine::text) + tesseract.lines.map(OcrLine::text) + tesseract.fullText
        if (texts.any(::hasExpiryAbsenceCue)) return diagnostics
        val evidenceLines = listOf(diagnostics.store, diagnostics.description, diagnostics.redeemCode)
            .flatMap(FieldDiagnostic::evidence)
            .filter { it.kind == OcrEvidenceKind.MLKIT_LINE && it.lineIndex != null }
            .filter { ref -> mlkit.lines.getOrNull(ref.lineIndex!!)?.bounds == ref.bounds }
            .mapNotNull(OcrEvidenceRef::lineIndex)
            .toSet()
        val storeEcho = alphanumericLower(requireNotNull(diagnostics.store.value))
        val explained = mlkit.lines.mapIndexed { index, line ->
            val text = line.text.trim()
            val isExplained = index in evidenceLines ||
                isTerminalActionRole(mlkit.lines, line) ||
                text.lowercase(Locale.ROOT) in FOOTER_CONTROL_TEXTS ||
                (storeEcho.isNotEmpty() && alphanumericLower(text) == storeEcho)
            if (!isExplained) return diagnostics
            alphanumericLower(text)
        }
        val tokens = (tesseract.lines.map(OcrLine::text) + tesseract.fullText)
            .flatMap { it.split(Regex("""\s+""")) }
            .map(::alphanumericLower)
            .filter { it.length >= EXPIRY_ABSENCE_MIN_TOKEN_ALNUM }
        if (tokens.any { token -> explained.none { it.contains(token) } }) return diagnostics
        return diagnostics.copy(expiryState = ExpiryState.NOT_PRINTED)
    }

    private fun hasExpiryAbsenceCue(text: String): Boolean =
        CouponRegionDetector.EXPIRY.containsMatchIn(text) ||
            EXPIRY_SPAN.containsMatchIn(text) ||
            RELATIVE_DURATION_WITH_O.containsMatchIn(text) ||
            EXPIRY_ABSENCE_CUE_WORD.containsMatchIn(text) ||
            EXPIRY_ABSENCE_CUE_DURATION.containsMatchIn(text) ||
            EXPIRY_ABSENCE_CUE_DATE.containsMatchIn(text) ||
            EXPIRY_ABSENCE_CUE_CLOCK.containsMatchIn(text)

    /**
     * Revision 78: a crop holds readable text when at least one ML Kit or Tesseract line has
     * [EXPIRY_ABSENCE_MIN_TOKEN_ALNUM] or more ASCII letters or digits (case-folded, as [alphanumericLower]).
     */
    internal fun hasReadableText(mlkit: OcrRead, tesseract: OcrRead): Boolean =
        (mlkit.lines + tesseract.lines).any { alphanumericLower(it.text).length >= EXPIRY_ABSENCE_MIN_TOKEN_ALNUM }

    private fun alphanumericLower(text: String): String =
        text.lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' }

    private data class RedeemResolution(
        val diagnostic: FieldDiagnostic,
        val state: RedeemCodeState? = null,
        val evidenceText: String? = null
    )

    private fun resolveCode(
        lines: List<OcrLine>,
        tesseract: OcrRead,
        unlabelledCode: FieldDiagnostic?,
        allowPositiveCodeAbsence: Boolean,
        codeDigitProof: (OcrLine, IntRange, Set<Int>) -> List<GlyphEvidence.CodeDigitProof>?,
        descriptionTop: Int?,
        descriptionBottom: Int?
    ): RedeemResolution {
        val codeLines = lines.filter { CODE_LABEL.containsMatchIn(it.text) }
        val mlkitMarkers = lines.filter { it.text.trim() == EXPLICIT_NO_CODE_TEXT }
        val tesseractMarkerGroups = tesseractNoCodeLogicalLines(tesseract.lines)
        val tesseractFullTextMarkerCount =
            tesseract.fullText.lineSequence().count { it.trim() == EXPLICIT_NO_CODE_TEXT }
        val tesseractMarkerCount = maxOf(tesseractMarkerGroups.size, tesseractFullTextMarkerCount)
        val tesseractMarkerEvidence = if (tesseractMarkerGroups.isNotEmpty()) {
            tesseractRefs(tesseract, tesseractMarkerGroups.flatten())
        } else if (tesseractMarkerCount == 1) {
            listOf(fullTextRef(tesseract))
        } else emptyList()
        val markerEvidence = mlkitRefs(lines, mlkitMarkers) + tesseractMarkerEvidence
        val evidence = mlkitRefs(lines, codeLines) + markerEvidence
        if (codeLines.size > 1 || mlkitMarkers.size > 1 || tesseractMarkerCount > 1) {
            return RedeemResolution(unresolved(FieldFailureReason.CODE_AMBIGUOUS, evidence))
        }
        val explicitNoCode = mlkitMarkers.size == 1 && tesseractMarkerCount == 1
        if (codeLines.isNotEmpty() && explicitNoCode) {
            return RedeemResolution(unresolved(FieldFailureReason.CODE_AMBIGUOUS, evidence))
        }
        if (explicitNoCode) {
            return RedeemResolution(
                diagnostic = FieldDiagnostic(
                    state = FieldDiagnosticState.NO_VALUE_EMITTED,
                    evidence = markerEvidence.distinct()
                ),
                state = RedeemCodeState.NO_CODE_NEEDED,
                evidenceText = EXPLICIT_NO_CODE_TEXT
            )
        }
        val line = codeLines.singleOrNull()
        if (line == null) {
            // Revision 67: a located unlabelled token disputed only by an unproven O/0 stays in review.
            if (unlabelledCode?.dispute != null && lines.none { NO_CODE.matches(it.text.trim()) }) {
                return RedeemResolution(unlabelledCode)
            }
            val acceptedUnlabelled = acceptedUnlabelledCode(lines, unlabelledCode)
            if (acceptedUnlabelled != null) return RedeemResolution(acceptedUnlabelled)
            if (allowPositiveCodeAbsence) {
                positiveNotVisibleCode(lines, tesseract, descriptionTop, descriptionBottom)?.let { return it }
            }
            return RedeemResolution(FieldDiagnostic(FieldDiagnosticState.NO_VALUE_EMITTED))
        }
        val (code, token) = labelledCodeToken(line)
            ?: return RedeemResolution(unresolved(FieldFailureReason.CODE_UNREADABLE, evidence))
        val proof = labelledCodeProof(line, code, token, tesseract, codeDigitProof)
        proof.failure?.let {
            return RedeemResolution(unresolved(it, evidence + proof.evidence).copy(dispute = proof.dispute))
        }
        val pixelRefs = proof.digits.sortedBy { it.index }.map { digit ->
            OcrEvidenceRef(
                OcrEvidenceKind.PIXEL_GLYPH_PROOF,
                digit.digit.toString(),
                Rect(digit.glyphBounds),
                lines.indexOf(line).takeIf { it >= 0 }
            )
        }
        return RedeemResolution(supported(code, evidence + proof.evidence + pixelRefs))
    }

    private data class LabelledCodeProof(
        val failure: FieldFailureReason?,
        val evidence: List<OcrEvidenceRef>,
        val digits: List<GlyphEvidence.CodeDigitProof> = emptyList(),
        /** Revision 67: review-only reads and disputed positions kept at the disagreement exit. */
        val dispute: CodeDispute? = null
    )

    /** The labelled code token and its character range in [line] text. */
    private fun labelledCodeToken(line: OcrLine): Pair<String, IntRange>? {
        val label = CODE_LABEL.find(line.text) ?: return null
        val offset = label.range.last + 1
        val match = CODE_TOKEN.find(line.text.substring(offset)) ?: return null
        return match.value to (offset + match.range.first..offset + match.range.last)
    }

    /**
     * Shared aggregate/diagnostic decision for a labelled ML Kit code. Without confusable glyphs it keeps
     * the exact-Tesseract-token rule. On an exact two-engine token, every digit `0` and letter `O`
     * (otherwise the blanket O/0 veto) needs [codeDigitProof] in one request (Revision 56). A same-row
     * Tesseract read that differs only where ML Kit has `5`/`0` and Tesseract `S`/`O` needs the proof for
     * every such ML Kit digit, every other digit `0`, and every letter `O` of the code in one request
     * (Revision 59: a code holding a letter `O` is no longer refused outright here; the glyph proof decides,
     * and any abstention keeps CODE_DISAGREEMENT). The ML Kit token is emitted. Letter `S` is never
     * confirmed and Tesseract characters are never substituted; any other difference, missing read, or
     * failed proof keeps the existing failure.
     */
    private fun labelledCodeProof(
        line: OcrLine,
        code: String,
        token: IntRange,
        tesseract: OcrRead,
        codeDigitProof: (OcrLine, IntRange, Set<Int>) -> List<GlyphEvidence.CodeDigitProof>?
    ): LabelledCodeProof {
        val zeros = code.indices.filter { code[it] == '0' }.toSet()
        val letterOs = code.indices.filter { code[it] == 'O' }.toSet()
        fun proven(required: Set<Int>): List<GlyphEvidence.CodeDigitProof>? =
            codeDigitProof(line, token, required)?.takeIf { proofs ->
                proofs.size == required.size && proofs.map { it.index }.toSet() == required &&
                    proofs.all { it.digit in "05O" && it.digit == code[it.index] }
            }
        if (!containsExactToken(tesseract.fullText, code)) {
            val reads = tesseract.lines.filter { sameRow(line.bounds, it.bounds) }.mapNotNull { read ->
                CODE_LABEL.replaceFirst(read.text.trim(), "").trim()
                    .takeUnless { it.isEmpty() || BARE_CODE_LABEL.matches(it) }?.let { read to it }
            }
            // Revision 67: the reads and disputed positions survive the disagreement exit for review only.
            val disagreement = LabelledCodeProof(
                FieldFailureReason.CODE_DISAGREEMENT,
                listOf(fullTextRef(tesseract)),
                dispute = CodeDispute.engineDisagreement(code, reads.map { it.second }, line.bounds, line, token)
            )
            if (reads.isEmpty()) return disagreement
            val differing = mutableSetOf<Int>()
            for ((_, text) in reads) {
                if (text.length != code.length) return disagreement
                for (index in code.indices) {
                    if (code[index] == text[index]) continue
                    if (code[index] to text[index] !in CONFUSABLE_CODE_DIGITS) return disagreement
                    differing += index
                }
            }
            if (differing.isEmpty()) return disagreement
            val digits = proven(zeros + letterOs + differing) ?: return disagreement
            return LabelledCodeProof(null, tesseractRefs(tesseract, reads.map { it.first }), digits)
        }
        val support = tesseractSupport(tesseract, code)
        val required = zeros + letterOs
        if (required.isEmpty()) return LabelledCodeProof(null, support)
        val digits = proven(required) ?: return LabelledCodeProof(FieldFailureReason.CODE_AMBIGUOUS, support)
        return LabelledCodeProof(null, support, digits)
    }

    /**
     * Revision 80 (user ruling 2026-12-11), USER_SELECTED only, the last diagnostics step. A NOT_VISIBLE code
     * absence assumes the region is a coupon whose last line is its action. A machine crop gets that basis from
     * its detector anchor and closure; a user's box is only a boundary. So the absence stands only when the same
     * crop verified another coupon field (store, description or expiry SUPPORTED, after every reread); an expiry
     * absence is not a basis. Otherwise the code is left open: NO_VALUE_EMITTED with no code state, which the review
     * row shows blank and editable. A printed NO CODE NEEDED marker is positive text and is kept.
     */
    internal fun withdrawUnfoundedCodeAbsence(diagnostics: CandidateFieldDiagnostics): CandidateFieldDiagnostics {
        if (diagnostics.redeemCodeState != RedeemCodeState.NOT_VISIBLE) return diagnostics
        val basis = listOf(diagnostics.store, diagnostics.description, diagnostics.expiry)
            .any { it.state == FieldDiagnosticState.SUPPORTED }
        if (basis) return diagnostics
        return diagnostics.copy(
            redeemCode = FieldDiagnostic(FieldDiagnosticState.NO_VALUE_EMITTED),
            redeemCodeState = null,
            redeemCodeEvidenceText = null
        )
    }

    /**
     * [descriptionTop] is the top of the first ML Kit evidence line of a SUPPORTED description, else null.
     * A code-shaped, unlabelled positioned line lying entirely above it is header artwork, not a code
     * conflict; a Tesseract full-text row is excused only when its trimmed text equals such an excused
     * positioned Tesseract line. Any code label in either engine still blocks (Revision 35).
     * [descriptionBottom] is the bottom of the last such line; it bounds the Revision 55 footer control
     * (see [isFooterControlBesideStrictAction]), the only last-line terminal role that is not counted.
     */
    private fun positiveNotVisibleCode(
        lines: List<OcrLine>,
        tesseract: OcrRead,
        descriptionTop: Int?,
        descriptionBottom: Int?
    ): RedeemResolution? {
        fun aboveDescriptionArtwork(line: OcrLine): Boolean =
            descriptionTop != null && line.bounds.bottom <= descriptionTop &&
                !CODE_LABEL.containsMatchIn(line.text) && CODE_LIKE.matches(line.text.trim())
        if (lines.any { hasCodeConflict(it.text) && !aboveDescriptionArtwork(it) }) return null
        val (excusedTesseract, otherTesseract) = tesseract.lines.partition(::aboveDescriptionArtwork)
        if (otherTesseract.any { hasCodeConflict(it.text) }) return null
        val excusedRows = excusedTesseract.map { it.text.trim() }.toSet()
        if (tesseract.fullText.lineSequence().any { hasCodeConflict(it) && it.trim() !in excusedRows }) {
            return null
        }

        val expired = lines.filter { it.text.trim() == EXPIRED_ACTION_TEXT }
        if (expired.isNotEmpty()) {
            val marker = expired.singleOrNull() ?: return null
            if (hasImmediateLetterOnlyCodeEvidence(lines, tesseract, marker)) return null
            val tesseractMarkers = tesseract.lines.filter { it.text.trim() == EXPIRED_ACTION_TEXT }
            val fullTextMarkerCount = tesseract.fullText.lineSequence()
                .count { it.trim() == EXPIRED_ACTION_TEXT }
            val tesseractEvidence = when {
                tesseractMarkers.size == 1 -> tesseractRefs(tesseract, tesseractMarkers)
                tesseractMarkers.isEmpty() && fullTextMarkerCount == 1 -> listOf(fullTextRef(tesseract))
                else -> return null
            }
            return RedeemResolution(
                diagnostic = FieldDiagnostic(
                    FieldDiagnosticState.NO_VALUE_EMITTED,
                    evidence = mlkitRefs(lines, listOf(marker)) + tesseractEvidence
                ),
                state = RedeemCodeState.NOT_VISIBLE,
                evidenceText = EXPIRED_ACTION_TEXT
            )
        }

        val actions = lines.filter {
            it.text.trim() != EXPIRED_ACTION_TEXT && isTerminalActionRole(lines, it) &&
                !isFooterControlBesideStrictAction(lines, tesseract, it, descriptionBottom)
        }
        val action = actions.singleOrNull() ?: return null
        if (action.bounds.bottom != lines.maxOfOrNull { it.bounds.bottom }) return null
        if (hasImmediateLetterOnlyCodeEvidence(lines, tesseract, action)) return null
        return RedeemResolution(
            diagnostic = FieldDiagnostic(
                FieldDiagnosticState.NO_VALUE_EMITTED,
                evidence = mlkitRefs(lines, listOf(action))
            ),
            state = RedeemCodeState.NOT_VISIBLE,
            evidenceText = action.text.trim()
        )
    }

    private fun hasCodeConflict(text: String): Boolean =
        CODE_LABEL.containsMatchIn(text) || CODE_LIKE.matches(text.trim())

    /**
     * Revision 55. True when [candidate] has a terminal-action role only because it sorts last, and is
     * in fact the footer control beside the one strict action: a two-pixel top difference must not
     * decide a typed code state. All of these must hold, otherwise the line is counted as before:
     * - the description is SUPPORTED and the single strict action starts at or below its bottom;
     * - [candidate] is on the action's row without overlapping it, and its text is one of
     *   [FOOTER_CONTROL_TEXTS];
     * - no other ML Kit line is on that row, and the row is the lowest in the crop;
     * - neither engine shows a code cue anywhere ([hasCodeCue]); code-shaped text has already been
     *   vetoed by the caller, with the Revision 35 header-artwork excuse;
     * - no ML Kit line on the nearest row above the action is an upper-case letters-only token. ML Kit
     *   alone vetoes here, because Tesseract may not read that area at all.
     */
    private fun isFooterControlBesideStrictAction(
        lines: List<OcrLine>,
        tesseract: OcrRead,
        candidate: OcrLine,
        descriptionBottom: Int?
    ): Boolean {
        if (descriptionBottom == null || lines.lastOrNull() !== candidate ||
            CouponRegionDetector.ACTION.matches(candidate.text.trim())
        ) return false
        val action = lines.singleOrNull { CouponRegionDetector.ACTION.matches(it.text.trim()) } ?: return false
        if (action.bounds.top < descriptionBottom || !sameRow(candidate.bounds, action.bounds) ||
            horizontallyOverlaps(candidate.bounds, action.bounds) ||
            candidate.text.trim().lowercase(Locale.ROOT) !in FOOTER_CONTROL_TEXTS
        ) return false
        if (lines.any {
                it !== action && it !== candidate &&
                    (sameRow(it.bounds, action.bounds) || sameRow(it.bounds, candidate.bounds))
            } || lines.maxOf { it.bounds.bottom } != maxOf(action.bounds.bottom, candidate.bounds.bottom)
        ) return false
        if (hasCodeCue(lines.map { it.text } + tesseract.lines.map { it.text } + tesseract.fullText.lineSequence())) {
            return false
        }
        val preceding = lines.lastOrNull {
            it.bounds.centerY() < action.bounds.centerY() && !sameRow(it.bounds, action.bounds)
        }
        return preceding == null || lines.none {
            sameRow(it.bounds, preceding.bounds) && !sameRow(it.bounds, action.bounds) &&
                LETTER_ONLY_CODE_PRESENCE.matches(it.text.trim())
        }
    }

    /** A bare code label, a `NO CODE NEEDED` marker, `code:` inside a line, or a reveal prompt. */
    private fun hasCodeCue(texts: List<String>): Boolean = texts.any {
        BARE_CODE_LABEL.matches(it.trim()) || NO_CODE.matches(it.trim()) ||
            INLINE_CODE_LABEL.containsMatchIn(it) || CODE_REVEAL_PROMPT.containsMatchIn(it)
    }

    /**
     * Positive absence must fail closed when the row immediately before a terminal action contains
     * one unique, crop-local, letter-only token read exactly by both engines. This is a veto only:
     * it never emits the token as a code. Same-row siblings are controls, while repeated identities
     * are wordmarks or rating/header echoes rather than unique code-presence evidence.
     */
    private fun hasImmediateLetterOnlyCodeEvidence(
        lines: List<OcrLine>,
        tesseract: OcrRead,
        terminalAction: OcrLine
    ): Boolean {
        val actionIndex = lines.indexOf(terminalAction)
        val candidate = lines.getOrNull(actionIndex - 1) ?: return false
        return !sameRow(candidate.bounds, terminalAction.bounds) && hasLetterOnlyCodeEvidence(lines, tesseract, candidate)
    }

    private fun hasLetterOnlyCodeEvidence(lines: List<OcrLine>, tesseract: OcrRead, candidate: OcrLine): Boolean {
        val token = candidate.text
        if (token != token.trim() || !LETTER_ONLY_CODE_PRESENCE.matches(token)) return false
        if (isNoCodeControl(token) || OFFER.containsMatchIn(token) || OFFER_DETAIL.matches(token) ||
            ABOUT.matches(token) || TERMS_HEADER.matches(token)
        ) return false
        if (lines.count { containsExactToken(it.text, token) } != 1) return false
        return exactSameRowTesseractIdentityProof(candidate, token, tesseract.lines) != null
    }

    internal fun recoverBoundedNotVisibleCode(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics,
        reread: (OcrLine) -> OcrLine?
    ): CandidateFieldDiagnostics {
        if (diagnostics.redeemCode.state != FieldDiagnosticState.NO_VALUE_EMITTED ||
            diagnostics.redeemCodeState != null || diagnostics.description.state != FieldDiagnosticState.SUPPORTED
        ) return diagnostics
        val descriptionBottom = diagnostics.description.evidence
            .filter { it.kind == OcrEvidenceKind.MLKIT_LINE }.mapNotNull { it.bounds?.bottom }.maxOrNull()
            ?: return diagnostics
        val lines = mlkit.lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val action = decoratedTerminalAction(lines, descriptionBottom) ?: return diagnostics
        val sideControl = lines.filter { it !== action && sameRow(it.bounds, action.bounds) }.singleOrNull()
            ?: return diagnostics
        if (horizontallyOverlaps(sideControl.bounds, action.bounds) ||
            sideControl.text.trim().lowercase(Locale.ROOT) !in FOOTER_CONTROL_TEXTS
        ) return diagnostics
        val nativeControl = tesseract.lines.singleOrNull {
            it.text.trim().equals(sideControl.text.trim(), ignoreCase = true) &&
                sameRow(it.bounds, sideControl.bounds) && horizontallyOverlaps(it.bounds, sideControl.bounds)
        } ?: return diagnostics

        val original = mlkit.lines.map { it.text } + tesseract.lines.map { it.text } +
            tesseract.fullText.lineSequence().toList()
        if (original.any(::hasCodeConflict) || hasCodeCue(original)) return diagnostics

        val preceding = lines.lastOrNull {
            it.bounds.centerY() < action.bounds.centerY() && !sameRow(it.bounds, action.bounds)
        }
        if (preceding != null && lines.any {
                sameRow(it.bounds, preceding.bounds) && !sameRow(it.bounds, action.bounds) &&
                    hasLetterOnlyCodeEvidence(lines, tesseract, it)
            }
        ) return diagnostics
        val words = terminalActionWords(action.text) ?: return diagnostics
        val nativeActions = tesseract.lines.filter { terminalActionWords(it.text) != null }
        if (nativeActions.size > 1 || nativeActions.any {
                terminalActionWords(it.text) != words || !sameRow(it.bounds, action.bounds) ||
                    !horizontallyOverlaps(it.bounds, action.bounds)
            } || tesseract.fullText.lineSequence().mapNotNull(::terminalActionWords).toList().let {
                it.size > 1 || it.any { actionWords -> actionWords != words }
            }
        ) return diagnostics
        if (tesseract.lines.any {
                it !== nativeControl && sameRow(it.bounds, action.bounds) &&
                    LETTER_ONLY_CODE_PRESENCE.matches(it.text.trim()) &&
                    words.split(' ').none { word -> word.equals(it.text.trim(), ignoreCase = true) }
            }
        ) return diagnostics

        val proof = reread(action) ?: return diagnostics
        if (terminalActionWords(proof.text) != words || !sameRow(proof.bounds, action.bounds) ||
            !horizontallyOverlaps(proof.bounds, action.bounds)
        ) return diagnostics
        return diagnostics.copy(
            redeemCode = FieldDiagnostic(
                FieldDiagnosticState.NO_VALUE_EMITTED,
                evidence = mlkitRefs(lines, listOf(action, sideControl)) +
                    tesseractRefs(tesseract, listOf(nativeControl)) +
                    OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, proof.text, Rect(proof.bounds))
            ),
            redeemCodeState = RedeemCodeState.NOT_VISIBLE,
            redeemCodeEvidenceText = action.text.trim()
        )
    }

    private fun terminalActionWords(text: String): String? {
        val words = text.trim().removeSuffix("—>").replace(Regex("""[-→›>»❯⟩]+$"""), "").trimEnd()
        return words.takeIf { CouponRegionDetector.ACTION.matches(it) }
    }

    private fun hasVisuallyAmbiguousO0(code: String): Boolean = code.any { it == 'O' || it == '0' }

    /**
     * Revision 67, review-only. A located unlabelled token whose only barrier is an `O`/`0` (the blanket veto
     * below stays) becomes UNRESOLVED CODE_AMBIGUOUS with a CONFUSABLE_UNPROVEN [CodeDispute] when every
     * same-row positioned Tesseract read of token shape equals it exactly (at least one must). The payload's
     * code bounds are the locator's owned-band cell. Null otherwise, which keeps the previous silent drop.
     */
    internal fun unprovenConfusableUnlabelledCode(
        location: UnlabelledRedeemCodeLocator.Location,
        mlkit: OcrRead,
        tesseract: OcrRead
    ): FieldDiagnostic? {
        if (location.status != UnlabelledRedeemLocatorStatus.UNLABELLED_TOKEN_LOCATED) return null
        val cell = location.finalCell ?: return null
        val line = mlkit.lines.singleOrNull { it.bounds == location.line } ?: return null
        val token = line.tokens.singleOrNull { it.bounds == location.token } ?: return null
        if (!UnlabelledRedeemCodeLocator.isTokenShape(token.text) || !hasVisuallyAmbiguousO0(token.text)) return null
        val reads = tesseract.lines.filter {
            sameRow(line.bounds, it.bounds) && UnlabelledRedeemCodeLocator.isTokenShape(it.text.trim())
        }
        if (reads.isEmpty() || reads.any { it.text.trim() != token.text }) return null
        val start = line.text.indexOf(token.text).takeIf { it >= 0 } ?: return null
        val dispute = CodeDispute.confusableUnproven(
            token.text, cell, line, start until start + token.text.length
        ) ?: return null
        return FieldDiagnostic(
            FieldDiagnosticState.UNRESOLVED,
            failure = FieldFailureReason.CODE_AMBIGUOUS,
            evidence = (mlkitRefs(mlkit.lines, listOf(line)) + tesseractRefs(tesseract, reads)).distinct(),
            dispute = dispute
        )
    }

    private fun acceptedUnlabelledCode(
        lines: List<OcrLine>,
        candidate: FieldDiagnostic?
    ): FieldDiagnostic? {
        if (lines.any { CODE_LABEL.containsMatchIn(it.text) || NO_CODE.matches(it.text.trim()) }) return null
        val value = candidate?.value ?: return null
        if (candidate.state != FieldDiagnosticState.SUPPORTED ||
            !UnlabelledRedeemCodeLocator.isTokenShape(value) ||
            hasVisuallyAmbiguousO0(value)
        ) return null
        val hasMlKit = candidate.evidence.any { it.kind == OcrEvidenceKind.MLKIT_LINE }
        val hasTesseract = candidate.evidence.any {
            it.kind == OcrEvidenceKind.TESSERACT_LINE ||
                it.kind == OcrEvidenceKind.TESSERACT_FULL_TEXT
        }
        return candidate.takeIf { hasMlKit && hasTesseract }
    }

    private fun tesseractNoCodeLogicalLines(lines: List<OcrLine>): List<List<OcrLine>> {
        val whole = lines.filter { it.text.trim() == EXPLICIT_NO_CODE_TEXT }.map(::listOf)
        val tokens = listOf("NO", "CODE", "NEEDED")
        val stacked = lines.asSequence()
            .filter { it.text.trim() == tokens.first() }
            .mapNotNull { first ->
                val row = lines.filter { sameRow(first.bounds, it.bounds) }.sortedBy { it.bounds.left }
                val index = row.indexOf(first)
                val sequence = row.drop(index).take(tokens.size)
                if (sequence.map { it.text.trim() } != tokens) return@mapNotNull null
                val height = sequence.maxOf { it.bounds.height() }.coerceAtLeast(1)
                if (sequence.zipWithNext().any { (left, right) ->
                        right.bounds.left - left.bounds.right !in -height / 3..height * 2
                    }
                ) return@mapNotNull null
                val adjacent = listOfNotNull(row.getOrNull(index - 1), row.getOrNull(index + tokens.size))
                if (adjacent.any { line ->
                        val gap = if (line.bounds.right <= first.bounds.left) {
                            first.bounds.left - line.bounds.right
                        } else line.bounds.left - sequence.last().bounds.right
                        gap <= height * 2 && line.text.any(Char::isLetterOrDigit)
                    }
                ) return@mapNotNull null
                sequence
            }
            .toList()
        return whole + stacked
    }

    private fun resolveDescriptionStructure(
        lines: List<OcrLine>,
        ctaY: Int,
        cropWidth: Int,
        tesseract: OcrRead,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation> = { emptyList() },
        fusedCurrencyProof: FusedCurrencyProofProbe = { _, _, _, _ -> null },
        boundedAmountW1Support: AppliedBoundedAmountSupport? = null
    ): DescriptionStructure? {
        val beforeCta = lines.filter {
            it.bounds.centerY() < ctaY &&
                CouponRegionDetector.EXPIRY.find(it.text) == null &&
                !CODE_LABEL.containsMatchIn(it.text) &&
                !it.text.matches(Regex("""^\s*(?:[★☆*]\s*)?\d[.,]\d{1,2}\s*$"""))
        }
        val storeLexicalOfferLine = beforeCta.firstOrNull {
            OFFER.containsMatchIn(offerRoleText(it, tesseract, currencyObservations))
        }
        val storeStrictNoCodeLine = if (storeLexicalOfferLine == null) {
            standaloneNoCodeDescription(lines, beforeCta, tesseract)
        } else null
        val storeLegacyNoCodeLine = beforeCta
            .takeIf { lines.any { line -> NO_CODE.matches(line.text) } }
            ?.getOrNull(1)
        val storeOfferLine = storeLexicalOfferLine
            ?: storeStrictNoCodeLine
            ?: storeLegacyNoCodeLine
            ?: return null
        val detail = lines.any { ABOUT.matches(it.text) }
        val storeOfferLines = offerSpan(storeOfferLine, beforeCta, detail, cropWidth)
        val storeAnchorLine = storeLexicalOfferLine ?: storeLegacyNoCodeLine ?: storeOfferLine
        val storeAnchorLast = if (storeAnchorLine === storeOfferLine) storeOfferLines.last() else {
            offerSpan(storeAnchorLine, beforeCta, detail, cropWidth).last()
        }

        val descriptionBeforeCta = beforeTermsHeader(beforeCta)
        val descriptionScopeLines = linesBeforeTermsHeader(lines, beforeCta)
        val lexicalOfferLine = descriptionBeforeCta.firstOrNull {
            OFFER.containsMatchIn(offerRoleText(it, tesseract, currencyObservations))
        }
        val strictNoCodeLine = if (lexicalOfferLine == null) {
            standaloneNoCodeDescription(descriptionScopeLines, descriptionBeforeCta, tesseract)
        } else null
        val legacyNoCodeLine = descriptionBeforeCta
            .takeIf { descriptionScopeLines.any { line -> NO_CODE.matches(line.text) } }
            ?.getOrNull(1)
        val offerLine = lexicalOfferLine ?: strictNoCodeLine ?: legacyNoCodeLine
        val descriptionSelection = offerLine?.let { selected ->
            val path = when {
                lexicalOfferLine != null -> DescriptionPath.LEXICAL
                strictNoCodeLine != null -> DescriptionPath.STRICT_NO_CODE
                else -> DescriptionPath.LEGACY_NO_CODE
            }
            val spanOfferLines = offerSpan(selected, descriptionBeforeCta, detail, cropWidth)
            val structuredDetail = descriptionScopeLines.dropWhile { it != selected }.drop(1).firstOrNull()
            ?.takeIf { line ->
                OFFER_DETAIL.matches(line.text.trim()) &&
                    line.bounds.top - selected.bounds.bottom <= selected.bounds.height() * 2 &&
                    abs(line.bounds.left - selected.bounds.left) <=
                    maxOf(selected.bounds.height() * 3, cropWidth / 3)
            }
            val fusedPair = if (path == DescriptionPath.LEXICAL && structuredDetail == null) {
                proveFusedCurrencyPair(selected, tesseract, currencyObservations, fusedCurrencyProof)
            } else null
            val checkedWrap = withProvenWrapSuccessor(
                lines,
                descriptionBeforeCta,
                withWrappedHeadlineStart(
                    lines, descriptionBeforeCta, spanOfferLines, path, structuredDetail, tesseract, fusedPair
                ),
                path,
                structuredDetail,
                tesseract,
                currencyObservations,
                fusedCurrencyProof,
                boundedAmountW1Support.takeIf { fusedPair == null }
            )
            val descriptionLines = structuredDetail?.let { listOf(selected, it) } ?: checkedWrap.lines
            DescriptionSelection(
                descriptionBeforeCta, checkedWrap.lines, descriptionLines, structuredDetail, path, fusedPair,
                checkedWrap.trailingPrice
            )
        }
        return DescriptionStructure(
            beforeCta,
            storeOfferLines,
            storeAnchorLine,
            storeAnchorLast,
            descriptionSelection
        )
    }

    /**
     * A description word whose disputed letters [proofs] confirm as ML Kit's [word]. [read] is the Tesseract
     * read with that one full-text occurrence replaced (description verification). [storeRead] (Revision 61)
     * additionally carries the word on the positioned description-row token: [storeToken] stands for the raw
     * [token] there.
     */
    private class ConfirmedLetterWord(
        val read: OcrRead,
        val line: OcrLine,
        val proofs: List<GlyphEvidence.LetterReferenceProof>,
        val word: String,
        val token: OcrLine
    ) {
        val storeToken: OcrLine = token.copy(text = word)
        val storeRead: OcrRead = read.copy(lines = read.lines.map { if (it === token) storeToken else it })
    }

    private class LetterDisagreement(val line: OcrLine, val row: List<OcrLine>, val index: Int, val word: String) {
        val token: OcrLine get() = row[index]
    }

    /**
     * Positioned Tesseract tokens on [line]'s row, left to right: vertical centre inside the line box, box
     * inside the line's horizontal extent widened by [LETTER_ROW_SLACK] px, no inner whitespace.
     */
    private fun letterRowTokens(line: OcrLine, tesseract: OcrRead): List<OcrLine> = tesseract.lines.filter { token ->
        token.bounds.centerY() in line.bounds.top..line.bounds.bottom &&
            token.bounds.left >= line.bounds.left - LETTER_ROW_SLACK &&
            token.bounds.right <= line.bounds.right + LETTER_ROW_SLACK &&
            token.text.isNotEmpty() && token.text.none(Char::isWhitespace)
    }.sortedBy { it.bounds.left }

    /**
     * The one-word letter disagreement shape (Revision 60): [line]'s words and its row's positioned
     * Tesseract tokens align one to one and are equal after ligature canonicalization except for one pair,
     * which has the same length of at least [LETTER_WORD_MIN_LENGTH], letters only (no ligature), and
     * differs at one or two positions whose letters have the same case.
     */
    private fun letterDisagreement(line: OcrLine, tesseract: OcrRead): LetterDisagreement? {
        val words = line.text.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val row = letterRowTokens(line, tesseract)
        if (words.isEmpty() || words.size != row.size) return null
        val index = words.indices.singleOrNull { expandPresentationLigatures(row[it].text) != words[it] } ?: return null
        val word = words[index]
        val claimed = row[index].text
        if (word.length < LETTER_WORD_MIN_LENGTH || word.length != claimed.length ||
            !word.all(Char::isLetter) || !claimed.all(Char::isLetter) ||
            expandPresentationLigatures(word) != word || expandPresentationLigatures(claimed) != claimed
        ) return null
        val positions = word.indices.filter { word[it] != claimed[it] }
        if (positions.size !in 1..LETTER_WORD_MAX_DISPUTED) return null
        if (positions.any {
                word[it].isUpperCase() != claimed[it].isUpperCase() || word[it].isLowerCase() != claimed[it].isLowerCase()
            }
        ) return null
        return LetterDisagreement(line, row, index, word)
    }

    /** Words both engines read identically: a letters-only row token that is exactly one word of its line. */
    private fun agreedLetterWords(lines: List<OcrLine>, tesseract: OcrRead): List<GlyphEvidence.LetterWord> =
        lines.flatMap { line ->
            val words = line.text.trim().split(Regex("""\s+"""))
            letterRowTokens(line, tesseract).mapNotNull { token ->
                val text = expandPresentationLigatures(token.text)
                if (text.all(Char::isLetter) && words.count { it == text } == 1) {
                    GlyphEvidence.LetterWord(line, Rect(token.bounds), text)
                } else null
            }
        }

    /**
     * Revision 60 trigger and proof request. Returns the confirmed word only when exactly one of the
     * description [segments] has the [letterDisagreement] shape, ML Kit reads that exact word as a whole
     * token on at least one line outside the description, the row's Tesseract phrase occurs exactly once in
     * the Tesseract full text, and [letterReferenceProof] confirms every differing letter as ML Kit's. The
     * returned read differs from [tesseract] only in that one full-text word occurrence; its positioned
     * lines are untouched.
     */
    private fun confirmedDescriptionWord(
        lines: List<OcrLine>,
        segments: List<OcrLine>,
        tesseract: OcrRead,
        letterReferenceProof: LetterReferenceProbe
    ): ConfirmedLetterWord? {
        val target = segments.mapNotNull { letterDisagreement(it, tesseract) }.singleOrNull() ?: return null
        val word = target.word
        val claimed = target.token.text
        val echoed = lines.any { line ->
            segments.none { it === line } && line.text.trim().split(Regex("""\s+""")).any { it == word }
        }
        if (!echoed) return null
        val phrase = Regex(
            "(?<![\\p{L}\\d])" + target.row.joinToString("\\s+") { "(" + Regex.escape(it.text) + ")" } + "(?![\\p{L}\\d])"
        )
        val occurrence = phrase.findAll(tesseract.fullText).singleOrNull() ?: return null
        val range = occurrence.groups[target.index + 1]?.range ?: return null
        val positions = word.indices.filter { word[it] != claimed[it] }
        val proofs = letterReferenceProof(
            GlyphEvidence.LetterWord(target.line, Rect(target.token.bounds), word),
            claimed,
            agreedLetterWords(lines, tesseract)
        )?.takeIf { proofs ->
            proofs.map { it.index } == positions && proofs.all {
                it.letter == word[it.index] && it.glyphBounds.left >= 0 && it.glyphBounds.top >= 0 &&
                    it.glyphBounds.width() > 0 && it.glyphBounds.height() > 0
            }
        } ?: return null
        return ConfirmedLetterWord(
            tesseract.copy(fullText = tesseract.fullText.replaceRange(range, word)),
            target.line,
            proofs,
            word,
            target.token
        )
    }

    private fun letterProofRefs(lines: List<OcrLine>, word: ConfirmedLetterWord): List<OcrEvidenceRef> =
        word.proofs.map { proof ->
            OcrEvidenceRef(
                OcrEvidenceKind.PIXEL_LETTER_PROOF,
                proof.letter.toString(),
                Rect(proof.glyphBounds),
                lines.indexOf(word.line).takeIf { it >= 0 }
            )
        }

    private fun resolveDescription(
        selection: DescriptionSelection,
        descriptionParts: DescriptionParts,
        lines: List<OcrLine>,
        tesseract: OcrRead,
        unreadCurrency: (OcrLine) -> Boolean,
        trailingInk: (OcrLine, List<Rect>) -> Rect?,
        caseGeometry: (OcrLine) -> Boolean,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>,
        boundedAmountW1Support: AppliedBoundedAmountSupport?,
        cropHeight: Int?,
        fusedCurrencyProof: FusedCurrencyProofProbe
    ): FieldDiagnostic {
        val (description, continuationLine, furtherContinuation) = descriptionParts
        val rawValue = listOfNotNull(description, continuationLine?.text?.trim()).joinToString(" ")
        val recovery = applyFusedPair(rawValue, selection.descriptionLines, selection.fusedPair) ?: recoverRupee(
            rawValue, selection.descriptionLines, tesseract, currencyObservations, allowTwoOnSelectedLine = true
        )
        val provenFused = provenFusedCurrencies(selection.descriptionLines, recovery, tesseract, fusedCurrencyProof) +
            listOfNotNull(selection.trailingPrice)
        val value = withProvenCurrencies(recovery?.value ?: rawValue, provenFused)
        val fusedEvidence = provenFused.flatMap { proven ->
            listOf(OcrEvidenceRef(OcrEvidenceKind.PIXEL_CURRENCY_RECOVERY, bounds = Rect(proven.proof.glyphBounds))) +
                proven.tesseractLines.map { line ->
                    OcrEvidenceRef(
                        OcrEvidenceKind.TESSERACT_LINE,
                        line.text,
                        Rect(line.bounds),
                        tesseract.lines.indexOf(line).takeIf { it >= 0 }
                    )
                }
        }
        val recoveryEvidence = recovery?.let { recovered ->
            val glyphs = recovered.observations.map { it.glyphBounds } + listOfNotNull(recovered.echoedGlyph?.glyphBounds)
            glyphs.map { bounds ->
                OcrEvidenceRef(OcrEvidenceKind.PIXEL_CURRENCY_RECOVERY, bounds = Rect(bounds))
            } + recovered.tesseractLines.map { line ->
                OcrEvidenceRef(
                    OcrEvidenceKind.TESSERACT_LINE,
                    line.text,
                    Rect(line.bounds),
                    tesseract.lines.indexOf(line).takeIf { it >= 0 }
                )
            }
        }.orEmpty()
        val absorbedEvidence = boundedAmountW1Support?.absorbedGlyph?.takeIf {
            selection.descriptionLines.any { it === boundedAmountW1Support.line }
        }?.let { proof ->
            listOf(OcrEvidenceRef(OcrEvidenceKind.PIXEL_CURRENCY_RECOVERY, bounds = Rect(proof.bounds))) +
                tesseractRefs(tesseract, listOf(proof.nativeAmount))
        }.orEmpty()
        val wrapReference = boundedAmountW1Support?.reference?.takeIf { selection.trailingPrice != null }?.let {
            OcrEvidenceRef(OcrEvidenceKind.PIXEL_CURRENCY_RECOVERY, bounds = Rect(it.glyph))
        }
        val evidence = mlkitRefs(lines, selection.descriptionLines) + fullTextRef(tesseract) + recoveryEvidence +
            fusedEvidence + absorbedEvidence + listOfNotNull(wrapReference)
        if (value.length !in 4..450 || value.none(Char::isLetter)) {
            return unresolved(FieldFailureReason.DESCRIPTION_INVALID, evidence)
        }
        val veto = currencyVetoAfterRecovery(
            value, selection.descriptionLines, tesseract, unreadCurrency, recovery, boundedAmountW1Support
        )
        if (veto != null) {
            val pixelRefs = selection.descriptionLines.filter(unreadCurrency).map { line ->
                OcrEvidenceRef(OcrEvidenceKind.PIXEL_CURRENCY_VETO, bounds = Rect(line.bounds))
            }
            return unresolved(FieldFailureReason.valueOf(veto), evidence + pixelRefs)
        }
        if (wordSupport(value, tesseract.fullText) < 0.45f) {
            return unresolved(FieldFailureReason.DESCRIPTION_DISAGREEMENT, evidence)
        }
        if (!amountsAgree(value, tesseract.fullText)) {
            return unresolved(FieldFailureReason.DESCRIPTION_AMOUNT_DISAGREEMENT, evidence)
        }
        val withheld = withholdingForCurrencyRecovery(
            lines,
            selection.descriptionLines,
            continuationLine,
            value,
            tesseract,
            trailingInk,
            caseGeometry,
            recovery,
            boundedAmountW1Support,
            cropHeight,
            provenFused.map { it.line }
        )
        withheld.reason?.let { return unresolved(it, evidence + withheld.evidence) }
        if (furtherContinuation != null) {
            return unresolved(
                FieldFailureReason.DESCRIPTION_CONTINUATION_UNPROVEN,
                evidence + mlkitRefs(lines, listOfNotNull(continuationLine, furtherContinuation))
            )
        }
        return supported(value, evidence)
    }

    /** The selected description text and its appended continuation line, exactly as [parse] builds them. */
    private fun describe(
        selection: DescriptionSelection,
        lines: List<OcrLine>,
        tesseract: OcrRead
    ): DescriptionParts {
        val description = selection.descriptionLines.joinToString(" ") { it.text }
            .replace(Regex("""\s+\*"""), "*")
            .trim()
            .replace(Regex("""\*+"""), "*")
        val continuationAction = continuationActionBounds(
            lines, selection.descriptionLines.last(), selection.path, uniqueActionBounds(lines)
        )
        val legacyContinuation = continuationLine(
            lines,
            selection.beforeCta,
            selection.offerLines,
            description,
            tesseract,
            continuationAction,
            stopAtNoCode = false
        ).takeIf { selection.structuredDetail == null }
        val markerStoppedContinuation = continuationLine(
            lines,
            selection.beforeCta,
            selection.offerLines,
            description,
            tesseract,
            continuationAction,
            stopAtNoCode = true
        ).takeIf { selection.structuredDetail == null }
        val stopAtNoCode = when (selection.path) {
            DescriptionPath.LEGACY_NO_CODE -> false
            DescriptionPath.STRICT_NO_CODE -> true
            DescriptionPath.LEXICAL -> standaloneNoCodeBoundary(
                lines,
                markerStoppedContinuation ?: selection.descriptionLines.last()
            ) == true
        }
        val continuationLine = if (stopAtNoCode) markerStoppedContinuation else legacyContinuation
        // Revision 77: the description closes after its continuation only if the same continuation test, with
        // the continuation appended to the emitted lines, finds no further line.
        val furtherContinuation = continuationLine?.let { accepted ->
            continuationLine(
                lines,
                selection.beforeCta,
                selection.offerLines + accepted,
                "$description ${accepted.text.trim()}",
                tesseract,
                continuationAction,
                stopAtNoCode
            )
        }
        return DescriptionParts(description, continuationLine, furtherContinuation)
    }

    /** The selected description text, its appended continuation line, and a line that would continue it further. */
    private data class DescriptionParts(
        val description: String,
        val continuation: OcrLine?,
        val furtherContinuation: OcrLine?
    )

    /**
     * Test and evaluation view of [describe]: the selected description's continuation and the line that would
     * continue it further (Revision 77), or null when no description is selected.
     */
    internal fun descriptionContinuations(
        mlkit: OcrRead,
        tesseract: OcrRead,
        cropWidth: Int
    ): Pair<OcrLine?, OcrLine?>? {
        val lines = mlkit.lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val ctaY = uniqueActionBounds(lines)?.centerY() ?: Int.MAX_VALUE
        val selection = resolveDescriptionStructure(lines, ctaY, cropWidth, tesseract)?.descriptionSelection
            ?: return null
        val parts = describe(selection, lines, tesseract)
        return parts.continuation to parts.furtherContinuation
    }

    private fun continuationActionBounds(
        lines: List<OcrLine>,
        lastDescriptionLine: OcrLine,
        path: DescriptionPath,
        strictBounds: Rect?
    ): Rect? {
        if (strictBounds != null || path != DescriptionPath.LEXICAL) return strictBounds
        return decoratedTerminalAction(lines, lastDescriptionLine.bounds.bottom)?.bounds
    }

    private fun decoratedTerminalAction(lines: List<OcrLine>, descriptionBottom: Int): OcrLine? {
        if (lines.any { CouponRegionDetector.ACTION.matches(it.text.trim()) }) return null
        val trailingAdornments = Regex("""[-→›>»❯⟩]{2,}$""")
        val action = lines.singleOrNull { line ->
            val text = line.text.trim()
            line.bounds.top >= descriptionBottom && trailingAdornments.containsMatchIn(text) &&
                CouponRegionDetector.ACTION.matches(text.replace(trailingAdornments, "").trimEnd())
        } ?: return null
        if (lines.any {
                it.bounds.centerY() > action.bounds.centerY() && !sameRow(it.bounds, action.bounds)
            }
        ) return null
        return action
    }

    private fun continuationLine(
        lines: List<OcrLine>,
        beforeCta: List<OcrLine>,
        emitted: List<OcrLine>,
        description: String,
        tesseract: OcrRead,
        actionBounds: Rect?,
        stopAtNoCode: Boolean
    ): OcrLine? {
        val candidates = beforeCta.asSequence()
            .dropWhile { it != emitted.last() }
            .drop(1)
            .let { remaining ->
                if (stopAtNoCode) remaining.takeWhile { !NO_CODE.matches(it.text.trim()) } else remaining
            }
            .toList()
        val lexical = candidates.asSequence()
            .filterNot { line ->
                actionBounds != null && sameRow(line.bounds, actionBounds) &&
                    (line.bounds.right <= actionBounds.left || actionBounds.right <= line.bounds.left)
            }
            .firstOrNull { continuesLexically(it, description, tesseract) }
        if (lexical == null) return ratingBackedAlphanumericContinuation(candidates, description, tesseract)
        return lexical.takeUnless {
            echoesDisjointRatingIdentity(it, lines, emitted, tesseract.lines) ||
                echoesStackedLogoFragment(it, lines, emitted, tesseract.lines) ||
                (horizontallyOverlaps(it.bounds, DescriptionWithholdingGate.descriptionColumn(emitted)) &&
                    closesAtRatingRow(lines, emitted, tesseract.lines))
        }
    }

    /**
     * The existing lexical continuation test: [line] is a letters-only line without a leading logo
     * glyph, not already contained in [preceding], and supported by Tesseract text.
     */
    private fun continuesLexically(line: OcrLine, preceding: String, tesseract: OcrRead): Boolean {
        val text = line.text.trim()
        return text.matches(CONTINUATION_TEXT) && !text.matches(LOGO_GLYPH_PREFIX) &&
            !normalize(preceding).contains(normalize(text)) && containsPhrase(tesseract.fullText, text)
    }

    /**
     * R27 rule B: a headline closes at a rating row. When an in-column lexical continuation is chosen
     * and the next line in the emitted column is a rating row, or shares a row with one, the
     * continuation is dropped without rescanning. Off-column continuations stay with R23 and W5.
     */
    private fun closesAtRatingRow(lines: List<OcrLine>, emitted: List<OcrLine>, tesseractLines: List<OcrLine>): Boolean {
        val next = DescriptionWithholdingGate.nextInDescriptionColumn(
            lines,
            emitted,
            DescriptionWithholdingGate.descriptionColumn(emitted)
        ) ?: return false
        return isRatingRow(next, tesseractLines) ||
            lines.any { it !== next && sameRow(it.bounds, next.bounds) && isRatingRow(it, tesseractLines) }
    }

    /**
     * An ML Kit line is a rating row when its own text is a rating (optionally after a label), or when
     * it contains a decimal rating and the positioned Tesseract words on its row that overlap it read
     * exactly as a rating with the same value (a star read as a letter, as in `t4.38`).
     */
    private fun isRatingRow(line: OcrLine, tesseractLines: List<OcrLine>): Boolean {
        if (RATING_ONLY.matches(line.text.trim()) || RATING_SUFFIX.containsMatchIn(line.text)) return true
        val value = RATING_VALUE.find(line.text.trim())?.value ?: return false
        val row = tesseractLines.filter {
            sameRow(line.bounds, it.bounds) && horizontallyOverlaps(line.bounds, it.bounds)
        }.sortedBy { it.bounds.left }.joinToString(" ") { it.text.trim() }
        return RATING_ONLY.matches(row) && RATING_VALUE.find(row)?.value == value
    }

    /**
     * R27 rule A: on the lexical path without a structured detail, a headline whose offer keyword first
     * appears on its second wrapped line starts one line earlier. The predecessor must be the single
     * line in the gate's W6 slot and satisfy W6's own wrap predicate, sit in the description scope, and
     * not be a rating, action or code row; the anchor must pass the existing lexical continuation test
     * relative to it. Exactly one line is prepended, so the gate still applies W6 to the new anchor.
     */
    private fun withWrappedHeadlineStart(
        lines: List<OcrLine>,
        descriptionBeforeCta: List<OcrLine>,
        offerLines: List<OcrLine>,
        path: DescriptionPath,
        structuredDetail: OcrLine?,
        tesseract: OcrRead,
        fusedPair: RupeeRecovery? = null
    ): List<OcrLine> {
        if (path != DescriptionPath.LEXICAL || structuredDetail != null) return offerLines
        val anchor = offerLines.first()
        val predecessor = DescriptionWithholdingGate.wrapPredecessorSlot(lines, offerLines, anchor).singleOrNull()
            ?: return offerLines
        val wrap = DescriptionWithholdingGate.wrapPredecessors(lines, offerLines, anchor, ::isDescriptionControl)
        if (wrap.singleOrNull() !== predecessor || descriptionBeforeCta.none { it === predecessor }) return offerLines
        if (isRatingRow(predecessor, tesseract.lines) ||
            CouponRegionDetector.ACTION.matches(predecessor.text.trim()) ||
            CODE_LABEL.containsMatchIn(predecessor.text)
        ) return offerLines
        if (!continuesLexically(anchor, predecessor.text, tesseract)) {
            if (fusedPair?.line !== anchor) return offerLines
            val proof = positionedCurrencyRows(predecessor, tesseract).singleOrNull() ?: return offerLines
            if (proof.joinToString(" ") { it.text.trim() } != CropOcr.collapseAmountWhitespace(predecessor.text)) {
                return offerLines
            }
        }
        return listOf(predecessor) + offerLines
    }

    private fun isDescriptionControl(text: String): Boolean =
        isNoCodeControl(text) || TERMS_HEADER.matches(text.trim()) || RATING_SUFFIX.containsMatchIn(text)

    private fun echoesDisjointRatingIdentity(
        continuation: OcrLine,
        lines: List<OcrLine>,
        emitted: List<OcrLine>,
        tesseractLines: List<OcrLine>
    ): Boolean {
        val column = DescriptionWithholdingGate.descriptionColumn(emitted)
        if (horizontallyOverlaps(continuation.bounds, column)) return false
        val identityLine = DescriptionWithholdingGate.nextInDescriptionColumn(lines, emitted, column) ?: return false
        val identity = identityLine.text.trim()
        val fragment = continuation.text.trim()
        if (!isRatingEchoIdentity(identity) || !containsExactToken(identity, fragment)) return false
        val separateRatings = lines.count { rating ->
            rating.bounds.left >= identityLine.bounds.right &&
                sameRow(identityLine.bounds, rating.bounds) &&
                RATING_ONLY.matches(rating.text.trim())
        }
        if (separateRatings != 1) return false

        val identityProofs = tesseractLines.filter { horizontallyOverlaps(it.bounds, identityLine.bounds) }
        val identityProven = if (identity.any(Char::isWhitespace)) {
            uniqueSameRowTesseractProof(identityLine, identity, identityProofs)
        } else {
            exactSameRowTesseractIdentityProof(identityLine, identity, identityProofs) != null
        }
        if (!identityProven) return false

        // The selected fragment can be real even when it also appears on the rating row.
        val continuationProofs = tesseractLines.filter { sameRow(it.bounds, continuation.bounds) }
        return continuationProofs.none { containsExactPhrase(it.text, fragment) } &&
            sameRowTesseractProofCount(continuation, fragment, continuationProofs) == 0
    }

    /** A separately stacked logo can echo part of the next in-column merchant rating. */
    private fun echoesStackedLogoFragment(
        continuation: OcrLine,
        lines: List<OcrLine>,
        emitted: List<OcrLine>,
        tesseractLines: List<OcrLine>
    ): Boolean {
        val column = DescriptionWithholdingGate.descriptionColumn(emitted)
        val logoBlock = continuation.block
        if (continuation.bounds.right > column.left || logoBlock < 0 ||
            emitted.any { it.block < 0 || it.block == logoBlock }
        ) return false
        val logo = lines.filter { it.block == logoBlock }
        if (logo.size < 2 || logo.first().bounds.top >= emitted.last().bounds.bottom ||
            logo.last().bounds.bottom <= emitted.first().bounds.top ||
            logo.maxOf { it.bounds.left } >= logo.minOf { it.bounds.right } ||
            logo.zipWithNext().any { (first, next) -> first.bounds.bottom > next.bounds.top } ||
            logo.any {
                it.bounds.right > column.left || isDescriptionControl(it.text) ||
                    OFFER.containsMatchIn(it.text) || OFFER_DETAIL.matches(it.text.trim())
            }
        ) return false

        val rating = DescriptionWithholdingGate.nextInDescriptionColumn(lines, emitted, column) ?: return false
        val text = rating.text.trim()
        val suffix = SUPPORTED_RATING_ECHO_SUFFIX.find(text) ?: return false
        val identity = text.substring(0, suffix.range.first).trimRatingEdgeGlyphs()
        val fragment = continuation.text.trim()
        if (identity.any(Char::isWhitespace) || !isRatingEchoIdentity(identity) ||
            fragment.length >= identity.length || !(identity.startsWith(fragment) || identity.endsWith(fragment))
        ) return false

        val proofRows = tesseractLines.filter {
            sameRow(it.bounds, rating.bounds) && horizontallyOverlaps(it.bounds, rating.bounds)
        }.sortedBy { it.bounds.left }
        if (proofRows.zipWithNext().any { (first, next) -> !orderedOnSameRow(first, next) }) return false
        val proof = MARKED_RATING_ECHO.matchEntire(proofRows.joinToString(" ") { it.text.trim() }) ?: return false
        if (proof.groupValues[1] != identity || proof.groupValues[2] != RATING_VALUE.find(suffix.value)?.value) {
            return false
        }
        return tesseractLines.none {
            sameRow(it.bounds, continuation.bounds) && horizontallyOverlaps(it.bounds, continuation.bounds) &&
                containsExactPhrase(it.text, fragment)
        }
    }

    /** A rating caption alone is not a store. Require the same positioned name in both engines,
     * a separate logo, and an exact token in the jointly read offer. */
    internal fun recoverDisputedOfferIdentity(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics
    ): CandidateFieldDiagnostics {
        val description = diagnostics.description
        val dispute = description.amountDispute ?: return diagnostics
        if (diagnostics.store.failure != FieldFailureReason.STORE_ANCHOR_MISSING ||
            diagnostics.redeemCode.state != FieldDiagnosticState.SUPPORTED
        ) return diagnostics
        val lines = mlkit.lines
        val action = uniqueActionBounds(lines) ?: return diagnostics
        val headline = description.evidence.filter { it.kind == OcrEvidenceKind.MLKIT_LINE }
            .map { ref ->
                lines.getOrNull(ref.lineIndex ?: return diagnostics)?.takeIf {
                    it.text == ref.text && it.bounds == ref.bounds
                } ?: return diagnostics
            }
        if (headline.isEmpty() || headline.any { it.bounds.bottom >= action.top }) return diagnostics
        val rating = lines.singleOrNull { SUPPORTED_RATING_ECHO_SUFFIX.containsMatchIn(it.text) } ?: return diagnostics
        val suffix = SUPPORTED_RATING_ECHO_SUFFIX.find(rating.text) ?: return diagnostics
        val identity = rating.text.substring(0, suffix.range.first).trim()
        if (!isRatingEchoIdentity(identity) || !isAdmissibleStoreIdentity(identity) ||
            !containsExactToken(dispute.template, identity) ||
            rating.bounds.top < headline.maxOf { it.bounds.bottom } || rating.bounds.bottom >= action.top
        ) return diagnostics
        val native = positionedRatingIdentity(rating, identity, tesseract) ?: return diagnostics
        val code = lines.singleOrNull { CODE_LABEL.containsMatchIn(it.text) } ?: return diagnostics
        if (code.bounds.top < rating.bounds.bottom || code.bounds.bottom >= action.top) return diagnostics
        val logo = lines.singleOrNull {
            it.bounds.right < headline.minOf { line -> line.bounds.left } &&
                it.bounds.top >= headline.first().bounds.top && it.bounds.bottom < rating.bounds.top &&
                it.text.trim().equals(identity, ignoreCase = true)
        } ?: return diagnostics
        val caption = supported(identity, mlkitRefs(lines, listOf(rating, logo)) + tesseractRefs(tesseract, listOf(native)))
        return diagnostics.copy(store = caption)
    }

    internal fun footerOnly(bounds: Rect, lines: List<OcrLine>): Boolean {
        val inside = lines.filter { bounds.contains(it.bounds) }
        if (inside.size != 2) return false
        val action = uniqueActionBounds(inside) ?: return false
        val control = inside.singleOrNull { it.text.trim().lowercase(Locale.ROOT) in FOOTER_CONTROL_TEXTS }
            ?: return false
        return sameRow(action, control.bounds) && !horizontallyOverlaps(action, control.bounds)
    }

    private fun uniqueActionBounds(lines: List<OcrLine>): Rect? =
        lines.singleOrNull { CouponRegionDetector.ACTION.matches(it.text.trim()) }?.bounds

    /**
     * A digit-bearing merchant identity may finish a visible full-span description only when the
     * crop proves the same immediate line in two independent structural roles: the continuation
     * itself and one later decimal-rating row. Both rows require separate exact-case positioned
     * Tesseract reads. This keeps arbitrary codes, SKUs, controls and distant alphanumeric text out
     * of the existing continuation path.
     */
    private fun ratingBackedAlphanumericContinuation(
        candidates: List<OcrLine>,
        description: String,
        tesseract: OcrRead
    ): OcrLine? {
        val continuation = candidates.firstOrNull() ?: return null
        val identity = continuation.text
        if (identity != identity.trim() || identity.length !in 2..100 ||
            identity.none(Char::isLetter) || identity.none(Char::isDigit) ||
            normalize(description).contains(normalize(identity)) ||
            CODE_LABEL.containsMatchIn(identity) || NO_CODE.matches(identity) ||
            CouponRegionDetector.ACTION.matches(identity) ||
            CouponRegionDetector.EXPIRY.find(identity) != null ||
            EXPIRY_SPAN.containsMatchIn(identity)
        ) return null

        val ratingRows = candidates.drop(1).filter { line ->
            val suffix = TRAILING_MERCHANT_RATING.find(line.text) ?: return@filter false
            suffix.range.last == line.text.lastIndex &&
                line.text.substring(0, suffix.range.first).trimEnd() == identity
        }
        val rating = ratingRows.singleOrNull() ?: return null
        if (sameRow(continuation.bounds, rating.bounds)) return null

        val continuationProof = exactSameRowTesseractIdentityProof(continuation, identity, tesseract.lines)
            ?: return null
        val ratingProof = exactSameRowTesseractIdentityProof(rating, identity, tesseract.lines)
            ?: return null
        return continuation.takeIf { continuationProof != ratingProof }
    }

    private fun exactSameRowTesseractIdentityProof(
        source: OcrLine,
        identity: String,
        tesseractLines: List<OcrLine>
    ): Int? = tesseractLines.withIndex().filter { (_, proof) ->
        proof.text == identity && sameRow(source.bounds, proof.bounds)
    }.singleOrNull()?.index

    private fun beforeTermsHeader(beforeCta: List<OcrLine>): List<OcrLine> =
        beforeCta.takeWhile { !TERMS_HEADER.matches(it.text.trim()) }

    private fun linesBeforeTermsHeader(lines: List<OcrLine>, beforeCta: List<OcrLine>): List<OcrLine> {
        val header = beforeCta.firstOrNull { TERMS_HEADER.matches(it.text.trim()) } ?: return lines
        return lines.takeWhile { it !== header }
    }

    private fun offerSpan(
        offerLine: OcrLine,
        beforeCta: List<OcrLine>,
        detail: Boolean,
        cropWidth: Int
    ): List<OcrLine> {
        val result = mutableListOf(offerLine)
        for (line in beforeCta.dropWhile { it != offerLine }.drop(1)) {
            val previous = result.last()
            if (line.text == "*" && line.bounds.top <= offerLine.bounds.bottom) {
                result += line
                continue
            }
            if (NO_CODE.matches(line.text) ||
                (!detail && line.block != offerLine.block) ||
                line.bounds.top - previous.bounds.bottom > offerLine.bounds.height() * 2 ||
                abs(line.bounds.left - offerLine.bounds.left) >
                maxOf(offerLine.bounds.height() * 3, cropWidth / 3)
            ) break
            if (CODE_LABEL.containsMatchIn(line.text) || CouponRegionDetector.ACTION.matches(line.text)) break
            result += line
        }
        return result
    }

    /**
     * A standalone no-code line is a structural role marker, never description text. The accepted
     * fallback is one closed local sequence only: header, candidate, marker, action. Adjacent lines
     * are used deliberately so a rejected or intervening line cannot be skipped by scanning upward.
     */
    private fun standaloneNoCodeDescription(
        lines: List<OcrLine>,
        beforeCta: List<OcrLine>,
        tesseract: OcrRead
    ): OcrLine? {
        val marker = lines.filter { NO_CODE.matches(it.text.trim()) }.singleOrNull() ?: return null
        val markerIndex = lines.indexOf(marker)
        val header = lines.getOrNull(markerIndex - 2) ?: return null
        val candidate = lines.getOrNull(markerIndex - 1) ?: return null
        val action = lines.getOrNull(markerIndex + 1) ?: return null

        if (header !in beforeCta || candidate !in beforeCta) return null
        if (!isTerminalActionRole(lines, action)) return null
        if (isNoCodeControl(header.text) || isNoCodeControl(candidate.text)) return null
        if (supportKey(header.text) == supportKey(candidate.text)) return null
        if (!containsExactPhrase(tesseract.fullText, header.text) ||
            !containsExactPhrase(tesseract.fullText, candidate.text)
        ) return null
        return candidate
    }

    private fun standaloneNoCodeBoundary(lines: List<OcrLine>, finalDescriptionLine: OcrLine): Boolean? {
        val markers = lines.filter { NO_CODE.matches(it.text.trim()) }
        if (markers.isEmpty()) return null
        val marker = markers.singleOrNull() ?: return false
        val finalIndex = lines.indexOf(finalDescriptionLine)
        val markerIndex = lines.indexOf(marker)
        return finalIndex >= 0 && markerIndex == finalIndex + 1 &&
            lines.getOrNull(markerIndex + 1)?.let { isTerminalActionRole(lines, it) } == true
    }

    private fun isTerminalActionRole(lines: List<OcrLine>, line: OcrLine): Boolean =
        CouponRegionDetector.ACTION.matches(line.text.trim()) ||
            (lines.lastOrNull() === line && !isNoCodeControl(line.text) && line.text.any(Char::isLetter))

    private fun isNoCodeControl(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.isBlank() ||
            CouponRegionDetector.ACTION.matches(trimmed) ||
            CouponRegionDetector.EXPIRY.find(trimmed) != null ||
            EXPIRY_SPAN.containsMatchIn(trimmed) ||
            RATING_ONLY.matches(trimmed) ||
            CODE_LABEL.containsMatchIn(trimmed) ||
            CODE_LIKE.matches(trimmed) ||
            NO_CODE.matches(trimmed)
    }

    private fun resolveStore(
        structure: DescriptionStructure?,
        lines: List<OcrLine>,
        tesseract: OcrRead,
        description: FieldDiagnostic,
        continuationLine: OcrLine?,
        confirmed: ConfirmedLetterWord? = null
    ): FieldDiagnostic {
        if (structure == null) {
            val ratingPrefix = ratingPrefixStore(lines, tesseract)
                ?: return unresolved(FieldFailureReason.STORE_ANCHOR_MISSING)
            return supported(
                requireNotNull(ratingPrefix.value),
                mlkitRefs(lines, ratingPrefix.evidenceLines) +
                    tesseractSupport(tesseract, requireNotNull(ratingPrefix.value))
            )
        }
        val descriptionLines = structure.descriptionSelection?.descriptionLines
            ?.takeIf { description.state == FieldDiagnosticState.SUPPORTED }
        fun select(read: OcrRead) = selectStore(
            structure.beforeCta,
            structure.storeAnchorLine,
            lines,
            descriptionLines,
            description.value?.takeIf { description.state == FieldDiagnosticState.SUPPORTED },
            read,
            continuationLine?.takeIf { descriptionLines != null }
        )
        val rawSelection = select(tesseract)
        val confirmedSelection = confirmedWordStore(rawSelection, confirmed.takeIf { descriptionLines != null }, ::select)
        if (confirmed != null && confirmedSelection != null) {
            // The ref of the replaced token keeps the raw Tesseract text; the letter proofs say why it counts.
            val witnesses = confirmedSelection.tesseractEvidenceLines.distinct().map { line ->
                OcrEvidenceRef(
                    OcrEvidenceKind.TESSERACT_LINE,
                    if (line === confirmed.storeToken) confirmed.token.text else line.text,
                    Rect(line.bounds),
                    confirmed.storeRead.lines.indexOf(line).takeIf { it >= 0 }
                )
            }
            return supported(
                requireNotNull(confirmedSelection.value),
                mlkitRefs(lines, confirmedSelection.evidenceLines) + witnesses + letterProofRefs(lines, confirmed)
            )
        }
        val selection = rawSelection
        val evidence = mlkitRefs(lines, selection.evidenceLines) +
            if (selection.tesseractEvidenceLines.isNotEmpty()) {
                tesseractRefs(tesseract, selection.tesseractEvidenceLines)
            } else listOf(fullTextRef(tesseract))
        return selection.value?.let { supported(it, evidence) }
            ?: unresolved(requireNotNull(selection.failure), evidence)
    }

    /**
     * Revision 61, a narrow exception to exact-case store proof from both engines (decision U1): when the
     * raw read leaves the store STORE_IDENTITY_UNCONFIRMED and the description was verified through
     * [confirmed], the existing store rule is asked once more with the pixel-confirmed word on the
     * description-row token. The result is used only when the store identity is exactly that word and the
     * replaced token is one of its positioned Tesseract witnesses. Null keeps the raw selection.
     */
    private fun confirmedWordStore(
        raw: StoreSelection,
        confirmed: ConfirmedLetterWord?,
        select: (OcrRead) -> StoreSelection
    ): StoreSelection? {
        if (confirmed == null || raw.failure != FieldFailureReason.STORE_IDENTITY_UNCONFIRMED) return null
        return select(confirmed.storeRead).takeIf { selection ->
            selection.value == confirmed.word && selection.tesseractEvidenceLines.any { it === confirmed.storeToken }
        }
    }

    private class StoreSelection(
        val value: String?,
        val failure: FieldFailureReason?,
        val evidenceLines: List<OcrLine>,
        val tesseractEvidenceLines: List<OcrLine> = emptyList()
    ) {
        init {
            require((value == null) != (failure == null))
        }
    }

    private class StoreUnit(val text: String, val bounds: Rect, val lines: List<OcrLine>) {
        val key: String = text.lowercase()
    }

    private data class TrailingMerchantTuple(
        val identity: OcrLine,
        val rating: OcrLine,
        val descriptionSupportIndex: Int,
        val ratingSupportIndex: Int
    )

    /**
     * Store is withheld by default. Only one structural role may emit it: exactly one header identity
     * (above the store anchor) rendered at least twice with distinct bounds, such as a logo wordmark
     * echoed by the title, whose bottom-most occurrence (which owns the emitted display case) has
     * exact-case, word-boundary Tesseract support.
     * `About X` detail-sheet labels are navigation, not identity: X may be shorter than, or differ in
     * case from, the visible merchant. Lines below the anchor, single-occurrence header lines, fused
     * neighbours and bag-of-words support never prove merchant identity either, because OCR agreement
     * checks reading, not role.
     * Action-role rows (`CouponRegionDetector.ACTION`) are controls, never identity, even when repeated
     * across a merged surface: they still form units and count toward ambiguity, but a unit containing
     * one is never emitted, so the sole echo being such a unit withholds the store as unconfirmed.
     */
    private fun selectStore(
        beforeCta: List<OcrLine>,
        storeAnchorLine: OcrLine,
        lines: List<OcrLine>,
        supportedDescriptionLines: List<OcrLine>?,
        supportedDescription: String?,
        tesseract: OcrRead,
        supportedContinuation: OcrLine?
    ): StoreSelection {
        val header = beforeCta.takeWhile { it != storeAnchorLine }
        val echoes = storeUnits(header)
            .groupBy(StoreUnit::key)
            .filterValues { occurrences -> occurrences.map { it.bounds }.distinct().size >= 2 }
        if (echoes.size > 1) {
            return withheldStore(
                FieldFailureReason.STORE_AMBIGUOUS,
                echoes.values.flatten().flatMap(StoreUnit::lines).distinct()
            )
        }
        val occurrences = echoes.values.singleOrNull()
        if (occurrences == null) {
            return trailingMerchantStore(lines, supportedDescriptionLines, tesseract)
                ?: ratingPrefixStore(lines, tesseract)
                ?: crossRoleIdentityStore(
                    lines,
                    supportedDescriptionLines,
                    supportedDescription,
                    tesseract
                )
                ?: supportedRatingEchoStore(
                    lines,
                    supportedDescriptionLines,
                    supportedDescription,
                    tesseract
                )
                ?: (if (supportedDescriptionLines != null && supportedContinuation != null) {
                    crossRoleIdentityStore(
                        lines,
                        supportedDescriptionLines + supportedContinuation,
                        supportedDescription,
                        tesseract
                    )
                } else null)
                ?: fusedStarRatingStore(lines, supportedDescriptionLines, supportedDescription, tesseract)
                ?: standaloneCaptionStore(
                    lines,
                    supportedDescriptionLines,
                    supportedDescription,
                    tesseract,
                    supportedContinuation
                )
                ?: withheldStore(FieldFailureReason.STORE_IDENTITY_UNCONFIRMED, header)
        }
        val selected = occurrences.maxWith(
            compareBy<StoreUnit>({ it.bounds.bottom }, { it.bounds.top }, { it.bounds.left })
        )
        val evidenceLines = occurrences.flatMap(StoreUnit::lines).distinct()
        return when {
            selected.text.length > 100 -> withheldStore(FieldFailureReason.STORE_INVALID, evidenceLines)
            !containsExactPhrase(tesseract.fullText, selected.text) ->
                withheldStore(FieldFailureReason.STORE_DISAGREEMENT, evidenceLines)
            occurrences.any(::containsActionRole) ->
                withheldStore(FieldFailureReason.STORE_IDENTITY_UNCONFIRMED, evidenceLines)
            else -> StoreSelection(selected.text, null, evidenceLines)
        }
    }

    /**
     * TRAILING_MERCHANT_ROLE_V1 is a fail-closed fallback after the echo-only selector has
     * returned STORE_IDENTITY_UNCONFIRMED. It requires one complete geometry-grounded role tuple:
     * a whole letters-only ML Kit identity left of the supported description's final line, a
     * nearby later decimal-rating row, and two distinct exact-case Tesseract occurrences grounded
     * independently in the description and rating rows. The rating prefix never supplies text.
     */
    private fun trailingMerchantStore(
        lines: List<OcrLine>,
        descriptionLines: List<OcrLine>?,
        tesseract: OcrRead
    ): StoreSelection? {
        if (descriptionLines.isNullOrEmpty()) return null
        val descriptionBounds = descriptionLines.map(OcrLine::bounds)
        val finalDescription = descriptionBounds.maxWith(
            compareBy<Rect>({ it.bottom }, { it.top }, { it.left }, { it.right })
        )
        val identities = lines.filter { line ->
            val text = line.text.trim()
            val bounds = line.bounds
            val maxHeight = maxOf(bounds.height(), finalDescription.height()).coerceAtLeast(1)
            line.text == text && text.length in 2..100 && text.all(Char::isLetter) &&
                descriptionBounds.none { intersects(bounds, it) } &&
                bounds.right <= finalDescription.left &&
                finalDescription.left - bounds.right <= 2 * maxHeight &&
                2 * overlap(bounds.top, bounds.bottom, finalDescription.top, finalDescription.bottom) >=
                minOf(bounds.height(), finalDescription.height())
        }

        val identity = identities.singleOrNull() ?: return null
        val rating = lines.filter { candidate ->
            candidate !== identity && TRAILING_MERCHANT_RATING.containsMatchIn(candidate.text) &&
                candidate.bounds.top >= identity.bounds.bottom &&
                candidate.bounds.top - identity.bounds.bottom <=
                maxOf(identity.bounds.height(), candidate.bounds.height())
        }.singleOrNull() ?: return null

        val tuples = mutableListOf<TrailingMerchantTuple>()
        val descriptionSupport = tesseract.lines.withIndex().filter { (_, tessLine) ->
            tessLine.text.trim() == identity.text && descriptionBounds.any { description ->
                horizontallyOverlaps(tessLine.bounds, description) &&
                    hasHalfHeightOverlap(tessLine.bounds, description)
            }
        }
        val ratingSupport = tesseract.lines.withIndex().filter { (_, tessLine) ->
            tessLine.text.trim() == identity.text &&
                horizontallyOverlaps(tessLine.bounds, rating.bounds) &&
                hasHalfHeightOverlap(tessLine.bounds, rating.bounds)
        }
        for ((descriptionIndex) in descriptionSupport) {
            for ((ratingIndex) in ratingSupport) {
                if (descriptionIndex != ratingIndex) {
                    tuples += TrailingMerchantTuple(identity, rating, descriptionIndex, ratingIndex)
                }
            }
        }
        val resolved = tuples.singleOrNull() ?: return null
        return StoreSelection(resolved.identity.text, null, listOf(resolved.identity, resolved.rating))
    }

    /**
     * Final fail-closed store fallback for one complete ML Kit merchant prefix fused to a decimal
     * rating. Tesseract must read the same merchant words, in the same case and order, on that row;
     * anything else on the row may only be the optional star and rating. The rating never supplies
     * store text.
     *
     * Dual-engine agreement proves the reading, not merchant role, so a product or card caption
     * (frozen-65 D024 `Flipkart Axis bank credit card 4.39`) is withheld, never truncated, when:
     * - another ML Kit line in the crop equals, case-insensitively after whitespace collapse, a proper
     *   contiguous word sub-phrase of the prefix (a merchant logo above a merchant-plus-product
     *   caption); a line equal to the whole prefix, or longer than it, does not count; or
     * - the prefix has more than three words. This bound is structural but was fitted on development
     *   data (the longest frozen-65 recovery is two words) and still owes holdout proof.
     */
    private fun ratingPrefixStore(lines: List<OcrLine>, tesseract: OcrRead): StoreSelection? {
        val pattern = Regex("""^([A-Za-z]+(?: [A-Za-z]+)*)(\s*[\*★☆]?\s*)(\d[.,]\d{1,2})$""")
        val maxPrefixWords = 3
        val candidates = lines.mapNotNull { line ->
            val match = pattern.matchEntire(line.text.trim()) ?: return@mapNotNull null
            if (match.groupValues[2].none(Char::isWhitespace)) return@mapNotNull null
            val merchant = match.groupValues[1]
            if (merchant.none(Char::isLowerCase)) return@mapNotNull null
            val wanted = merchant.split(' ')
            if (wanted.size > maxPrefixWords) return@mapNotNull null
            if (hasProperSubPhraseLine(wanted, line, lines)) return@mapNotNull null

            val row = tesseract.lines.withIndex()
                .filter { (_, token) ->
                    token.bounds.centerX() in line.bounds.left..line.bounds.right &&
                        sameRow(token.bounds, line.bounds)
                }
                .sortedWith(compareBy({ it.value.bounds.left }, { it.value.bounds.top }, { it.index }))
            if (row.size < wanted.size) return@mapNotNull null
            if (row.take(wanted.size).map { it.value.text.trim() } != wanted) return@mapNotNull null

            val suffix = row.drop(wanted.size).map { it.value.text.trim() }.toMutableList()
            if (suffix.firstOrNull() in setOf("*", "★", "☆")) suffix.removeAt(0)
            val suffixSupported = suffix.isEmpty() ||
                (suffix.size == 1 && Regex("""\d[.,]\d{1,2}""").matches(suffix.single()))
            merchant.takeIf { suffixSupported }?.let { value ->
                StoreSelection(value, null, listOf(line))
            }
        }
        return candidates.singleOrNull()
    }

    /**
     * Final fallback for one candidate-local identity echoed across two different roles. The
     * emitted value is an unchanged standalone ML Kit line below the supported description. The
     * same exact-case whole phrase must occur inside that description and in positioned Tesseract
     * evidence over the description, while the standalone line remains before any code or action.
     */
    private fun crossRoleIdentityStore(
        lines: List<OcrLine>,
        descriptionLines: List<OcrLine>?,
        description: String?,
        tesseract: OcrRead
    ): StoreSelection? {
        if (descriptionLines.isNullOrEmpty() || description.isNullOrBlank()) return null
        val descriptionBounds = descriptionLines.map(OcrLine::bounds)
        val descriptionBottom = descriptionBounds.maxOf(Rect::bottom)
        val controlTop = lines.asSequence()
            .filter { line ->
                CODE_LABEL.containsMatchIn(line.text) ||
                    CouponRegionDetector.ACTION.matches(line.text.trim())
            }
            .minOfOrNull { it.bounds.top } ?: Int.MAX_VALUE
        val candidates = lines.filter { line ->
            val text = line.text.trim()
            line.text == text && text.length in 2..100 && text.all(Char::isLetter) &&
                line.bounds.top >= descriptionBottom && line.bounds.bottom <= controlTop &&
                descriptionBounds.none { intersects(line.bounds, it) } &&
                !isNoCodeControl(text) && !ABOUT.matches(text) && !TERMS_HEADER.matches(text) &&
                !OFFER.containsMatchIn(text)
        }
        val identity = candidates.singleOrNull() ?: return null
        if (exactPhraseCount(description, identity.text) != 1) return null
        val tesseractDescriptionSupport = tesseract.lines.filter { line ->
            containsExactPhrase(line.text, identity.text) &&
                descriptionBounds.any { bounds ->
                    horizontallyOverlaps(line.bounds, bounds) && hasHalfHeightOverlap(line.bounds, bounds)
                }
        }
        if (tesseractDescriptionSupport.sumOf { exactPhraseCount(it.text, identity.text) } != 1) return null
        val mlkitDescriptionSupport = descriptionLines.filter {
            containsExactPhrase(it.text, identity.text)
        }
        if (mlkitDescriptionSupport.sumOf { exactPhraseCount(it.text, identity.text) } != 1) return null
        return StoreSelection(
            identity.text,
            null,
            mlkitDescriptionSupport + identity,
            tesseractDescriptionSupport
        )
    }

    /**
     * Last store fallback: one whole crop-local identity must occur once in a rating role and at
     * least once outside that role. A supported description establishes that field extraction has
     * reached this boundary; it does not supply merchant text. The emitted value remains one
     * byte-exact ML Kit identity variant with exact-case, positioned Tesseract support on either
     * qualifying occurrence.
     */
    private fun supportedRatingEchoStore(
        lines: List<OcrLine>,
        descriptionLines: List<OcrLine>?,
        description: String?,
        tesseract: OcrRead
    ): StoreSelection? {
        if (descriptionLines.isNullOrEmpty() || description.isNullOrBlank()) return null

        val ratingOnly = lines.filter { RATING_ONLY.matches(it.text.trim()) }
        val occurrences = lines.mapNotNull { line ->
            val raw = line.text.trim()
            if (raw.isEmpty()) return@mapNotNull null
            val suffix = SUPPORTED_RATING_ECHO_SUFFIX.find(raw)
            val splitRating = suffix == null && ratingOnly.any { rating ->
                rating !== line && sameRow(line.bounds, rating.bounds)
            }
            val identity = when {
                suffix != null -> raw.substring(0, suffix.range.first).trimEnd().trimRatingEdgeGlyphs()
                splitRating -> raw.trimRatingEdgeGlyphs()
                else -> raw
            }
            if (!isRatingEchoIdentity(identity)) return@mapNotNull null
            RatingEchoOccurrence(line, identity, suffix != null || splitRating)
        }

        val groups = occurrences.groupBy { it.identity.lowercase() }
            .values
            .filter { group ->
                group.count(RatingEchoOccurrence::rating) == 1 && group.any { !it.rating }
            }
        val group = groups.singleOrNull() ?: return null
        val supportedVariants = group.groupBy(RatingEchoOccurrence::identity).mapNotNull { (variant, rows) ->
            val proofs = rows.flatMap { row ->
                ratingEchoTesseractProof(row, tesseract.lines)
            }.distinct()
            variant.takeIf { proofs.isNotEmpty() }
        }
        val emitted = supportedVariants.singleOrNull() ?: return null
        val proofIndexes = group.filter { it.identity == emitted }.flatMap { row ->
            ratingEchoTesseractProof(row, tesseract.lines)
        }.distinct()
        if (proofIndexes.isEmpty()) return null
        return StoreSelection(
            emitted,
            null,
            group.map(RatingEchoOccurrence::line).distinct(),
            proofIndexes.map(tesseract.lines::get)
        )
    }

    /**
     * The last no-echo fallback. ML Kit fused the rating star into the identity (`IKEAt 4.51`)
     * while positioned Tesseract reads `IKEA * 4.51`. The whole identity I is emitted only when:
     * - the description is SUPPORTED;
     * - exactly one ML Kit line reads `P r` with a decimal rating r, and P is I plus exactly one trailing
     *   non-space character;
     * - the same-row, horizontally overlapping Tesseract row (joined left to right) reads exactly `I <star> r`
     *   with the star as its own token, byte-identical I and the same r;
     * - I is a rating-echo identity and an admissible store identity, and no other ML Kit line is a proper
     *   sub-phrase of it;
     * - I occurs exactly once, case-exact, as a whole phrase in the supported description and is its final
     *   phrase (so `Axis Bank` never matches inside `...Axis Bank Credit Card`);
     * - over the description rows, positioned Tesseract reads I exactly once, and exactly one ML Kit
     *   description line contains I, exactly once.
     */
    private fun fusedStarRatingStore(
        lines: List<OcrLine>,
        descriptionLines: List<OcrLine>?,
        description: String?,
        tesseract: OcrRead
    ): StoreSelection? {
        if (descriptionLines.isNullOrEmpty() || description.isNullOrBlank()) return null
        val ratingRows = lines.mapNotNull { line ->
            FUSED_STAR_RATING_ROW.matchEntire(line.text.trim())?.let { line to it }
        }
        val (ratingLine, ratingMatch) = ratingRows.singleOrNull() ?: return null
        val (fusedIdentity, rating) = ratingMatch.destructured
        val ratingProof = tesseract.lines.filter {
            sameRow(ratingLine.bounds, it.bounds) && horizontallyOverlaps(ratingLine.bounds, it.bounds)
        }.sortedBy { it.bounds.left }
        if (ratingProof.none { it.text.trim().length == 1 && it.text.trim()[0] in "★☆*" }) return null
        val marked = MARKED_RATING_ECHO.matchEntire(ratingProof.joinToString(" ") { it.text.trim() }) ?: return null
        val identity = marked.groupValues[1]
        if (marked.groupValues[2] != rating || fusedIdentity.length != identity.length + 1 ||
            !fusedIdentity.startsWith(identity) || fusedIdentity.last().isWhitespace()
        ) return null
        if (!isRatingEchoIdentity(identity) || !isAdmissibleStoreIdentity(identity) ||
            hasProperSubPhraseLine(identity.split(Regex("""\s+""")), ratingLine, lines)
        ) return null

        if (exactPhraseCount(description, identity) != 1) return null
        val descriptionKey = supportKey(description)
        val identityKey = supportKey(identity)
        if (descriptionKey != identityKey && !descriptionKey.endsWith(" $identityKey")) return null
        val carriers = descriptionLines.filter { exactPhraseCount(it.text, identity) > 0 }
        val carrier = carriers.singleOrNull()?.takeIf { exactPhraseCount(it.text, identity) == 1 } ?: return null
        val rows = descriptionLines.map { line ->
            tesseract.lines.filter { sameRow(line.bounds, it.bounds) && horizontallyOverlaps(line.bounds, it.bounds) }
                .sortedBy { it.bounds.left }
        }
        if (rows.sumOf { row -> exactPhraseCount(row.joinToString(" ") { it.text.trim() }, identity) } != 1) return null
        val words = identity.split(Regex("""\s+""")).toSet()
        val descriptionProof = rows.single { row ->
            exactPhraseCount(row.joinToString(" ") { it.text.trim() }, identity) == 1
        }.filter { proof -> proof.text.trim().split(Regex("""\s+""")).any(words::contains) }
        return StoreSelection(identity, null, listOf(ratingLine, carrier), ratingProof + descriptionProof)
    }

    /**
     * The last no-echo fallback (Revision 54): one standalone multi-word caption directly below the
     * verified description, confirmed as a whole capitalised phrase inside that description. It runs only
     * where every earlier selector declined, so no store emitted before it changes. The caption's ML Kit
     * text is emitted unchanged only when all of these hold:
     * - the description is SUPPORTED, exactly one strict action line exists, and no ML Kit line outside
     *   the description ends in a decimal rating (rating layouts stay with the rating selectors);
     * - the caption is the next line in the description column: at or below the description bottom, at
     *   or above the first code label or action, within [DescriptionWithholdingGate.CONTINUATION_GAP]
     *   first-line heights, starting within one first-line height of the column's left edge, and alone
     *   on its row;
     * - it is two or more single-spaced letters-only words, each starting with an upper-case letter, is
     *   an admissible identity, and no other ML Kit line is a proper sub-phrase of it;
     * - the exact-case phrase occurs once in the description and once in exactly one ML Kit description
     *   line, as a complete capitalised run: the word before it is all lower case, the word after it
     *   does not start with an upper-case letter, a digit or a currency sign, and no joining punctuation
     *   touches it (so `Axis Bank` never matches inside `... Axis Bank Credit Card`);
     * - positioned Tesseract word tokens read the caption row as exactly the caption's words and read
     *   the phrase exactly once over the description rows, with no token shared between the two proofs.
     */
    private fun standaloneCaptionStore(
        lines: List<OcrLine>,
        descriptionLines: List<OcrLine>?,
        description: String?,
        tesseract: OcrRead,
        continuation: OcrLine?
    ): StoreSelection? {
        if (descriptionLines.isNullOrEmpty() || description.isNullOrBlank()) return null
        val emitted = descriptionLines + listOfNotNull(continuation)
        if (lines.any { line -> emitted.none { it === line } && ENDS_IN_DECIMAL_RATING.containsMatchIn(line.text) }) {
            return null
        }
        val controls = lines.filter {
            CODE_LABEL.containsMatchIn(it.text) || CouponRegionDetector.ACTION.matches(it.text.trim())
        }
        if (lines.count { CouponRegionDetector.ACTION.matches(it.text.trim()) } != 1) return null

        val column = DescriptionWithholdingGate.descriptionColumn(emitted)
        val caption = DescriptionWithholdingGate.nextInDescriptionColumn(lines, emitted, column) ?: return null
        val firstLineHeight = emitted.first().bounds.height().coerceAtLeast(1)
        val descriptionBottom = emitted.maxOf { it.bounds.bottom }
        if (caption.bounds.top < descriptionBottom || caption.bounds.bottom > controls.minOf { it.bounds.top } ||
            caption.bounds.top - emitted.last().bounds.bottom >
            DescriptionWithholdingGate.CONTINUATION_GAP * firstLineHeight ||
            abs(caption.bounds.left - column.left) > firstLineHeight ||
            lines.any { it !== caption && sameRow(it.bounds, caption.bounds) }
        ) return null

        val identity = caption.text
        if (identity != identity.trim() || identity.length > 100 || !CAPITALISED_PHRASE.matches(identity) ||
            !isRatingEchoIdentity(identity) || !isAdmissibleStoreIdentity(identity)
        ) return null
        val words = identity.split(' ')
        if (hasProperSubPhraseLine(words, caption, lines)) return null

        if (exactPhraseCount(description, identity) != 1) return null
        val wholePhrase = Regex("(?<![\\p{L}\\d])${Regex.escape(identity)}(?![\\p{L}\\d])")
        val occurrence = wholePhrase.findAll(description).singleOrNull() ?: return null
        val before = description.substring(0, occurrence.range.first)
        val after = description.substring(occurrence.range.last + 1)
        if (before.isNotEmpty() && !before.last().isWhitespace()) return null
        if (after.firstOrNull()?.let { it in PHRASE_JOINERS } == true) return null
        val previousWord = before.trim().split(Regex("""\s+""")).last()
        if (previousWord.isNotEmpty() && !previousWord.all(Char::isLowerCase)) return null
        val nextStart = after.trim().firstOrNull()
        if (nextStart != null && (nextStart.isUpperCase() || nextStart.isDigit() ||
                nextStart.category == CharCategory.CURRENCY_SYMBOL)
        ) return null
        val carrier = descriptionLines.filter { wholePhrase.containsMatchIn(it.text) }.singleOrNull()
            ?.takeIf { wholePhrase.findAll(it.text).count() == 1 } ?: return null

        val captionProof = tesseract.lines.filter {
            sameRow(caption.bounds, it.bounds) && horizontallyOverlaps(caption.bounds, it.bounds)
        }.sortedBy { it.bounds.left }
        if (captionProof.map { it.text.trim() } != words) return null
        if (descriptionLines.sumOf { sameRowTesseractProofCount(it, identity, tesseract.lines) } != 1) return null
        val descriptionProof = descriptionLines.flatMap { line ->
            tesseract.lines.filter { sameRow(line.bounds, it.bounds) && it.text.trim().none(Char::isWhitespace) }
                .sortedBy { it.bounds.left }
                .windowed(words.size)
                .filter { window ->
                    window.map { it.text.trim() } == words &&
                        window.zipWithNext().all { (first, second) -> orderedOnSameRow(first, second) }
                }
        }.singleOrNull() ?: return null
        if (descriptionProof.any { proof -> captionProof.any { it === proof } }) return null
        return StoreSelection(identity, null, listOf(carrier, caption), descriptionProof + captionProof)
    }

    internal fun recoverBoundedRatingEchoStore(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics,
        reread: (OcrLine, Rect?) -> OcrLine?
    ): CandidateFieldDiagnostics {
        if (diagnostics.store.failure != FieldFailureReason.STORE_IDENTITY_UNCONFIRMED ||
            diagnostics.description.state != FieldDiagnosticState.SUPPORTED
        ) return diagnostics

        val tuples = mlkit.lines.flatMap { ratingRow ->
            val match = FUSED_RATING_ECHO.matchEntire(ratingRow.text.trim()) ?: return@flatMap emptyList()
            val (identity, rating) = match.destructured
            if (!isRatingEchoIdentity(identity)) return@flatMap emptyList()
            mlkit.lines.filter { echo ->
                echo !== ratingRow && echo.bounds.right <= ratingRow.bounds.left &&
                    sameRow(echo.bounds, ratingRow.bounds) &&
                    echo.text.trim().equals(identity, ignoreCase = true)
            }.map { echo -> FusedRatingEcho(ratingRow, echo, identity, rating) }
        }
        val target = when (tuples.size) {
            0 -> joinedRatingDescriptionEcho(mlkit, tesseract, diagnostics)
            1 -> tuples.single()
            else -> null
        } ?: return if (tuples.isEmpty()) {
            recoverWrappedRatingEchoStore(mlkit, tesseract, diagnostics) { reread(it, null) }
        } else diagnostics
        val echoCase = target.echo.text.trim()
        val competingEchoCase = tuples.isNotEmpty() && echoCase != target.identity && sameRowTesseractProofCount(
            target.echo, echoCase,
            tesseract.lines.filter { horizontallyOverlaps(target.echo.bounds, it.bounds) }
        ) > 0
        if (competingEchoCase || conflictingBaselineRatingEcho(target, tesseract.lines)) return diagnostics
        val proof = reread(target.ratingRow, target.leftHint) ?: return diagnostics
        val match = MARKED_RATING_ECHO.matchEntire(proof.text.trim()) ?: return diagnostics
        if (!sameRow(target.ratingRow.bounds, proof.bounds) ||
            !horizontallyOverlaps(target.ratingRow.bounds, proof.bounds) ||
            match.groupValues[1] != target.identity || match.groupValues[2] != target.rating
        ) return diagnostics

        val hint = target.leftHint
        if (hint != null && (!intersects(hint, proof.bounds) || proof.bounds.left < hint.left ||
                proof.bounds.right > target.ratingRow.bounds.right)
        ) return diagnostics
        return diagnostics.copy(store = supported(
            target.identity,
            mlkitRefs(mlkit.lines, listOf(target.ratingRow, target.echo)) +
                tesseractRefs(tesseract, target.positionedEvidence) +
                OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, proof.text, Rect(proof.bounds))
        ))
    }

    private fun joinedRatingDescriptionEcho(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics
    ): FusedRatingEcho? {
        val description = diagnostics.description
        val value = description.value ?: return null
        val lines = mlkit.lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val emitted = description.evidence.filter { it.kind == OcrEvidenceKind.MLKIT_LINE }.map { ref ->
            ref.lineIndex?.let(lines::getOrNull)?.takeIf { it.text == ref.text && it.bounds == ref.bounds }
                ?: return null
        }
        val tail = emitted.lastOrNull() ?: return null
        val column = DescriptionWithholdingGate.descriptionColumn(emitted)
        val rating = DescriptionWithholdingGate.nextInDescriptionColumn(lines, emitted, column) ?: return null
        val strictAction = uniqueActionBounds(lines)
        val action = strictAction ?: verifiedDecoratedStoreDelimiter(lines, tail.bounds.bottom, diagnostics)
            ?: return null
        if (rating.bounds.top < tail.bounds.bottom || rating.bounds.bottom > action.top ||
            rating.bounds.top - tail.bounds.bottom >
                DescriptionWithholdingGate.CONTINUATION_GAP * emitted.first().bounds.height() ||
            lines.any { it !== rating && sameRow(it.bounds, rating.bounds) && horizontallyOverlaps(it.bounds, column) }
        ) return null
        val match = FUSED_RATING_ECHO.matchEntire(rating.text.trim()) ?: return null
        val (identity, decimal) = match.destructured
        if (!isRatingEchoIdentity(identity) || !isAdmissibleStoreIdentity(identity) ||
            hasProperSubPhraseLine(identity.split(Regex("""\s+""")), rating, lines)
        ) return null
        if (exactPhraseCount(value, identity) != 1) return null
        val wholeTail = " ${supportKey(identity)}"
        val nativeCaption = positionedRatingIdentity(rating, identity, tesseract) ?: return null
        if (supportKey(value).endsWith(wholeTail)) {
            if (strictAction == null || exactPhraseCount(tail.text, identity) != 1 ||
                !supportKey(tail.text).endsWith(wholeTail)
            ) return null
            val nativeTail = positionedRatingIdentity(tail, identity, tesseract) ?: return null
            if (nativeTail === nativeCaption) return null
            return FusedRatingEcho(rating, tail, identity, decimal, listOf(nativeTail, nativeCaption))
        }

        val caption = nativeCaption.bounds
        if (caption.left >= rating.bounds.left || caption.right > rating.bounds.right ||
            caption.top < rating.bounds.top || caption.bottom > rating.bounds.bottom
        ) return null
        val wholeMerchant = Regex("(?<![\\p{L}\\d-])${Regex.escape(identity)}(?![\\p{L}\\d-])")
        val carrier = emitted.singleOrNull { line ->
            val occurrence = wholeMerchant.findAll(line.text).singleOrNull() ?: return@singleOrNull false
            val qualifier = line.text.substring(occurrence.range.last + 1).trim()
            qualifier.matches(Regex("""\p{Ll}+(?:[- ]\p{Ll}+)*"""))
        } ?: return null
        val nativeEcho = positionedRatingIdentity(carrier, identity, tesseract) ?: return null
        if (nativeEcho === nativeCaption) return null
        val nativeRow = positionedCurrencyRows(carrier, tesseract).singleOrNull() ?: return null
        if (nativeRow.joinToString(" ") { it.text.trim() } != CropOcr.collapseAmountWhitespace(carrier.text)) return null

        return FusedRatingEcho(rating, carrier, identity, decimal, listOf(nativeEcho, nativeCaption), Rect(caption))
    }

    private fun positionedRatingIdentity(source: OcrLine, identity: String, tesseract: OcrRead): OcrLine? =
        exactSameRowTesseractIdentityProof(source, identity, tesseract.lines)?.let(tesseract.lines::get)
            ?.takeIf { horizontallyOverlaps(it.bounds, source.bounds) }

    private fun verifiedDecoratedStoreDelimiter(
        lines: List<OcrLine>,
        descriptionBottom: Int,
        diagnostics: CandidateFieldDiagnostics
    ): Rect? {
        if (diagnostics.redeemCodeState != RedeemCodeState.NOT_VISIBLE) return null
        val action = decoratedTerminalAction(lines, descriptionBottom) ?: return null
        if (diagnostics.redeemCodeEvidenceText != action.text.trim()) return null
        val words = terminalActionWords(action.text) ?: return null
        val evidence = diagnostics.redeemCode.evidence
        if (evidence.none { it.kind == OcrEvidenceKind.MLKIT_LINE && it.text == action.text && it.bounds == action.bounds } ||
            evidence.none {
                it.kind == OcrEvidenceKind.TESSERACT_LINE && it.text?.let(::terminalActionWords) == words &&
                    it.bounds?.let { bounds ->
                        sameRow(bounds, action.bounds) && horizontallyOverlaps(bounds, action.bounds)
                    } == true
            }
        ) return null
        return action.bounds
    }

    private fun recoverWrappedRatingEchoStore(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics,
        reread: (OcrLine) -> OcrLine?
    ): CandidateFieldDiagnostics {
        val description = diagnostics.description
        val value = description.value ?: return diagnostics
        val lines = mlkit.lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val emitted = description.evidence.filter { it.kind == OcrEvidenceKind.MLKIT_LINE }.map { ref ->
            val source = ref.lineIndex?.let(lines::getOrNull) ?: return diagnostics
            if (source.bounds != ref.bounds || !matchesVerifiedDescriptionText(source, ref, description, tesseract)) {
                return diagnostics
            }
            source
        }
        if (emitted.size < 2 || emitted.distinct().size != emitted.size) return diagnostics
        val (first, last) = emitted.takeLast(2)
        if (first.bounds.bottom > last.bounds.top || !horizontallyOverlaps(first.bounds, last.bounds) ||
            DescriptionWithholdingGate.nextInDescriptionColumn(
                lines, listOf(first), DescriptionWithholdingGate.descriptionColumn(listOf(first))
            ) !== last
        ) return diagnostics

        val column = DescriptionWithholdingGate.descriptionColumn(emitted)
        val caption = DescriptionWithholdingGate.nextInDescriptionColumn(lines, emitted, column) ?: return diagnostics
        val action = uniqueActionBounds(lines) ?: return diagnostics
        val identity = caption.text.trim()
        if (caption.bounds.top < last.bounds.bottom || caption.bounds.bottom > action.top ||
            caption.bounds.top - last.bounds.bottom >
                DescriptionWithholdingGate.CONTINUATION_GAP * emitted.first().bounds.height() ||
            !isRatingEchoIdentity(identity) || !isAdmissibleStoreIdentity(identity)
        ) return diagnostics
        val rating = lines.singleOrNull {
            it.bounds.left >= caption.bounds.right && it.bounds.bottom <= action.top &&
                sameRow(it.bounds, caption.bounds) && RATING_VALUE.matches(it.text.trim())
        } ?: return diagnostics
        if (lines.any {
                it !== caption && it !== rating && sameRow(it.bounds, caption.bounds) &&
                    horizontallyOverlaps(it.bounds, column)
            }
        ) return diagnostics

        val identityKey = supportKey(identity)
        val words = identityKey.split(' ')
        val lastWords = supportKey(last.text).split(' ')
        val prefixCount = words.size - lastWords.size
        if (exactPhraseCount(value, identity) != 1 || !supportKey(value).endsWith(" $identityKey") ||
            prefixCount !in 1 until words.size || words.drop(prefixCount) != lastWords ||
            supportKey(first.text).split(' ').takeLast(prefixCount) != words.take(prefixCount) ||
            hasProperSubPhraseLine(words, caption, lines.filter { it !== first && it !== last })
        ) return diagnostics
        val bodyProof = listOf(first, last).flatMap { source ->
            val row = positionedCurrencyRows(source, tesseract).singleOrNull() ?: return diagnostics
            if (row.joinToString(" ") { it.text.trim() } != CropOcr.collapseAmountWhitespace(source.text)) {
                return diagnostics
            }
            row
        }
        // The original OCR may misread one word in the same boxed caption, not a different row.
        val captionProof = positionedCurrencyRows(caption, tesseract).singleOrNull() ?: return diagnostics
        val captionWords = identity.split(Regex("""\s+"""))
        if (caption.tokens.map { it.text } != captionWords || captionProof.size != captionWords.size ||
            captionProof.zip(caption.tokens).any { (native, source) -> !intersects(native.bounds, source.bounds) }
        ) return diagnostics
        val differences = captionProof.zip(captionWords).filter { (native, expected) -> native.text.trim() != expected }
        if (differences.size > 1 || differences.any { (native, expected) ->
                native.text.trim().equals(expected, ignoreCase = true) || !native.text.trim().all(Char::isLetter)
            }
        ) return diagnostics
        val ratingSpan = Rect(caption.bounds).apply { union(rating.bounds) }
        val otherNative = tesseract.lines.filter {
            it !in captionProof && sameRow(it.bounds, caption.bounds) && horizontallyOverlaps(it.bounds, ratingSpan)
        }
        if (otherNative.size > 1 || otherNative.any {
                it.text.trim() != rating.text.trim() || !intersects(it.bounds, rating.bounds)
            }
        ) return diagnostics

        val proof = reread(caption) ?: return diagnostics
        if (proof.text.trim() != identity || !sameRow(proof.bounds, caption.bounds) ||
            !horizontallyOverlaps(proof.bounds, caption.bounds) || proof.bounds.right > rating.bounds.left
        ) return diagnostics
        return diagnostics.copy(store = supported(
            identity,
            mlkitRefs(lines, listOf(first, last, caption, rating)) +
                tesseractRefs(tesseract, bodyProof + captionProof + otherNative) +
                OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, proof.text, Rect(proof.bounds))
        ))
    }

    private fun matchesVerifiedDescriptionText(
        source: OcrLine,
        ref: OcrEvidenceRef,
        description: FieldDiagnostic,
        tesseract: OcrRead
    ): Boolean {
        val verified = ref.text ?: return false
        if (source.text == verified) return true
        val amount = nonPercentageAmounts(source.text).singleOrNull {
            source.text.replaceRange(it.range, "₹${it.value}") == verified
        } ?: return false
        val digit = source.symbols.singleOrNull {
            it.range.first == amount.range.first && it.text == amount.value.first().toString()
        } ?: return false
        val glyph = description.evidence.filter { it.kind == OcrEvidenceKind.PIXEL_CURRENCY_RECOVERY }
            .mapNotNull { it.bounds }.singleOrNull {
                source.bounds.contains(it) && intersects(it, digit.bounds) && it.centerX() < digit.bounds.centerX()
            } ?: return false
        return description.evidence.count {
            if (it.kind != OcrEvidenceKind.TESSERACT_LINE) return@count false
            val native = it.lineIndex?.let(tesseract.lines::getOrNull) ?: return@count false
            native.text == amount.value && it.text == native.text && it.bounds == native.bounds &&
                sameRow(native.bounds, source.bounds) && intersects(native.bounds, glyph) &&
                intersects(native.bounds, digit.bounds)
        } == 1
    }

    internal fun recoverBoundedLogoEchoStore(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics,
        cropWidth: Int,
        cropHeight: Int,
        reread: (Rect) -> List<List<OcrLine>>?
    ): CandidateFieldDiagnostics {
        if (diagnostics.store.failure != FieldFailureReason.STORE_IDENTITY_UNCONFIRMED ||
            diagnostics.description.state != FieldDiagnosticState.SUPPORTED
        ) return diagnostics

        val lines = mlkit.lines
        val description = diagnostics.description.evidence.mapNotNull { ref ->
            if (ref.kind != OcrEvidenceKind.MLKIT_LINE) return@mapNotNull null
            ref.lineIndex?.let(lines::getOrNull)?.takeIf { it.bounds == ref.bounds }
        }.distinct()
        if (description.isEmpty()) return diagnostics
        val action = uniqueActionBounds(lines) ?: return diagnostics
        val descriptionBottom = description.maxOf { it.bounds.bottom }
        val ratingRows = lines.filter { RATING_ONLY.matches(it.text.trim()) }
        val tuples = lines.flatMap { identity ->
            if (!isRatingEchoIdentity(identity.text) || identity.bounds.top < descriptionBottom ||
                identity.bounds.bottom > action.top
            ) return@flatMap emptyList()
            ratingRows.filter { rating ->
                rating.bounds.left >= identity.bounds.right && sameRow(identity.bounds, rating.bounds)
            }.map { rating -> identity to rating }
        }
        val (identity, rating) = tuples.singleOrNull() ?: return diagnostics
        val originalProof = tesseract.lines.filter { row ->
            sameRow(identity.bounds, row.bounds) && horizontallyOverlaps(identity.bounds, row.bounds)
        }.sortedBy { it.bounds.left }
        if (originalProof.joinToString(" ") { it.text.trim() } != identity.text ||
            ratingEchoTesseractProof(RatingEchoOccurrence(identity, identity.text, true), originalProof).isEmpty()
        ) return diagnostics

        val leftOf = minOf(identity.bounds.left, description.minOf { it.bounds.left })
        val stack = lines.filter { row ->
            row.bounds.right <= leftOf && row.bounds.top >= description.minOf { it.bounds.top } &&
                row.bounds.bottom <= identity.bounds.top && isRatingEchoIdentity(row.text.trim())
        }.sortedBy { it.bounds.top }
        if (stack.size != 3 || stack.maxOf { it.bounds.left } >= stack.minOf { it.bounds.right }) {
            return diagnostics
        }
        val band = CropOcr.boundedLogoBand(stack, lines, cropWidth, cropHeight) ?: return diagnostics
        val blocks = reread(band) ?: return diagnostics
        if (blocks.size != 2 || blocks[0].size != 2 || blocks[1].size != 1) return diagnostics
        val rows = blocks.flatten()
        if (rows.any { !band.contains(it.bounds) || it.bounds.isEmpty } ||
            rows.zipWithNext().any { (first, next) -> first.bounds.bottom > next.bounds.top } ||
            rows.withIndex().any { (index, row) ->
                stack.withIndex().filter { (_, original) ->
                    sameRow(original.bounds, row.bounds) && horizontallyOverlaps(original.bounds, row.bounds)
                }.singleOrNull()?.index != index
            }
        ) return diagnostics
        val logo = blocks[0].joinToString(" ") { it.text.trim() }.replace(Regex("\\s+"), " ")
        if (!blocks[0].all { isRatingEchoIdentity(it.text.trim()) } ||
            !logo.equals(identity.text, ignoreCase = true) ||
            !rows.last().text.trim().equals(stack.last().text.trim(), ignoreCase = true)
        ) return diagnostics

        return diagnostics.copy(store = supported(
            identity.text,
            mlkitRefs(lines, listOf(identity, rating)) + tesseractRefs(tesseract, originalProof) +
                mlkitRefs(emptyList(), blocks[0])
        ))
    }

    internal fun recoverFocusedStore(
        mlkit: OcrRead,
        tesseract: OcrRead,
        diagnostics: CandidateFieldDiagnostics,
        cropWidth: Int,
        cropHeight: Int,
        reread: (Rect, RawTesseractPageMode) -> FocusedStoreRead?
    ): CandidateFieldDiagnostics {
        val logosOnly = when (diagnostics.store.failure) {
            FieldFailureReason.STORE_IDENTITY_UNCONFIRMED -> true
            FieldFailureReason.STORE_DISAGREEMENT -> false
            else -> return diagnostics
        }
        if (diagnostics.description.state != FieldDiagnosticState.SUPPORTED) return diagnostics
        val descriptionText = diagnostics.description.value ?: return diagnostics
        val lines = mlkit.lines
        val description = diagnostics.description.evidence.mapNotNull { ref ->
            if (ref.kind != OcrEvidenceKind.MLKIT_LINE) return@mapNotNull null
            ref.lineIndex?.let(lines::getOrNull)?.takeIf { it.bounds == ref.bounds }
        }
        val finalLine = description.maxByOrNull { it.bounds.bottom } ?: return diagnostics
        val columnLeft = description.minOf { it.bounds.left }
        val explicitActions = lines.filter { CouponRegionDetector.ACTION.matches(it.text.trim()) }
        val terminal = if (explicitActions.isEmpty()) lines.singleOrNull { isTerminalActionRole(lines, it) }
            else explicitActions.singleOrNull()
        val action = terminal?.bounds ?: return diagnostics
        val ratings = lines.mapNotNull { line ->
            if (line.bounds.left < columnLeft || line.bounds.top < finalLine.bounds.bottom ||
                line.bounds.bottom > action.top || !horizontallyOverlaps(line.bounds, finalLine.bounds)
            ) return@mapNotNull null
            val text = line.text.trim()
            val decimal = RATING_VALUE.findAll(text).singleOrNull()?.takeIf { it.range.last == text.lastIndex }
                ?: return@mapNotNull null
            line to decimal.value
        }
        val (rating, decimal) = ratings.singleOrNull() ?: return diagnostics
        val tessRatingRow = tesseract.lines.filter { row ->
            row.bounds.left >= columnLeft && sameRow(rating.bounds, row.bounds)
        }.sortedBy { it.bounds.left }
        if (tessRatingRow.lastOrNull()?.text != decimal || tessRatingRow.none { it.text in setOf("*", "★", "☆") }) {
            return diagnostics
        }

        val logo = lines.filter { line ->
            val box = line.bounds
            box.right <= columnLeft && box.top >= description.minOf { it.bounds.top } &&
                box.bottom <= rating.bounds.top && isRatingEchoIdentity(line.text.trim()) &&
                containsFoldedMerchant(descriptionText, line.text.trim())
        }.singleOrNull() ?: return diagnostics
        val band = Rect(logo.bounds)
        val identity: String
        val anchor: Rect
        val mode: RawTesseractPageMode
        val supporting: List<OcrLine>

        if (logosOnly) {
            identity = logo.text.trim()
            val caption = lines.filter { line ->
                line.bounds.left >= columnLeft && line.bounds.right <= rating.bounds.left &&
                    sameRow(line.bounds, rating.bounds) && isRatingEchoIdentity(line.text.trim())
            }.singleOrNull() ?: return diagnostics
            if (!startsWithMerchant(caption.text, identity) ||
                !startsWithMerchant(tessRatingRow.joinToString(" ") { it.text }, identity)
            ) return diagnostics
            anchor = logo.bounds
            band.inset(-band.height() / 2, -band.height() / 2)
            mode = RawTesseractPageMode.AUTO
            supporting = listOf(logo, caption, rating)
        } else {
            val body = lines.filter { line ->
                line.bounds.left >= columnLeft && line.bounds.top >= finalLine.bounds.top &&
                    line.bounds.bottom <= rating.bounds.top &&
                    line.text.trim().equals(logo.text.trim(), ignoreCase = true) &&
                    containsExactToken(descriptionText, line.text.trim()) &&
                    sameRowTesseractProofCount(line, line.text.trim(), tesseract.lines.filter { proof ->
                        horizontallyOverlaps(line.bounds, proof.bounds)
                    }) > 0
            }.singleOrNull() ?: return diagnostics
            identity = body.text.trim()
            band.set(rating.bounds)
            tessRatingRow.forEach { band.union(it.bounds) }
            anchor = Rect(band)
            band.inset(-band.height() / 3, -(band.height() + 3) / 4)
            mode = RawTesseractPageMode.SPARSE_TEXT
            supporting = listOf(logo, body, rating)
        }
        val owned = Rect(0, 0, cropWidth, cropHeight)
        val input = if (logosOnly) logo else rating
        if (band.isEmpty || !owned.contains(band) ||
            lines.any { it != input && intersects(it.bounds, band) } ||
            tesseract.lines.any {
                it !in tessRatingRow && intersects(it.bounds, band) &&
                    (!logosOnly || !intersects(it.bounds, logo.bounds))
            }
        ) return diagnostics
        val read = reread(band, mode) ?: return diagnostics
        if ((read.mlkit + read.tesseract).any { it.bounds.isEmpty || !band.contains(it.bounds) }) return diagnostics

        val mlProof: List<OcrLine>
        val tessProof: List<OcrLine>
        if (logosOnly) {
            fun directLogo(rows: List<OcrLine>): OcrLine? = rows.filter { intersects(anchor, it.bounds) }
                .singleOrNull()?.takeIf { it.text == identity }
            mlProof = listOf(directLogo(read.mlkit) ?: return diagnostics)
            tessProof = listOf(directLogo(read.tesseract) ?: return diagnostics)
        } else {
            mlProof = focusedRatingWords(read.mlkit, identity, decimal, anchor) ?: return diagnostics
            tessProof = focusedRatingWords(read.tesseract, identity, decimal, anchor) ?: return diagnostics
            if (!sameRow(mlProof.first().bounds, tessProof.first().bounds) ||
                !horizontallyOverlaps(mlProof.first().bounds, tessProof.first().bounds) ||
                !horizontallyOverlaps(mlProof.last().bounds, tessProof.last().bounds)
            ) return diagnostics
        }

        return diagnostics.copy(store = supported(
            identity,
            mlkitRefs(lines, supporting) + mlkitRefs(emptyList(), mlProof) +
                tessProof.map { OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, it.text, Rect(it.bounds)) }
        ))
    }

    private fun focusedRatingWords(
        words: List<OcrLine>,
        identity: String,
        decimal: String,
        anchor: Rect
    ): List<OcrLine>? {
        val row = words.sortedBy { it.bounds.left }
        val name = identity.split(' ')
        val merchant = row.take(name.size)
        val rating = row.lastOrNull() ?: return null
        if (row.size <= name.size || merchant.map { it.text } != name || rating.text != decimal ||
            !intersects(anchor, merchant.first().bounds) || !intersects(anchor, rating.bounds) ||
            merchant.last().bounds.right > rating.bounds.left ||
            row.drop(name.size).dropLast(1).any { it.text.any(Char::isLetterOrDigit) } ||
            merchant.any { !sameRow(it.bounds, rating.bounds) }
        ) return null
        return merchant + rating
    }

    private fun containsFoldedMerchant(text: String, merchant: String): Boolean =
        containsExactToken(text.lowercase(Locale.ROOT), merchant.lowercase(Locale.ROOT))

    private fun startsWithMerchant(text: String, merchant: String): Boolean =
        text.trim().startsWith(merchant, ignoreCase = true) &&
            containsFoldedMerchant(text, merchant) &&
            text.trim().getOrNull(merchant.length)?.isWhitespace() != false

    private data class FusedRatingEcho(
        val ratingRow: OcrLine,
        val echo: OcrLine,
        val identity: String,
        val rating: String,
        val positionedEvidence: List<OcrLine> = emptyList(),
        val leftHint: Rect? = null
    )

    private fun conflictingBaselineRatingEcho(target: FusedRatingEcho, tesseractLines: List<OcrLine>): Boolean {
        val bounds = Rect(target.ratingRow.bounds).apply { target.leftHint?.let { left = it.left } }
        val row = tesseractLines.filter {
            sameRow(bounds, it.bounds) && horizontallyOverlaps(bounds, it.bounds)
        }.sortedBy { it.bounds.left }
        return (row.map { it.text.trim() } + row.joinToString(" ") { it.text.trim() }).any { text ->
            if (RATING_ONLY.matches(text)) return@any RATING_VALUE.find(text)?.value != target.rating
            val suffix = SUPPORTED_RATING_ECHO_SUFFIX.find(text)
            if (suffix != null) {
                return@any RATING_VALUE.find(suffix.value)?.value != target.rating ||
                    text.substring(0, suffix.range.first).trimEnd().trimRatingEdgeGlyphs() != target.identity
            }
            val marker = text.indexOfFirst { it in "★☆*" }
            val prefix = if (marker > 0) text.substring(0, marker).trim() else text
            isRatingEchoIdentity(prefix) && !containsExactToken(target.identity.lowercase(Locale.ROOT),
                prefix.lowercase(Locale.ROOT))
        }
    }

    private data class RatingEchoOccurrence(
        val line: OcrLine,
        val identity: String,
        val rating: Boolean
    )

    private fun ratingEchoTesseractProof(
        occurrence: RatingEchoOccurrence,
        tesseractLines: List<OcrLine>
    ): List<Int> {
        if (occurrence.identity.none(Char::isWhitespace)) {
            return tesseractLines.withIndex().filter { (_, proof) ->
                if (!sameRow(occurrence.line.bounds, proof.bounds)) return@filter false
                if (proof.text == occurrence.identity) return@filter true
                if (!occurrence.rating) return@filter false
                val suffix = SUPPORTED_RATING_ECHO_SUFFIX.find(proof.text) ?: return@filter false
                proof.text.substring(0, suffix.range.first).trimEnd().trimRatingEdgeGlyphs() ==
                    occurrence.identity
            }.singleOrNull()?.let { listOf(it.index) }.orEmpty()
        }
        if (!uniqueSameRowTesseractProof(occurrence.line, occurrence.identity, tesseractLines)) {
            return emptyList()
        }
        val words = occurrence.identity.split(Regex("""\s+""")).toSet()
        return tesseractLines.withIndex().filter { (_, proof) ->
            sameRow(occurrence.line.bounds, proof.bounds) &&
                (containsExactPhrase(proof.text, occurrence.identity) ||
                    (proof.text.trim().none(Char::isWhitespace) && proof.text.trim() in words))
        }.map { it.index }
    }

    private fun String.trimRatingEdgeGlyphs(): String =
        replace(LEADING_IDENTITY_GLYPHS, "").replace(TRAILING_IDENTITY_GLYPHS, "").trim()

    private fun isRatingEchoIdentity(text: String): Boolean =
        text.length in 2..100 && text.any(Char::isLetter) &&
            IDENTITY_TEXT.matches(text) && text.none { it in STORE_IDENTITY_FORBIDDEN } &&
            !isExcludedRatingEchoIdentity(text)

    private fun isExcludedRatingEchoIdentity(text: String): Boolean =
        text.isBlank() || CouponRegionDetector.ACTION.matches(text.trim()) ||
            CouponRegionDetector.EXPIRY.find(text) != null || EXPIRY_SPAN.containsMatchIn(text) ||
            RATING_ONLY.matches(text.trim()) || CODE_LABEL.containsMatchIn(text) ||
            NO_CODE.matches(text.trim()) || TERMS_HEADER.matches(text.trim()) || ABOUT.matches(text) ||
            OFFER.containsMatchIn(text) || OFFER_DETAIL.matches(text) ||
            text.contains('|') || text.contains(':') || text.any { it in ".!?" }

    /** True when another ML Kit line equals a proper contiguous word window of [words], ignoring case. */
    private fun hasProperSubPhraseLine(words: List<String>, candidate: OcrLine, lines: List<OcrLine>): Boolean {
        val lowered = words.map(String::lowercase)
        val subPhrases = (1 until lowered.size).flatMap { size ->
            lowered.windowed(size).map { it.joinToString(" ") }
        }.toSet()
        if (subPhrases.isEmpty()) return false
        return lines.any { other ->
            other !== candidate &&
                other.text.trim().split(Regex("""\s+""")).joinToString(" ").lowercase() in subPhrases
        }
    }

    private fun intersects(first: Rect, second: Rect): Boolean =
        minOf(first.right, second.right) > maxOf(first.left, second.left) &&
            minOf(first.bottom, second.bottom) > maxOf(first.top, second.top)

    private fun horizontallyOverlaps(first: Rect, second: Rect): Boolean =
        overlap(first.left, first.right, second.left, second.right) > 0

    private fun hasHalfHeightOverlap(first: Rect, second: Rect): Boolean =
        2 * overlap(first.top, first.bottom, second.top, second.bottom) >=
            minOf(first.height(), second.height())

    private fun overlap(firstStart: Int, firstEnd: Int, secondStart: Int, secondEnd: Int): Int =
        maxOf(0, minOf(firstEnd, secondEnd) - maxOf(firstStart, secondStart))

    private fun withheldStore(failure: FieldFailureReason, evidenceLines: List<OcrLine>) =
        StoreSelection(null, failure, evidenceLines)

    /** Header identity units: admissible single lines plus tightly stacked, left-aligned line pairs. */
    private fun storeUnits(header: List<OcrLine>): List<StoreUnit> {
        val ordered = header.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val singles = ordered.mapNotNull { line ->
            line.text.trim().takeIf(::isAdmissibleStoreIdentity)
                ?.let { StoreUnit(it, Rect(line.bounds), listOf(line)) }
        }
        val stacked = ordered.zipWithNext().mapNotNull { (first, second) ->
            val height = maxOf(first.bounds.height(), second.bounds.height()).coerceAtLeast(1)
            val gap = second.bounds.top - first.bounds.bottom
            val text = "${first.text.trim()} ${second.text.trim()}"
            if (gap !in 0..height / 2 || abs(first.bounds.left - second.bounds.left) > height ||
                !isAdmissibleStoreIdentity(text)
            ) return@mapNotNull null
            StoreUnit(
                text,
                Rect(
                    minOf(first.bounds.left, second.bounds.left),
                    minOf(first.bounds.top, second.bounds.top),
                    maxOf(first.bounds.right, second.bounds.right),
                    maxOf(first.bounds.bottom, second.bounds.bottom)
                ),
                listOf(first, second)
            )
        }
        return singles + stacked
    }

    private fun containsActionRole(unit: StoreUnit): Boolean =
        unit.lines.any { CouponRegionDetector.ACTION.matches(it.text.trim()) }

    private fun isAdmissibleStoreIdentity(text: String): Boolean =
        !TERMS_HEADER.matches(text) &&
            !ABOUT.matches(text) &&
            text.length >= 2 &&
            text.any(Char::isLetter) &&
            text.none(Char::isDigit) &&
            text.none { it in STORE_IDENTITY_FORBIDDEN }

    private fun supported(value: String, evidence: List<OcrEvidenceRef>) = FieldDiagnostic(
        FieldDiagnosticState.SUPPORTED,
        value = value,
        evidence = evidence.distinct()
    )

    private fun unresolved(
        failure: FieldFailureReason,
        evidence: List<OcrEvidenceRef> = emptyList()
    ) = FieldDiagnostic(FieldDiagnosticState.UNRESOLVED, failure = failure, evidence = evidence.distinct())

    private fun mlkitRefs(all: List<OcrLine>, selected: List<OcrLine>): List<OcrEvidenceRef> =
        selected.distinct().map { line ->
            OcrEvidenceRef(
                OcrEvidenceKind.MLKIT_LINE,
                line.text,
                Rect(line.bounds),
                all.indexOf(line).takeIf { it >= 0 }
            )
        }

    private fun tesseractSupport(read: OcrRead, value: String): List<OcrEvidenceRef> {
        val lines = read.lines.filter { containsPhrase(it.text, value) || containsPhrase(value, it.text) }
        return if (lines.isNotEmpty()) tesseractRefs(read, lines) else listOf(fullTextRef(read))
    }

    private fun tesseractRefs(read: OcrRead, lines: List<OcrLine>): List<OcrEvidenceRef> =
        lines.distinct().map { line ->
            OcrEvidenceRef(
                OcrEvidenceKind.TESSERACT_LINE,
                line.text,
                Rect(line.bounds),
                read.lines.indexOf(line).takeIf { it >= 0 }
            )
        }

    private fun fullTextRef(read: OcrRead) = OcrEvidenceRef(
        OcrEvidenceKind.TESSERACT_FULL_TEXT,
        text = read.fullText
    )

    /**
     * Every emitted field is ML Kit's own text, so Tesseract support must match its letter case exactly:
     * any case folding here would vouch for exactly the case errors it folds.
     */
    private fun containsExactToken(text: String, token: String): Boolean =
        Regex("(?<![\\p{L}\\d-])${Regex.escape(token)}(?![\\p{L}\\d-])")
            .containsMatchIn(text)

    private fun containsPhrase(text: String, phrase: String): Boolean {
        val haystack = supportKey(text)
        val needle = supportKey(phrase)
        return needle.isNotBlank() && (haystack.contains(needle) || wordSupport(phrase, text) >= 0.8f)
    }

    private fun containsExactPhrase(text: String, phrase: String): Boolean {
        return exactPhraseCount(text, phrase) > 0
    }

    private fun exactPhraseCount(text: String, phrase: String): Int {
        val haystack = supportKey(text)
        val needle = supportKey(phrase)
        if (needle.isBlank()) return 0
        return Regex("(?<![\\p{L}\\d])${Regex.escape(needle)}(?![\\p{L}\\d])")
            .findAll(haystack)
            .count()
    }

    private fun wordSupport(expected: String, actual: String): Float {
        val words = supportKey(expected).split(' ').filter { it.length >= 2 }.toSet()
        if (words.isEmpty()) return 0f
        val actualWords = supportKey(actual).split(' ').toSet()
        return words.count(actualWords::contains).toFloat() / words.size
    }

    /** Case-preserving key for cross-engine support; only punctuation and spacing are ignored. */
    private fun supportKey(value: String): String = value
        .replace(Regex("""[^\p{L}\d]+"""), " ")
        .trim().replace(Regex(" +"), " ")

    /** Case-folded key used only to avoid appending a duplicate continuation; it never vouches for text. */
    private fun normalize(value: String): String = supportKey(value.lowercase())

    /** Uses the existing three-leg proof only to decide whether one OCR line has an offer role. */
    private fun offerRoleText(
        line: OcrLine,
        tesseract: OcrRead,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>
    ): String = recoverRupee(line.text, listOf(line), tesseract, currencyObservations)?.value ?: line.text

    /**
     * Restores one missing `₹` only when the selected ML Kit line, a bounded pixel observation, and
     * one positioned Tesseract row independently identify the same single amount. No other text is
     * changed, and explicit currency or unknown-symbol readings remain unresolved.
     */
    private fun recoverRupee(
        rawValue: String,
        descriptionLines: List<OcrLine>,
        tesseract: OcrRead,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>,
        allowTwoOnSelectedLine: Boolean = false
    ): RupeeRecovery? {
        val observed = descriptionLines.map { it to currencyObservations(it) }
        val count = observed.sumOf { it.second.size }
        if (allowTwoOnSelectedLine && count == 2) {
            val (line, observations) = observed.singleOrNull { it.second.size == 2 } ?: return null
            return recoverTwoRupees(rawValue, line, observations, tesseract)
        }
        if (count != 1) return null
        val (line, observations) = observed.single { it.second.isNotEmpty() }
        val observation = observations.single()

        val lineAmounts = DIGIT_RUN.findAll(line.text).toList()
        val amount = lineAmounts.singleOrNull() ?: return null
        val offset = rawValue.indexOf(line.text)
        if (offset < 0 || rawValue.indexOf(line.text, offset + 1) >= 0) return null
        val selectedAmount = DIGIT_RUN.findAll(rawValue).singleOrNull { candidate ->
            candidate.range.first == offset + amount.range.first &&
                candidate.range.last == offset + amount.range.last
        } ?: return null
        if (digitsOnly(selectedAmount.value) != digitsOnly(amount.value)) return null
        if (hasCurrencyRecoveryConflict(line.text)) return null

        if (!hasObservedFirstDigit(line, amount, observation)) return null

        val proof = positionedCurrencyRows(line, tesseract).filter { row ->
            val text = row.joinToString(" ") { it.text.trim() }
            val markerMatch = Regex("([§?])\\s*${Regex.escape(amount.value)}")
                .findAll(text)
                .singleOrNull()
                ?: return@filter false
            val marker = markerMatch.groupValues[1].single()
            text.count { it == marker } == 1 &&
                !hasCurrencyRecoveryConflict(text, marker) &&
                supportKey(text.replaceFirst(marker.toString(), "")) == supportKey(line.text)
        }.singleOrNull() ?: return null

        val insertion = offset + amount.range.first
        return RupeeRecovery(
            rawValue.substring(0, insertion) + "₹" + rawValue.substring(insertion),
            line,
            proof,
            observations
        )
    }

    private fun hasObservedFirstDigit(
        line: OcrLine,
        amount: MatchResult,
        observation: GlyphEvidence.CurrencyGlyphObservation
    ): Boolean = observation.glyphBounds.centerX() < observation.digitBounds.centerX() &&
        line.symbols.singleOrNull {
            it.range.first == amount.range.first && it.text == amount.value.first().toString() &&
                it.bounds == observation.digitBounds
        } != null

    private fun positionedCurrencyRows(line: OcrLine, tesseract: OcrRead): List<List<OcrLine>> {
        val sameRow = tesseract.lines.filter { proof ->
            sameRow(line.bounds, proof.bounds) &&
                proof.bounds.left < line.bounds.right && line.bounds.left < proof.bounds.right
        }
        val wholeRows = sameRow.filter { it.text.trim().any(Char::isWhitespace) }.map(::listOf)
        val tokenRows = sameRow.filter { it.text.trim().none(Char::isWhitespace) }
            .sortedBy { it.bounds.left }
            .takeIf { row -> row.isNotEmpty() && row.zipWithNext().all { (a, b) -> orderedOnSameRow(a, b) } }
            ?.let(::listOf)
            .orEmpty()
        return wholeRows + tokenRows
    }

    private fun recoverTwoRupees(
        rawValue: String,
        line: OcrLine,
        observations: List<GlyphEvidence.CurrencyGlyphObservation>,
        tesseract: OcrRead
    ): RupeeRecovery? {
        val text = line.text
        val offset = rawValue.indexOf(text)
        if (offset < 0 || rawValue.indexOf(text, offset + 1) >= 0 || hasCurrencyRecoveryConflict(text)) return null
        val digits = nonPercentageAmounts(text)
        val pairs = observations.map { observation ->
            val amount = digits.singleOrNull { hasObservedFirstDigit(line, it, observation) } ?: return null
            amount to observation
        }.sortedBy { it.first.range.first }
        val (left, right) = pairs
        if (left.first.range.last >= right.first.range.first ||
            left.second.glyphBounds.right > right.second.glyphBounds.left
        ) return null

        val row = positionedCurrencyRows(line, tesseract).singleOrNull() ?: return null
        val markers = pairs.map { (amount, observation) ->
            val expected = Regex("""^[§?]${Regex.escape(amount.value)}$""")
            row.withIndex().singleOrNull { (_, token) ->
                expected.matches(token.text.trim()) && Rect.intersects(token.bounds, observation.glyphBounds) &&
                    Rect.intersects(token.bounds, observation.digitBounds) && observations.none { other ->
                        other !== observation && (Rect.intersects(token.bounds, other.glyphBounds) ||
                            Rect.intersects(token.bounds, other.digitBounds))
                    }
            } ?: return null
        }
        val (first, second) = markers
        if (first.index >= second.index) return null
        val markerFree = row.mapIndexed { index, token ->
            val value = token.text.trim()
            if (index == first.index || index == second.index) value.drop(1) else value
        }.joinToString(" ")
        if (hasCurrencyRecoveryConflict(markerFree)) return null

        val leftEnd = left.first.range.last + 1
        val rightStart = right.first.range.first
        val between = text.substring(leftEnd, rightStart)
        var gap = ""
        if (between.trim() == "+") {
            val plusIndex = leftEnd + between.indexOf('+')
            val mlPlus = line.symbols.singleOrNull { it.text == "+" && it.range == plusIndex..plusIndex } ?: return null
            val nativePlus = row.subList(first.index + 1, second.index).singleOrNull { it.text.trim() == "+" }
                ?: return null
            if (nativePlus.bounds.isEmpty || !mlPlus.bounds.contains(nativePlus.bounds) ||
                nativePlus.bounds.left <= first.value.bounds.right ||
                nativePlus.bounds.right >= right.second.glyphBounds.left
            ) return null
            if (plusIndex + 1 == rightStart) gap = " "
        }
        val sourceContext = text.substring(0, rightStart) + gap + text.substring(rightStart)
        if (sourceContext.trim().replace(Regex("""\s+"""), " ") != markerFree) return null

        val leftStart = left.first.range.first
        val corrected = text.substring(0, leftStart) + "₹" +
            text.substring(leftStart, rightStart) + gap + "₹" + text.substring(rightStart)
        return RupeeRecovery(rawValue.replaceRange(offset, offset + text.length, corrected), line, row, observations)
    }

    private fun applyFusedPair(value: String, lines: List<OcrLine>, pair: RupeeRecovery?): RupeeRecovery? {
        val proof = pair ?: return null
        if (lines.none { it === proof.line }) return null
        val original = proof.line.text
        val offset = value.indexOf(original)
        if (offset < 0 || value.indexOf(original, offset + 1) >= 0) return null
        return proof.copy(value = value.replaceRange(offset, offset + original.length, proof.value))
    }

    private fun proveFusedCurrencyPair(
        line: OcrLine,
        tesseract: OcrRead,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>,
        fusedCurrencyProof: FusedCurrencyProofProbe
    ): RupeeRecovery? {
        val text = line.text
        val amounts = nonPercentageAmounts(text)
        if (amounts.size != 2 || hasCurrencyRecoveryConflict(text)) return null
        val (first, second) = amounts
        val letter = LETTER_FUSED_AMOUNT.findAll(text).singleOrNull() ?: return null
        val prefix = letter.range.first
        if (second.range.first != prefix + 1 || letter.range.last != second.range.last ||
            first.range.last >= prefix || text.substring(first.range.last + 1, prefix).trim() != "+"
        ) return null
        val observation = currencyObservations(line).singleOrNull() ?: return null
        val row = positionedCurrencyRows(line, tesseract).singleOrNull() ?: return null
        val original = CropOcr.fusedAmountGlyph(line, observation, row, first.range) ?: return null
        val echo = fusedCurrencyProof(line, prefix, line, original.bounds)?.takeIf {
            it.prefixIndex == prefix && it.referenceBounds == original.bounds &&
                it.shapeDistance <= GlyphEvidence.FUSED_CURRENCY_MAX_SHAPE_DISTANCE &&
                line.bounds.contains(it.glyphBounds) && original.bounds.right < it.glyphBounds.left
        } ?: return null

        val prefixSymbol = line.symbols.singleOrNull {
            it.range == prefix..prefix && it.text == text[prefix].toString()
        } ?: return null
        val digitStart = second.range.first
        val digit = line.symbols.singleOrNull {
            it.range == digitStart..digitStart && it.text == second.value.first().toString()
        } ?: return null
        if (!echo.glyphBounds.contains(prefixSymbol.bounds.centerX(), prefixSymbol.bounds.centerY()) ||
            echo.glyphBounds.right > digit.bounds.left
        ) return null
        val firstWord = row.singleOrNull {
            it.text.trim().matches(Regex("""^[§?]${Regex.escape(original.amount)}$""")) &&
                Rect.intersects(it.bounds, original.bounds) && Rect.intersects(it.bounds, observation.digitBounds)
        } ?: return null
        val secondWord = row.singleOrNull {
            it.text.trim().matches(Regex("""^[₹§?¥]${Regex.escape(second.value)}$""")) &&
                Rect.intersects(it.bounds, echo.glyphBounds) && Rect.intersects(it.bounds, digit.bounds)
        } ?: return null
        val plus = row.singleOrNull { it.text.trim() == "+" } ?: return null
        val plusOffset = text.indexOf('+', first.range.last + 1)
        val sourcePlus = line.symbols.singleOrNull { it.range == plusOffset..plusOffset && it.text == "+" }
            ?: return null
        if (!Rect.intersects(plus.bounds, sourcePlus.bounds) || plus.bounds.left <= firstWord.bounds.right ||
            plus.bounds.right >= echo.glyphBounds.left || plus.bounds.right >= secondWord.bounds.left
        ) return null

        val corrected = text.replaceRange(prefix, prefix + 1, "₹")
            .replaceRange(first.range.first, first.range.first + 1, "₹")
        val nativeText = row.joinToString(" ") {
            if (it === firstWord || it === secondWord) it.text.trim().drop(1) else it.text.trim()
        }
        if (nativeText != CropOcr.collapseAmountWhitespace(corrected.replace("₹", ""))) return null
        return RupeeRecovery(corrected, line, row, listOf(observation), echo)
    }

    private data class VerifiedOfferWrap(
        val lines: List<OcrLine>,
        val trailingPrice: ProvenFusedCurrency? = null
    )

    /**
     * On the lexical path without a structured detail, a span whose lines already hold an
     * accepted three-leg `₹` recovery is extended by exactly one line: the single line of the gate's W7
     * successor slot, when it lies in the description scope, is not a code or action row, carries one
     * letter-fused amount whose `₹` is proven against that recovery ([proveFusedCurrency]), and the gate's
     * own W7 predicate declares it a wrap of the description once that one letter reads `₹`.
     */
    private fun withProvenWrapSuccessor(
        lines: List<OcrLine>,
        descriptionBeforeCta: List<OcrLine>,
        offerLines: List<OcrLine>,
        path: DescriptionPath,
        structuredDetail: OcrLine?,
        tesseract: OcrRead,
        currencyObservations: (OcrLine) -> List<GlyphEvidence.CurrencyGlyphObservation>,
        fusedCurrencyProof: FusedCurrencyProofProbe,
        bounded: AppliedBoundedAmountSupport?
    ): VerifiedOfferWrap {
        val unchanged = VerifiedOfferWrap(offerLines)
        if (path != DescriptionPath.LEXICAL || structuredDetail != null) return unchanged
        val recovery = recoverRupee(offerLines.joinToString(" ") { it.text }, offerLines, tesseract, currencyObservations)
        if (recovery == null) {
            return boundedTrailingPriceWrap(
                lines, descriptionBeforeCta, offerLines, tesseract, fusedCurrencyProof, bounded
            ) ?: unchanged
        }
        val final = offerLines.last()
        val successor = DescriptionWithholdingGate.wrapSuccessorSlot(lines, offerLines, final).singleOrNull()
            ?: return unchanged
        if (descriptionBeforeCta.none { it === successor } ||
            CODE_LABEL.containsMatchIn(successor.text) ||
            CouponRegionDetector.ACTION.matches(successor.text.trim())
        ) return unchanged
        val proven = proveFusedCurrency(successor, recovery, tesseract, fusedCurrencyProof) ?: return unchanged
        val provenText = successor.text.replaceRange(proven.prefixIndex, proven.prefixIndex + 1, "₹")
        val wrap = DescriptionWithholdingGate.wrapSuccessors(lines, offerLines, final, ::isDescriptionControl) { text ->
            text == successor.text && OFFER.containsMatchIn(provenText)
        }
        return if (wrap.singleOrNull() === successor) VerifiedOfferWrap(offerLines + successor) else unchanged
    }

    private fun boundedTrailingPriceWrap(
        lines: List<OcrLine>,
        descriptionScope: List<OcrLine>,
        offerLines: List<OcrLine>,
        tesseract: OcrRead,
        fusedCurrencyProof: FusedCurrencyProofProbe,
        bounded: AppliedBoundedAmountSupport?
    ): VerifiedOfferWrap? {
        val reference = bounded?.reference ?: return null
        if (offerLines.none { it === bounded.line }) return null

        val bridge = DescriptionWithholdingGate.wrapSuccessorSlot(lines, offerLines, offerLines.last()).singleOrNull()
            ?.takeIf { candidate -> descriptionScope.any { it === candidate } } ?: return null
        val text = bridge.text.trimEnd()
        if (!text.endsWith(" +") || !sameRowBridgePlus(bridge, text, tesseract)) return null
        if (DescriptionWithholdingGate.wrapSuccessors(
                lines, offerLines, offerLines.last(), ::isDescriptionControl
            ) { it == bridge.text }.singleOrNull() !== bridge
        ) return null

        val withBridge = offerLines + bridge
        val price = DescriptionWithholdingGate.wrapSuccessorSlot(lines, withBridge, bridge).singleOrNull()
            ?.takeIf { candidate -> descriptionScope.any { it === candidate } } ?: return null
        val proof = proveFusedCurrency(price, reference.source, reference.glyph, tesseract, fusedCurrencyProof)
            ?: return null
        if (proof.prefixIndex != 0 || !exactTrailingPriceContext(proof)) return null
        val corrected = price.text.replaceRange(0, 1, "₹")
        val wrap = DescriptionWithholdingGate.wrapSuccessors(lines, withBridge, bridge, ::isDescriptionControl) {
            it == price.text && OFFER.containsMatchIn(corrected)
        }
        return if (wrap.singleOrNull() === price) VerifiedOfferWrap(withBridge + price, proof) else null
    }

    private fun sameRowBridgePlus(line: OcrLine, text: String, tesseract: OcrRead): Boolean {
        val row = positionedCurrencyRows(line, tesseract).singleOrNull() ?: return false
        val native = row.lastOrNull()?.takeIf { it.text.trim() == "+" } ?: return false
        val plus = line.symbols.singleOrNull { it.text == "+" && it.range == text.lastIndex..text.lastIndex }
            ?: return false
        return Rect.intersects(native.bounds, plus.bounds) &&
            row.joinToString(" ") { it.text.trim() } == CropOcr.collapseAmountWhitespace(text)
    }

    private fun exactTrailingPriceContext(proof: ProvenFusedCurrency): Boolean {
        val source = proof.line.text.drop(1)
        val amount = nonPercentageAmounts(source).singleOrNull() ?: return false
        val native = proof.tesseractLines.firstOrNull() ?: return false
        if (!Regex("""^[§?]${Regex.escape(amount.value)}$""").matches(native.text.trim()) ||
            !Rect.intersects(native.bounds, proof.proof.glyphBounds)
        ) return false
        val context = proof.tesseractLines.joinToString(" ") {
            if (it === native) it.text.trim().drop(1) else it.text.trim()
        }
        return context == CropOcr.collapseAmountWhitespace(source)
    }

    private data class ProvenFusedCurrency(
        val line: OcrLine,
        val prefixIndex: Int,
        val proof: GlyphEvidence.FusedCurrencyProof,
        val tesseractLines: List<OcrLine>
    )

    /** Every non-recovered description line with one letter-fused amount that passes the proof. */
    private fun provenFusedCurrencies(
        descriptionLines: List<OcrLine>,
        recovery: RupeeRecovery?,
        tesseract: OcrRead,
        fusedCurrencyProof: FusedCurrencyProofProbe
    ): List<ProvenFusedCurrency> {
        val reference = recovery ?: return emptyList()
        return descriptionLines.filter { it !== reference.line && LETTER_FUSED_AMOUNT.findAll(it.text).count() == 1 }
            .mapNotNull { proveFusedCurrency(it, reference, tesseract, fusedCurrencyProof) }
    }

    /** Replaces only each proven line's one fused letter with `₹`; a line not found exactly once stays fused. */
    private fun withProvenCurrencies(value: String, proven: List<ProvenFusedCurrency>): String =
        proven.fold(value) { current, fused ->
            val offset = current.indexOf(fused.line.text)
            if (offset < 0 || current.indexOf(fused.line.text, offset + 1) >= 0) return@fold current
            val index = offset + fused.prefixIndex
            current.replaceRange(index, index + 1, "₹")
        }

    /**
     * Three-leg proof that a letter ML Kit fused into an amount (`T4,999`) is a printed `₹`:
     * - ML leg: [line] has exactly one letter-fused amount, at the start of a whitespace token, whose digit
     *   run is the line's only non-percentage amount, and no explicit currency or unknown marker;
     * - pixel leg: [fusedCurrencyProof] matches the prefix ink to [recovery]'s pixel-verified `₹` glyph in the
     *   same crop;
     * - Tesseract leg: exactly one positioned same-row Tesseract row overlaps [line]; its token over the
     *   prefix ink reads one non-digit, non-`$€£` character followed by exactly the ML digit run, and the row
     *   without that character equals the ML text without the letter under [supportKey].
     * Without a recovery there is no reference and no proof.
     */
    private fun proveFusedCurrency(
        line: OcrLine,
        recovery: RupeeRecovery,
        tesseract: OcrRead,
        fusedCurrencyProof: FusedCurrencyProofProbe
    ): ProvenFusedCurrency? {
        if (recovery.echoedGlyph != null) return null
        val reference = recovery.observations.singleOrNull()?.glyphBounds ?: return null
        return proveFusedCurrency(line, recovery.line, reference, tesseract, fusedCurrencyProof)
    }

    private fun proveFusedCurrency(
        line: OcrLine,
        referenceLine: OcrLine,
        reference: Rect,
        tesseract: OcrRead,
        fusedCurrencyProof: FusedCurrencyProofProbe
    ): ProvenFusedCurrency? {
        if (line === referenceLine) return null
        val fused = LETTER_FUSED_AMOUNT.findAll(line.text).toList().singleOrNull() ?: return null
        val prefixIndex = fused.range.first
        if (prefixIndex > 0 && !line.text[prefixIndex - 1].isWhitespace()) return null
        val amount = nonPercentageAmounts(line.text).singleOrNull() ?: return null
        if (amount.range.first != prefixIndex + 1 || amount.value != fused.value.substring(1).trimEnd(',')) return null
        if (hasCurrencyRecoveryConflict(line.text)) return null
        val proof = fusedCurrencyProof(line, prefixIndex, referenceLine, reference)
            ?.takeIf { it.prefixIndex == prefixIndex && it.referenceBounds == reference }
            ?: return null

        val row = positionedCurrencyRows(line, tesseract).singleOrNull() ?: return null
        val tokenPattern = Regex("""^(\S)${Regex.escape(amount.value)}$""")
        fun marker(token: String): Char? = tokenPattern.matchEntire(token)?.groupValues?.get(1)?.single()
            ?.takeIf { !it.isDigit() && it !in "\$€£" }
        val text = row.joinToString(" ") { it.text.trim() }
        val tokens = Regex("""\S+""").findAll(text).toList()
        val markerToken = if (row.size == 1) {
            tokens.filter { marker(it.value) != null }.singleOrNull()
        } else {
            val overlapping = row.withIndex().filter { (_, token) ->
                token.bounds.left < proof.glyphBounds.right && proof.glyphBounds.left < token.bounds.right
            }.singleOrNull() ?: return null
            tokens.getOrNull(overlapping.index)?.takeIf { marker(it.value) != null }
        } ?: return null
        val withoutMarker = text.removeRange(markerToken.range.first, markerToken.range.first + 1)
        if (supportKey(withoutMarker) != supportKey(line.text.removeRange(prefixIndex, prefixIndex + 1))) return null
        return ProvenFusedCurrency(line, prefixIndex, proof, row)
    }

    private fun hasCurrencyRecoveryConflict(value: String, allowedMarker: Char? = null): Boolean =
        value.withIndex().any { (index, character) ->
            character in CURRENCY_RECOVERY_CONFLICTS &&
                character != allowedMarker &&
                !(character == '\'' &&
                    value.getOrNull(index - 1)?.isLetter() == true &&
                    value.getOrNull(index + 1)?.isLetter() == true)
        }

    private fun withholdingForCurrencyRecovery(
        lines: List<OcrLine>,
        descriptionLines: List<OcrLine>,
        continuation: OcrLine?,
        value: String,
        tesseract: OcrRead,
        trailingInk: (OcrLine, List<Rect>) -> Rect?,
        caseGeometry: (OcrLine) -> Boolean,
        recovery: RupeeRecovery?,
        boundedAmountW1Support: AppliedBoundedAmountSupport? = null,
        cropHeight: Int? = null,
        provenFusedLines: List<OcrLine> = emptyList()
    ): DescriptionWithholdingVerdict {
        val verdict = withholding(
            lines,
            descriptionLines,
            continuation,
            value,
            tesseract,
            trailingInk,
            caseGeometry,
            cropHeight
        )
        return DescriptionWithholdingVerdict(verdict.fired.filterNot { fired ->
            if (fired.veto != DescriptionVeto.W1) return@filterNot false
            val unsupported = fired.evidence.filter { it.kind == OcrEvidenceKind.MLKIT_LINE }
            if (unsupported.isEmpty()) return@filterNot false
            if (boundedAmountW1Support?.directAmountLine != null ||
                provenFusedLines.isNotEmpty() || recovery?.observations?.size == 2 || recovery?.echoedGlyph != null
            ) {
                if (boundedAmountW1Support?.directAmountLine != null && recovery == null) return@filterNot false
                val provenLines = listOfNotNull(recovery?.line, boundedAmountW1Support?.line) + provenFusedLines
                return@filterNot unsupported.all { ref ->
                    val line = ref.lineIndex?.let(lines::getOrNull) ?: return@all false
                    provenLines.any { it === line } && ref.text == line.text && ref.bounds == line.bounds
                }
            }
            val recoveredRupeeLine = recovery?.let { recovered ->
                unsupported.all { it.text == recovered.line.text && it.bounds == recovered.line.bounds }
            } == true
            val boundedAmountLine = boundedAmountW1Support?.let { supported ->
                unsupported.all {
                    it.lineIndex == supported.lineIndex &&
                        it.text == supported.line.text &&
                        it.bounds == supported.line.bounds
                }
            } == true
            recoveredRupeeLine || boundedAmountLine
        })
    }

    private fun currencyVetoAfterRecovery(
        value: String,
        descriptionLines: List<OcrLine>,
        tesseract: OcrRead,
        unreadCurrency: (OcrLine) -> Boolean,
        recovery: RupeeRecovery?,
        bounded: AppliedBoundedAmountSupport?
    ): String? {
        val direct = bounded?.directAmountLine
        if (direct != null) {
            if (recovery?.line !== direct || descriptionLines.none { it === bounded.line }) {
                return "DESCRIPTION_CURRENCY_UNREAD"
            }
            return currencyVeto(value, descriptionLines, tesseract.fullText) { it !== direct && unreadCurrency(it) }
        }
        return currencyVeto(value, descriptionLines, tesseract.fullText) { line ->
            line !== recovery?.line && unreadCurrency(line)
        }
    }

    /**
     * Withholds a description whose amount may have lost a printed `₹` after strict recovery has
     * declined it. This fallback never inserts or replaces a character.
     */
    private fun currencyVeto(
        description: String,
        descriptionLines: List<OcrLine>,
        tesseract: String,
        unreadCurrency: (OcrLine) -> Boolean
    ): String? {
        val confusableAmounts = CONFUSABLE_AMOUNT.findAll(tesseract).map { digitsOnly(it.groupValues[1]) }.toSet()
        val unreadConfusable = DIGIT_RUN.findAll(description).any { run ->
            confusableAmounts.any { digitsOnly(run.value).endsWith(it) } &&
                !description.substring(0, run.range.first).trimEnd().endsWith('₹')
        }
        if (unreadConfusable) return "DESCRIPTION_CURRENCY_UNREAD"
        if (descriptionLines.any(unreadCurrency)) return "DESCRIPTION_CURRENCY_UNREAD"
        if (LETTER_FUSED_AMOUNT.containsMatchIn(description)) return "DESCRIPTION_CURRENCY_UNREAD"
        return null
    }

    /** Every description amount must be an exact whole digit run in Tesseract text, ignoring grouping commas. */
    private fun amountsAgree(description: String, tesseract: String): Boolean {
        val tesseractAmounts = DIGIT_RUN.findAll(tesseract).map { digitsOnly(it.value) }.toSet()
        return DIGIT_RUN.findAll(description).all { digitsOnly(it.value) in tesseractAmounts }
    }

    private fun digitsOnly(value: String): String = value.filter(Char::isDigit)

    private fun expirySpan(line: OcrLine, tesseractLines: List<OcrLine>): String? {
        EXPIRY_SPAN.find(line.text)?.value?.let { return it }
        compactDuration(line)?.let { candidate ->
            val digitCount = candidate.count(Char::isDigit)
            if (digitCount == 1 || tesseractLines.any { containsExactToken(it.text, candidate) }) {
                return candidate
            }
        }
        if (!RELATIVE_DURATION_WITH_O.containsMatchIn(line.text)) {
            return provenLetterDigitSpacing(line, tesseractLines)
        }
        val corrected = correctedDuration(line.text) ?: return null
        return corrected.takeIf { uniqueSameRowTesseractProof(line, corrected, tesseractLines) }
    }

    private fun correctedDuration(text: String): String? {
        val candidate = RELATIVE_DURATION_WITH_O.findAll(text).singleOrNull() ?: return null
        val token = candidate.groupValues[2]
        if (token.count { it == 'O' || it == 'o' } != 1 || token.none(Char::isDigit)) return null
        return candidate.groupValues[1] + token.replace('O', '0', ignoreCase = true) + candidate.groupValues[3]
    }

    /**
     * Final expiry fallback for ML Kit lines that fused a word gap between one letter and one ASCII
     * digit (`Valid till31 May`, `Expires in6 days`). Spaces are inserted only at those boundaries,
     * never substituted, deleted or re-cased; the spaced line must contain exactly one bounded span with
     * every adjacent insertion strictly inside it, and the span is emitted only with one exact same-row
     * Tesseract proof. Tesseract never originates the value; it only proves where the gap was.
     */
    private fun provenLetterDigitSpacing(line: OcrLine, tesseractLines: List<OcrLine>): String? {
        val text = line.text
        val spaced = StringBuilder()
        val insertions = mutableListOf<Int>()
        text.forEachIndexed { index, char ->
            if (index > 0 && isLetterDigitBoundary(text[index - 1], char)) {
                insertions += spaced.length
                spaced.append(' ')
            }
            spaced.append(char)
        }
        if (insertions.isEmpty()) return null
        val match = EXPIRY_SPAN.findAll(spaced).singleOrNull() ?: return null
        val start = match.range.first
        val end = match.range.last
        if (insertions.none { it in (start + 1) until end }) return null
        if (insertions.any { it == start - 1 || it == end + 1 }) return null
        return match.value.takeIf { uniqueSameRowTesseractProof(line, it, tesseractLines) }
    }

    private fun isLetterDigitBoundary(previous: Char, current: Char): Boolean =
        (previous.isLetter() && current in '0'..'9') || (previous in '0'..'9' && current.isLetter())

    /**
     * Exactly one case-exact proof of [phrase] on [line]'s row: a bounded whole-phrase occurrence in a
     * Tesseract line, or one ordered contiguous window of whitespace-free Tesseract word tokens.
     * Never reads Tesseract fullText.
     */
    private fun uniqueSameRowTesseractProof(
        line: OcrLine,
        phrase: String,
        tesseractLines: List<OcrLine>
    ): Boolean = sameRowTesseractProofCount(line, phrase, tesseractLines) == 1

    private fun sameRowTesseractProofCount(line: OcrLine, phrase: String, tesseractLines: List<OcrLine>): Int {
        val exactPhrase = Regex("(?<![\\p{L}\\d])${Regex.escape(phrase)}(?![\\p{L}\\d])")
        val wholeLineProofs = tesseractLines.sumOf { proofLine ->
            exactPhrase.findAll(proofLine.text)
                .count { sameRow(line.bounds, proofLine.bounds) }
        }
        val expectedTokens = phrase.split(Regex("\\s+")).filter(String::isNotBlank)
        val tokenLines = tesseractLines.asSequence()
            .filter { sameRow(line.bounds, it.bounds) }
            .filter { proofLine -> proofLine.text.trim().none(Char::isWhitespace) }
            .sortedBy { it.bounds.left }
            .toList()
        val tokenSequenceProofs = tokenLines.windowed(expectedTokens.size).count { sequence ->
            sequence.map { it.text.trim() }
                .zip(expectedTokens)
                .all { (actual, expected) -> actual == expected } &&
                sequence.zipWithNext().all { (first, second) -> orderedOnSameRow(first, second) }
        }
        return wholeLineProofs + tokenSequenceProofs
    }

    private fun conflictingCompleteTesseractExpiries(
        mlkitValue: String,
        tesseractLines: List<OcrLine>
    ): List<CompleteTesseractExpiry> {
        val mlkitScaffold = expiryDigitScaffold(mlkitValue) ?: return emptyList()
        return completeTesseractExpiries(tesseractLines).filter { expiry ->
            expiry.value != mlkitValue && expiryDigitScaffold(expiry.value) == mlkitScaffold
        }
    }

    private fun expiryDigitScaffold(value: String): String? {
        if (!ASCII_DIGIT_RUN.containsMatchIn(value)) return null
        return ASCII_DIGIT_RUN.replace(value, "#")
            .lowercase(Locale.ROOT)
            .trim()
            .replace(Regex("""\s+"""), " ")
    }

    private fun completeTesseractExpiries(lines: List<OcrLine>): List<CompleteTesseractExpiry> {
        val completeLines = lines.mapNotNull { line ->
            completeTesseractExpiry(line.text)?.let { value -> CompleteTesseractExpiry(value, listOf(line)) }
        }
        val tokens = lines.filter { line ->
            line.text.isNotBlank() && line.text.trim().none(Char::isWhitespace)
        }
        val boundedRows = tokens.map { seed ->
            tokens.asSequence()
                .filter { sameRow(seed.bounds, it.bounds) }
                .sortedBy { it.bounds.left }
                .fold(mutableListOf<MutableList<OcrLine>>()) { rows, token ->
                    val current = rows.lastOrNull()
                    if (current == null || !orderedOnSameRow(current.last(), token)) {
                        rows += mutableListOf(token)
                    } else {
                        current += token
                    }
                    rows
                }
                .map(List<OcrLine>::toList)
        }.flatten().distinctBy { row ->
            row.map { listOf(it.text, it.bounds.left, it.bounds.top, it.bounds.right, it.bounds.bottom) }
        }
        val reconstructed = boundedRows.mapNotNull { row ->
            completeTesseractExpiry(row.joinToString(" ") { it.text.trim() })?.let { value ->
                CompleteTesseractExpiry(value, row)
            }
        }
        return (completeLines + reconstructed).distinctBy { expiry ->
            expiry.value to expiry.lines.map { Rect(it.bounds) }
        }
    }

    private fun completeTesseractExpiry(text: String): String? {
        val match = EXPIRY_SPAN.find(text) ?: return null
        val suffix = text.substring(match.range.last + 1)
        if (Regex("""(?:\d|\b[ap]\.?m\.?\b)""", RegexOption.IGNORE_CASE).containsMatchIn(suffix)) return null
        return match.value
    }

    /**
     * A compact badge is expiry evidence only when ML Kit exposed it as a complete word. The
     * containing line may also contain one square leading icon glyph, but no second letter or digit
     * run. Multi-digit values need independent Tesseract support at the caller because the first
     * digit may be a fused clock icon. This deliberately rejects fused icon reads such as `9.8h`
     * and substrings such as `SAVE1D`.
     */
    private fun compactDuration(line: OcrLine): String? {
        if (CODE_LABEL.containsMatchIn(line.text) ||
            CouponRegionDetector.ACTION.matches(line.text.trim()) ||
            OFFER.containsMatchIn(line.text) ||
            line.text.matches(Regex("""^\s*(?:[★☆*]\s*)?\d[.,]\d{1,2}\s*$"""))
        ) return null
        val candidateTokens = line.tokens.filter { COMPACT_DURATION.matches(it.text) }
        if (candidateTokens.map(OcrToken::text).distinct().size != 1) return null
        val candidateToken = candidateTokens.singleOrNull() ?: return null
        val otherTokens = line.tokens.filterNot { it === candidateToken }
        val leadingIcon = otherTokens.singleOrNull()?.takeIf { token ->
            token.text.length == 1 &&
                token.bounds.right <= candidateToken.bounds.left &&
                token.bounds.width() <= token.bounds.height().coerceAtLeast(1) &&
                candidateToken.bounds.left - token.bounds.right <=
                maxOf(token.bounds.height(), candidateToken.bounds.height()).coerceAtLeast(1) * 2
        }
        if (otherTokens.isNotEmpty() && leadingIcon == null) return null
        val candidate = candidateToken.text
        val lineWithoutCandidate = line.text.replaceFirst(candidate, "")
        val remainder = leadingIcon?.let { lineWithoutCandidate.replaceFirst(it.text, "") }
            ?: lineWithoutCandidate
        return candidate.takeIf { remainder.none(Char::isLetterOrDigit) }
    }

    internal fun hasExactCompactExpiryWord(read: OcrRead, value: String): Boolean =
        COMPACT_DURATION.matches(value) && read.lines.any { compactDuration(it) == value }

    private fun sameRow(first: android.graphics.Rect, second: android.graphics.Rect): Boolean {
        val overlap = minOf(first.bottom, second.bottom) - maxOf(first.top, second.top)
        val smallerHeight = minOf(first.height(), second.height()).coerceAtLeast(1)
        return overlap > 0 && overlap * 2 >= smallerHeight
    }

    private fun orderedOnSameRow(first: OcrLine, second: OcrLine): Boolean {
        if (!sameRow(first.bounds, second.bounds) || first.bounds.centerX() >= second.bounds.centerX()) return false
        val height = maxOf(first.bounds.height(), second.bounds.height()).coerceAtLeast(1)
        val gap = second.bounds.left - first.bounds.right
        return gap in -height / 3..height * 3
    }
}
