package com.example.couponprototype

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect

/** Production OCR and reread sequence from prototype 453736cbf. Android owns layout and persistence. */
internal class CouponPipeline(private val context: Context) {
    fun analyze(crop: OwnedCrop): CandidateResult {
        val proposal = crop.proposal
        require(proposal.fieldAdmission == FieldAdmission.TRUSTED)
        val ocr = CropOcr(context)
        val mlkit = ocr.mlkit(crop.bitmap)
        val tesseract = ocr.tesseract(crop.bitmap, mlkit)
        var codeProbes = emptyList<RedeemCodeProbeObservation>()
        val unlabelledCode = supportedUnlabelledCode(
            proposal,
            crop.bitmap,
            mlkit,
            tesseract,
            ocr
        ) { codeProbes = it }
        val currencyObservations = { line: OcrLine ->
            GlyphEvidence.currencyObservations(crop.bitmap, line)
        }
        val codeDigitProof = { line: OcrLine, token: IntRange, positions: Set<Int> ->
            GlyphEvidence.codeDigitProofs(crop.bitmap, line, token, positions)
        }
        val fusedCurrencyProof = { line: OcrLine, prefixIndex: Int, reference: OcrLine, glyph: Rect ->
            GlyphEvidence.fusedCurrencyProof(crop.bitmap, line, prefixIndex, reference, glyph)
        }
        // Revision 60: the same-crop letter proof is offered to TRUSTED candidates only.
        // Revision 73: TRUSTED or USER_SELECTED (field-stage authority) throughout this stage.
        val letterReferenceProof: LetterReferenceProbe? =
            if (proposal.fieldStageAuthorized) {
                { word, claimed, references ->
                    GlyphEvidence.letterReferenceProofs(crop.bitmap, word, claimed, references)
                }
            } else null
        fun parse(support: BoundedAmountSupport?) = CandidateCropFieldParser.diagnostics(
            mlkit,
            tesseract,
            crop.bitmap.width,
            unlabelledCode = unlabelledCode,
            allowPositiveCodeAbsence =
                proposal.fieldStageAuthorized,
            unreadCurrency = { GlyphEvidence.unreadCurrency(crop.bitmap, it) },
            currencyObservations = {
                GlyphEvidence.currencyObservations(crop.bitmap, it)
            },
            trailingInk = { line, covered ->
                GlyphEvidence.unexplainedTrailingInk(crop.bitmap, line, covered)
            },
            caseGeometry = { GlyphEvidence.caseGeometryContradicts(crop.bitmap, it) },
            codeDigitProof = codeDigitProof,
            boundedAmountSupport = support,
            cropHeight = crop.bitmap.height,
            fusedCurrencyProof = fusedCurrencyProof,
            letterReferenceProof = letterReferenceProof
        )
        var diagnostics = parse(null)
        if (proposal.fieldStageAuthorized) {
            val absorbed = if (diagnostics.description.failure == FieldFailureReason.DESCRIPTION_MISSING) {
                CandidateCropFieldParser.absorbedCurrencyTarget(mlkit, tesseract, currencyObservations)
            } else null
            val target = CandidateCropFieldParser.boundedAmountRereadTarget(
                mlkit,
                diagnostics,
                currencyObservations
            ) ?: absorbed?.let { (index, _) -> index to mlkit.lines[index] }
            val support = target?.let { (lineIndex, line) ->
                ocr.boundedAmountReread(
                    crop.bitmap, lineIndex, line, mlkit.lines, tesseract.lines,
                    currencyObservations(line).singleOrNull(),
                    paddedForContinuation = absorbed == null && CandidateCropFieldParser.directAmountLineForPadding(
                        mlkit, tesseract, crop.bitmap.width, line, currencyObservations
                    ) != null,
                    absorbedGlyph = absorbed?.second
                )
            }
            if (support != null) diagnostics = parse(support)
        }
        if (allowsBoundedRecovery(proposal, needsGemmaLayout = false)) {
            diagnostics = CandidateCropFieldParser.recoverBoundedNotVisibleCode(mlkit, tesseract, diagnostics) { action ->
                ocr.boundedPositionedReread(crop, action, mlkit.lines)
            }
            diagnostics = CandidateCropFieldParser.recoverBoundedExpiry(
                mlkit, tesseract, diagnostics
            ) { label -> ocr.boundedPositionedReread(crop, label, mlkit.lines) }
            var storeRereadAttempted = false
            fun <T> readStoreOnce(read: () -> T?): T? {
                if (storeRereadAttempted) return null
                storeRereadAttempted = true
                return read()
            }
            diagnostics = CandidateCropFieldParser.recoverBoundedRatingEchoStore(
                mlkit, tesseract, diagnostics
            ) { rating, leftHint ->
                readStoreOnce { ocr.boundedPositionedReread(crop, rating, mlkit.lines, leftHint) }
            }
            if (!storeRereadAttempted) {
                diagnostics = CandidateCropFieldParser.recoverBoundedLogoEchoStore(
                    mlkit, tesseract, diagnostics, crop.bitmap.width, crop.bitmap.height
                ) { band ->
                    readStoreOnce { ocr.boundedLogoReread(crop, band) }
                }
            }
            if (!storeRereadAttempted) {
                diagnostics = CandidateCropFieldParser.recoverFocusedStore(
                    mlkit, tesseract, diagnostics, crop.bitmap.width, crop.bitmap.height
                ) { band, mode ->
                    readStoreOnce { ocr.focusedStoreReread(crop, band, mode) }
                }
            }
            // Revision 66: last diagnostics step, after every TRUSTED reread.
            diagnostics = CandidateCropFieldParser.provePrintedExpiryAbsence(mlkit, tesseract, diagnostics)
            // Revision 70: review-only amount dispute, after every reread and every other step.
            diagnostics = CandidateCropFieldParser.amountReviewDescription(
                mlkit, tesseract, diagnostics, crop.bitmap.width, crop.bitmap.height
            )
            diagnostics = CandidateCropFieldParser.recoverDisputedOfferIdentity(mlkit, tesseract, diagnostics)
        }
        return CandidateResult(
            proposal,
            diagnostics.withCodeDisputeGlyphBounds { line, token, positions ->
                GlyphEvidence.glyphBoxes(crop.bitmap, line, token, positions)
            }.withAmountDisputeGlyphBounds { bounds, runs ->
                GlyphEvidence.amountInkBoxes(crop.bitmap, bounds, runs)
            },
            mlkit,
            tesseract,
            codeProbes
        )
    }

