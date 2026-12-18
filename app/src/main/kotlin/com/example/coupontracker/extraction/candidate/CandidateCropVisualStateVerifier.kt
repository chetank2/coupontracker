package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.extraction.model.SelectedCouponVision
import com.example.coupontracker.model.VisionCapability
import android.graphics.Bitmap
import com.example.coupontracker.model.VisionSelection
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import com.example.coupontracker.extraction.vision.VisionCodeObservation
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.extraction.vision.VisionFieldLabelSchemaException
import com.example.coupontracker.extraction.vision.VisionFieldLabelResult
import com.example.coupontracker.extraction.vision.VisionRoleSpanIds
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import com.example.coupontracker.extraction.vision.VisionVerificationConfig
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationException
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationFailureOutcome
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationBudgetPolicy
import com.example.coupontracker.util.OcrEvidenceValidator
import com.example.coupontracker.util.StoreCandidateValidator
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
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
    val expiryGrounded: Boolean,
    val spanRefs: List<CandidateOcrSpanRef> = emptyList(),
    val candidateSpanPrefix: String = "",
    val roleAdjudicationRequired: Boolean = false,
    val deferCodeRole: Boolean = false,
    val groundedStore: String? = null,
    val groundedOffer: String? = null,
    val merchantCaptionBounds: PixelBounds? = null,
    val vision: VisionSelection? = null,
    val reviewOfferRows: List<CandidateOcrSpanRef> = emptyList()
) {
    fun roleRequest(preferred: List<CandidateOcrSpanRef> = emptyList()): CandidateOcrRoleRequest? = spanRefs
        .takeIf { it.isNotEmpty() }
        ?.let { CandidateOcrRoleRequestFactory.create(it, exactCode, preferred) }
}

data class CandidateVisualState(
    val layoutState: String,
    val storeVisible: Boolean,
    val offerVisible: Boolean,
    val codeState: String,
    val codeVisible: Boolean,
    val expiryState: String,
    val expiryVisible: Boolean,
    val confidence: Double,
    val contradictionReasons: List<String>,
    val roleSpanIds: VisionRoleSpanIds = VisionRoleSpanIds(),
    val storeGroundedByOcr: Boolean = false,
    val verifiedFields: Set<String> = emptySet(),
    val codeObservation: VisionCodeObservation? = null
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
        val blockReason: GemmaVisionBlockReason? = null,
        val state: CandidateVisualState? = null,
        val disposition: CandidateVisualDisposition = CandidateVisualDisposition.REVIEW,
        override val latencyMs: Long = 0L
    ) : CandidateVisualVerification
}

enum class CandidateVisualDisposition {
    REVIEW,
    RETRYABLE_FAILURE
}

fun CandidateVisualVerification.toDiagnostic(): VisualDiagnostic = when (this) {
    is CandidateVisualVerification.Verified -> VisualDiagnostic(
        VisualDiagnosticOutcome.SUCCESS_WITH_RESULT,
        latencyMs = latencyMs
    )
    is CandidateVisualVerification.ReviewRequired -> VisualDiagnostic(
        outcome = when {
            blockReason == GemmaVisionBlockReason.USER_DISABLED -> VisualDiagnosticOutcome.DISABLED
            reason.startsWith("VLM_TIMEOUT") -> VisualDiagnosticOutcome.TIMEOUT
            blockReason != null -> VisualDiagnosticOutcome.UNAVAILABLE
            reason.startsWith("VLM_MALFORMED_RESPONSE") ||
                reason.startsWith("VLM_SCHEMA_") -> VisualDiagnosticOutcome.MALFORMED
            reason.startsWith("VLM_INFERENCE_FAILED") -> VisualDiagnosticOutcome.FAILED
            else -> VisualDiagnosticOutcome.SUCCESS_WITH_RESULT
        },
        latencyMs = latencyMs,
        failureCode = reason,
        blockReason = blockReason
    )
}

internal sealed interface CandidateVlmAvailability {
    data object Available : CandidateVlmAvailability
    data class Unavailable(val reason: GemmaVisionBlockReason) : CandidateVlmAvailability
}

/**
 * Reads visual state from an already-persisted candidate crop. The adapter has
 * no source-image URI and returns no exact coupon values.
 */
