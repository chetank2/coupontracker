package com.example.coupontracker.extraction.candidate

import android.content.Context
import android.graphics.Bitmap
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.extraction.vision.VisionFieldLabelResult
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import com.example.coupontracker.model.ModelPaths
import com.example.coupontracker.util.OcrEvidenceValidator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.util.UUID
import java.util.concurrent.TimeoutException
import javax.inject.Inject

data class CandidateCropOcrAuthority(
    val rawText: String,
    val exactCode: String?,
    val noCodeGrounded: Boolean,
    val expiryGrounded: Boolean
)

data class CandidateVisualState(
    val layoutState: String,
    val storeVisible: Boolean,
    val offerVisible: Boolean,
    val codeState: String,
    val codeVisible: Boolean,
    val expiryState: String,
    val expiryVisible: Boolean,
    val confidence: Double,
    val contradictionReasons: List<String>
) {
    val verified: Boolean get() = contradictionReasons.isEmpty()
}

sealed interface CandidateVisualVerification {
    val latencyMs: Long

    data class Verified(
        val state: CandidateVisualState,
        override val latencyMs: Long = 0L
    ) : CandidateVisualVerification

    data class ReviewRequired(
        val reason: String,
        val state: CandidateVisualState? = null,
        override val latencyMs: Long = 0L
    ) : CandidateVisualVerification
}

fun CandidateVisualVerification.toDiagnostic(): VisualDiagnostic = when (this) {
    is CandidateVisualVerification.Verified -> VisualDiagnostic(
        VisualDiagnosticOutcome.SUCCESS_WITH_RESULT,
        latencyMs = latencyMs
    )
    is CandidateVisualVerification.ReviewRequired -> VisualDiagnostic(
        outcome = when {
            reason == "VLM_DISABLED" -> VisualDiagnosticOutcome.DISABLED
            reason == "VLM_MODEL_MISSING" -> VisualDiagnosticOutcome.UNAVAILABLE
            reason.startsWith("VLM_TIMEOUT") -> VisualDiagnosticOutcome.TIMEOUT
            reason.startsWith("VLM_MALFORMED_RESPONSE") ||
                reason.startsWith("VLM_SCHEMA_") -> VisualDiagnosticOutcome.MALFORMED
            reason.startsWith("VLM_INFERENCE_FAILED") -> VisualDiagnosticOutcome.FAILED
            else -> VisualDiagnosticOutcome.SUCCESS_WITH_RESULT
        },
        latencyMs = latencyMs,
        failureCode = reason
    )
}

internal sealed interface CandidateVlmAvailability {
    data object Available : CandidateVlmAvailability
    data class Unavailable(val reason: String) : CandidateVlmAvailability
}

/**
 * Reads visual state from an already-persisted candidate crop. The adapter has
 * no source-image URI and returns no exact coupon values.
 */
