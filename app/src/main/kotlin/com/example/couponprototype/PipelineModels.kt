package com.example.couponprototype

import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject

internal enum class FieldAdmission { TRUSTED, MEASURE_ONLY, USER_SELECTED }

internal enum class CandidateReviewOutcome { COMPLETE, NEEDS_REVIEW }

internal enum class ReviewFieldState {
    VERIFIED, NOT_PRESENT, UNRESOLVED, CONFLICTED, UNKNOWN, INVALID
}

/** Typed positive absence; never store either enum value in [CouponFields.code]. */
internal enum class RedeemCodeState { NO_CODE_NEEDED, NOT_VISIBLE }

/**
 * Why a proposal holds its field admission. Only SURFACE_CLOSURE_VERIFIED and (Revision 63)
 * FOREGROUND_DIMMED_SURROUND may accompany TRUSTED, and only with closure evidence.
 */
internal enum class AdmissionBasis {
    SURFACE_CLOSURE_VERIFIED,
    /** C3 and C1 hold; C2 fails, but a centred foreground surface is bright inside and dim outside on every side. */
    FOREGROUND_DIMMED_SURROUND,
    INNER_FRAGMENT,
    EDGE_UNMEASURED_TOP,
    EDGE_UNMEASURED_BOTTOM,
    EDGE_UNMEASURED_LEFT,
    EDGE_UNMEASURED_RIGHT,
    SURROUND_INCONSISTENT_TOP,
    SURROUND_INCONSISTENT_BOTTOM,
    SURROUND_INCONSISTENT_LEFT,
    SURROUND_INCONSISTENT_RIGHT,
    REPEATED_GRID_DIAGNOSTIC,
    REPEATED_GRID_COINCIDENT,
    MULTIPLE_ACTION_ANCHORS,
    UNVERIFIED,
    /** Revision 73: the only basis of USER_SELECTED, which never carries closure evidence. */
    USER_SELECTED_CROP
}

internal enum class RedeemCodeProbeStatus {
    EXACT_EVIDENCE_CANDIDATE,
    CODE_EVIDENCE_UNRESOLVED,
    CODE_LABEL_NOT_OBSERVED,
    CODE_LABEL_AMBIGUOUS,
    CODE_REGION_UNRESOLVED,
    EXPLICIT_NO_CODE_TEXT_OBSERVED,
    EVAL_INELIGIBLE
}

internal enum class RedeemCodeProbeVariant {
    ORIGINAL,
    GRAYSCALE,
    CONTRAST_STRETCH,
    OTSU_BINARY
}

internal enum class RedeemCodeProbePageMode { SINGLE_WORD, SINGLE_LINE }

internal enum class RedeemCodeProbeConfidenceScale(val minimum: Int, val maximum: Int) {
    MLKIT_ZERO_TO_ONE(0, 1),
    TESSERACT_ZERO_TO_HUNDRED(0, 100)
}

internal enum class RedeemCodeSymbolCaptureStatus { COMPLETE, INCOMPLETE }

internal enum class RedeemCodeSymbolIssueCode {
    SYMBOL_ITERATOR_UNAVAILABLE,
    EMPTY_SYMBOL_TEXT,
    MULTI_CODE_POINT_SYMBOL_TEXT,
    MISSING_SYMBOL_BOUNDS,
    NON_POSITIVE_SYMBOL_BOUNDS,
    SYMBOL_BOUNDS_OUT_OF_OUTPUT,
    SYMBOL_BOUNDS_MAPPING_FAILED,
    SYMBOL_CONFIDENCE_UNAVAILABLE,
    SYMBOL_CONFIDENCE_NON_FINITE,
    SYMBOL_CONFIDENCE_OUT_OF_RANGE,
    SYMBOL_SEQUENCE_MISMATCH
}

internal data class RedeemCodeProbeSymbolIssue(
    val symbolIndex: Int?,
    val code: RedeemCodeSymbolIssueCode
) {
    fun json(): JSONObject = JSONObject()
        .put("symbol_index", symbolIndex ?: JSONObject.NULL)
        .put("code", code.name)
}

internal data class RedeemCodeProbeRawSymbol(
    val text: String,
    val boundsOutput: Rect?,
    val confidenceNative: Float?,
    val confidenceScale: RedeemCodeProbeConfidenceScale
)