class CandidateCropVisualStateVerifier internal constructor(
    private val availability: suspend () -> CandidateVlmAvailability,
    private val inference: suspend (Bitmap, String, String, suspend () -> Unit) -> String,
    private val parser: VisionFieldJsonParser = VisionFieldJsonParser(),
    private val runtimePolicy: VisionRuntimePolicy = VisionRuntimePolicy.default(),
    private val imageOnlyCodeArea: (suspend (Bitmap, suspend () -> Unit) -> String)? = null,
    private val imageOnlyExpiry: (suspend (Bitmap, suspend () -> Unit) -> String)? = null,
    private val vision: SelectedCouponVision? = null
) {
    internal constructor(
        availability: suspend () -> CandidateVlmAvailability,
        inference: suspend (Bitmap, String) -> String,
        parser: VisionFieldJsonParser = VisionFieldJsonParser(),
        runtimePolicy: VisionRuntimePolicy = VisionRuntimePolicy.default()
    ) : this(
        availability = availability,
        inference = { bitmap, ocr, _, onAdmitted ->
            onAdmitted()
            inference(bitmap, ocr)
        },
        parser = parser,
        runtimePolicy = runtimePolicy
    )
    @Inject
    constructor(
        gemmaVisionCouponModel: GemmaVisionCouponModel,
        gemmaVisionControl: GemmaVisionControl,
        selected: SelectedCouponVision? = null
    ) : this(
        vision = selected,
        availability = {
            // Workers own recovery admission before the crop attempts inference.
            val gate = gemmaVisionControl.gate()
            if (gate.allowed) CandidateVlmAvailability.Available else {
                CandidateVlmAvailability.Unavailable(requireNotNull(gate.blockReason))
            }
        },
        inference = { bitmap, cropOcr, prompt, onAdmitted ->
            gemmaVisionCouponModel.extractRawFromImage(
                image = bitmap,
                ocrText = cropOcr,
                prompt = prompt,
                options = GemmaVisionRuntime.VisionRequestOptions(
                    stage = "field_labels",
                    maxImageEdge = VisionVerificationConfig.LAYOUT_MAX_IMAGE_EDGE,
                    responseTimeoutMs = VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs,
                    generationBudget = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(
                        if (cropOcr.trimStart().startsWith("ALIASES:")) {
                            GemmaVisionCouponModel.fieldRoleAliasCount(cropOcr)
                        } else {
                            cropOcr.lineSequence().count { it.isNotBlank() }
                        }
                    ),
                    onAdmitted = onAdmitted
                )
            ).canonicalJson
        },
        imageOnlyCodeArea = { bitmap, onAdmitted ->
            gemmaVisionCouponModel.extractRawFromImage(
                image = bitmap,
                ocrText = null,
                prompt = GemmaVisionPrompts.CODE_AREA_IMAGE_ONLY,
                options = GemmaVisionRuntime.VisionRequestOptions(
                    stage = "code_area",
                    maxImageEdge = VisionVerificationConfig.LAYOUT_MAX_IMAGE_EDGE,
                    responseTimeoutMs = VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs,
                    generationBudget = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(0),
                    onAdmitted = onAdmitted
                )
            ).canonicalJson
        },
        imageOnlyExpiry = { bitmap, onAdmitted ->
            gemmaVisionCouponModel.extractRawFromImage(
                image = bitmap,
                ocrText = null,
                prompt = GemmaVisionPrompts.EXPIRY_IMAGE_ONLY,
                options = GemmaVisionRuntime.VisionRequestOptions(
                    stage = "expiry_visibility",
                    maxImageEdge = VisionVerificationConfig.LAYOUT_MAX_IMAGE_EDGE,
                    responseTimeoutMs = VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs,
                    generationBudget = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(0),
                    onAdmitted = onAdmitted
                )
            ).canonicalJson
        }
    )

    suspend fun verify(
        crop: Bitmap,
        ocr: CandidateCropOcrAuthority,
        onAdmitted: suspend () -> Unit = {}
    ): CandidateVisualVerification {
        val choice = ocr.vision ?: vision?.selection
        if (choice != vision?.selection) return CandidateVisualVerification.ReviewRequired("VISION_SELECTION_CHANGED")
        if (choice?.custom == true) {
            val selected = requireNotNull(vision)
            val gate = selected.gate(choice, VisionCapability.FIELDS)
            if (!gate.allowed) return CandidateVisualVerification.ReviewRequired(
                "VISION_GATE_${gate.blockReason}", gate.blockReason
            )
            // Bind this entire sequence, including optional image-only checks, to the same generation.
            suspend fun read(prompt: String, rows: String? = null): String {
                val count = when {
                    rows == null -> 0
                    rows.trimStart().startsWith("ALIASES:") -> GemmaVisionCouponModel.fieldRoleAliasCount(rows)
                    else -> rows.lineSequence().count { it.isNotBlank() }
                }
                return selected.infer(
                    choice, VisionCapability.FIELDS, crop,
                    GemmaVisionCouponModel.buildMultimodalPrompt(prompt, rows),
                    GemmaVisionRuntime.VisionRequestOptions(
                        stage = "field_labels", maxImageEdge = VisionVerificationConfig.LAYOUT_MAX_IMAGE_EDGE,
                        responseTimeoutMs = runtimePolicy.fieldLabelResponseTimeoutMs,
                        generationBudget = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(count),
                        onAdmitted = onAdmitted
                    )
                )
            }
            val result = CandidateCropVisualStateVerifier(
                availability = { CandidateVlmAvailability.Available },
                inference = { _, rows, prompt, _ -> read(prompt, rows) },
                parser = parser, runtimePolicy = runtimePolicy,
                imageOnlyCodeArea = { _, _ -> read(GemmaVisionPrompts.CODE_AREA_IMAGE_ONLY) },
                imageOnlyExpiry = { _, _ -> read(GemmaVisionPrompts.EXPIRY_IMAGE_ONLY) }
            ).verifyBound(crop, ocr.copy(vision = choice), onAdmitted)
            if (!selected.gate(choice, VisionCapability.FIELDS).allowed) {
                return CandidateVisualVerification.ReviewRequired("VISION_SELECTION_CHANGED")
            }
            return if (result is CandidateVisualVerification.ReviewRequired) {
                result.copy(disposition = CandidateVisualDisposition.REVIEW)
            } else result
        }
        return verifyBound(crop, ocr) {
            check(vision?.selection == choice)
            onAdmitted()
        }.takeIf { choice == vision?.selection } ?: CandidateVisualVerification.ReviewRequired("VISION_SELECTION_CHANGED")
    }

    private suspend fun verifyBound(
        crop: Bitmap,
        ocr: CandidateCropOcrAuthority,
        onAdmitted: suspend () -> Unit
    ): CandidateVisualVerification {
        when (val currentAvailability = availability()) {
            is CandidateVlmAvailability.Unavailable ->
                return CandidateVisualVerification.ReviewRequired(
                    reason = "GEMMA_GATE_${currentAvailability.reason.name}",
                    blockReason = currentAvailability.reason
                )
            CandidateVlmAvailability.Available -> Unit
        }

        val startedAt = System.currentTimeMillis()
        val cropFields = CandidateCropFieldResolver.resolve(ocr.rawText, ocr.exactCode)
        val caption = ocr.merchantCaptionBounds?.let { bounds ->
            GridMerchantCaptionPolicy.merchantLine(ocr.spanRefs.map(CandidateOcrSpanRef::toBoxedSpan), bounds)
        }
        // An accepted OCR merchant with explicit commercial context does not need a model row vote.
        val storeGrounded = ocr.groundedStore?.let { name ->
            (name.equals(cropFields.store, ignoreCase = true) || name == caption?.text ||
                name.equals(CandidateCropFieldResolver.repeatedMerchant(ocr.spanRefs, cropFields.offer), true)) &&
                StoreCandidateValidator.isAcceptable(name, ocr.rawText)
        } == true
        val merchant = (ocr.groundedStore ?: cropFields.store)?.let { name ->
            ocr.spanRefs.singleOrNull { it.text.trim().equals(name, ignoreCase = true) }
        } ?: CandidateCropFieldResolver.isolatedMerchant(ocr.spanRefs, ocr.exactCode)
        val spatialDiscount = CandidateCropFieldResolver.discountRows(ocr.spanRefs)
        val offerRows = ocr.reviewOfferRows.takeIf { rows ->
            rows.isNotEmpty() && rows.all { it in ocr.spanRefs }
        } ?: spatialDiscount.ifEmpty {
            (ocr.groundedOffer ?: cropFields.offer)?.let { offer ->
                BoundedOcrTextReconstructor.lines(ocr.spanRefs.map(CandidateOcrSpanRef::toBoxedSpan))
                    .singleOrNull { it.text.equals(offer, ignoreCase = true) }
                    ?.spanIndexes?.map(ocr.spanRefs::get)
            }.orEmpty()
        }
        val roleRequest = try {
            ocr.roleRequest(listOfNotNull(merchant) + offerRows)
        } catch (_: IllegalArgumentException) {
            return CandidateVisualVerification.ReviewRequired(
                reason = "VLM_ROLE_DUPLICATE_SUPPLIED_ID",
                disposition = CandidateVisualDisposition.REVIEW,
                latencyMs = elapsedSince(startedAt)
            )
        }
        val confirmedCodeAlias = ocr.exactCode?.let { exactCode ->
            ocr.spanRefs.singleOrNull { it.text.trim() == exactCode }?.let { codeSpan ->
                roleRequest?.rows?.singleOrNull { it.durableId == codeSpan.id }?.alias
            }
        }
        val merchantAlias = merchant?.let { roleRequest?.rows?.singleOrNull { row -> row.durableId == it.id }?.alias }
        val offerAliases = if (offerRows.isNotEmpty()) {
            offerRows.mapNotNull { span -> roleRequest?.rows?.singleOrNull { it.durableId == span.id }?.alias }
                .takeIf { it.size == offerRows.size }.orEmpty()
        } else CandidateCropFieldResolver.discount(ocr.rawText)?.let { discount ->
            val match = roleRequest?.restore(VisionRoleSpanIds(offer = listOf(discount)), allowGroundedEchoes = true)
                as? CandidateRoleAliasDecision.Accepted
            roleRequest?.rows.orEmpty().filter { it.durableId in match?.durableSelection?.offer.orEmpty() }
                .map { it.alias }
        }.orEmpty()
        val boundOfferAliases = offerAliases.filterNot { it == merchantAlias || it == confirmedCodeAlias }
            .takeIf { it.size == offerAliases.size }.orEmpty()
        val expirySignal = CandidateExpiryResolutionPolicy.signals(ocr.rawText)
        val hasUniqueExpiryOcr = expirySignal.count == 1
        val observeCodeArea = imageOnlyCodeArea != null && ocr.exactCode == null && !ocr.deferCodeRole
        val deferCodeRole = (ocr.deferCodeRole && ocr.exactCode == null) ||
            (imageOnlyCodeArea != null && confirmedCodeAlias == null)
        val transmittedRequest = if (roleRequest != null && merchantAlias != null &&
            boundOfferAliases.isNotEmpty() && (ocr.deferCodeRole || confirmedCodeAlias != null)
        ) {
            val required = (listOfNotNull(merchantAlias, confirmedCodeAlias) + boundOfferAliases).toSet()
            roleRequest.copy(rows = roleRequest.rows.filter { it.alias in required })
        } else roleRequest
        val promptOcr = transmittedRequest?.promptText ?: ocr.rawText
        val raw = try {
            withTimeout(runtimePolicy.fieldLabelTimeoutMs) {
                inference(
                    crop, promptOcr,
                    GemmaVisionPrompts.cropEvidenceLabels(
                        confirmedCodeAlias, merchantAlias,
                        boundOfferAliases, storeGrounded
                    ), onAdmitted
                )
            }
        } catch (error: TimeoutCancellationException) {
            return CandidateVisualVerification.ReviewRequired(
                "VLM_TIMEOUT_RECOVERY_REQUIRED",
                blockReason = GemmaVisionBlockReason.RECOVERY_REQUIRED,
                disposition = CandidateVisualDisposition.REVIEW,
                latencyMs = elapsedSince(startedAt)
            )
        } catch (error: TimeoutException) {
            return CandidateVisualVerification.ReviewRequired(
                "VLM_TIMEOUT_RECOVERY_REQUIRED",
                blockReason = GemmaVisionBlockReason.RECOVERY_REQUIRED,
                disposition = CandidateVisualDisposition.REVIEW,
                latencyMs = elapsedSince(startedAt)
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: GemmaVisionGenerationException) {
            val prefix = if (error.outcome == GemmaVisionGenerationFailureOutcome.MALFORMED) {
                "VLM_MALFORMED_RESPONSE"
            } else "VLM_INFERENCE_FAILED"
            return CandidateVisualVerification.ReviewRequired(
                reason = "$prefix:${error.code.name}",
                latencyMs = elapsedSince(startedAt)
            )
        } catch (error: Throwable) {
            return CandidateVisualVerification.ReviewRequired(
                "VLM_INFERENCE_FAILED:${error.javaClass.simpleName}",
                disposition = CandidateVisualDisposition.RETRYABLE_FAILURE,
                latencyMs = elapsedSince(startedAt)
            )
        }

        val parsed = try {
            parser.parseStrictFieldLabels(
                raw, confirmedCodeAlias, ocr.exactCode, hasUniqueExpiryOcr, deferCodeRole, ocr.noCodeGrounded,
                boundStore = listOfNotNull(merchantAlias), boundOffer = boundOfferAliases,
                allowRoleEchoes = transmittedRequest != null,
                storeGrounded = storeGrounded,
                printedExpiryEvidence = CandidateExpiryResolutionPolicy.printedEvidence(ocr.rawText),
                validateFieldsSeparately = true
            )
        } catch (error: VisionFieldLabelSchemaException) {
            return CandidateVisualVerification.ReviewRequired(
                "VLM_MALFORMED_RESPONSE:${error.diagnosticCode}",
                disposition = CandidateVisualDisposition.REVIEW,
                latencyMs = elapsedSince(startedAt)
            )
        } catch (_: Throwable) {
            return CandidateVisualVerification.ReviewRequired(
                "VLM_MALFORMED_RESPONSE:PARSER_FAILURE",
                disposition = CandidateVisualDisposition.REVIEW,
                latencyMs = elapsedSince(startedAt)
            )
        }
        val durableParsed = if (transmittedRequest == null) {
            parsed
        } else {
            val selection = parsed.roleSpanIds.resolveGroundedStoreOfferOverlap(
                merchantAlias, boundOfferAliases.toSet()
            )
            when (val restored = transmittedRequest.restore(selection, allowGroundedEchoes = true)) {
                is CandidateRoleAliasDecision.Accepted -> parsed.copy(
                    roleSpanIds = restored.durableSelection
                )
                is CandidateRoleAliasDecision.Rejected -> if (parsed.expiryUsesCropOcr) {
                    restoreIndependentFields(parsed, selection, transmittedRequest)
                } else {
                    return CandidateVisualVerification.ReviewRequired(
                        reason = restored.reason,
                        disposition = CandidateVisualDisposition.REVIEW,
                        latencyMs = elapsedSince(startedAt)
                    )
                }
            }
        }
        if (ocr.vision?.custom == true && durableParsed.fieldFailures.isNotEmpty()) {
            return CandidateVisualVerification.ReviewRequired(
                "VLM_MALFORMED_RESPONSE:FIELD_SELECTION", latencyMs = elapsedSince(startedAt)
            )
        }
        val codeEvidence = if (observeCodeArea && durableParsed.layoutState in setOf(
                Coupon.LayoutState.COMPLETE, Coupon.LayoutState.MODAL_FOREGROUND
            )
        ) {
            try {
                val codeRaw = withTimeout(runtimePolicy.fieldLabelTimeoutMs) {
                    requireNotNull(imageOnlyCodeArea)(crop, onAdmitted)
                }
                durableParsed.withCodeObservation(parser.parseImageOnlyCodeArea(codeRaw), ocr.noCodeGrounded)
            } catch (error: TimeoutCancellationException) {
                return codeAreaTimeout(startedAt)
            } catch (error: TimeoutException) {
                return codeAreaTimeout(startedAt)
            } catch (error: CancellationException) {
                throw error
            } catch (error: GemmaVisionGenerationException) {
                durableParsed.withCodeAreaFailure("VLM_MALFORMED_RESPONSE:CODE_AREA_${error.code.name}")
            } catch (error: VisionFieldLabelSchemaException) {
                durableParsed.withCodeAreaFailure("VLM_MALFORMED_RESPONSE:CODE_AREA_${error.diagnosticCode}")
            } catch (error: Exception) {
                durableParsed.withCodeAreaFailure("VLM_INFERENCE_FAILED:CODE_AREA_${error.javaClass.simpleName}")
            }
        } else durableParsed
        if (ocr.vision?.custom == true && "CODE" in codeEvidence.fieldFailures) {
            return CandidateVisualVerification.ReviewRequired(
                codeEvidence.fieldFailures.getValue("CODE"), latencyMs = elapsedSince(startedAt)
            )
        }
        val confirmedOfferCard = codeEvidence.codeObservation == VisionCodeObservation.OFFER_ONLY &&
            !ocr.groundedOffer.isNullOrBlank()
        val useGroundedOffer = confirmedOfferCard && (
            "OFFER" in codeEvidence.fieldFailures ||
                !hasCompleteOfferSelection(codeEvidence.roleSpanIds, ocr, spatialDiscount)
            )
        val offerEvidence = if (useGroundedOffer) {
            codeEvidence.copy(
                roleSpanIds = codeEvidence.roleSpanIds.copy(offer = emptyList()),
                fieldFailures = codeEvidence.fieldFailures - "OFFER"
            )
        } else codeEvidence
        var expiryTimedOut = false
        val evidence = if (imageOnlyExpiry != null &&
            (confirmedOfferCard || ocr.exactCode != null && !ocr.groundedOffer.isNullOrBlank()) &&
            offerEvidence.fields.expiry.state == Coupon.ExpiryState.UNKNOWN &&
            !ocr.expiryGrounded && expirySignal.count == 0 &&
            CandidateExpiryResolutionPolicy.printedEvidence(ocr.rawText).isEmpty()
        ) {
            try {
                val rawExpiry = withTimeout(runtimePolicy.fieldLabelTimeoutMs) {
                    requireNotNull(imageOnlyExpiry)(crop, onAdmitted)
                }
                val state = parser.parseImageOnlyExpiry(rawExpiry)
                offerEvidence.copy(
                    fields = offerEvidence.fields.copy(expiry = offerEvidence.fields.expiry.copy(
                        state = state, visible = state == Coupon.ExpiryState.PRESENT
                    )),
                    fieldFailures = offerEvidence.fieldFailures - "EXPIRY"
                )
            } catch (error: TimeoutCancellationException) {
                expiryTimedOut = true
                offerEvidence
            } catch (error: TimeoutException) {
                expiryTimedOut = true
                offerEvidence
            } catch (error: CancellationException) {
                throw error
            } catch (error: VisionFieldLabelSchemaException) {
                offerEvidence.withExpiryFailure("VLM_MALFORMED_RESPONSE:EXPIRY_IMAGE_${error.diagnosticCode}")
            } catch (error: GemmaVisionGenerationException) {
                offerEvidence.withExpiryFailure("VLM_MALFORMED_RESPONSE:EXPIRY_IMAGE_${error.code.name}")
            } catch (error: Exception) {
                offerEvidence.withExpiryFailure("VLM_INFERENCE_FAILED:EXPIRY_IMAGE_${error.javaClass.simpleName}")
            }
        } else offerEvidence
        return evaluate(
            parsed = evidence,
            ocr = ocr,
            storeGrounded = storeGrounded && evidence.expiryUsesCropOcr,
            offerGrounded = useGroundedOffer,
            roleRequestOverflowed = transmittedRequest?.overflowed == true
        ).let { result ->
            if (expiryTimedOut && result is CandidateVisualVerification.ReviewRequired) {
                result.copy(reason = "VLM_TIMEOUT_EXPIRY_IMAGE", blockReason = GemmaVisionBlockReason.RECOVERY_REQUIRED)
            } else result
        }.withLatency(elapsedSince(startedAt))
    }

    private fun VisionFieldLabelResult.withExpiryFailure(reason: String) =
        copy(fieldFailures = fieldFailures + ("EXPIRY" to reason))

    private fun VisionFieldLabelResult.withCodeAreaFailure(reason: String) =
        copy(fieldFailures = fieldFailures + ("CODE" to reason))

    private fun VisionFieldLabelResult.withCodeObservation(
        observation: VisionCodeObservation,
        noCodeGrounded: Boolean
    ): VisionFieldLabelResult {
        val state = when (observation) {
            VisionCodeObservation.TOKEN_VISIBLE -> Coupon.CodeState.PRESENT
            VisionCodeObservation.OFFER_ONLY, VisionCodeObservation.READABLE_NO_TOKEN ->
                if (noCodeGrounded) Coupon.CodeState.NO_CODE_NEEDED else Coupon.CodeState.NOT_VISIBLE
            VisionCodeObservation.UNCLEAR -> Coupon.CodeState.UNKNOWN
        }
        return copy(
            fields = fields.copy(code = fields.code.copy(
                state = state, visible = state in setOf(Coupon.CodeState.PRESENT, Coupon.CodeState.NO_CODE_NEEDED)
            )),
            codeObservation = observation
        )
    }

    private fun codeAreaTimeout(startedAt: Long) = CandidateVisualVerification.ReviewRequired(
        reason = "VLM_TIMEOUT_CODE_AREA",
        blockReason = GemmaVisionBlockReason.RECOVERY_REQUIRED,
        latencyMs = elapsedSince(startedAt)
    )

    private fun restoreIndependentFields(
        parsed: VisionFieldLabelResult,
        selection: VisionRoleSpanIds,
        request: CandidateOcrRoleRequest
    ): VisionFieldLabelResult {
        val failures = parsed.fieldFailures.toMutableMap()
        val restored = selection.byRole().mapValues { (field, aliases) ->
            val singleField = when (field) {
                "STORE" -> VisionRoleSpanIds(store = aliases)
                "OFFER" -> VisionRoleSpanIds(offer = aliases)
                "CODE" -> VisionRoleSpanIds(code = aliases)
                else -> VisionRoleSpanIds(expiry = aliases)
            }
            when (val result = request.restore(singleField, allowGroundedEchoes = true)) {
                is CandidateRoleAliasDecision.Accepted -> result.durableSelection.byRole().getValue(field)
                is CandidateRoleAliasDecision.Rejected -> {
                    failures[field] = result.reason
                    emptyList()
                }
            }
        }
        val sharedIds = restored.values.flatten().groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        fun ids(field: String): List<String> {
            val values = restored.getValue(field)
            if (values.any { it in sharedIds }) {
                failures[field] = "VLM_ROLE_ALIAS_DUPLICATE_OR_CROSS_ROLE"
            }
            return if (field in failures) emptyList() else values
        }
        return parsed.copy(
            roleSpanIds = VisionRoleSpanIds(ids("STORE"), ids("OFFER"), ids("CODE"), ids("EXPIRY")),
            fieldFailures = failures.toMap()
        )
    }

    private fun hasCompleteOfferSelection(
        roles: VisionRoleSpanIds,
        ocr: CandidateCropOcrAuthority,
        discountRows: List<CandidateOcrSpanRef>
    ): Boolean {
        if (roles.offer.isEmpty()) return false
        val selection = CandidateOcrRoleProjector.project(
            VisionRoleSpanIds(offer = roles.offer),
            ocr.spanRefs,
            ocr.candidateSpanPrefix
        ) as? CandidateRoleSelectionDecision.Accepted ?: return false
        return CandidateCropFieldResolver.isCompleteOffer(
            selection.projection.offer.orEmpty(), ocr.rawText, discountRows
        )
    }

    private fun evaluate(
        parsed: VisionFieldLabelResult,
        ocr: CandidateCropOcrAuthority,
        storeGrounded: Boolean,
        offerGrounded: Boolean = false,
        roleRequestOverflowed: Boolean = false
    ): CandidateVisualVerification {
        val fields = parsed.fields
        val storeVisible = if (parsed.expiryUsesCropOcr) storeGrounded || parsed.roleSpanIds.store.isNotEmpty()
            else fields.store.visible ?: return CandidateVisualVerification.ReviewRequired("VLM_SCHEMA_MISSING_STORE_VISIBILITY")
        val offerVisible = if (parsed.expiryUsesCropOcr) offerGrounded || parsed.roleSpanIds.offer.isNotEmpty()
            else fields.description.visible ?: return CandidateVisualVerification.ReviewRequired("VLM_SCHEMA_MISSING_OFFER_VISIBILITY")
        val codeVisible = fields.code.visible
            ?: return CandidateVisualVerification.ReviewRequired("VLM_SCHEMA_MISSING_CODE_VISIBILITY")
        val expiryVisible = fields.expiry.visible
            ?: return CandidateVisualVerification.ReviewRequired("VLM_SCHEMA_MISSING_EXPIRY_VISIBILITY")

        val roleDecision = CandidateOcrRoleProjector.project(
            parsed.roleSpanIds,
            ocr.spanRefs,
            ocr.candidateSpanPrefix
        )
        val roleFailure = (roleDecision as? CandidateRoleSelectionDecision.Rejected)?.reason
        val projection = (roleDecision as? CandidateRoleSelectionDecision.Accepted)?.projection
        val selectedCode = projection?.code
        val offerOnlyWithoutCropOffer = parsed.codeObservation == VisionCodeObservation.OFFER_ONLY &&
            ocr.groundedOffer.isNullOrBlank()
        val wordmark = CandidateCropFieldResolver.isolatedMerchant(ocr.spanRefs, ocr.exactCode)
        val missingRequiredRoles = buildList {
            if (!storeGrounded && parsed.roleSpanIds.store.isEmpty()) add("STORE")
            if (!offerGrounded && parsed.roleSpanIds.offer.isEmpty()) add("OFFER")
            if ((ocr.exactCode != null || fields.code.state == Coupon.CodeState.PRESENT) &&
                parsed.roleSpanIds.code.isEmpty()
            ) {
                add("CODE")
            }
            if (!parsed.expiryUsesCropOcr &&
                (ocr.expiryGrounded || fields.expiry.state == Coupon.ExpiryState.PRESENT) &&
                parsed.roleSpanIds.expiry.isEmpty()
            ) {
                add("EXPIRY")
            }
        }

        val layoutReviewReason = when (parsed.layoutState) {
            Coupon.LayoutState.MULTI_CARD -> "VLM_CROP_MULTI_CARD_CONTAMINATION"
            Coupon.LayoutState.PARTIAL -> "VLM_CROP_PARTIAL"
            Coupon.LayoutState.LOW_CONFIDENCE -> "VLM_CROP_LAYOUT_ABSTAINED"
            else -> null
        }
        val contradictions = buildList {
            layoutReviewReason?.let(::add)
            addAll(parsed.fieldFailures.values)
            if (!storeVisible || !offerVisible) add("VLM_REQUIRED_FIELD_NOT_VISIBLE")
            if (fields.code.state == Coupon.CodeState.UNKNOWN) add("VLM_CODE_STATE_UNRESOLVED")
            if (offerOnlyWithoutCropOffer) add("VLM_CODE_PREVIEW_WITHOUT_CROP_OFFER")
            if (fields.expiry.state == Coupon.ExpiryState.UNKNOWN) add("VLM_EXPIRY_STATE_UNRESOLVED")
            if (ocr.exactCode != null && fields.code.state == Coupon.CodeState.NO_CODE_NEEDED) {
                add("OCR_CODE_CONTRADICTS_VLM_NO_CODE_STATE")
            }
            if (ocr.exactCode != null && fields.code.state == Coupon.CodeState.NOT_VISIBLE) {
                add("OCR_CODE_CONTRADICTS_VLM_NOT_VISIBLE_STATE")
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
            if (ocr.exactCode != null && selectedCode != null && selectedCode != ocr.exactCode) {
                add("VLM_CODE_ROLE_CONTRADICTS_EXACT_CROP_OCR")
            }
            if (projection != null && parsed.roleSpanIds.store.isNotEmpty() &&
                (!StoreCandidateValidator.isAcceptable(projection.store, ocr.rawText) ||
                    (wordmark != null && !wordmark.text.trim().equals(projection.store, ignoreCase = true)))
            ) {
                add("VLM_STORE_ROLE_INCOMPLETE")
            }
            if (projection != null && parsed.roleSpanIds.offer.isNotEmpty() &&
                !CandidateCropFieldResolver.isCompleteOffer(
                    projection.offer.orEmpty(), ocr.rawText, CandidateCropFieldResolver.discountRows(ocr.spanRefs)
                )
            ) {
                add("VLM_OFFER_ROLE_INCOMPLETE")
            }
            if (fields.expiry.state == Coupon.ExpiryState.PRESENT && !ocr.expiryGrounded) {
                // One bounded alternate OCR pass may recover this after the first adjudication.
            }
            roleFailure?.let(::add)
            if (roleRequestOverflowed && missingRequiredRoles.isNotEmpty()) {
                add("VLM_ROLE_REQUEST_OVERFLOW_UNRESOLVED")
            }
            if (ocr.roleAdjudicationRequired) {
                missingRequiredRoles.forEach { role -> add("VLM_${role}_ROLE_ID_REQUIRED") }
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

        val verifiedFields = if (parsed.expiryUsesCropOcr && layoutReviewReason == null && projection != null) {
            buildSet {
                if ("STORE" !in parsed.fieldFailures && storeVisible &&
                    "VLM_STORE_ROLE_INCOMPLETE" !in contradictions
                ) add("STORE")
                if ("OFFER" !in parsed.fieldFailures && offerVisible &&
                    "VLM_OFFER_ROLE_INCOMPLETE" !in contradictions
                ) add("OFFER")
                val codeSupported = when (fields.code.state) {
                    Coupon.CodeState.PRESENT -> codeVisible && ocr.exactCode != null && selectedCode == ocr.exactCode
                    Coupon.CodeState.NOT_VISIBLE -> !codeVisible && ocr.exactCode == null && !ocr.deferCodeRole
                    Coupon.CodeState.NO_CODE_NEEDED -> codeVisible && ocr.noCodeGrounded && ocr.exactCode == null &&
                        !ocr.deferCodeRole
                    else -> false
                }
                if ("CODE" !in parsed.fieldFailures && codeSupported && !offerOnlyWithoutCropOffer) add("CODE")
                val expirySupported = when (fields.expiry.state) {
                    Coupon.ExpiryState.PRESENT -> expiryVisible
                    Coupon.ExpiryState.NOT_VISIBLE -> !expiryVisible && !ocr.expiryGrounded
                    else -> false
                }
                if ("EXPIRY" !in parsed.fieldFailures && expirySupported) add("EXPIRY")
            }
        } else emptySet()
        val state = CandidateVisualState(
            layoutState = parsed.layoutState,
            storeVisible = storeVisible,
            offerVisible = offerVisible,
            codeState = if (offerOnlyWithoutCropOffer) Coupon.CodeState.UNKNOWN else fields.code.state,
            codeVisible = codeVisible,
            expiryState = fields.expiry.state,
            expiryVisible = expiryVisible,
            confidence = parsed.confidence.toDouble(),
            contradictionReasons = contradictions,
            roleSpanIds = parsed.roleSpanIds,
            storeGroundedByOcr = storeGrounded,
            verifiedFields = verifiedFields,
            codeObservation = parsed.codeObservation
        )
        return if (state.verified) {
            CandidateVisualVerification.Verified(state)
        } else {
            CandidateVisualVerification.ReviewRequired(
                reason = layoutReviewReason
                    ?: "VLM_VISUAL_STATE_CONTRADICTION:${contradictions.first()}",
                state = state
            )
        }
    }

    private companion object {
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
        fun row(fieldType: String, absenceState: String?, field: String? = null): CouponCandidateFieldEvidence =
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
                status = if (accepted || field in state?.verifiedFields.orEmpty()) "ACCEPTED" else "REJECTED",
                reason = reason.takeUnless { field in state?.verifiedFields.orEmpty() },
                createdAt = now,
                updatedAt = now
            )

        if (state == null) return listOf(row("VLM_VISUAL_STATE_VERIFICATION", null))
        return listOfNotNull(
            row("VLM_VISUAL_STATE_VERIFICATION", if (accepted) "VERIFIED" else "REVIEW_REQUIRED"),
            row("VISUAL_LAYOUT_STATE", state.layoutState),
            if (state.storeGroundedByOcr) null else row("STORE_VISIBILITY", state.storeVisible.toVisibilityState(), "STORE"),
            row("OFFER_VISIBILITY", state.offerVisible.toVisibilityState(), "OFFER"),
            row("CODE", state.codeState, "CODE"),
            state.codeObservation?.let { row("CODE_AREA_OBSERVATION", it.name, "CODE") },
            row("EXPIRY_VISIBILITY", state.expiryVisible.toVisibilityState(), "EXPIRY"),
            row(
                "EXPIRY",
                state.expiryState.takeIf { it == Coupon.ExpiryState.NOT_VISIBLE },
                "EXPIRY".takeIf { state.expiryState == Coupon.ExpiryState.NOT_VISIBLE }
            )
        )
    }

    private fun Boolean.toVisibilityState(): String = if (this) "VISIBLE" else "NOT_VISIBLE"

    const val SOURCE = "VLM_VISUAL_STATE"
    const val CONTRACT_VERSION = "candidate-crop-field-state-v7"
}

object CandidateVisualStateRequirement {
    fun isRequired(
        exactCodeCropOwned: Boolean,
        boundaryValidated: Boolean,
        ownershipAmbiguous: Boolean
    ): Boolean = !exactCodeCropOwned ||
        !boundaryValidated ||
        ownershipAmbiguous
}
