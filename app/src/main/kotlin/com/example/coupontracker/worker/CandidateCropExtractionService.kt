package com.example.coupontracker.worker

import com.example.coupontracker.extraction.model.SelectedCouponVision
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import com.example.coupontracker.extraction.candidate.OfferCompletenessPolicy
import com.example.coupontracker.extraction.candidate.ReviewReading
import android.graphics.Bitmap
import android.graphics.Rect
import com.example.coupontracker.extraction.candidate.CandidateRepeatedSectionCounter
import com.example.coupontracker.extraction.candidate.CandidateFieldOwnershipPolicy
import com.example.coupontracker.extraction.candidate.ReviewIdentityEvidence
import com.example.coupontracker.extraction.candidate.CandidateFieldOwnershipDecision
import com.example.couponprototype.CropOcr
import com.example.coupontracker.domain.usecase.CandidateFieldReviewPolicy
import android.graphics.Matrix
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.candidate.CandidateCropFieldResolver
import com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority
import com.example.coupontracker.extraction.candidate.CandidateCropOcrQualityPolicy
import com.example.coupontracker.extraction.candidate.CandidateCropVisualStateVerifier
import com.example.coupontracker.extraction.candidate.CandidateCropBoundaryDecision
import com.example.coupontracker.extraction.candidate.CandidateCropBoundaryValidator
import com.example.coupontracker.extraction.candidate.CandidateFieldProposal
import com.example.coupontracker.extraction.candidate.CandidateFieldProposalArbitrator
import com.example.coupontracker.extraction.candidate.CandidateFieldProposalSource
import com.example.coupontracker.extraction.candidate.CandidateExpiryResolutionPolicy
import com.example.coupontracker.extraction.candidate.CandidateExpirySignalState
import com.example.coupontracker.extraction.candidate.CouponOcrRoleClassifier
import com.example.coupontracker.extraction.candidate.RepeatedGridCouponRolePolicy
import com.example.coupontracker.extraction.candidate.MixedReviewGridPolicy
import com.example.coupontracker.extraction.candidate.CandidateOcrRoleProjector
import com.example.coupontracker.extraction.candidate.CandidateOcrSpanRef
import com.example.coupontracker.extraction.candidate.CandidateOcrSpanRefFactory
import com.example.coupontracker.extraction.candidate.CandidateOfferCodeDisjointnessPolicy
import com.example.coupontracker.extraction.candidate.CandidateOfferProposalPolicy
import com.example.coupontracker.extraction.candidate.CandidateRoleSelectionDecision
import com.example.coupontracker.extraction.candidate.CandidateVisualStateRequirement
import com.example.coupontracker.extraction.candidate.CandidateVisualVerification
import com.example.coupontracker.extraction.candidate.GridMerchantCaptionPolicy
import com.example.coupontracker.extraction.candidate.PixelBounds
import com.example.coupontracker.extraction.rules.CouponInfo
import com.example.coupontracker.extraction.rules.TextExtractor
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.ocr.OcrAttempt
import com.example.coupontracker.util.RedeemCodeSanitizer
import com.example.coupontracker.util.StoreCandidateValidator
import java.util.Date
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlin.math.atan2

class CandidateCropAttemptException(
    val ocrAttempt: OcrAttempt,
    cause: Throwable
) : RuntimeException(cause)

class CandidateCropCancellationException(
    val ocrAttempt: OcrAttempt,
    cause: CancellationException
) : CancellationException(cause.message) {
    init { initCause(cause) }
}

/**
 * Performs crop-scoped OCR, deterministic field resolution, visual-state
 * verification, and provenance construction. It deliberately has no DAO or
 * Coupon-writing dependency.
 */