internal data class RedeemCodeProbeSymbolEvidence(
    val text: String,
    val boundsOutput: Rect?,
    val boundsFinalCell: Rect?,
    val confidenceNative: Float?,
    val confidenceScale: RedeemCodeProbeConfidenceScale
) {
    fun json(): JSONObject = JSONObject()
        .put("text", text)
        .put("bounds_output", boundsOutput?.json() ?: JSONObject.NULL)
        .put("bounds_final_cell", boundsFinalCell?.json() ?: JSONObject.NULL)
        .put(
            "confidence_native",
            confidenceNative?.takeIf(Float::isFinite) ?: JSONObject.NULL
        )
        .put("confidence_scale", confidenceScale.name)
}

internal data class RedeemCodeProbeRawRead(
    val text: String,
    val elapsedMs: Long,
    val symbols: List<RedeemCodeProbeRawSymbol> = emptyList(),
    val symbolIteratorAvailable: Boolean = true
)

internal data class RedeemCodeProbeObservation(
    val engine: String,
    val variant: RedeemCodeProbeVariant,
    val pageMode: RedeemCodeProbePageMode?,
    val rawText: String,
    val parsedToken: String?,
    val preprocessing: JSONObject,
    val bounds: Rect,
    val elapsedMs: Long,
    val symbols: List<RedeemCodeProbeSymbolEvidence> = emptyList(),
    val symbolCaptureStatus: RedeemCodeSymbolCaptureStatus =
        RedeemCodeSymbolCaptureStatus.COMPLETE,
    val symbolIssues: List<RedeemCodeProbeSymbolIssue> = emptyList()
) {
    fun json(): JSONObject = JSONObject()
        .put("engine", engine)
        .put("variant", variant.name)
        .put("page_mode", pageMode?.name ?: JSONObject.NULL)
        .put("raw_text", rawText)
        .put("parsed_token", parsedToken ?: JSONObject.NULL)
        .put("preprocessing", preprocessing)
        .put("bounds", bounds.json())
        .put("elapsed_ms", elapsedMs)
        .put("symbol_capture_status", symbolCaptureStatus.name)
        .put("symbol_issues", JSONArray(symbolIssues.map(RedeemCodeProbeSymbolIssue::json)))
        .put("symbols", JSONArray(symbols.map(RedeemCodeProbeSymbolEvidence::json)))
}
internal data class CouponFields(
    val store: String,
    val description: String,
    val expiry: String?,
    val code: String?,
    val redeemCodeState: RedeemCodeState? = null
) {
    init {
        require(redeemCodeState == null || code == null)
    }

    fun json(): JSONObject = JSONObject()
        .put("store_name", store)
        .put("description", description)
        .put("expiry_info", expiry ?: JSONObject.NULL)
        .put(
            "redeem_code",
            if (redeemCodeState != null) "-" else code ?: JSONObject.NULL
        )
}

internal data class OcrLine(
    val text: String,
    val bounds: Rect,
    val confidence: Float? = null,
    val block: Int = 0,
    val tokens: List<OcrToken> = emptyList(),
    val symbols: List<OcrSymbol> = emptyList()
) {
    fun json(): JSONObject = JSONObject()
        .put("text", text)
        .put("bounds", bounds.json())
        .put("confidence", confidence ?: JSONObject.NULL)
}

internal data class OcrToken(val text: String, val bounds: Rect)

internal data class OcrSymbol(val text: String, val bounds: Rect, val range: IntRange)

internal data class OcrRead(
    val engine: String,
    val lines: List<OcrLine>,
    val fullText: String = lines.joinToString("\n") { it.text }
)

/** The only bases that may accompany TRUSTED admission (Revision 63 adds the dimmed-surround foreground). */
internal val TRUSTED_ADMISSION_BASES =
    setOf(AdmissionBasis.SURFACE_CLOSURE_VERIFIED, AdmissionBasis.FOREGROUND_DIMMED_SURROUND)

