package com.example.coupontracker.extraction.capture

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.extraction.TextBlock
import com.example.coupontracker.extraction.ownership.CouponFieldCandidate
import com.example.coupontracker.extraction.ownership.CouponFieldCandidateExtractor
import com.example.coupontracker.extraction.ownership.CouponFieldType
import com.example.coupontracker.extraction.ownership.CouponGroupType
import com.example.coupontracker.extraction.ownership.CouponOwnershipGrouper
import com.example.coupontracker.extraction.ownership.CouponOwnershipGroup
import com.example.coupontracker.extraction.ownership.CouponOwnershipResult
import com.example.coupontracker.extraction.ownership.CouponOwnershipSignal
import com.example.coupontracker.extraction.ownership.OwnedCouponFieldExtractor
import com.example.coupontracker.extraction.ownership.CouponOwnershipConfig
import com.example.coupontracker.extraction.ownership.OwnershipGeometryConfig
import com.example.coupontracker.extraction.ownership.OwnershipTrustPolicy
import com.example.coupontracker.extraction.rules.CouponCodeExtractor
import com.example.coupontracker.extraction.rules.CouponTextBlocks
import com.example.coupontracker.extraction.rules.TextExtractor
import com.example.coupontracker.ocr.OcrTextSpan
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import kotlin.math.abs