class CandidateCropVisualStateVerifier internal constructor(
    private val availability: () -> CandidateVlmAvailability,
    private val inference: suspend (Bitmap, String) -> String,
    private val parser: VisionFieldJsonParser = VisionFieldJsonParser(),
    private val runtimePolicy: VisionRuntimePolicy = VisionRuntimePolicy.default()
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        gemmaVisionCouponModel: GemmaVisionCouponModel,
        securePreferencesManager: SecurePreferencesManager
    ) : this(
        availability = {
            when {
                !securePreferencesManager.isGemmaVisionVerifierEnabled() ->
                    CandidateVlmAvailability.Unavailable("VLM_DISABLED")
                !ModelPaths.getGemmaVisionInstallStatus(context).installed ->
                    CandidateVlmAvailability.Unavailable("VLM_MODEL_MISSING")
                else -> CandidateVlmAvailability.Available
            }
        },
        inference = { bitmap, cropOcr ->
            gemmaVisionCouponModel.extractRawFromImage(
                image = bitmap,
                ocrText = cropOcr,
                prompt = GemmaVisionPrompts.FIELD_LABELS,
                responseTimeoutMs = VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs
            ).canonicalJson
        }
    )

    suspend fun verify(
        crop: Bitmap,
        ocr: CandidateCropOcrAuthority
    ): CandidateVisualVerification {
        when (val currentAvailability = availability()) {
            is CandidateVlmAvailability.Unavailable ->
                return CandidateVisualVerification.ReviewRequired(currentAvailability.reason)
            CandidateVlmAvailability.Available -> Unit
        }

        val startedAt = System.currentTimeMillis()
        val raw = try {
            withTimeout(runtimePolicy.fieldLabelTimeoutMs) {
                inference(crop, ocr.rawText)
            }
        } catch (error: TimeoutCancellationException) {
            return CandidateVisualVerification.ReviewRequired(
                "VLM_TIMEOUT",
                latencyMs = elapsedSince(startedAt)
            )
        } catch (error: TimeoutException) {
            return CandidateVisualVerification.ReviewRequired(
                "VLM_TIMEOUT",
                latencyMs = elapsedSince(startedAt)
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            return CandidateVisualVerification.ReviewRequired(
                "VLM_INFERENCE_FAILED:${error.javaClass.simpleName}",
                latencyMs = elapsedSince(startedAt)
            )
        }

        val parsed = try {
            parser.parseFieldLabels(raw)
        } catch (error: Throwable) {
            val schemaReason = error.message
                ?.replace(Regex("\\s+"), " ")
                ?.take(MAX_SCHEMA_REASON_CHARS)
                ?.takeIf(String::isNotBlank)
                ?: error.javaClass.simpleName
            return CandidateVisualVerification.ReviewRequired(
                "VLM_MALFORMED_RESPONSE:$schemaReason",
                latencyMs = elapsedSince(startedAt)
            )
        }
        return evaluate(parsed, ocr).withLatency(elapsedSince(startedAt))
    }

    private fun evaluate(
        parsed: VisionFieldLabelResult,
        ocr: CandidateCropOcrAuthority
    ): CandidateVisualVerification {
        val fields = parsed.fields
        val storeVisible = fields.store.visible
            ?: return CandidateVisualVerification.ReviewRequired("VLM_SCHEMA_MISSING_STORE_VISIBILITY")
        val offerVisible = fields.description.visible
            ?: return CandidateVisualVerification.ReviewRequired("VLM_SCHEMA_MISSING_OFFER_VISIBILITY")
        val codeVisible = fields.code.visible
            ?: return CandidateVisualVerification.ReviewRequired("VLM_SCHEMA_MISSING_CODE_VISIBILITY")
        val expiryVisible = fields.expiry.visible
            ?: return CandidateVisualVerification.ReviewRequired("VLM_SCHEMA_MISSING_EXPIRY_VISIBILITY")

        val contradictions = buildList {
            if (parsed.confidence < MIN_VISUAL_STATE_CONFIDENCE) add("VLM_VISUAL_STATE_LOW_CONFIDENCE")
            if (parsed.layoutState !in TRUSTED_CROP_LAYOUT_STATES) add("VLM_CROP_LAYOUT_UNRESOLVED")
            if (!storeVisible || !offerVisible) add("VLM_REQUIRED_FIELD_NOT_VISIBLE")
            if (fields.code.state == Coupon.CodeState.UNKNOWN) add("VLM_CODE_STATE_UNRESOLVED")
            if (fields.expiry.state == Coupon.ExpiryState.UNKNOWN) add("VLM_EXPIRY_STATE_UNRESOLVED")
            if (ocr.exactCode != null && fields.code.state == Coupon.CodeState.NO_CODE_NEEDED) {
                add("OCR_CODE_CONTRADICTS_VLM_NO_CODE_STATE")
            }
            if (ocr.noCodeGrounded && fields.code.state == Coupon.CodeState.PRESENT) {
                add("VLM_CODE_PRESENT_CONTRADICTS_OCR_NO_CODE_EVIDENCE")
            }
            if (ocr.expiryGrounded && fields.expiry.state == Coupon.ExpiryState.NOT_VISIBLE) {
                add("OCR_EXPIRY_CONTRADICTS_VLM_NOT_VISIBLE_STATE")
            }
            if (fields.code.state == Coupon.CodeState.PRESENT && ocr.exactCode == null) {
                add("VLM_CODE_PRESENT_WITHOUT_CROP_OCR")
            }
            if (fields.expiry.state == Coupon.ExpiryState.PRESENT && !ocr.expiryGrounded) {
                add("VLM_EXPIRY_PRESENT_NOT_SUPPORTED_BY_CROP_OCR")
            }
            if (fields.code.state in setOf(Coupon.CodeState.PRESENT, Coupon.CodeState.NO_CODE_NEEDED) && !codeVisible) {
                add("VLM_CODE_STATE_VISIBILITY_CONTRADICTION")
            }
            if (fields.code.state == Coupon.CodeState.NOT_VISIBLE && codeVisible) {
                add("VLM_CODE_STATE_VISIBILITY_CONTRADICTION")
            }
            if (fields.expiry.state == Coupon.ExpiryState.PRESENT && !expiryVisible) {
                add("VLM_EXPIRY_STATE_VISIBILITY_CONTRADICTION")
            }
            if (fields.expiry.state == Coupon.ExpiryState.NOT_VISIBLE && expiryVisible) {
                add("VLM_EXPIRY_STATE_VISIBILITY_CONTRADICTION")
            }
            listOf(
                "STORE" to fields.store.text,
                "OFFER" to fields.description.text,
                "CODE" to fields.code.text,
                "EXPIRY" to fields.expiry.text
            ).forEach { (field, value) ->
                value?.takeIf(String::isNotBlank)?.let { exactText ->
                    add("VLM_EXACT_TEXT_OUTSIDE_VISUAL_STATE_CONTRACT:$field")
                    if (!OcrEvidenceValidator.isPhraseSupported(exactText, ocr.rawText)) {
                        add("VLM_EXACT_TEXT_NOT_SUPPORTED_BY_CROP_OCR:$field")
                    }
                }
            }
        }.distinct()

        val state = CandidateVisualState(
            layoutState = parsed.layoutState,
            storeVisible = storeVisible,
            offerVisible = offerVisible,
            codeState = fields.code.state,
            codeVisible = codeVisible,
            expiryState = fields.expiry.state,
            expiryVisible = expiryVisible,
            confidence = parsed.confidence.toDouble(),
            contradictionReasons = contradictions
        )
        return if (state.verified) {
            CandidateVisualVerification.Verified(state)
        } else {
            CandidateVisualVerification.ReviewRequired(
                reason = "VLM_VISUAL_STATE_CONTRADICTION:${contradictions.first()}",
                state = state
            )
        }
    }

    private companion object {
        private const val MAX_SCHEMA_REASON_CHARS = 160
        private const val MIN_VISUAL_STATE_CONFIDENCE = 0.5f
        private val TRUSTED_CROP_LAYOUT_STATES = setOf(
            Coupon.LayoutState.COMPLETE,
            Coupon.LayoutState.MODAL_FOREGROUND
        )
    }
}