internal data class RegionProposal(
    val id: String,
    val bounds: Rect,
    val source: String,
    val anchor: String? = null,
    val fieldAdmission: FieldAdmission = FieldAdmission.MEASURE_ONLY,
    val closure: SurfaceClosureEvidence? = null,
    val admissionBasis: AdmissionBasis = AdmissionBasis.UNVERIFIED
) {
    init {
        require(
            fieldAdmission != FieldAdmission.TRUSTED ||
                (admissionBasis in TRUSTED_ADMISSION_BASES && closure != null)
        ) { "TRUSTED admission requires verified surface closure evidence" }
        require((fieldAdmission == FieldAdmission.USER_SELECTED) == (admissionBasis == AdmissionBasis.USER_SELECTED_CROP))
        { "USER_SELECTED admission and the USER_SELECTED_CROP basis go together" }
        require(fieldAdmission != FieldAdmission.USER_SELECTED || closure == null)
        { "USER_SELECTED admission carries no closure evidence" }
    }

    /**
     * Revision 73: whether the crop field stage (rereads and absence proofs) runs on this proposal. The user's
     * rectangle stands in for the closure proof for the field stage only, never for the save gate.
     */
    val fieldStageAuthorized: Boolean
        get() = fieldAdmission == FieldAdmission.TRUSTED || fieldAdmission == FieldAdmission.USER_SELECTED

    fun json(): JSONObject = JSONObject()
        .put("id", id)
        .put("bounds", bounds.json())
        .put("source", source)
        .put("anchor", anchor ?: JSONObject.NULL)
        .put("field_admission", fieldAdmission.name)
        .put("admission_basis", admissionBasis.name)
        .put("four_side_closure", closure?.json() ?: JSONObject.NULL)
}

internal data class SurfaceClosureEvidence(
    val left: Rect,
    val right: Rect,
    val top: Rect,
    val bottom: Rect
) {
    fun json(): JSONObject = JSONObject()
        .put("left", left.json())
        .put("right", right.json())
        .put("top", top.json())
        .put("bottom", bottom.json())
}

internal data class CandidateResult(
    val proposal: RegionProposal,
    val diagnostics: CandidateFieldDiagnostics,
    val mlkit: OcrRead,
    val tesseract: OcrRead,
    // Ephemeral same-cell observations for review only. Excluded from fields and JSON.
    val codeProbes: List<RedeemCodeProbeObservation> = emptyList()
) {
    val fields: CouponFields?
        get() = diagnostics.legacy.fields

    val failure: String?
        get() = diagnostics.legacy.failure

    init {
        // Revision 66: a printed-expiry absence is proven only on a TRUSTED crop (Revision 73: or a user crop).
        require(diagnostics.expiryState == null || proposal.fieldStageAuthorized)
    }

    fun reviewCandidate(): CandidateReviewCandidate? {
        if (!proposal.fieldStageAuthorized) return null
        val fields = CandidateReviewFields(
            store = ReviewField.from(diagnostics.store),
            description = ReviewField.from(diagnostics.description),
            expiry = ReviewField.from(diagnostics.expiry, expiryAbsence = diagnostics.expiryState),
            redeemCode = ReviewField.from(diagnostics.redeemCode, diagnostics.redeemCodeState)
        )
        // Revision 78 (user decision "Yes, allow typing"): a user-selected crop opens a typed row whenever it holds
        // readable text; the user types every open field. The Revision 26/70 identity rule stays for
        // machine-proposed crops.
        val opensRow = if (proposal.fieldAdmission == FieldAdmission.USER_SELECTED) {
            CandidateCropFieldParser.hasReadableText(mlkit, tesseract)
        } else fields.hasPositiveIdentity
        if (!opensRow) return null
        // Revision 73: a user-selected boundary always awaits the user's confirmation.
        val outcome = if (fields.allTerminal && proposal.fieldAdmission == FieldAdmission.TRUSTED)
            CandidateReviewOutcome.COMPLETE
        else CandidateReviewOutcome.NEEDS_REVIEW
        return CandidateReviewCandidate(proposal, outcome, fields)
    }

    fun json(): JSONObject = JSONObject()
        .put("proposal", proposal.json())
        .put("fields", fields?.json() ?: JSONObject.NULL)
        .put("failure", failure ?: JSONObject.NULL)
        .put("diagnostics", diagnostics.json())
        .put("mlkit", JSONArray(mlkit.lines.map(OcrLine::json)))
        .put("tesseract", JSONArray(tesseract.lines.map(OcrLine::json)))
}