internal class OcrOwnedGroupExtractor(
    private val couponOwnershipGrouper: CouponOwnershipGrouper = CouponOwnershipGrouper(),
    private val fieldCandidateExtractor: CouponFieldCandidateExtractor = CouponFieldCandidateExtractor(),
    private val ownedCouponFieldExtractor: OwnedCouponFieldExtractor = OwnedCouponFieldExtractor(),
    private val textExtractor: TextExtractor = TextExtractor(),
    private val finalizeCoupon: (Coupon, String?, Date?) -> Coupon
) {
    fun extract(
        bitmap: Bitmap,
        ocrText: String,
        ocrBlocks: List<TextBlock>,
        imageUri: String?,
        captureTimestamp: Date?,
        inputScope: OcrInputScope
    ): OcrFirstExtractionResult? {
        val spans = ocrBlocks
            .mapNotNull { block -> block.toOcrSpan() }
            .filter { it.text.isNotBlank() && !it.boundingBox.isEmpty }
        if (spans.isEmpty()) return null

        val ownershipResult = buildOwnershipResult(bitmap, spans)
        if (!ownershipResult.hasOwnedExtractionProof(bitmap, inputScope)) return null

        val candidateResult = extractFromOwnershipCandidates(
            ownershipResult = ownershipResult,
            ocrText = ocrText,
            imageUri = imageUri,
            captureTimestamp = captureTimestamp
        )
        if (candidateResult != null) return candidateResult

        val group = ownershipResult.activeGroup() ?: return null
        val fieldExtraction = ownedCouponFieldExtractor.extract(
            group = group,
            fallbackText = group.ocrSpans.joinToString("\n") { it.text }
        ) ?: return null
        val card = fieldExtraction.activeCard ?: return null
        val baseCoupon = Coupon(
            storeName = card.storeName ?: Coupon.Defaults.UNKNOWN_STORE,
            description = card.description ?: DescriptionUtils.NEEDS_REVIEW_DESCRIPTION,
            redeemCode = card.redeemCode,
            imageUri = imageUri,
            expiryDate = null,
            status = Coupon.Status.ACTIVE,
            needsAttention = false,
            cleanupStatus = Coupon.CleanupStatus.NONE,
            rawOcrText = ocrText,
            ocrConfidence = fieldExtraction.confidence,
            extractionSource = Coupon.ExtractionSource.OCR_FAST,
            codeState = card.codeState,
            expiryState = card.expiryState,
            layoutState = card.layoutState,
            debugVisionEvidence = fieldExtraction.rawEvidence,
            extractionRunPath = "owned_ocr_group_capture",
            storeNameSource = "owned_ocr_group",
            storeNameEvidence = card.storeName?.let(::listOf).orEmpty(),
            extractionConfidenceBreakdown = mapOf(
                "store_name" to card.confidence,
                "description" to card.confidence,
                "coupon_code" to card.confidence
            )
        )
        val coupon = finalizeCoupon(baseCoupon, group.ocrSpans.joinToString("\n") { it.text }, captureTimestamp)
            .copy(
                storeName = baseCoupon.storeName,
                description = baseCoupon.description,
                redeemCode = baseCoupon.redeemCode,
                codeState = baseCoupon.codeState,
                expiryState = baseCoupon.expiryState,
                layoutState = baseCoupon.layoutState
            )
            .ensureConfidenceBreakdown(baseCoupon.extractionConfidenceBreakdown)

        return OcrFirstExtractionResult(
            coupon = coupon,
            rawOcrText = ocrText,
            confidence = fieldExtraction.confidence,
            success = true,
            failureReason = null
        )
    }

    private fun buildOwnershipResult(bitmap: Bitmap, spans: List<OcrTextSpan>): CouponOwnershipResult {
        val groups = (couponOwnershipGrouper.detectNoCodeGroups(bitmap, spans) + detectCodeGroups(bitmap, spans))
            .distinctBy { it.groupId }
            .sortedWith(
                compareByDescending<CouponOwnershipGroup> { it.couponLikeScore }
                    .thenBy { it.bounds.top }
            )
        val activeGroup = groups.firstOrNull(OwnershipTrustPolicy::isTrusted)
        return CouponOwnershipResult(
            groups = groups,
            activeGroupId = activeGroup?.groupId,
            unownedSpans = spans.filter { span -> groups.none { group -> group.ocrSpans.contains(span) } },
            fieldCandidates = fieldCandidateExtractor.extract(groups),
            diagnostics = buildList {
                if (activeGroup == null) add("no_trusted_owned_ocr_group")
                if (groups.isEmpty()) add("no_owned_ocr_groups")
            }
        )
    }

    private fun CouponOwnershipResult.hasOwnedExtractionProof(bitmap: Bitmap, inputScope: OcrInputScope): Boolean {
        val activeGroup = activeGroup() ?: return false
        if (!OwnershipTrustPolicy.isTrusted(activeGroup)) return false
        val hasForegroundProof = OwnershipTrustPolicy.hasForegroundModalProof(activeGroup, bitmap)
        if (inputScope == OcrInputScope.FULL_SCREEN && !hasForegroundProof) return false

        return OwnershipTrustPolicy.hasSingleTrustedForegroundGroup(this, activeGroup, bitmap)
    }

    private fun detectCodeGroups(bitmap: Bitmap, spans: List<OcrTextSpan>): List<CouponOwnershipGroup> {
        val sorted = spans
            .filter { it.text.isNotBlank() && !it.boundingBox.isEmpty }
            .sortedWith(compareBy<OcrTextSpan> { it.boundingBox.top }.thenBy { it.boundingBox.left })
        return sorted.mapNotNull { codeSpan ->
            val code = CouponCodeExtractor.extract(codeSpan.text) ?: return@mapNotNull null
            val groupSpans = selectOwnedCodeGroupSpans(sorted, codeSpan)
            if (groupSpans.size < OwnershipGeometryConfig.MIN_CODE_GROUP_SPANS) return@mapNotNull null
            val bounds = paddedBounds(bitmap, groupSpans, OwnershipGeometryConfig.OWNED_GROUP_PADDING_PX)
                ?: return@mapNotNull null
            val score = scoreCodeGroup(bitmap, groupSpans, codeSpan)
            CouponOwnershipGroup(
                groupId = "ocr_code_${code}_${bounds.left}_${bounds.top}_${bounds.right}_${bounds.bottom}",
                bounds = bounds,
                ocrSpans = groupSpans,
                groupType = CouponGroupType.CARD,
                signal = CouponOwnershipSignal.OCR_CODE_CLUSTER,
                couponLikeScore = score,
                ownershipConfidence = (score / 45f).coerceIn(
                    CouponOwnershipConfig.LOW_CONFIDENCE_BOUND,
                    CouponOwnershipConfig.HIGH_CONFIDENCE_BOUND
                ),
                proofReason = "store_offer_code_group"
            )
        }
    }

    private fun selectOwnedCodeGroupSpans(sorted: List<OcrTextSpan>, codeSpan: OcrTextSpan): List<OcrTextSpan> {
        val codeIndex = sorted.indexOf(codeSpan)
        if (codeIndex < 0) return listOf(codeSpan)

        val selected = mutableListOf<OcrTextSpan>()
        for (index in codeIndex - 1 downTo 0) {
            val span = sorted[index]
            if (CouponTextBlocks.isChromeLine(span.text)) break
            if (CouponTextBlocks.isActionLine(span.text)) break
            if (CouponCodeExtractor.extract(span.text) != null) break
            if (CouponTextBlocks.isExpiryLine(span.text)) break
            if (codeSpan.boundingBox.centerY() - span.boundingBox.centerY() >
                OwnershipGeometryConfig.CODE_GROUP_PRE_CODE_WINDOW_PX
            ) {
                break
            }
            selected.add(span)
        }
        selected.reverse()
        selected.add(codeSpan)

        var sawActionAfterCode = false
        for (index in codeIndex + 1 until sorted.size) {
            val span = sorted[index]
            if (CouponTextBlocks.isChromeLine(span.text)) break
            if (CouponCodeExtractor.extract(span.text) != null) break
            if (span.boundingBox.centerY() - codeSpan.boundingBox.centerY() >
                OwnershipGeometryConfig.CODE_GROUP_POST_CODE_WINDOW_PX
            ) {
                break
            }
            if (sawActionAfterCode && !CouponTextBlocks.isExpiryLine(span.text)) break

            selected.add(span)
            if (CouponTextBlocks.isActionLine(span.text)) {
                sawActionAfterCode = true
            }
        }

        return selected.distinct()
    }

    private fun extractFromOwnershipCandidates(
        ownershipResult: CouponOwnershipResult,
        ocrText: String,
        imageUri: String?,
        captureTimestamp: Date?
    ): OcrFirstExtractionResult? {
        val activeGroup = ownershipResult.activeGroup() ?: return null
        val activeCandidates = ownershipResult.fieldCandidates
            .filter { candidate -> candidate.sourceGroupId == activeGroup.groupId && !candidate.ambiguous }
        if (activeCandidates.isEmpty()) return null

        val store = activeCandidates.trustedCandidate(CouponFieldType.STORE)?.text?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val description = activeCandidates.trustedCandidate(CouponFieldType.DESCRIPTION)?.text?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val codeCandidate = activeCandidates.trustedCodeCandidate() ?: return null
        val expiryCandidate = activeCandidates.trustedCandidate(CouponFieldType.EXPIRY)
        val ownedExpiryDate = expiryCandidate?.let { candidate ->
            textExtractor.extractExpiryDate(candidate.text, captureTimestamp)
        }
        val noCodeRequired = codeCandidate.text.equals(NO_CODE_CANDIDATE_TEXT, ignoreCase = true)
        val redeemCode = codeCandidate.text.trim().takeUnless { noCodeRequired }
        val scopedText = activeGroup.ocrSpans
            .sortedWith(compareBy<OcrTextSpan> { it.boundingBox.top }.thenBy { it.boundingBox.left })
            .joinToString("\n") { it.text.trim() }
        val confidence = activeGroup.ownershipConfidence.coerceIn(
            CouponOwnershipConfig.MIN_FIELD_CONFIDENCE,
            CouponOwnershipConfig.MAX_FIELD_CONFIDENCE
        )
        val baseCoupon = Coupon(
            storeName = store,
            description = description,
            redeemCode = redeemCode,
            imageUri = imageUri,
            expiryDate = ownedExpiryDate,
            status = Coupon.Status.ACTIVE,
            needsAttention = false,
            cleanupStatus = Coupon.CleanupStatus.NONE,
            rawOcrText = ocrText,
            ocrConfidence = confidence,
            extractionSource = Coupon.ExtractionSource.OCR_FAST,
            codeState = if (noCodeRequired) Coupon.CodeState.NO_CODE_NEEDED else Coupon.CodeState.PRESENT,
            expiryState = if (expiryCandidate == null) Coupon.ExpiryState.NOT_VISIBLE else Coupon.ExpiryState.PRESENT,
            layoutState = activeGroup.toLayoutState(),
            debugVisionEvidence = buildCandidateEvidence(activeGroup, activeCandidates),
            extractionRunPath = "owned_ocr_candidate_capture",
            storeNameSource = "owned_ocr_candidate",
            storeNameEvidence = listOf(store),
            extractionConfidenceBreakdown = mapOf(
                "store_name" to confidence,
                "description" to confidence,
                "coupon_code" to confidence,
                "expiry_date" to if (expiryCandidate == null) 0f else confidence
            )
        )
        val coupon = finalizeCoupon(baseCoupon, scopedText, captureTimestamp)
            .copy(
                storeName = baseCoupon.storeName,
                description = baseCoupon.description,
                redeemCode = baseCoupon.redeemCode,
                codeState = baseCoupon.codeState,
                expiryState = baseCoupon.expiryState,
                layoutState = baseCoupon.layoutState
            )
            .ensureConfidenceBreakdown(baseCoupon.extractionConfidenceBreakdown)

        return OcrFirstExtractionResult(
            coupon = coupon,
            rawOcrText = ocrText,
            confidence = confidence,
            success = true,
            failureReason = null
        )
    }

    private fun CouponOwnershipResult.activeGroup(): CouponOwnershipGroup? {
        val activeId = activeGroupId ?: return null
        return groups.firstOrNull { it.groupId == activeId && !it.ambiguous }
    }

    private fun List<CouponFieldCandidate>.trustedCandidate(field: CouponFieldType): CouponFieldCandidate? {
        return firstOrNull { candidate ->
            candidate.field == field &&
                candidate.rejectionReason == null &&
                candidate.supportCount > 0
        }
    }

    private fun List<CouponFieldCandidate>.trustedCodeCandidate(): CouponFieldCandidate? {
        return firstOrNull { candidate ->
            candidate.field == CouponFieldType.CODE &&
                candidate.supportCount > 0 &&
                (
                    candidate.exactCodeEvidence ||
                        candidate.text.equals(NO_CODE_CANDIDATE_TEXT, ignoreCase = true)
                    ) &&
                (candidate.rejectionReason == null || candidate.rejectionReason == "no_code_required")
        }
    }

    private fun CouponOwnershipGroup.toLayoutState(): String {
        return when (groupType) {
            CouponGroupType.MODAL -> Coupon.LayoutState.MODAL_FOREGROUND
            CouponGroupType.CARD,
            CouponGroupType.LIST_ITEM,
            CouponGroupType.EMAIL_BLOCK,
            CouponGroupType.SCRATCH_CARD,
            CouponGroupType.BANNER -> Coupon.LayoutState.COMPLETE
            CouponGroupType.UNKNOWN -> Coupon.LayoutState.PARTIAL
        }
    }

    private fun buildCandidateEvidence(
        group: CouponOwnershipGroup,
        candidates: List<CouponFieldCandidate>
    ): String {
        return JSONObject()
            .put("stage", "owned_ocr_candidate_field_extraction")
            .put("groupId", group.groupId)
            .put("signal", group.signal.name)
            .put("groupType", group.groupType.name)
            .put("proofReason", group.proofReason)
            .put("ownershipConfidence", group.ownershipConfidence.toDouble())
            .put(
                "fieldCandidates",
                JSONArray(
                    candidates.map { candidate ->
                        JSONObject()
                            .put("field", candidate.field.name)
                            .put("text", candidate.text)
                            .put("supportCount", candidate.supportCount)
                            .put("exactCodeEvidence", candidate.exactCodeEvidence)
                    }
                )
            )
            .toString()
    }

    private fun paddedBounds(bitmap: Bitmap, spans: List<OcrTextSpan>, padding: Int): Rect? {
        if (spans.isEmpty()) return null
        val left = (spans.minOf { it.boundingBox.left } - padding).coerceAtLeast(0)
        val top = (spans.minOf { it.boundingBox.top } - padding).coerceAtLeast(0)
        val right = (spans.maxOf { it.boundingBox.right } + padding).coerceAtMost(bitmap.width)
        val bottom = (spans.maxOf { it.boundingBox.bottom } + padding).coerceAtMost(bitmap.height)
        if (right <= left || bottom <= top) return null
        return Rect(left, top, right, bottom)
    }

    private fun scoreCodeGroup(bitmap: Bitmap, spans: List<OcrTextSpan>, codeSpan: OcrTextSpan): Int {
        val hasStore = spans.any { span ->
            val text = span.text.trim()
            text.isNotBlank() &&
                !CouponTextBlocks.isActionLine(text) &&
                !CouponTextBlocks.isExpiryLine(text) &&
                !CouponTextBlocks.looksLikeSelectedCardOfferLine(text) &&
                CouponCodeExtractor.extract(text) == null
        }
        val hasOffer = spans.any { CouponTextBlocks.looksLikeSelectedCardOfferLine(it.text) }
        val hasExpiry = spans.any { CouponTextBlocks.isExpiryLine(it.text) }
        val centerDistance = abs(codeSpan.boundingBox.centerY() - bitmap.height / 2)
        val centerBonus = (bitmap.height / 2 - centerDistance).coerceAtLeast(0) / 100
        val storeBonus = if (hasStore) 8 else 0
        val offerBonus = if (hasOffer) 8 else 0
        val expiryBonus = if (hasExpiry) 4 else 0
        val spreadPenalty = (spans.maxOf { it.boundingBox.centerY() } - spans.minOf { it.boundingBox.centerY() }) / 140
        return 18 + storeBonus + offerBonus + expiryBonus + centerBonus - spreadPenalty
    }

    private fun TextBlock.toOcrSpan(): OcrTextSpan? {
        val left = bounds.left.toInt()
        val top = bounds.top.toInt()
        val right = bounds.right.toInt()
        val bottom = bounds.bottom.toInt()
        if (right <= left || bottom <= top) return null
        return OcrTextSpan(
            text = text,
            boundingBox = Rect(left, top, right, bottom),
            confidence = confidence
        )
    }

    private fun Coupon.ensureConfidenceBreakdown(breakdown: Map<String, Float>): Coupon {
        if (breakdown.isEmpty()) return this
        if (extractionConfidenceBreakdown.isNotEmpty()) return this
        return copy(extractionConfidenceBreakdown = breakdown)
    }

    private companion object {
        private const val NO_CODE_CANDIDATE_TEXT = "NO CODE NEEDED"
    }
}