class CandidateCropExtractionService @Inject constructor(
    private val ocrEngine: OcrEngine,
    private val visualStateVerifier: CandidateCropVisualStateVerifier,
    private val vision: SelectedCouponVision? = null
) {
    @Inject lateinit var hybrid: HybridCandidateAdapter

    suspend fun analyze(
        bitmap: Bitmap,
        baseDate: Date?,
        boundaryValidated: Boolean,
        ownershipAmbiguous: Boolean,
        timestampSource: String = "",
        timestampConfidence: Double = 0.0,
        spanIdPrefix: String = "candidate-crop",
        merchantCaptionBounds: PixelBounds? = null,
        reviewContext: android.content.Context? = null,
        reviewGrid: Boolean = false,
        mixedReviewGrid: Boolean = false,
        beforeVisualVerification: suspend () -> CandidateVisualVerification.ReviewRequired? = { null },
        onVisualInferenceAdmitted: suspend () -> Unit = {}
    ): CandidateCropAnalysis {
        val boxedOcr = ocrEngine.recognizeBoxed(bitmap)
        val primarySnapshot = CandidateCropOcrQualityPolicy.snapshot(
            recoverDiscountCurrency(bitmap, recoverMerchantLabel(bitmap, CandidateCropOcrQualityPolicy.cropSpans(boxedOcr))),
            bitmap.width,
            bitmap.height
        )
        val spans = primarySnapshot.spans
        val cropOcr = primarySnapshot.text
        try {
        require(cropOcr.isNotBlank()) { "Candidate crop OCR is empty" }
        require(spans.isNotEmpty()) { "Candidate crop OCR bounds are unavailable" }
        val spanRefs = CandidateOcrSpanRefFactory.create(spanIdPrefix, "primary", spans)
        val boundaryDecision = CandidateCropBoundaryValidator.validate(
            spans = spans,
            cropWidth = bitmap.width,
            cropHeight = bitmap.height
        )
        if (boundaryDecision is CandidateCropBoundaryDecision.ReviewRequired) {
            return CandidateCropReviewAnalysis(
                spans = spans,
                cropOcr = cropOcr,
                boundaryDecision = boundaryDecision,
                spanRefs = spanRefs,
                ocrEngineIdentity = boxedOcr.engineIdentity,
                ocrAttempt = boxedOcr.attempt
            )
        }
        val cleanBoundary = boundaryDecision as CandidateCropBoundaryDecision.Clean
        if (mixedReviewGrid) {
            // In a mixed list the fresh crop alone supplies editable readings. No page values or inferred absence.
            val rows = MixedReviewGridPolicy.readings(spans)
            if (!reviewGrid || !boundaryValidated || ownershipAmbiguous || rows == null) {
                return CandidateCropReviewAnalysis(spans, cropOcr,
                    CandidateCropBoundaryDecision.ReviewRequired("GRID_READING_UNCONFIRMED", 1),
                    spanRefs, boxedOcr.engineIdentity, boxedOcr.attempt)
            }
            val hints = listOf("STORE", "OFFER", "CODE").zip(rows) { field, line ->
                ReviewReading(field, line.text, line.spanIndexes.map { spanRefs[it].id })
            }.toMutableList()
            if (reviewContext != null) {
                val ocr = CropOcr(reviewContext)
                val (_, offer, code) = rows
                val price = CandidateReviewAmountResolver.resolve(
                    spanRefs, offer.text, parserConflict = true, mixedGrid = true
                ) { bounds, number -> optionalRead { ocr.reviewAmount(bitmap, bounds, number) } }
                if (price != null) hints += price
                // Reread a potentially truncated price suffix or a confusable code only in this crop.
                if (offer.text.endsWith("/") || CandidateFieldReviewPolicy.hasLookalikes(code.text)) {
                    val words = optionalRead { ocr.mlkit(bitmap).lines }.orEmpty()
                    fun sameRow(line: com.example.coupontracker.ocr.BoundedOcrLine) = words.singleOrNull {
                        it.bounds.contains(line.bounds.centerX(), line.bounds.centerY()) &&
                            line.bounds.contains(it.bounds.centerX(), it.bounds.centerY())
                    }?.text
                    val full = sameRow(offer)
                    if (offer.text.endsWith("/") && full?.removeSuffix("-") == offer.text) {
                        hints[1] = hints[1].copy(text = full)
                    }
                    val alternative = sameRow(code)
                    if (alternative != null && CandidateFieldReviewPolicy.lookalikeAlternative(code.text, alternative)) {
                        hints += hints[2].copy(text = alternative, focusedCode = true)
                    }
                }
            }
            return CandidateCropReadyAnalysis(
                spans, cropOcr, cleanBoundary, CouponInfo(), noCodeGrounded = false, code = null,
                codeSupported = false, storeSupported = false, offerText = "", offerSupported = false,
                relativeExpiry = false, expirySupported = false, visualStateRequired = false,
                visualVerification = null, ocrSpanIdPrefix = spanIdPrefix, ocrSpanIds = spanRefs.map { it.id },
                spanRefs = spanRefs, ocrEngineIdentity = boxedOcr.engineIdentity, ocrAttempt = boxedOcr.attempt,
                reviewReadings = hints
            )
        }
        val primaryQuality = CandidateCropOcrQualityPolicy.primary(primarySnapshot)
        var alternateOcrConsumed = false
        var codeConfirmationAttempt: OcrAttempt? = null
        val codeQuality = if (primaryQuality.requiresAlternatePass) {
            alternateOcrConsumed = true
            val mlkitSpans = boxedOcr.sourceSpans["MLKIT"]
            val tesseractSpans = boxedOcr.sourceSpans["TESSERACT"]
            val hasSeparateReadings = mlkitSpans != null && tesseractSpans != null
            val alternate = try {
                if (hasSeparateReadings) null else ocrEngine.recognizeIndependentBoxed(bitmap, boxedOcr.attempt)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            val alternateSnapshot = (tesseractSpans ?: alternate?.spans)?.takeIf { it.isNotEmpty() }
                ?.let { alternateSpans ->
                    CandidateCropOcrQualityPolicy.snapshot(
                        alternateSpans,
                        bitmap.width,
                        bitmap.height
                    )
                }
                ?.takeIf { it.text.isNotBlank() && it.spans.isNotEmpty() }
            codeConfirmationAttempt = alternate?.attempt
            val priorEngines = boxedOcr.attempt.engines.map { it.engineIdentity }.toSet()
            val alternateEngines = alternate?.attempt?.engines.orEmpty().map { it.engineIdentity }.toSet()
            val primaryReading = mlkitSpans?.let {
                CandidateCropOcrQualityPolicy.snapshot(it, bitmap.width, bitmap.height)
            } ?: primarySnapshot
            val focusedCode = if ((alternateSnapshot?.codeCandidates.isNullOrEmpty() ||
                    CandidateCropOcrQualityPolicy.alternateLooksTruncated(primaryReading, alternateSnapshot)) &&
                (mlkitSpans != null || priorEngines == setOf("MLKIT"))
            ) {
                val exactWord = primaryReading.codeCandidates.singleOrNull()?.let { code ->
                    primaryReading.spans.singleOrNull { it.text.trim() == code }
                }
                exactWord?.let {
                    try {
                        ocrEngine.recognizeIndependentWord(bitmap, it)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
            } else null
            CandidateCropOcrQualityPolicy.reconcile(
                primaryReading,
                alternateSnapshot,
                independentEvidence = focusedCode != null || hasSeparateReadings ||
                    (priorEngines.isNotEmpty() && alternateEngines.isNotEmpty() &&
                        alternateEngines.none { it in priorEngines }),
                focusedCode = focusedCode
            )
        } else {
            primaryQuality
        }
        val caption = merchantCaptionBounds?.let { GridMerchantCaptionPolicy.merchantLine(spans, it) }
        val offerOcr = if (caption == null) cropOcr else {
            val merchantSpanIndexes = caption.spanIndexes.toSet()
            BoundedOcrTextReconstructor.reconstruct(spans.filterIndexed { index, _ ->
                index !in merchantSpanIndexes
            })
        }
        val parsedInfo = TextExtractor().extractCouponInfo(offerOcr, baseDate)
        val noCodeGrounded = NO_CODE_REGEX.containsMatchIn(cropOcr)
        val resolvedDeterministicCode = if (primarySnapshot.codeCandidates.isNotEmpty()) {
            codeQuality.exactCode
        } else {
            parsedInfo.redeemCode
        }?.trim()?.takeIf { it.isNotBlank() && !noCodeGrounded }
        val exactCropOwnedCode = resolvedDeterministicCode?.takeIf {
            cropOcr.contains(it, ignoreCase = true) &&
                labeledCodeCandidates(cropOcr).size <= 1 &&
                (primarySnapshot.codeCandidates.isEmpty() || codeQuality.codeSupported)
        }
        val roleFields = CandidateCropFieldResolver.resolve(offerOcr, exactCropOwnedCode)
        val wordmark = if (roleFields.store == null) {
            CandidateCropFieldResolver.isolatedMerchant(spanRefs, exactCropOwnedCode)?.text?.trim()
        } else null
        val repeatedMerchant = CandidateCropFieldResolver.repeatedMerchant(spanRefs, roleFields.offer)
        val discountRows = CandidateCropFieldResolver.discountRows(spanRefs)
        val spatialDiscount = CandidateCropFieldResolver.discountText(discountRows)
        val discount = spatialDiscount ?: CandidateCropFieldResolver.discount(cropOcr)
        val parsedDescription = parsedInfo.description.ifBlank { parsedInfo.cashbackDetail.orEmpty() }
        val parsedOffer = if (discount != null && roleFields.offer == null &&
            (!CandidateCropFieldResolver.isCompleteOffer(parsedDescription, cropOcr, discountRows) ||
                CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(parsedDescription, exactCropOwnedCode))
        ) discount else parsedDescription
        val storeArbitration = CandidateFieldProposalArbitrator.arbitrate(
            listOf(
                CandidateFieldProposal(
                    fieldType = "STORE",
                    value = parsedInfo.storeName,
                    source = CandidateFieldProposalSource.PARSER,
                    supported = caption == null && wordmark == null && repeatedMerchant == null && parsedInfo.storeName.isNotBlank() &&
                        parsedInfo.storeName != Coupon.Defaults.UNKNOWN_STORE &&
                        StoreCandidateValidator.isAcceptable(parsedInfo.storeName, cropOcr) &&
                        textSupported(cropOcr, parsedInfo.storeName)
                ),
                CandidateFieldProposal(
                    fieldType = "STORE",
                    value = caption?.text ?: wordmark ?: repeatedMerchant ?: roleFields.store,
                    source = CandidateFieldProposalSource.ROLE_RESOLVER,
                    supported = (caption?.text ?: wordmark ?: repeatedMerchant ?: roleFields.store)?.let {
                        StoreCandidateValidator.isAcceptable(it, cropOcr) && textSupported(cropOcr, it)
                    } == true
                )
            )
        )
        val block = if (reviewContext != null && boundaryValidated && !ownershipAmbiguous) {
            OfferCompletenessPolicy.find(spanRefs, bitmap.width, exactCropOwnedCode, caption?.bounds?.bottom, reviewGrid)
        } else null
        val offerDecision = CandidateOfferProposalPolicy.select(
            listOf(
                CandidateFieldProposal(
                    fieldType = "OFFER",
                    value = parsedOffer,
                    source = CandidateFieldProposalSource.PARSER,
                    supported = (block == null || parsedOffer == block.text) && (roleFields.offer == null ||
                        !CandidateCropFieldResolver.hasExpiryLine(parsedOffer) &&
                            (roleFields.store == null || !parsedOffer.contains('|'))) &&
                        (parsedOffer == spatialDiscount || textSupported(cropOcr, parsedOffer)) &&
                        CandidateCropFieldResolver.isCompleteOffer(parsedOffer, cropOcr, discountRows)
                ),
                CandidateFieldProposal(
                    fieldType = "OFFER",
                    value = block?.text ?: roleFields.offer,
                    source = CandidateFieldProposalSource.ROLE_RESOLVER,
                    supported = block != null || roleFields.offer?.let {
                        textSupported(cropOcr, it) && CandidateCropFieldResolver.isCompleteOffer(it, cropOcr, discountRows)
                    } == true
                )
            ),
            exactCropOwnedCode = exactCropOwnedCode
        )
        val offerArbitration = offerDecision.arbitration
        val isolatedGrid = reviewGrid && reviewContext != null && boundaryValidated && !ownershipAmbiguous
        val expiryResolution = CandidateExpiryResolutionPolicy.resolve(
            cropOcr = cropOcr,
            parsedDate = parsedInfo.expiryDate,
            captureTimestamp = baseDate,
            timestampSource = timestampSource,
            timestampConfidence = timestampConfidence,
            isolatedReviewGrid = isolatedGrid
        )
        val deterministicInfo = parsedInfo.copy(
            storeName = storeArbitration.value.orEmpty(),
            description = offerArbitration.value.orEmpty(),
            redeemCode = exactCropOwnedCode,
            expiryDate = expiryResolution.date
        )
        val code = exactCropOwnedCode
        val codeSupported = code != null
        val storeSupported = deterministicInfo.storeName.isNotBlank() &&
            deterministicInfo.storeName != Coupon.Defaults.UNKNOWN_STORE &&
            cropOcr.contains(deterministicInfo.storeName, ignoreCase = true)
        val offerText = deterministicInfo.description.ifBlank { deterministicInfo.cashbackDetail.orEmpty() }
        val offerSupported = offerText.isNotBlank() && textSupported(cropOcr, offerText)
        val expirySupported = deterministicInfo.expiryDate != null
        val incompleteOffer = block != null && (parsedOffer != block.text || roleFields.offer != block.text)
        val roleAdjudicationRequired = incompleteOffer || storeArbitration.conflictReason != null ||
            offerArbitration.conflictReason != null || !storeSupported || !offerSupported ||
            labeledCodeCandidates(cropOcr).size > 1 || expirySignalCount(cropOcr) > 1 ||
            codeQuality.reviewReason != null ||
            CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(offerText, code)
        // A missing expiry stays UNKNOWN for the reviewer. Never assert visually grounded absence.
        val deferExpiry = reviewGrid && expiryResolution.signalState == CandidateExpirySignalState.NONE &&
            expiryResolution.reviewReason == null && parsedInfo.expiryDate == null && expirySignalCount(cropOcr) == 0 &&
            !CandidateCropFieldResolver.hasExpiryLine(cropOcr) &&
            CouponOcrRoleClassifier.Role.EXPIRY !in CouponOcrRoleClassifier.roles(cropOcr) &&
            RepeatedGridCouponRolePolicy.hasReviewStructure(cropOcr)
        val visualStateRequired = CandidateVisualStateRequirement.isRequired(
            exactCodeCropOwned = codeSupported,
            boundaryValidated = boundaryValidated,
            ownershipAmbiguous = ownershipAmbiguous
        ) || roleAdjudicationRequired || (!expirySupported && !deferExpiry)
        val choice = if (visualStateRequired) vision?.selection else null
        var visualVerification = if (visualStateRequired) {
            beforeVisualVerification() ?: visualStateVerifier.verify(
                crop = bitmap,
                ocr = CandidateCropOcrAuthority(
                    vision = choice,
                    rawText = cropOcr,
                    reviewOfferRows = block?.refs.orEmpty(),
                    exactCode = code.takeIf { codeSupported },
                    noCodeGrounded = noCodeGrounded,
                    expiryGrounded = expirySupported,
                    spanRefs = spanRefs,
                    candidateSpanPrefix = spanIdPrefix,
                    roleAdjudicationRequired = roleAdjudicationRequired,
                    deferCodeRole = code == null && primarySnapshot.codeCandidates.isNotEmpty(),
                    groundedStore = deterministicInfo.storeName.takeIf {
                        storeSupported && storeArbitration.conflictReason == null
                    },
                    merchantCaptionBounds = merchantCaptionBounds,
                    groundedOffer = offerText.takeIf {
                        offerSupported && offerArbitration.conflictReason == null
                    }
                ),
                onAdmitted = onVisualInferenceAdmitted
            )
        } else {
            null
        }
        var effectiveSpans = spans
        var effectiveCropOcr = cropOcr
        var effectiveSpanRefs = spanRefs
        var effectiveSpanPrefix = spanIdPrefix
        var effectiveExpiryResolution = expiryResolution
        var effectiveOcrEngineIdentity = boxedOcr.engineIdentity
        var effectiveOcrAttempt = codeConfirmationAttempt?.let {
            OcrAttempt(boxedOcr.attempt.engines + it.engines, boxedOcr.attempt.outcome)
        } ?: boxedOcr.attempt
        val firstVisualState = (visualVerification as? CandidateVisualVerification.Verified)?.state
        if (firstVisualState?.expiryState == Coupon.ExpiryState.PRESENT && !expirySupported &&
            expiryResolution.reviewReason == null && alternateOcrConsumed
        ) {
            visualVerification = CandidateVisualVerification.ReviewRequired(
                reason = "VISIBLE_EXPIRY_ALTERNATE_OCR_ALREADY_CONSUMED",
                state = firstVisualState
            )
        } else if (firstVisualState?.expiryState == Coupon.ExpiryState.PRESENT && !expirySupported &&
            expiryResolution.reviewReason == null
        ) {
            val alternate = try {
                ocrEngine.recognizeBoxed(bitmap)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            if (alternate == null || alternate.text.isBlank() || alternate.spans.isEmpty()) {
                visualVerification = CandidateVisualVerification.ReviewRequired(
                    reason = "VISIBLE_EXPIRY_ALTERNATE_OCR_UNUSABLE",
                    state = firstVisualState
                )
            } else {
                val alternatePrefix = spanIdPrefix
                val alternateRefs = CandidateOcrSpanRefFactory.create(
                    alternatePrefix,
                    "alternate",
                    alternate.spans
                )
                val alternateParsed = TextExtractor().extractCouponInfo(alternate.text, baseDate)
                val alternateExpiry = CandidateExpiryResolutionPolicy.resolve(
                    cropOcr = alternate.text,
                    parsedDate = alternateParsed.expiryDate,
                    captureTimestamp = baseDate,
                    timestampSource = timestampSource,
                    timestampConfidence = timestampConfidence,
                    isolatedReviewGrid = isolatedGrid
                )
                visualVerification = visualStateVerifier.verify(
                    crop = bitmap,
                    ocr = CandidateCropOcrAuthority(
                        vision = choice,
                        rawText = alternate.text,
                        exactCode = code?.takeIf { textSupported(alternate.text, it) },
                        noCodeGrounded = NO_CODE_REGEX.containsMatchIn(alternate.text),
                        expiryGrounded = alternateExpiry.date != null,
                        spanRefs = alternateRefs,
                        candidateSpanPrefix = alternatePrefix,
                        roleAdjudicationRequired = true,
                        deferCodeRole = code == null && primarySnapshot.codeCandidates.isNotEmpty()
                    ),
                    onAdmitted = onVisualInferenceAdmitted
                )
                effectiveSpans = alternate.spans
                effectiveCropOcr = alternate.text
                effectiveSpanRefs = alternateRefs
                effectiveSpanPrefix = alternatePrefix
                effectiveExpiryResolution = alternateExpiry
                effectiveOcrEngineIdentity = alternate.engineIdentity
                effectiveOcrAttempt = alternate.attempt
                val verifiedAlternate = visualVerification as? CandidateVisualVerification.Verified
                if (alternateExpiry.date == null && alternateExpiry.reviewReason == null &&
                    verifiedAlternate != null
                ) {
                    visualVerification = CandidateVisualVerification.ReviewRequired(
                        reason = "VISIBLE_EXPIRY_OCR_MISSING_AFTER_ALTERNATE_PASS",
                        state = verifiedAlternate.state
                    )
                } else if (alternateExpiry.date == null && alternateExpiry.reviewReason == null &&
                    visualVerification !is CandidateVisualVerification.ReviewRequired
                ) {
                    visualVerification = CandidateVisualVerification.ReviewRequired(
                        reason = "VISIBLE_EXPIRY_OCR_MISSING_AFTER_ALTERNATE_PASS",
                        state = firstVisualState
                    )
                }
            }
        }
        val roleProjection = (visualVerification as? CandidateVisualVerification.Verified)
            ?.state
            ?.roleSpanIds
            ?.let {
                CandidateOcrRoleProjector.project(
                    it,
                    effectiveSpanRefs,
                    effectiveSpanPrefix
                )
            }
            ?.let { decision -> decision as? CandidateRoleSelectionDecision.Accepted }
            ?.projection
        val roleExpiryResolution = roleProjection?.expiryText?.let { selectedExpiry ->
            val selectedParsed = TextExtractor().extractCouponInfo(selectedExpiry, baseDate)
            CandidateExpiryResolutionPolicy.resolve(
                cropOcr = selectedExpiry,
                parsedDate = selectedParsed.expiryDate,
                captureTimestamp = baseDate,
                timestampSource = timestampSource,
                timestampConfidence = timestampConfidence
            )
        }
        val finalExpiry = roleExpiryResolution ?: effectiveExpiryResolution
        val projectedCode = roleProjection?.code ?: code
        val finalCode = projectedCode.takeIf {
            primarySnapshot.codeCandidates.isEmpty() || codeQuality.codeSupported
        }
        val roleProjectionDisjoint = roleProjection?.takeIf {
            val roleOffer = it.offer ?: return@takeIf false
            (block == null || effectiveSpanRefs != spanRefs || roleOffer == block.text) &&
                roleOffer.isNotBlank() &&
                (roleOffer.equals(spatialDiscount, ignoreCase = true) || textSupported(effectiveCropOcr, roleOffer)) &&
                (finalCode == null ||
                    (textSupported(effectiveCropOcr, finalCode) &&
                        CandidateOfferCodeDisjointnessPolicy.resolvedBy(it, finalCode)))
        }
        val finalOffer = roleProjectionDisjoint?.offer ?: if (
            offerDecision.allSupportedProposalsContaminated
        ) "" else deterministicInfo.description
        val reviewHint = if (block?.truncated == true && effectiveSpanRefs == spanRefs && finalOffer == block.text) {
            ReviewReading("OFFER", block.reviewText, block.refs.map { it.id })
        } else if (block != null && reviewContext != null && effectiveSpanRefs == spanRefs &&
            finalOffer == block.text && !offerDecision.allSupportedProposalsContaminated
        ) {
            OfferCompletenessPolicy.repeatedDigitHint(block, spanRefs, bitmap.width, bitmap.height) { box, digit ->
                optionalRead { CropOcr(reviewContext).reviewOfferLine(bitmap, box, digit) }
            }
        } else null
        // Never carry a primary block into an alternate pass with unrelated references.
        val withholdOffer = reviewHint != null || (block != null && effectiveSpanRefs != spanRefs &&
            roleProjectionDisjoint == null)
        val info = deterministicInfo.copy(
            storeName = roleProjection?.store ?: deterministicInfo.storeName,
            description = if (withholdOffer) "" else finalOffer,
            redeemCode = finalCode,
            expiryDate = finalExpiry.date
        )
        val finalStoreSupported = info.storeName.isNotBlank() &&
            textSupported(effectiveCropOcr, info.storeName)
        val finalOfferText = if (withholdOffer) "" else info.description.ifBlank { info.cashbackDetail.orEmpty() }
        val finalOfferSupported = finalOfferText.isNotBlank() &&
            (finalOfferText.equals(spatialDiscount, ignoreCase = true) || textSupported(effectiveCropOcr, finalOfferText))
        val offerRoleInseparable =
            (offerDecision.allSupportedProposalsContaminated && roleProjectionDisjoint == null) ||
            (finalCode != null &&
                CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(finalOfferText, finalCode)) ||
            (roleProjection?.offer != null && roleProjectionDisjoint == null)
        if (offerRoleInseparable) {
            val state = (visualVerification as? CandidateVisualVerification.Verified)?.state
                ?: firstVisualState
            visualVerification = CandidateVisualVerification.ReviewRequired(
                reason = "OFFER_CODE_ROLE_INSEPARABLE",
                state = state
            )
        }
        val finalStoreProposals = roleProjection?.store?.let { selectedStore ->
            listOf(
                CandidateFieldProposal(
                    fieldType = "STORE",
                    value = selectedStore,
                    source = CandidateFieldProposalSource.VLM_SPAN_ROLE,
                    supported = finalStoreSupported,
                    status = if (finalStoreSupported) "ACCEPTED" else "REJECTED",
                    reason = if (finalStoreSupported) null else "NOT_SUPPORTED_BY_CROP"
                )
            )
        } ?: storeArbitration.proposals
        val finalOfferProposals = if (withholdOffer) {
            offerArbitration.proposals.map { it.copy(supported = false, status = "REJECTED", reason = "CONFIRM_CROP_READING") }
        } else roleProjectionDisjoint?.offer?.let { selectedOffer ->
            listOf(
                CandidateFieldProposal(
                    fieldType = "OFFER",
                    value = selectedOffer,
                    source = CandidateFieldProposalSource.VLM_SPAN_ROLE,
                    supported = finalOfferSupported,
                    status = if (finalOfferSupported) "ACCEPTED" else "REJECTED",
                    reason = if (finalOfferSupported) null else "NOT_SUPPORTED_BY_CROP"
                )
            )
        } ?: offerArbitration.proposals
        val noiseProposals = primarySnapshot.excludedNoise.map {
            CandidateFieldProposal(
                fieldType = "OCR_NOISE",
                value = it.text,
                source = CandidateFieldProposalSource.OCR_PRIMARY,
                supported = false,
                status = "REJECTED",
                reason = "ISOLATED_BORDER_GLYPH"
            )
        }
        val clockHint = if (reviewContext != null && !reviewGrid && boundaryValidated && !ownershipAmbiguous &&
            finalExpiry.date != null && CandidateRepeatedSectionCounter.count(effectiveSpans, bitmap.width, bitmap.height) <= 1
        ) {
            actionExpiryHint(effectiveSpans, effectiveSpanRefs, listOf(info.storeName, finalOfferText), finalCode, finalExpiry.date)
        } else null
        return CandidateCropReadyAnalysis(
            spans = effectiveSpans,
            cropOcr = effectiveCropOcr,
            boundaryDecision = cleanBoundary,
            info = info,
            noCodeGrounded = noCodeGrounded,
            code = finalCode,
            codeSupported = finalCode != null && textSupported(effectiveCropOcr, finalCode) &&
                (primarySnapshot.codeCandidates.isEmpty() || codeQuality.codeSupported),
            storeSupported = finalStoreSupported,
            offerText = finalOfferText,
            offerSupported = finalOfferSupported,
            reviewDayBadge = isolatedGrid && roleExpiryResolution == null && finalExpiry.date != null &&
                finalExpiry.relative && CandidateExpiryResolutionPolicy.dayBadge(effectiveCropOcr) != null,
            relativeExpiry = finalExpiry.relative,
            expirySupported = finalExpiry.date != null,
            expiryReviewReason = finalExpiry.reviewReason,
            visualStateRequired = visualStateRequired,
            visualVerification = visualVerification,
            fieldProposals = finalStoreProposals + finalOfferProposals +
                codeQuality.proposals + noiseProposals,
            fieldConflictReasons = listOfNotNull(
                storeArbitration.conflictReason.takeIf { roleProjection?.store == null },
                offerArbitration.conflictReason.takeIf { roleProjection?.offer == null },
                codeQuality.reviewReason
            ),
            ocrSpanIdPrefix = effectiveSpanPrefix,
            acceptedSpanIdsByField = roleProjection?.spanIdsByField.orEmpty().let { selected ->
                if (block != null && effectiveSpanRefs == spanRefs && finalOffer == block.text) {
                    selected + ("OFFER" to block.refs.map { it.id })
                } else if (finalOffer == spatialDiscount && effectiveSpanRefs == spanRefs && discountRows.isNotEmpty()) {
                    selected + ("OFFER" to discountRows.map { it.id })
                } else selected
            }.let { selected ->
                if (caption != null && effectiveSpanRefs == spanRefs && info.storeName == caption.text) {
                    selected + ("STORE" to caption.spanIndexes.map { spanRefs[it].id })
                } else selected
            },
            ocrSpanIds = effectiveSpanRefs.map(CandidateOcrSpanRef::id),
            spanRefs = effectiveSpanRefs,
            ocrEngineIdentity = effectiveOcrEngineIdentity,
            ocrAttempt = effectiveOcrAttempt,
            customVision = choice?.custom == true,
            reviewReadings = listOfNotNull(clockHint) + if (reviewContext != null && boundaryValidated && !ownershipAmbiguous &&
                effectiveSpanRefs == spanRefs && boxedOcr.attempt.engines.any { it.engineIdentity == "MLKIT" }
            ) {
                val currencyConflict = finalOfferProposals.any {
                    it.status == "REJECTED" && it.source == CandidateFieldProposalSource.PARSER &&
                        it.value?.any { c -> c.category == CharCategory.CURRENCY_SYMBOL } == true
                }
                val reviewOffer = if (!offerRoleInseparable && offerArbitration.conflictReason == null) {
                    finalOfferProposals.singleOrNull {
                        it.source == CandidateFieldProposalSource.ROLE_RESOLVER && it.supported
                    }?.value ?: finalOfferText.takeIf { finalOfferSupported }
                } else null
                listOfNotNull(reviewHint) + focusedReview(
                    bitmap, CropOcr(reviewContext), spans, spanRefs, reviewOffer, currencyConflict, finalCode
                )
            } else emptyList()
        )
        } catch (error: CancellationException) {
            throw CandidateCropCancellationException(boxedOcr.attempt, error)
        } catch (error: Throwable) {
            throw CandidateCropAttemptException(boxedOcr.attempt, error)
        }
    }

    // A date after an action cannot be accepted as owned. Keep the exact line for explicit review only.
    internal fun actionExpiryHint(
        spans: List<OcrTextSpan>, refs: List<CandidateOcrSpanRef>, anchors: List<String>, code: String?, date: Date
    ): ReviewReading? {
        if (spans.size != refs.size || CandidateFieldOwnershipPolicy.evaluate(spans, anchors, code, true).reason !=
            "EXPIRY_CROSSES_ACTION_BOUNDARY") return null
        val lines = BoundedOcrTextReconstructor.lines(spans)
        if (CandidateExpiryResolutionPolicy.printedInstant(lines.joinToString("\n") { it.text }) != date) return null
        val line = lines.singleOrNull { CandidateExpiryResolutionPolicy.ABSOLUTE_DATE.containsMatchIn(it.text) } ?: return null
        return ReviewReading("EXPIRY", date.time.toString(), line.spanIndexes.map { refs[it].id })
    }

    // Reread only isolated price words and the exact code token. Never replace primary OCR evidence.
    private suspend fun focusedReview(
        bitmap: Bitmap, ocr: CropOcr, spans: List<OcrTextSpan>, refs: List<CandidateOcrSpanRef>,
        offer: String?, currencyConflict: Boolean, code: String?
    ): List<ReviewReading> = buildList {
        if (offer != null) {
            CandidateReviewAmountResolver.resolve(refs, offer, currencyConflict) { bounds, number ->
                optionalRead { ocr.reviewAmount(bitmap, bounds, number) }
            }?.let(::add)
        }
        if (code == null || !CandidateFieldReviewPolicy.hasLookalikes(code)) return@buildList
        val token = refs.singleOrNull { it.text == code } ?: return@buildList
        val word = spans[refs.indexOf(token)]
        val rect = word.boundingBox
        if (maxOf(bitmap.width, bitmap.height) >= 1900 || !Rect(0, 0, bitmap.width, bitmap.height).contains(rect)) return@buildList
        val focused = optionalRead {
            ocr.mlkit(bitmap).lines.flatMap { it.tokens }.singleOrNull {
                it.bounds.contains(rect.centerX(), rect.centerY()) && rect.contains(it.bounds.centerX(), it.bounds.centerY()) &&
                    spans.none { other -> other !== word && Rect.intersects(it.bounds, other.boundingBox) }
            }?.text
        }
        val isolated = spans.none { it !== word && Rect.intersects(it.boundingBox, rect) }
        val readings = if (isolated) optionalRead { ocr.reviewCode(bitmap, rect, code) }.orEmpty() else emptyList()
        (readings + listOfNotNull(focused)).distinct().filter {
            CandidateFieldReviewPolicy.lookalikeAlternative(code, it)
        }.forEach { add(ReviewReading("CODE", it, listOf(token.id), focusedCode = true)) }
    }

    private suspend fun <T> optionalRead(read: suspend () -> T?): T? = try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun buildRawCropEvidence(
        sessionId: String,
        candidateId: String,
        cropOcr: String,
        spans: List<OcrTextSpan>,
        cropWidth: Int,
        cropHeight: Int,
        now: Long,
        diagnosticReason: String
    ): CouponCandidateFieldEvidence = buildEvidence(
        sessionId = sessionId,
        candidateId = candidateId,
        cropOcr = cropOcr,
        store = null,
        offer = null,
        code = null,
        codeState = Coupon.CodeState.UNKNOWN,
        expiry = null,
        timestampSource = "",
        timestampConfidence = 0.0,
        spans = spans,
        cropWidth = cropWidth,
        cropHeight = cropHeight,
        now = now
    ).single { it.fieldType == "RAW_CROP_OCR" }.copy(
        extractionStrategy = "candidate_crop_boundary_validation",
        status = "OBSERVED",
        reason = diagnosticReason
    )

    fun buildEvidence(
        sessionId: String,
        candidateId: String,
        cropOcr: String,
        store: String?,
        offer: String?,
        code: String?,
        codeState: String,
        expiry: String?,
        timestampSource: String,
        timestampConfidence: Double,
        spans: List<OcrTextSpan>,
        cropWidth: Int,
        cropHeight: Int,
        now: Long,
        fieldProposals: List<CandidateFieldProposal> = emptyList(),
        ocrSpanIdPrefix: String = "$sessionId-$candidateId-crop",
        acceptedSpanIdsByField: Map<String, List<String>> = emptyMap(),
        ocrSpanIds: List<String> = spans.indices.map { "$ocrSpanIdPrefix-$it" },
        expiryReviewReason: String? = null,
        reviewReadings: List<ReviewReading> = emptyList()
    ): List<CouponCandidateFieldEvidence> {
        require(ocrSpanIds.size == spans.size && ocrSpanIds.toSet().size == ocrSpanIds.size) {
            "Crop OCR evidence IDs must match the exact bounded snapshot"
        }
        require(acceptedSpanIdsByField.values.flatten().all { it in ocrSpanIds }) {
            "Accepted role IDs must reference the exact persisted crop OCR snapshot"
        }
        fun evidence(
            field: String,
            value: String?,
            absence: String? = null,
            accepted: Boolean,
            readingIds: List<String>? = null
        ): CouponCandidateFieldEvidence {
            val selectedIds = readingIds ?: acceptedSpanIdsByField[field].takeIf {
                accepted || field == "EXPIRY" && expiryReviewReason != null
            }
            val matchingIndexes = when {
                selectedIds != null -> selectedIds.mapNotNull(ocrSpanIds::indexOf)
                    .filter { it >= 0 }
                    .distinct()
                field == "RAW_CROP_OCR" -> spans.indices.toList()
                field == "EXPIRY" -> BoundedOcrTextReconstructor.lines(spans)
                    .filter { line ->
                        CandidateExpiryResolutionPolicy.ABSOLUTE_DATE.containsMatchIn(line.text) ||
                            CandidateExpiryResolutionPolicy.RELATIVE_DAYS.containsMatchIn(line.text) ||
                            CandidateExpiryResolutionPolicy.RELATIVE_HOURS.containsMatchIn(line.text) ||
                            CandidateExpiryResolutionPolicy.SHORT_DATE.containsMatchIn(line.text) ||
                            CandidateExpiryResolutionPolicy.DAY_BADGE.matches(line.text.trim())
                    }
                    .flatMap { it.spanIndexes }
                    .distinct()
                else -> spans.indices.filter { index ->
                    val span = spans[index]
                    when {
                        field == "CODE" && absence == Coupon.CodeState.NO_CODE_NEEDED ->
                            NO_CODE_REGEX.containsMatchIn(span.text)
                        value != null ->
                            value.contains(span.text, ignoreCase = true) ||
                                span.text.contains(value, ignoreCase = true)
                        else -> false
                    }
                }
            }
            val matching = matchingIndexes.map(spans::get)
            val spanIds = selectedIds ?: matchingIndexes.map(ocrSpanIds::get)
            val bounds = matching.takeIf { it.isNotEmpty() }?.let {
                val left = it.minOf { span -> span.boundingBox.left }.toDouble() / cropWidth
                val top = it.minOf { span -> span.boundingBox.top }.toDouble() / cropHeight
                val right = it.maxOf { span -> span.boundingBox.right }.toDouble() / cropWidth
                val bottom = it.maxOf { span -> span.boundingBox.bottom }.toDouble() / cropHeight
                """{"left":$left,"top":$top,"right":$right,"bottom":$bottom}"""
            }
            return CouponCandidateFieldEvidence(
                evidenceId = UUID.randomUUID().toString(),
                sessionId = sessionId,
                candidateId = candidateId,
                fieldType = field,
                proposedValue = value,
                absenceState = absence,
                source = "OCR",
                ocrSpanIdsJson = spanIds.joinToString(
                    prefix = "[",
                    postfix = "]"
                ) { "\"$it\"" },
                cropRelativeBoundsJson = bounds,
                confidence = if (accepted) 0.9 else 0.0,
                extractionStrategy = "candidate_crop_deterministic",
                status = if (accepted) "ACCEPTED" else "REJECTED",
                reason = if (accepted) null else "NOT_SUPPORTED_BY_CROP",
                timestampSource = if (field == "EXPIRY") timestampSource else null,
                timestampConfidence = if (field == "EXPIRY") timestampConfidence else null,
                createdAt = now,
                updatedAt = now
            )
        }
        val fieldProposalEvidence = fieldProposals.map { proposal ->
            val unresolvedExpiry = proposal.fieldType == "EXPIRY" && expiryReviewReason != null
            evidence(
                field = proposal.fieldType,
                value = proposal.value,
                accepted = proposal.status == "ACCEPTED" && !unresolvedExpiry
            ).let { row ->
                if (proposal.source == CandidateFieldProposalSource.OCR_ALTERNATE) {
                    row.copy(ocrSpanIdsJson = "[]", cropRelativeBoundsJson = null)
                } else row
            }.copy(
                confidence = if (proposal.supported && !unresolvedExpiry) 0.9 else 0.0,
                extractionStrategy = proposal.source.name,
                status = if (unresolvedExpiry) "REJECTED" else proposal.status,
                reason = if (unresolvedExpiry) expiryReviewReason else proposal.reason
            )
        }
        val requiredFieldEvidence = if (fieldProposals.isEmpty()) {
            listOf(
                evidence("STORE", store, accepted = store != null),
                evidence("OFFER", offer, accepted = offer != null)
            )
        } else {
            fieldProposalEvidence
        }
        return requiredFieldEvidence + listOf(
            evidence(
                "CODE",
                code,
                absence = codeState.takeIf { it == Coupon.CodeState.NO_CODE_NEEDED },
                accepted = code != null || codeState == Coupon.CodeState.NO_CODE_NEEDED
            ),
            evidence("RAW_CROP_OCR", cropOcr, accepted = true)
        ) + listOfNotNull(
            when {
                expiry != null -> evidence("EXPIRY", expiry, accepted = true)
                expiryReviewReason != null &&
                    requiredFieldEvidence.none { it.fieldType == "EXPIRY" } ->
                    evidence("EXPIRY", null, accepted = false).copy(reason = expiryReviewReason)
                else -> null
            }
        ) + reviewReadings.map { reading ->
            require(reading.spanIds.isNotEmpty() && reading.spanIds.all { it in ocrSpanIds })
            val printed = reading.field == "EXPIRY_WORDING"
            evidence(reading.field, reading.text, accepted = false, readingIds = reading.spanIds).copy(
                extractionStrategy = when {
                    printed -> "HYBRID_EXPIRY_WORDING"
                    reading.visualAmount -> "VISUAL_AMOUNT_REREAD"
                    reading.codeSource != null -> reading.codeSource.name
                    reading.focusedCode -> "FOCUSED_CODE_OCR"
                    reading.reader == null -> "CROP_OCR_READING"
                    reading.reader != com.example.coupontracker.extraction.candidate.FieldReader.GEMMA_VISION -> "MODEL_OCR_POINTER"
                    else -> "GEMMA_OCR_POINTER"
                },
                status = if (printed) "OBSERVED" else "REJECTED",
                reason = if (printed) null else "CONFIRM_CROP_READING"
            )
        }
    }

    fun labeledCodeCandidates(text: String): Set<String> = codeReadings(text)

    private suspend fun recoverMerchantLabel(bitmap: Bitmap, spans: List<OcrTextSpan>): List<OcrTextSpan> {
        val line = BoundedOcrTextReconstructor.lines(spans).singleOrNull {
            it.text.contains('|') && !it.text.contains(Regex("""\.[a-zA-Z]{2,}\s*\|""")) &&
                it.text.substringAfter('|').trim().matches(Regex("""[\p{L}][\p{L} -]{2,40}"""))
        } ?: return spans
        val top = (line.bounds.top - line.bounds.height() / 4).coerceAtLeast(0)
        val bottom = (line.bounds.bottom + line.bounds.height() / 4).coerceAtMost(bitmap.height)
        val right = (line.bounds.right + line.bounds.height() / 4).coerceAtMost(bitmap.width)
        if (right !in 1..1200 || bottom - top !in 1..120) return spans
        val region = Bitmap.createBitmap(bitmap, 0, top, right, bottom - top)
        val scaled = Bitmap.createScaledBitmap(region, region.width * 2, region.height * 2, true)
        val read = try {
            ocrEngine.recognizeBoxed(scaled).text.lineSequence().map(String::trim)
                .singleOrNull { CandidateCropFieldResolver.resolve(it).store != null && '|' in it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            if (scaled !== region) scaled.recycle()
            if (region !== bitmap) region.recycle()
        } ?: return spans
        val retained = spans.filterIndexed { index, _ -> index !in line.spanIndexes }
        return retained + OcrTextSpan(
            read, android.graphics.Rect(0, line.bounds.top, line.bounds.right, line.bounds.bottom),
            line.spanIndexes.minOf { spans[it].confidence }
        )
    }

    private suspend fun recoverDiscountCurrency(bitmap: Bitmap, spans: List<OcrTextSpan>): List<OcrTextSpan> {
        if (spans.none { it.text.trim().matches(GARBLED_CURRENCY) }) return spans
        val refs = CandidateOcrSpanRefFactory.create("candidate-crop", "primary", spans)
        val pair = CandidateCropFieldResolver.discountRows(refs)
        val amount = pair.firstOrNull()?.takeIf { it.text.trim().matches(GARBLED_CURRENCY) }
            ?: refs.singleOrNull { ref ->
                ref.text.trim().matches(GARBLED_CURRENCY) && refs.any { right ->
                    right.text.equals("back", true) && right.left >= ref.right &&
                        kotlin.math.abs(right.top - ref.top) <= (ref.bottom - ref.top) / 2
                }
            } ?: return spans
        val off = pair.getOrNull(1)
        val digits = GARBLED_CURRENCY.matchEntire(amount.text.trim())?.groupValues?.get(1) ?: return spans
        val margin = (amount.bottom - amount.top) / 5
        val left = (amount.left - margin).coerceAtLeast(0)
        val top = (amount.top - margin).coerceAtLeast(0)
        val width = (amount.right + margin).coerceAtMost(bitmap.width) - left
        val height = (amount.bottom + margin).coerceAtMost(bitmap.height) - top
        if (width !in 1..600 || height !in 1..300) return spans
        val angle = if (off == null) 0f else Math.toDegrees(atan2(
            (off.top + off.bottom - amount.top - amount.bottom).toDouble(),
            (off.left + off.right - amount.left - amount.right).toDouble()
        )).toFloat().coerceIn(-15f, 15f)
        val image = Bitmap.createBitmap(bitmap, left, top, width, height, Matrix().apply {
            setRotate(-angle)
        }, true)
        val read = try {
            Regex("""(?<![\p{L}\d])([₹\x24€£])\s*${Regex.escape(digits)}(?![\d.,])""")
                .findAll(ocrEngine.recognizeBoxed(image).text)
                .singleOrNull()?.value?.replace(WHITESPACE_REGEX, "")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return spans
        } finally {
            if (image !== bitmap) image.recycle()
        }
        if (read == null) return spans
        val index = refs.indexOf(amount)
        return spans.mapIndexed { i, span -> if (i == index) span.copy(text = read) else span }
    }

    fun expirySignalCount(text: String): Int = CandidateExpiryResolutionPolicy.signals(text).count

    private fun textSupported(raw: String, proposed: String): Boolean {
        val normalizedRaw = raw.lowercase().replace(WHITESPACE_REGEX, " ")
        val normalizedProposed = proposed.lowercase().replace(WHITESPACE_REGEX, " ").trim()
        if (normalizedProposed.length < 3) return false
        if (normalizedRaw.contains(normalizedProposed)) return true
        val significantTokens = normalizedProposed.split(" ")
            .filter { it.length >= 4 }
            .distinct()
        return significantTokens.isNotEmpty() &&
            significantTokens.count { normalizedRaw.contains(it) }.toDouble() /
                significantTokens.size >= 0.7
    }

    internal companion object {
        fun codeReadings(text: String): Set<String> =
            CODE_LABEL_REGEX.findAll(text)
                .mapNotNull { RedeemCodeSanitizer.comparisonKey(it.groupValues[1]) }
                .map { it.replace(NON_ALPHANUMERIC_REGEX, "") }
                .filter { it.length >= 4 }
                .toSet()


        val NO_CODE_REGEX = Regex(
            """(?i)\b(?:no\s+(?:coupon\s+)?code\s+(?:needed|required)|without\s+(?:a\s+)?code)\b"""
        )
        val CODE_LABEL_REGEX = Regex(
            """(?i)\b(?:code|coupon\s+code|promo\s+code)\s*[:#-]?\s*([A-Z0-9][A-Z0-9_-]{2,31})"""
        )
        val NON_ALPHANUMERIC_REGEX = Regex("[^A-Z0-9]")
        val WHITESPACE_REGEX = Regex("\\s+")
        val GARBLED_CURRENCY = Regex("""[*Z](\d[\d,]*(?:\.\d+)?)""")
    }
}

sealed interface CandidateCropAnalysis {
    val spans: List<OcrTextSpan>
    val cropOcr: String
    val boundaryDecision: CandidateCropBoundaryDecision
    val spanRefs: List<CandidateOcrSpanRef>
    val ocrEngineIdentity: String
    val ocrAttempt: OcrAttempt
}

data class CandidateCropReviewAnalysis(
    override val spans: List<OcrTextSpan>,
    override val cropOcr: String,
    override val boundaryDecision: CandidateCropBoundaryDecision.ReviewRequired,
    override val spanRefs: List<CandidateOcrSpanRef> = emptyList(),
    override val ocrEngineIdentity: String = "UNKNOWN",
    override val ocrAttempt: OcrAttempt = OcrAttempt.success(ocrEngineIdentity, spans.isNotEmpty())
) : CandidateCropAnalysis

data class CandidateCropReadyAnalysis(
    override val spans: List<OcrTextSpan>,
    override val cropOcr: String,
    override val boundaryDecision: CandidateCropBoundaryDecision.Clean,
    val info: CouponInfo,
    val noCodeGrounded: Boolean,
    val code: String?,
    val codeSupported: Boolean,
    val storeSupported: Boolean,
    val offerText: String,
    val offerSupported: Boolean,
    val relativeExpiry: Boolean,
    val expirySupported: Boolean,
    val expiryReviewReason: String? = null,
    val visualStateRequired: Boolean,
    val visualVerification: CandidateVisualVerification?,
    val fieldProposals: List<CandidateFieldProposal> = emptyList(),
    val fieldConflictReasons: List<String> = emptyList(),
    val ocrSpanIdPrefix: String = "candidate-crop",
    val acceptedSpanIdsByField: Map<String, List<String>> = emptyMap(),
    val ocrSpanIds: List<String> = spans.indices.map { "$ocrSpanIdPrefix-$it" },
    override val spanRefs: List<CandidateOcrSpanRef> = emptyList(),
    override val ocrEngineIdentity: String = "UNKNOWN",
    override val ocrAttempt: OcrAttempt = OcrAttempt.success(ocrEngineIdentity, spans.isNotEmpty()),
    val reviewReadings: List<ReviewReading> = emptyList(),
    val completeMeasuredFields: Boolean = false,
    val customVision: Boolean = false,
    val reviewProjection: ReviewAnchorProjection? = null,
    val reviewDayBadge: Boolean = false
) : CandidateCropAnalysis

/** Ephemeral inputs for an isolated Gallery review. Never an ownership verdict. */
class ReviewAnchorProjection internal constructor(
    val width: Int,
    val height: Int,
    val raw: List<CandidateOcrSpanRef>,
    val fields: Map<String, List<String>>,
    val partition: List<String>,
    val caption: String?,
    val anchors: List<String>,
    val code: String?,
    val expiryMillis: Long?
)

// Reconstruct the same partition on the current raw evidence. A caption may locate an
// expiry without becoming an accepted store. Retain every original span for persistence.
internal fun CandidateCropReadyAnalysis.recheckOwnership(
    prefix: String, width: Int, height: Int, initialGalleryReview: Boolean
): CandidateFieldOwnershipDecision {
    val values = listOf(info.storeName, offerText).filter { it.isNotBlank() }
    val supportedCode = code.takeIf { codeSupported }
    val projection = reviewProjection ?: return CandidateFieldOwnershipPolicy.evaluate(
        spans, values, supportedCode, expirySupported,
        reviewDayBadge = reviewDayBadge && expirySupported && relativeExpiry &&
            CandidateExpiryResolutionPolicy.dayBadge(cropOcr) ==
            CandidateExpiryResolutionPolicy.dayBadge(BoundedOcrTextReconstructor.reconstruct(spans))
    )
    fun reject() = CandidateFieldOwnershipDecision(false, false, false, "STALE_REVIEW_ANCHORS")
    if (!initialGalleryReview || prefix != ocrSpanIdPrefix || width != projection.width || height != projection.height ||
        spanRefs != projection.raw || spanRefs != CandidateOcrSpanRefFactory.create(prefix, "primary", spans) ||
        ocrSpanIds != spanRefs.map { it.id } || acceptedSpanIdsByField != projection.fields ||
        supportedCode != projection.code || info.expiryDate?.time != projection.expiryMillis ||
        CandidateRepeatedSectionCounter.count(spans, width, height) > 1) return reject()
    val partition = CandidateCropBoundaryValidator.reviewAnchors(spans, width, height)
    if (spanRefs.indices.filter { spans[it] in partition }.map { spanRefs[it].id } != projection.partition ||
        CandidateCropBoundaryValidator.validate(partition, width, height) != boundaryDecision) return reject()
    val anchors = if (projection.caption == null) values else {
        val identity = ReviewIdentityEvidence.find(spans) ?: return reject()
        if (values.isNotEmpty() || spanRefs[identity.caption].id != projection.caption ||
            reviewReadings.none { it.field == "STORE" && it.text == identity.merchant &&
                it.spanIds == listOf(projection.caption) }) return reject()
        listOf(spans[identity.caption].text)
    }
    if (anchors != projection.anchors) return reject()
    return CandidateFieldOwnershipPolicy.evaluate(partition, anchors, supportedCode, expirySupported)
}
