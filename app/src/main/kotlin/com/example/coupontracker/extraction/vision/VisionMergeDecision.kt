package com.example.coupontracker.extraction.vision

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.util.GenericFieldHeuristics
import com.example.coupontracker.util.ModelExpiryNormalizer
import com.example.coupontracker.util.OcrEvidenceValidator
import com.example.coupontracker.util.StoreCandidateValidator
import org.json.JSONObject
import java.util.Date
import java.util.Locale

internal data class VisionMergeDecision(
    val selectedStore: String,
    val selectedDescription: String,
    val exactCode: String?,
    val selectedExpiry: Date?,
    val codeState: String,
    val expiryState: String,
    val layoutState: String,
    val reviewRequired: Boolean,
    val extractionSource: String?,
    val runPath: String,
    val fieldTrustJson: String,
    val hasCropEvidence: Boolean,
    val fieldMutationAllowed: Boolean,
    val noCodeRequired: Boolean,
    val ambiguousOcrFallback: Boolean,
    val unprovenOcrFallbackBoundary: Boolean,
    val contradictionReasons: List<String>
) {
    companion object {
        fun build(
            current: Coupon,
            vision: VisionFieldExtraction,
            rawOcr: String?,
            visionInput: VisionFieldMergeInput,
            captureTimestamp: Date
        ): VisionMergeDecision {
            val card = requireNotNull(vision.activeCard) {
                "VisionMergeDecision requires an active card"
            }
            val hasOcrEvidence = !rawOcr.isNullOrBlank()
            val hasCropEvidence = visionInput.usedTargetedCrop && hasOcrEvidence
            val fallbackDecision = decideOcrFallbackSafety(visionInput)
            val fieldMutationAllowed = hasCropEvidence &&
                (
                    visionInput.ownershipProof?.proven == true ||
                        visionInput.source == SOURCE_LAYOUT ||
                        (
                            fallbackDecision.fallbackEvidence.isOcrTargetedFallback &&
                                !fallbackDecision.unsafeOcrTargetedFallback
                            )
                    )
            val storeDescriptionDecision = decideStoreAndDescription(
                current = current,
                card = card,
                rawOcr = rawOcr,
                hasCropEvidence = hasCropEvidence,
                unsafeOcrTargetedFallback = fallbackDecision.unsafeOcrTargetedFallback
            )
            val codeDecision = decideCode(
                current = current,
                card = card,
                rawOcr = rawOcr,
                hasOcrEvidence = hasOcrEvidence,
                hasCropEvidence = hasCropEvidence,
                fallbackDecision = fallbackDecision
            )
            val expiryDecision = decideExpiry(
                current = current,
                card = card,
                rawOcr = rawOcr,
                hasCropEvidence = hasCropEvidence,
                captureTimestamp = captureTimestamp
            )
            val layoutState = decideLayoutState(card, visionInput, fallbackDecision)
            val reviewRequired = decideReviewRequired(
                current = current,
                vision = vision,
                card = card,
                visionInput = visionInput,
                hasCropEvidence = hasCropEvidence,
                fallbackDecision = fallbackDecision,
                storeDescriptionDecision = storeDescriptionDecision,
                codeDecision = codeDecision,
                expiryDecision = expiryDecision,
                layoutState = layoutState
            )
            val runPath = decideRunPath(
                current = current,
                card = card,
                visionInput = visionInput,
                storeDescriptionDecision = storeDescriptionDecision,
                codeDecision = codeDecision,
                expiryDecision = expiryDecision
            )
            val extractionSource = decideExtractionSource(current, reviewRequired)
            val fieldTrustJson = decideFieldTrustJson(
                current = current,
                fieldMutationAllowed = fieldMutationAllowed,
                storeDescriptionDecision = storeDescriptionDecision,
                codeDecision = codeDecision,
                expiryDecision = expiryDecision
            )
            val contradictionReasons = buildContradictionReasons(
                storeDescriptionDecision = storeDescriptionDecision,
                codeDecision = codeDecision,
                expiryDecision = expiryDecision
            )

            return VisionMergeDecision(
                selectedStore = storeDescriptionDecision.selectedStore,
                selectedDescription = storeDescriptionDecision.selectedDescription,
                exactCode = codeDecision.exactCode,
                selectedExpiry = expiryDecision.selectedExpiry,
                codeState = codeDecision.codeState,
                expiryState = expiryDecision.expiryState,
                layoutState = layoutState,
                reviewRequired = reviewRequired,
                extractionSource = extractionSource,
                runPath = runPath,
                fieldTrustJson = fieldTrustJson,
                hasCropEvidence = hasCropEvidence,
                fieldMutationAllowed = fieldMutationAllowed,
                noCodeRequired = codeDecision.noCodeRequired,
                ambiguousOcrFallback = fallbackDecision.ambiguousOcrFallback,
                unprovenOcrFallbackBoundary = fallbackDecision.unprovenOcrFallbackBoundary,
                contradictionReasons = contradictionReasons
            )
        }

        private fun decideOcrFallbackSafety(visionInput: VisionFieldMergeInput): OcrFallbackDecision {
            val fallbackEvidence = OcrTargetedFallbackEvidence.from(visionInput)
            val ambiguousOcrFallback = fallbackEvidence.ambiguous
            val unprovenOcrFallbackBoundary = fallbackEvidence.unprovenBoundary
            return OcrFallbackDecision(
                fallbackEvidence = fallbackEvidence,
                ambiguousOcrFallback = ambiguousOcrFallback,
                unprovenOcrFallbackBoundary = unprovenOcrFallbackBoundary,
                unsafeOcrTargetedFallback = ambiguousOcrFallback || unprovenOcrFallbackBoundary
            )
        }

        private fun decideStoreAndDescription(
            current: Coupon,
            card: VisionCouponCard,
            rawOcr: String?,
            hasCropEvidence: Boolean,
            unsafeOcrTargetedFallback: Boolean
        ): StoreDescriptionDecision {
            val supportedVisionStore = card.storeName
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.takeIf {
                    card.isFieldVisible(FIELD_STORE) &&
                        hasCropEvidence &&
                        StoreCandidateValidator.isAcceptable(it, rawOcr) &&
                        (
                            OcrEvidenceValidator.isPhraseSupported(it, rawOcr) ||
                                hasStoreTokenEvidence(it, rawOcr)
                            )
                }
            val supportedCurrentStore = current.storeName
                .trim()
                .takeIf { it.isNotBlank() && !GenericFieldHeuristics.isGenericOrMissing(it) }
                ?.takeIf {
                    card.isFieldVisible(FIELD_STORE) &&
                        hasCropEvidence &&
                        StoreCandidateValidator.isAcceptable(it, rawOcr) &&
                        (
                            OcrEvidenceValidator.isPhraseSupported(it, rawOcr) ||
                                hasStoreTokenEvidence(it, rawOcr)
                            )
                }
            val supportedVisionDescription = card.description
                ?.trim()
                ?.takeIf {
                    GenericFieldHeuristics.isMeaningfulDescription(it) ||
                        hasDescriptionTokenEvidence(it, rawOcr)
                }
                ?.takeIf {
                    card.isFieldVisible(FIELD_DESCRIPTION) &&
                        hasCropEvidence &&
                        (
                            OcrEvidenceValidator.isPhraseSupported(it, rawOcr) ||
                                hasDescriptionTokenEvidence(it, rawOcr)
                            )
                }
            val supportedCurrentDescription = current.description
                .trim()
                .takeIf {
                    GenericFieldHeuristics.isMeaningfulDescription(it) ||
                        hasDescriptionTokenEvidence(it, rawOcr)
                }
                ?.takeIf {
                    card.isFieldVisible(FIELD_DESCRIPTION) &&
                        hasCropEvidence &&
                        (
                            OcrEvidenceValidator.isPhraseSupported(it, rawOcr) ||
                                hasDescriptionTokenEvidence(it, rawOcr)
                            )
                }
            val unsupportedVisionStore = !card.storeName.isNullOrBlank() && supportedVisionStore == null
            val unsupportedVisionDescription = !card.description.isNullOrBlank() &&
                supportedVisionDescription == null
            val selectedStore = if (unsafeOcrTargetedFallback) {
                current.storeName
            } else {
                supportedVisionStore ?: supportedCurrentStore ?: current.storeName
            }
            val selectedDescription = if (unsafeOcrTargetedFallback) {
                current.description
            } else {
                supportedVisionDescription ?: supportedCurrentDescription ?: current.description
            }
            return StoreDescriptionDecision(
                supportedVisionStore = supportedVisionStore,
                supportedCurrentStore = supportedCurrentStore,
                supportedVisionDescription = supportedVisionDescription,
                supportedCurrentDescription = supportedCurrentDescription,
                selectedStore = selectedStore,
                selectedDescription = selectedDescription,
                currentStoreUnsupportedByCrop = supportedVisionStore == null && supportedCurrentStore == null,
                currentDescriptionUnsupportedByCrop = supportedVisionDescription == null && supportedCurrentDescription == null,
                unsupportedVisionStore = unsupportedVisionStore,
                unsupportedVisionDescription = unsupportedVisionDescription
            )
        }

        private fun decideCode(
            current: Coupon,
            card: VisionCouponCard,
            rawOcr: String?,
            hasOcrEvidence: Boolean,
            hasCropEvidence: Boolean,
            fallbackDecision: OcrFallbackDecision
        ): CodeDecision {
            val currentSupportedCode = current.redeemCode
                ?.trim()
                ?.takeIf { isSupportedRedeemCodeValue(it) }
                ?.takeIf {
                    card.isFieldVisible(FIELD_CODE) &&
                        hasCropEvidence &&
                        OcrEvidenceValidator.isPhraseSupported(it, rawOcr)
                }
            val visionSupportedCode = card.redeemCode
                ?.trim()
                ?.takeIf { isSupportedRedeemCodeValue(it) }
                ?.takeIf {
                    card.isFieldVisible(FIELD_CODE) &&
                        hasCropEvidence &&
                        OcrEvidenceValidator.isPhraseSupported(it, rawOcr)
                }
            val trustedOwnedCrop = hasCropEvidence &&
                (
                    visionInputIsGemmaLayout(fallbackDecision) ||
                        (
                            fallbackDecision.fallbackEvidence.isOcrTargetedFallback &&
                                !fallbackDecision.unsafeOcrTargetedFallback
                            )
                    )
            val provenOcrNoCodeFallback = !fallbackDecision.unsafeOcrTargetedFallback &&
                fallbackDecision.fallbackEvidence.isOcrTargetedFallback &&
                card.isFieldVisible(FIELD_CODE) &&
                hasCropEvidence &&
                hasNoCodeEvidence(rawOcr)
            val exactCode = currentSupportedCode ?: visionSupportedCode
            val ocrCodeContradictedByNoCodeState = exactCode != null &&
                card.codeState == Coupon.CodeState.NO_CODE_NEEDED
            val unsupportedVisionExactCode = card.redeemCode
                ?.trim()
                ?.takeIf { isSupportedRedeemCodeValue(it) }
                ?.let { visionSupportedCode == null }
                ?: false
            val noCodeRequired = exactCode == null &&
                (
                    card.codeState == Coupon.CodeState.NO_CODE_NEEDED &&
                        card.isFieldVisible(FIELD_CODE) &&
                        trustedOwnedCrop &&
                        hasNoCodeEvidence(rawOcr) ||
                        provenOcrNoCodeFallback
                    )
            val presentCodeContradictedByNoCodeEvidence = exactCode == null &&
                card.codeState == Coupon.CodeState.PRESENT &&
                hasOcrEvidence && hasNoCodeEvidence(rawOcr)
            val currentHasUnsupportedCode = current.redeemCode
                ?.trim()
                ?.takeIf { it.isNotBlank() && !GenericFieldHeuristics.isGenericOrMissingCode(it) }
                ?.let { exactCode == null && !noCodeRequired }
                ?: false
            val codeState = when {
                exactCode != null -> Coupon.CodeState.PRESENT
                noCodeRequired -> Coupon.CodeState.NO_CODE_NEEDED
                !card.isFieldVisible(FIELD_CODE) -> Coupon.CodeState.NOT_VISIBLE
                card.codeState == Coupon.CodeState.PRESENT -> Coupon.CodeState.UNKNOWN
                card.codeState in VALID_CODE_STATES_FOR_FIELD_LABELS &&
                    card.codeState != Coupon.CodeState.NO_CODE_NEEDED -> card.codeState
                else -> Coupon.CodeState.UNKNOWN
            }
            return CodeDecision(
                exactCode = exactCode,
                noCodeRequired = noCodeRequired,
                codeState = codeState,
                presentCodeContradictedByNoCodeEvidence = presentCodeContradictedByNoCodeEvidence,
                currentHasUnsupportedCode = currentHasUnsupportedCode,
                ocrCodeContradictedByNoCodeState = ocrCodeContradictedByNoCodeState,
                unsupportedVisionExactCode = unsupportedVisionExactCode
            )
        }

        private fun decideExpiry(
            current: Coupon,
            card: VisionCouponCard,
            rawOcr: String?,
            hasCropEvidence: Boolean,
            captureTimestamp: Date
        ): ExpiryDecision {
            val visionExpirySupported = !card.expiryText.isNullOrBlank() &&
                card.isFieldVisible(FIELD_EXPIRY) &&
                hasCropEvidence &&
                OcrEvidenceValidator.isPhraseSupported(card.expiryText, rawOcr)
            val parsedVisionExpiry = if (card.expiryState == Coupon.ExpiryState.PRESENT && visionExpirySupported) {
                ModelExpiryNormalizer.parse(card.expiryText, captureTimestamp)
            } else {
                null
            }
            val cropHasExpirySignal = rawOcr
                ?.lineSequence()
                ?.any { line -> CouponTextBlocks.isExpiryLine(line) }
                ?: false
            val parsedCropExpiry = if (
                parsedVisionExpiry == null &&
                hasCropEvidence &&
                card.isFieldVisible(FIELD_EXPIRY) &&
                (card.expiryState != Coupon.ExpiryState.NOT_VISIBLE || cropHasExpirySignal)
            ) {
                ModelExpiryNormalizer.parse(rawOcr, captureTimestamp)
            } else {
                null
            }
            val ocrExpiryContradictedByNotVisibleState = hasCropEvidence &&
                cropHasExpirySignal &&
                card.expiryState == Coupon.ExpiryState.NOT_VISIBLE
            val cropProvesExpiryNotVisible = hasCropEvidence &&
                !cropHasExpirySignal &&
                parsedVisionExpiry == null &&
                parsedCropExpiry == null &&
                current.expiryDate == null
            val visionPresentExpiryUnverified = card.expiryState == Coupon.ExpiryState.PRESENT &&
                !cropProvesExpiryNotVisible &&
                (card.expiryText.isNullOrBlank() || !visionExpirySupported || parsedVisionExpiry == null)
            val preservesCurrentExpiry = parsedVisionExpiry == null &&
                parsedCropExpiry == null &&
                card.expiryState != Coupon.ExpiryState.NOT_VISIBLE &&
                current.expiryDate != null
            val selectedExpiry = parsedVisionExpiry
                ?: parsedCropExpiry
                ?: current.expiryDate.takeIf { preservesCurrentExpiry }
            val currentExpiryContradictedByNotVisible = current.expiryDate != null &&
                selectedExpiry == null &&
                card.expiryState == Coupon.ExpiryState.NOT_VISIBLE
            val expiryState = when {
                selectedExpiry != null -> Coupon.ExpiryState.PRESENT
                cropProvesExpiryNotVisible -> Coupon.ExpiryState.NOT_VISIBLE
                !hasCropEvidence -> Coupon.ExpiryState.UNKNOWN
                !card.isFieldVisible(FIELD_EXPIRY) -> Coupon.ExpiryState.NOT_VISIBLE
                card.expiryState in VALID_EXPIRY_STATES_FOR_FIELD_LABELS -> card.expiryState
                else -> Coupon.ExpiryState.UNKNOWN
            }
            return ExpiryDecision(
                selectedExpiry = selectedExpiry,
                expiryState = expiryState,
                parsedVisionExpiry = parsedVisionExpiry,
                parsedCropExpiry = parsedCropExpiry,
                preservesCurrentExpiry = preservesCurrentExpiry,
                currentExpiryContradictedByNotVisible = currentExpiryContradictedByNotVisible,
                visionPresentExpiryUnverified = visionPresentExpiryUnverified,
                ocrExpiryContradictedByNotVisibleState = ocrExpiryContradictedByNotVisibleState
            )
        }

        private fun decideLayoutState(
            card: VisionCouponCard,
            visionInput: VisionFieldMergeInput,
            fallbackDecision: OcrFallbackDecision
        ): String {
            if (fallbackDecision.unsafeOcrTargetedFallback) {
                return visionInput.layoutState ?: Coupon.LayoutState.LOW_CONFIDENCE
            }
            return when {
                visionInput.layoutState != null -> visionInput.layoutState
                card.layoutState != Coupon.LayoutState.LOW_CONFIDENCE -> card.layoutState
                else -> Coupon.LayoutState.LOW_CONFIDENCE
            }
        }

        private fun decideReviewRequired(
            current: Coupon,
            vision: VisionFieldExtraction,
            card: VisionCouponCard,
            visionInput: VisionFieldMergeInput,
            hasCropEvidence: Boolean,
            fallbackDecision: OcrFallbackDecision,
            storeDescriptionDecision: StoreDescriptionDecision,
            codeDecision: CodeDecision,
            expiryDecision: ExpiryDecision,
            layoutState: String
        ): Boolean {
            val confidenceReviewRequired =
                (vision.confidence < MIN_FIELD_LABEL_CONFIDENCE || card.confidence < MIN_FIELD_LABEL_CONFIDENCE) &&
                    !canAcceptLowConfidenceStateVerification(
                        visionInput = visionInput,
                        fallbackDecision = fallbackDecision,
                        storeDescriptionDecision = storeDescriptionDecision,
                        codeDecision = codeDecision,
                        expiryDecision = expiryDecision,
                        layoutState = layoutState
                    )
            return !visionInput.usedTargetedCrop ||
                !hasCropEvidence ||
                fallbackDecision.ambiguousOcrFallback ||
                fallbackDecision.unprovenOcrFallbackBoundary ||
                confidenceReviewRequired ||
                layoutState == Coupon.LayoutState.LOW_CONFIDENCE ||
                storeDescriptionDecision.currentStoreUnsupportedByCrop ||
                storeDescriptionDecision.currentDescriptionUnsupportedByCrop ||
                storeDescriptionDecision.unsupportedVisionStore ||
                storeDescriptionDecision.unsupportedVisionDescription ||
                (codeDecision.codeState == Coupon.CodeState.UNKNOWN && current.redeemCode.isNullOrBlank()) ||
                codeDecision.presentCodeContradictedByNoCodeEvidence ||
                codeDecision.currentHasUnsupportedCode ||
                codeDecision.ocrCodeContradictedByNoCodeState ||
                codeDecision.unsupportedVisionExactCode ||
                expiryDecision.currentExpiryContradictedByNotVisible ||
                expiryDecision.visionPresentExpiryUnverified ||
                expiryDecision.ocrExpiryContradictedByNotVisibleState ||
                (expiryDecision.expiryState == Coupon.ExpiryState.UNKNOWN && expiryDecision.selectedExpiry == null) ||
                (expiryDecision.expiryState == Coupon.ExpiryState.PRESENT && expiryDecision.selectedExpiry == null)
        }

        private fun canAcceptLowConfidenceStateVerification(
            visionInput: VisionFieldMergeInput,
            fallbackDecision: OcrFallbackDecision,
            storeDescriptionDecision: StoreDescriptionDecision,
            codeDecision: CodeDecision,
            expiryDecision: ExpiryDecision,
            layoutState: String
        ): Boolean {
            val trustedCrop = visionInput.usedTargetedCrop &&
                (
                    visionInputIsGemmaLayout(fallbackDecision) ||
                        (
                            fallbackDecision.fallbackEvidence.isOcrTargetedFallback &&
                                !fallbackDecision.unsafeOcrTargetedFallback
                            )
                    )
            val codeResolved = codeDecision.exactCode != null ||
                codeDecision.noCodeRequired ||
                codeDecision.codeState == Coupon.CodeState.NOT_VISIBLE
            val expiryResolved = expiryDecision.selectedExpiry != null ||
                expiryDecision.expiryState == Coupon.ExpiryState.NOT_VISIBLE
            return trustedCrop &&
                layoutState != Coupon.LayoutState.LOW_CONFIDENCE &&
                storeDescriptionDecision.selectedStore != Coupon.Defaults.UNKNOWN_STORE &&
                storeDescriptionDecision.selectedDescription != DescriptionUtils.NEEDS_REVIEW_DESCRIPTION &&
                !storeDescriptionDecision.currentStoreUnsupportedByCrop &&
                !storeDescriptionDecision.currentDescriptionUnsupportedByCrop &&
                !storeDescriptionDecision.unsupportedVisionStore &&
                !storeDescriptionDecision.unsupportedVisionDescription &&
                codeResolved &&
                expiryResolved &&
                !codeDecision.presentCodeContradictedByNoCodeEvidence &&
                !codeDecision.currentHasUnsupportedCode &&
                !codeDecision.ocrCodeContradictedByNoCodeState &&
                !codeDecision.unsupportedVisionExactCode &&
                !expiryDecision.currentExpiryContradictedByNotVisible &&
                !expiryDecision.visionPresentExpiryUnverified &&
                !expiryDecision.ocrExpiryContradictedByNotVisibleState
        }

        private fun buildContradictionReasons(
            storeDescriptionDecision: StoreDescriptionDecision,
            codeDecision: CodeDecision,
            expiryDecision: ExpiryDecision
        ): List<String> = buildList {
            if (storeDescriptionDecision.unsupportedVisionStore) add("VLM_STORE_NOT_SUPPORTED_BY_CROP_OCR")
            if (storeDescriptionDecision.unsupportedVisionDescription) add("VLM_OFFER_NOT_SUPPORTED_BY_CROP_OCR")
            if (codeDecision.ocrCodeContradictedByNoCodeState) add("OCR_CODE_CONTRADICTS_VLM_NO_CODE_STATE")
            if (codeDecision.unsupportedVisionExactCode) add("VLM_EXACT_CODE_NOT_SUPPORTED_BY_CROP_OCR")
            if (codeDecision.presentCodeContradictedByNoCodeEvidence) add("VLM_CODE_PRESENT_CONTRADICTS_OCR_NO_CODE_EVIDENCE")
            if (expiryDecision.ocrExpiryContradictedByNotVisibleState) add("OCR_EXPIRY_CONTRADICTS_VLM_NOT_VISIBLE_STATE")
            if (expiryDecision.visionPresentExpiryUnverified) add("VLM_EXPIRY_PRESENT_NOT_SUPPORTED_BY_CROP_OCR")
        }

        private fun decideRunPath(
            current: Coupon,
            card: VisionCouponCard,
            visionInput: VisionFieldMergeInput,
            storeDescriptionDecision: StoreDescriptionDecision,
            codeDecision: CodeDecision,
            expiryDecision: ExpiryDecision
        ): String {
            return buildFieldSourceRunPath(
                stage = if (visionInput.source == "layout") "vision_layout_crop_field_label" else "vision_ocr_crop_field_label",
                storeSource = when {
                    storeDescriptionDecision.supportedVisionStore != null -> FIELD_SOURCE_VISION
                    storeDescriptionDecision.supportedCurrentStore != null -> FIELD_SOURCE_PRESERVED
                    else -> FIELD_SOURCE_MISSING
                },
                descriptionSource = when {
                    storeDescriptionDecision.supportedVisionDescription != null -> FIELD_SOURCE_VISION
                    storeDescriptionDecision.supportedCurrentDescription != null -> FIELD_SOURCE_PRESERVED
                    else -> FIELD_SOURCE_MISSING
                },
                codeSource = when {
                    codeDecision.exactCode != null -> FIELD_SOURCE_OCR_RULE
                    codeDecision.noCodeRequired -> FIELD_SOURCE_VISION
                    current.redeemCode != null -> FIELD_SOURCE_MISSING
                    else -> FIELD_SOURCE_MISSING
                },
                expirySource = when {
                    expiryDecision.parsedVisionExpiry != null -> FIELD_SOURCE_VISION
                    expiryDecision.parsedCropExpiry != null -> FIELD_SOURCE_OCR_RULE
                    expiryDecision.preservesCurrentExpiry -> FIELD_SOURCE_PRESERVED
                    card.expiryState == Coupon.ExpiryState.NOT_VISIBLE -> FIELD_SOURCE_VISION
                    expiryDecision.expiryState != Coupon.ExpiryState.UNKNOWN -> FIELD_SOURCE_MISSING
                    else -> FIELD_SOURCE_MISSING
                }
            )
        }

        private fun decideExtractionSource(current: Coupon, reviewRequired: Boolean): String? {
            return when {
                current.extractionSource == Coupon.ExtractionSource.USER_EDITED -> Coupon.ExtractionSource.USER_EDITED
                reviewRequired -> current.extractionSource.withoutTrustedModelSource() ?: Coupon.ExtractionSource.OCR_VERIFIED
                else -> Coupon.ExtractionSource.VISION_VERIFIED
            }
        }

        private fun decideFieldTrustJson(
            current: Coupon,
            fieldMutationAllowed: Boolean,
            storeDescriptionDecision: StoreDescriptionDecision,
            codeDecision: CodeDecision,
            expiryDecision: ExpiryDecision
        ): String {
            return if (!fieldMutationAllowed) {
                current.fieldTrustJson
            } else {
                FieldTrustSnapshot.markVisionMerge(
                    existingJson = current.fieldTrustJson,
                    storeVerified = storeDescriptionDecision.supportedVisionStore != null ||
                        storeDescriptionDecision.supportedCurrentStore != null,
                    descriptionVerified = storeDescriptionDecision.supportedVisionDescription != null ||
                        storeDescriptionDecision.supportedCurrentDescription != null,
                    codeVerified = codeDecision.exactCode != null,
                    expiryValueVerified = expiryDecision.parsedVisionExpiry != null ||
                        expiryDecision.parsedCropExpiry != null,
                    codeStateVerified = codeDecision.noCodeRequired || codeDecision.codeState == Coupon.CodeState.NOT_VISIBLE,
                    expiryStateVerified = expiryDecision.expiryState == Coupon.ExpiryState.NOT_VISIBLE
                )
            }
        }

        private fun buildFieldSourceRunPath(
            stage: String,
            storeSource: String,
            descriptionSource: String,
            codeSource: String,
            expirySource: String
        ): String {
            return JSONObject()
                .put("stage", stage)
                .put("storeName", storeSource)
                .put("description", descriptionSource)
                .put("redeemCode", codeSource)
                .put("expiryDate", expirySource)
                .toString()
        }

        private fun String?.withoutTrustedModelSource(): String? {
            return when (this) {
                Coupon.ExtractionSource.VISION_VERIFIED,
                Coupon.ExtractionSource.QWEN_CLEANED -> null
                else -> this
            }
        }

        private fun hasStoreTokenEvidence(storeName: String, rawOcr: String?): Boolean {
            if (rawOcr.isNullOrBlank()) return false
            val ocrTokens = rawOcr.lowercase(Locale.ROOT)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.isNotBlank() }
                .toSet()
            val storeTokens = storeName.lowercase(Locale.ROOT)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 3 }
            if (storeTokens.isEmpty()) return false
            val supported = storeTokens.count { it in ocrTokens }
            val hasDistinctiveAcronym = storeTokens.any { token ->
                token.length >= 4 && token.all(Char::isLetter) && token in ocrTokens
            }
            return supported >= 2 || (storeTokens.size <= 2 && supported == storeTokens.size) || hasDistinctiveAcronym
        }

        private fun hasDescriptionTokenEvidence(description: String, rawOcr: String?): Boolean {
            if (rawOcr.isNullOrBlank()) return false
            val ocrTokens = rawOcr.lowercase(Locale.ROOT)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.isNotBlank() }
                .toSet()
            val descriptionTokens = description.lowercase(Locale.ROOT)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 3 }
                .filterNot { it in GENERIC_DESCRIPTION_TOKENS }
            if (descriptionTokens.isEmpty()) return false
            val supported = descriptionTokens.count { it in ocrTokens }
            return supported >= 2 || (descriptionTokens.size <= 2 && supported == descriptionTokens.size)
        }

        private fun hasNoCodeEvidence(rawOcr: String?): Boolean {
            return CouponTextBlocks.hasNoCodeEvidence(rawOcr)
        }

        private fun isSupportedRedeemCodeValue(value: String): Boolean {
            return value.equals(NO_CODE_REDEEM_VALUE, ignoreCase = true) ||
                (value.isNotBlank() && !GenericFieldHeuristics.isGenericOrMissingCode(value))
        }

        private fun visionInputIsGemmaLayout(fallbackDecision: OcrFallbackDecision): Boolean {
            return !fallbackDecision.fallbackEvidence.isOcrTargetedFallback
        }

        private fun VisionCouponCard.isFieldVisible(field: String): Boolean {
            return fieldVisibility[field] != false
        }

        private data class OcrFallbackDecision(
            val fallbackEvidence: OcrTargetedFallbackEvidence,
            val ambiguousOcrFallback: Boolean,
            val unprovenOcrFallbackBoundary: Boolean,
            val unsafeOcrTargetedFallback: Boolean
        )

        private data class StoreDescriptionDecision(
            val supportedVisionStore: String?,
            val supportedCurrentStore: String?,
            val supportedVisionDescription: String?,
            val supportedCurrentDescription: String?,
            val selectedStore: String,
            val selectedDescription: String,
            val currentStoreUnsupportedByCrop: Boolean,
            val currentDescriptionUnsupportedByCrop: Boolean,
            val unsupportedVisionStore: Boolean,
            val unsupportedVisionDescription: Boolean
        )

        private data class CodeDecision(
            val exactCode: String?,
            val noCodeRequired: Boolean,
            val codeState: String,
            val presentCodeContradictedByNoCodeEvidence: Boolean,
            val currentHasUnsupportedCode: Boolean,
            val ocrCodeContradictedByNoCodeState: Boolean,
            val unsupportedVisionExactCode: Boolean
        )

        private data class ExpiryDecision(
            val selectedExpiry: Date?,
            val expiryState: String,
            val parsedVisionExpiry: Date?,
            val parsedCropExpiry: Date?,
            val preservesCurrentExpiry: Boolean,
            val currentExpiryContradictedByNotVisible: Boolean,
            val visionPresentExpiryUnverified: Boolean,
            val ocrExpiryContradictedByNotVisibleState: Boolean
        )

        private const val MIN_FIELD_LABEL_CONFIDENCE = 0.5f
        private const val FIELD_SOURCE_OCR_RULE = "OCR_RULE"
        private const val FIELD_SOURCE_VISION = "VISION"
        private const val FIELD_SOURCE_MISSING = "MISSING"
        private const val FIELD_SOURCE_PRESERVED = "PRESERVED"
        private const val FIELD_STORE = "store"
        private const val FIELD_DESCRIPTION = "description"
        private const val FIELD_CODE = "code"
        private const val FIELD_EXPIRY = "expiry"
        private const val SOURCE_LAYOUT = "layout"
        private const val NO_CODE_REDEEM_VALUE = "NO CODE NEEDED"
        private val GENERIC_DESCRIPTION_TOKENS = setOf(
            "offer",
            "details",
            "coupon",
            "code",
            "valid",
            "expiry",
            "expires"
        )
        private val VALID_CODE_STATES_FOR_FIELD_LABELS = setOf(
            Coupon.CodeState.PRESENT,
            Coupon.CodeState.NO_CODE_NEEDED,
            Coupon.CodeState.NOT_VISIBLE,
            Coupon.CodeState.UNKNOWN
        )
        private val VALID_EXPIRY_STATES_FOR_FIELD_LABELS = setOf(
            Coupon.ExpiryState.PRESENT,
            Coupon.ExpiryState.NOT_VISIBLE,
            Coupon.ExpiryState.UNKNOWN
        )
    }
}