private fun elapsedSince(startedAt: Long): Long =
    (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)

private fun CandidateVisualVerification.withLatency(latencyMs: Long): CandidateVisualVerification =
    when (this) {
        is CandidateVisualVerification.Verified -> copy(latencyMs = latencyMs)
        is CandidateVisualVerification.ReviewRequired -> copy(latencyMs = latencyMs)
    }

object CandidateVisualEvidenceMapper {
    fun toEvidence(
        sessionId: String,
        candidateId: String,
        verification: CandidateVisualVerification,
        now: Long = System.currentTimeMillis()
    ): List<CouponCandidateFieldEvidence> {
        val state = when (verification) {
            is CandidateVisualVerification.Verified -> verification.state
            is CandidateVisualVerification.ReviewRequired -> verification.state
        }
        val accepted = verification is CandidateVisualVerification.Verified
        val reason = (verification as? CandidateVisualVerification.ReviewRequired)?.reason
        fun row(fieldType: String, absenceState: String?): CouponCandidateFieldEvidence =
            CouponCandidateFieldEvidence(
                evidenceId = UUID.randomUUID().toString(),
                sessionId = sessionId,
                candidateId = candidateId,
                fieldType = fieldType,
                proposedValue = null,
                absenceState = absenceState,
                source = SOURCE,
                confidence = state?.confidence ?: 0.0,
                extractionStrategy = CONTRACT_VERSION,
                status = if (accepted) "ACCEPTED" else "REJECTED",
                reason = reason,
                createdAt = now,
                updatedAt = now
            )

        if (state == null) return listOf(row("VLM_VISUAL_STATE_VERIFICATION", null))
        return listOf(
            row("VLM_VISUAL_STATE_VERIFICATION", if (accepted) "VERIFIED" else "REVIEW_REQUIRED"),
            row("VISUAL_LAYOUT_STATE", state.layoutState),
            row("STORE_VISIBILITY", state.storeVisible.toVisibilityState()),
            row("OFFER_VISIBILITY", state.offerVisible.toVisibilityState()),
            row("CODE", state.codeState),
            row("EXPIRY", state.expiryState)
        )
    }

    private fun Boolean.toVisibilityState(): String = if (this) "VISIBLE" else "NOT_VISIBLE"

    const val SOURCE = "VLM_VISUAL_STATE"
    const val CONTRACT_VERSION = "candidate-crop-field-state-v2"
}

object CandidateVisualStateRequirement {
    fun isRequired(
        exactCodeCropOwned: Boolean,
        expiryCropOwned: Boolean,
        boundaryValidated: Boolean,
        ownershipAmbiguous: Boolean
    ): Boolean = !exactCodeCropOwned ||
        !expiryCropOwned ||
        !boundaryValidated ||
        ownershipAmbiguous
}
