package com.example.coupontracker.worker

import android.graphics.Bitmap
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.candidate.CandidateCropFieldResolver
import com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority
import com.example.coupontracker.extraction.candidate.CandidateCropVisualStateVerifier
import com.example.coupontracker.extraction.candidate.CandidateCropBoundaryDecision
import com.example.coupontracker.extraction.candidate.CandidateCropBoundaryValidator
import com.example.coupontracker.extraction.candidate.CandidateFieldProposal
import com.example.coupontracker.extraction.candidate.CandidateFieldProposalArbitrator
import com.example.coupontracker.extraction.candidate.CandidateFieldProposalSource
import com.example.coupontracker.extraction.candidate.CandidateVisualStateRequirement
import com.example.coupontracker.extraction.candidate.CandidateVisualVerification
import com.example.coupontracker.extraction.rules.CouponInfo
import com.example.coupontracker.extraction.rules.TextExtractor
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.ocr.OcrAttempt
import com.example.coupontracker.util.RedeemCodeSanitizer
import java.util.Date
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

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
    private val visualStateVerifier: CandidateCropVisualStateVerifier
) {
    suspend fun analyze(
        bitmap: Bitmap,
        baseDate: Date?,
        boundaryValidated: Boolean,
        ownershipAmbiguous: Boolean
    ): CandidateCropAnalysis {
        val boxedOcr = ocrEngine.recognizeBoxed(bitmap)
        val spans = boxedOcr.spans
        val cropOcr = boxedOcr.text
        try {
        require(cropOcr.isNotBlank()) { "Candidate crop OCR is empty" }
        require(spans.isNotEmpty()) { "Candidate crop OCR bounds are unavailable" }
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
                ocrEngineIdentity = boxedOcr.engineIdentity,
                ocrAttempt = boxedOcr.attempt
            )
        }
        val cleanBoundary = boundaryDecision as CandidateCropBoundaryDecision.Clean
        val parsedInfo = TextExtractor().extractCouponInfo(cropOcr, baseDate)
        val roleFields = CandidateCropFieldResolver.resolve(cropOcr)
        val parsedOffer = parsedInfo.description.ifBlank { parsedInfo.cashbackDetail.orEmpty() }
        val storeArbitration = CandidateFieldProposalArbitrator.arbitrate(
            listOf(
                CandidateFieldProposal(
                    fieldType = "STORE",
                    value = parsedInfo.storeName,
                    source = CandidateFieldProposalSource.PARSER,
                    supported = parsedInfo.storeName.isNotBlank() &&
                        parsedInfo.storeName != Coupon.Defaults.UNKNOWN_STORE &&
                        textSupported(cropOcr, parsedInfo.storeName)
                ),
                CandidateFieldProposal(
                    fieldType = "STORE",
                    value = roleFields.store,
                    source = CandidateFieldProposalSource.ROLE_RESOLVER,
                    supported = roleFields.store?.let { textSupported(cropOcr, it) } == true
                )
            )
        )
        val offerArbitration = CandidateFieldProposalArbitrator.arbitrate(
            listOf(
                CandidateFieldProposal(
                    fieldType = "OFFER",
                    value = parsedOffer,
                    source = CandidateFieldProposalSource.PARSER,
                    supported = parsedOffer.isNotBlank() && textSupported(cropOcr, parsedOffer)
                ),
                CandidateFieldProposal(
                    fieldType = "OFFER",
                    value = roleFields.offer,
                    source = CandidateFieldProposalSource.ROLE_RESOLVER,
                    supported = roleFields.offer?.let { textSupported(cropOcr, it) } == true
                )
            )
        )
        val info = parsedInfo.copy(
            storeName = storeArbitration.value.orEmpty(),
            description = offerArbitration.value.orEmpty()
        )
        val noCodeGrounded = NO_CODE_REGEX.containsMatchIn(cropOcr)
        val code = info.redeemCode
            ?.trim()
            ?.takeIf { it.isNotBlank() && !noCodeGrounded }
        val codeSupported = code != null &&
            cropOcr.contains(code, ignoreCase = true) &&
            labeledCodeCandidates(cropOcr).size <= 1
        val storeSupported = info.storeName.isNotBlank() &&
            info.storeName != Coupon.Defaults.UNKNOWN_STORE &&
            cropOcr.contains(info.storeName, ignoreCase = true)
        val offerText = info.description.ifBlank { info.cashbackDetail.orEmpty() }
        val offerSupported = offerText.isNotBlank() && textSupported(cropOcr, offerText)
        val relativeExpiry = RELATIVE_EXPIRY_REGEX.containsMatchIn(cropOcr)
        val expirySupported = info.expiryDate != null &&
            (ABSOLUTE_EXPIRY_REGEX.containsMatchIn(cropOcr) || relativeExpiry)
        val visualStateRequired = CandidateVisualStateRequirement.isRequired(
            exactCodeCropOwned = codeSupported,
            expiryCropOwned = expirySupported,
            boundaryValidated = boundaryValidated,
            ownershipAmbiguous = ownershipAmbiguous
        )
        val visualVerification = if (visualStateRequired) {
            visualStateVerifier.verify(
                crop = bitmap,
                ocr = CandidateCropOcrAuthority(
                    rawText = cropOcr,
                    exactCode = code.takeIf { codeSupported },
                    noCodeGrounded = noCodeGrounded,
                    expiryGrounded = expirySupported
                )
            )
        } else {
            null
        }
        return CandidateCropReadyAnalysis(
            spans = spans,
            cropOcr = cropOcr,
            boundaryDecision = cleanBoundary,
            info = info,
            noCodeGrounded = noCodeGrounded,
            code = code,
            codeSupported = codeSupported,
            storeSupported = storeSupported,
            offerText = offerText,
            offerSupported = offerSupported,
            relativeExpiry = relativeExpiry,
            expirySupported = expirySupported,
            visualStateRequired = visualStateRequired,
            visualVerification = visualVerification,
            fieldProposals = storeArbitration.proposals + offerArbitration.proposals,
            fieldConflictReasons = listOfNotNull(
                storeArbitration.conflictReason,
                offerArbitration.conflictReason
            ),
            ocrEngineIdentity = boxedOcr.engineIdentity,
            ocrAttempt = boxedOcr.attempt
        )
        } catch (error: CancellationException) {
            throw CandidateCropCancellationException(boxedOcr.attempt, error)
        } catch (error: Throwable) {
            throw CandidateCropAttemptException(boxedOcr.attempt, error)
        }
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
        fieldProposals: List<CandidateFieldProposal> = emptyList()
    ): List<CouponCandidateFieldEvidence> {
        fun evidence(
            field: String,
            value: String?,
            absence: String? = null,
            accepted: Boolean
        ): CouponCandidateFieldEvidence {
            val matchingIndexes = when {
                field == "RAW_CROP_OCR" -> spans.indices.toList()
                field == "EXPIRY" -> BoundedOcrTextReconstructor.lines(spans)
                    .filter { line ->
                        ABSOLUTE_EXPIRY_REGEX.containsMatchIn(line.text) ||
                            RELATIVE_EXPIRY_REGEX.containsMatchIn(line.text)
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
            val spanIds = matchingIndexes.map { index ->
                "$sessionId-$candidateId-crop-$index"
            }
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
            evidence(
                field = proposal.fieldType,
                value = proposal.value,
                accepted = proposal.status == "ACCEPTED"
            ).copy(
                confidence = if (proposal.supported) 0.9 else 0.0,
                extractionStrategy = proposal.source.name,
                status = proposal.status,
                reason = proposal.reason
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
            evidence("EXPIRY", expiry, accepted = expiry != null),
            evidence("RAW_CROP_OCR", cropOcr, accepted = true)
        )
    }

    fun labeledCodeCandidates(text: String): Set<String> =
        CODE_LABEL_REGEX.findAll(text)
            .mapNotNull { RedeemCodeSanitizer.comparisonKey(it.groupValues[1]) }
            .map { it.replace(NON_ALPHANUMERIC_REGEX, "") }
            .filter { it.length >= 4 }
            .toSet()

    fun expirySignalCount(text: String): Int =
        ABSOLUTE_EXPIRY_REGEX.findAll(text).count() +
            RELATIVE_EXPIRY_REGEX.findAll(text).count()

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

    private companion object {
        val NO_CODE_REGEX = Regex(
            """(?i)\b(?:no\s+(?:coupon\s+)?code\s+(?:needed|required)|without\s+(?:a\s+)?code)\b"""
        )
        val CODE_LABEL_REGEX = Regex(
            """(?i)\b(?:code|coupon\s+code|promo\s+code)\s*[:#-]?\s*([A-Z0-9][A-Z0-9_-]{2,31})"""
        )
        val RELATIVE_EXPIRY_REGEX = Regex(
            """(?i)\b(?:expires?|valid)\s+(?:in|for)\s+\d+\s+(?:day|days|hour|hours)\b"""
        )
        val ABSOLUTE_EXPIRY_REGEX = Regex(
            """(?i)\b(?:\d{1,2}[-/.]\d{1,2}[-/.]\d{2,4}|\d{1,2}\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*,?\s+\d{2,4})\b"""
        )
        val NON_ALPHANUMERIC_REGEX = Regex("[^A-Z0-9]")
        val WHITESPACE_REGEX = Regex("\\s+")
    }
}

sealed interface CandidateCropAnalysis {
    val spans: List<OcrTextSpan>
    val cropOcr: String
    val boundaryDecision: CandidateCropBoundaryDecision
    val ocrEngineIdentity: String
    val ocrAttempt: OcrAttempt
}

data class CandidateCropReviewAnalysis(
    override val spans: List<OcrTextSpan>,
    override val cropOcr: String,
    override val boundaryDecision: CandidateCropBoundaryDecision.ReviewRequired,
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
    val visualStateRequired: Boolean,
    val visualVerification: CandidateVisualVerification?,
    val fieldProposals: List<CandidateFieldProposal> = emptyList(),
    val fieldConflictReasons: List<String> = emptyList(),
    override val ocrEngineIdentity: String = "UNKNOWN",
    override val ocrAttempt: OcrAttempt = OcrAttempt.success(ocrEngineIdentity, spans.isNotEmpty())
) : CandidateCropAnalysis