    private fun supportedUnlabelledCode(
        proposal: RegionProposal,
        bitmap: Bitmap,
        mlkit: OcrRead,
        tesseract: OcrRead,
        ocr: CropOcr,
        onObserved: (List<RedeemCodeProbeObservation>) -> Unit
    ): FieldDiagnostic? {
        if (!proposal.fieldStageAuthorized) return null
        val location = UnlabelledRedeemCodeLocator.locate(mlkit.lines, bitmap.width, bitmap.height)
        if (location.status != UnlabelledRedeemLocatorStatus.UNLABELLED_TOKEN_LOCATED) return null
        val cell = location.finalCell ?: return null
        val line = mlkit.lines.singleOrNull { it.bounds == location.line } ?: return null
        val token = line.tokens.singleOrNull { it.bounds == location.token } ?: return null
        if (!UnlabelledRedeemCodeLocator.isTokenShape(token.text)) return null
        // Revision 67: an O/0 token is no longer dropped silently; it may reach review (never SUPPORTED).
        if (token.text.any { it == 'O' || it == '0' }) {
            return CandidateCropFieldParser.unprovenConfusableUnlabelledCode(location, mlkit, tesseract)
        }
        val band = Bitmap.createBitmap(bitmap, cell.left, cell.top, cell.width(), cell.height())
        return try {
            val readings = RedeemCodeOwnedCropEvaluator(context).observe(ocr, band, cell)
            onObserved(readings)
            val decision = UnlabelledRedeemCodeLocator.decide(readings)
            if (decision.status != RedeemCodeProbeStatus.EXACT_EVIDENCE_CANDIDATE ||
                decision.token != token.text
            ) return null
            FieldDiagnostic(
                state = FieldDiagnosticState.SUPPORTED,
                value = token.text,
                evidence = listOf(
                    OcrEvidenceRef(
                        OcrEvidenceKind.MLKIT_LINE,
                        token.text,
                        Rect(line.bounds),
                        mlkit.lines.indexOf(line)
                    ),
                    OcrEvidenceRef(
                        OcrEvidenceKind.TESSERACT_LINE,
                        token.text,
                        Rect(cell)
                    )
                )
            )
        } finally {
            band.recycle()
        }
    }

    /** One original-scale word read. This result never enters the parser's agreement decision. */
    fun reviewWord(bitmap: Bitmap, cell: Rect): String {
        val band = Bitmap.createBitmap(bitmap, cell.left, cell.top, cell.width(), cell.height())
        return try {
            CropOcr(context).probeTesseract(
                band, RedeemCodeProbePageMode.SINGLE_WORD, RedeemCodeOcrProbe.TOKEN_WHITELIST
            ).text
        } finally {
            if (band !== bitmap) band.recycle()
        }
    }

    internal companion object {
        fun allowsBoundedRecovery(proposal: RegionProposal, needsGemmaLayout: Boolean): Boolean =
            proposal.fieldStageAuthorized && !needsGemmaLayout
    }
}