internal data class ReviewField(
    val state: ReviewFieldState,
    val rawValue: String? = null,
    val presentationValue: String? = null,
    val failure: FieldFailureReason? = null,
    val absenceReason: RedeemCodeState? = null,
    /** Revision 66: expiry's typed absence; at most one of [absenceReason] and this is set. */
    val expiryAbsenceReason: ExpiryState? = null,
    /** Revision 67: the disputed-character payload of a CONFLICTED code; nothing is pre-applied. */
    val dispute: CodeDispute? = null,
    /** Revision 70: the disputed-amount payload of a CONFLICTED description; nothing is pre-applied. */
    val amountDispute: AmountDispute? = null
) {
    init {
        require(absenceReason == null || expiryAbsenceReason == null)
        require(dispute == null || (state == ReviewFieldState.CONFLICTED && rawValue == null && presentationValue == null))
        require(amountDispute == null || (state == ReviewFieldState.CONFLICTED && rawValue == null &&
            presentationValue == null && dispute == null))
    }

    fun json(): JSONObject = JSONObject()
        .put("state", state.name)
        .put("raw_value", rawValue ?: JSONObject.NULL)
        .put("presentation_value", presentationValue ?: JSONObject.NULL)
        .put("failure", failure?.name ?: JSONObject.NULL)
        .put("absence_reason", absenceReason?.name ?: expiryAbsenceReason?.name ?: JSONObject.NULL)
        .also { json -> dispute?.let { json.put("dispute", it.json()) } }
        .also { json -> amountDispute?.let { json.put("dispute", it.json()) } }

    companion object {
        fun from(
            field: FieldDiagnostic,
            absence: RedeemCodeState? = null,
            expiryAbsence: ExpiryState? = null
        ): ReviewField =
            when (field.state) {
                FieldDiagnosticState.SUPPORTED -> ReviewField(
                    ReviewFieldState.VERIFIED,
                    rawValue = requireNotNull(field.value),
                    presentationValue = field.value
                )
                FieldDiagnosticState.NO_VALUE_EMITTED -> if (absence != null) {
                    ReviewField(ReviewFieldState.NOT_PRESENT, presentationValue = "-", absenceReason = absence)
                } else if (expiryAbsence != null) {
                    ReviewField(ReviewFieldState.NOT_PRESENT, presentationValue = "-", expiryAbsenceReason = expiryAbsence)
                } else ReviewField(ReviewFieldState.UNKNOWN)
                FieldDiagnosticState.UNRESOLVED -> {
                    val reason = requireNotNull(field.failure)
                    val state = when {
                        reason.name.endsWith("_AMBIGUOUS") || reason.name.endsWith("_DISAGREEMENT") ->
                            ReviewFieldState.CONFLICTED
                        reason.name.endsWith("_INVALID") -> ReviewFieldState.INVALID
                        else -> ReviewFieldState.UNRESOLVED
                    }
                    ReviewField(state, failure = reason, dispute = field.dispute, amountDispute = field.amountDispute)
                }
            }
    }
}

internal data class CandidateReviewFields(
    val store: ReviewField,
    val description: ReviewField,
    val expiry: ReviewField,
    val redeemCode: ReviewField
) {
    private val values get() = listOf(store, description, expiry, redeemCode)
    val allTerminal get() = values.all {
        it.state == ReviewFieldState.VERIFIED || it.state == ReviewFieldState.NOT_PRESENT
    }
    /**
     * Revision 26, amended by Revision 70 (user decision U1): a supported store or description on the exact
     * crop, or a description carrying an amount dispute (engine-agreed outside its amount slots). Code-only
     * and expiry-only rows stay suppressed.
     */
    val hasPositiveIdentity get() =
        store.state == ReviewFieldState.VERIFIED || description.state == ReviewFieldState.VERIFIED ||
            description.amountDispute != null

    fun json(): JSONObject = JSONObject()
        .put("store", store.json())
        .put("description", description.json())
        .put("expiry", expiry.json())
        .put("redeem_code", redeemCode.json())
}

internal data class CandidateReviewCandidate(
    val proposal: RegionProposal,
    val outcome: CandidateReviewOutcome,
    val fields: CandidateReviewFields
) {
    fun json(): JSONObject = JSONObject()
        .put("candidate_id", proposal.id)
        .put("bounds", proposal.bounds.json())
        .put("field_admission", proposal.fieldAdmission.name)
        .put("outcome", outcome.name)
        .put("fields", fields.json())
}

internal fun Rect.json(): JSONArray = JSONArray(listOf(left, top, right, bottom))

internal fun Rect.isUsable(width: Int, height: Int): Boolean =
    left >= 0 && top >= 0 && right <= width && bottom <= height &&
        width() >= 80 && height() >= 80
