package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.OcrTextSpan

internal fun List<OcrTextSpan>.textInside(bounds: PixelBounds): String =
    BoundedOcrTextReconstructor.reconstruct(filter { span ->
        val centerX = (span.boundingBox.left + span.boundingBox.right) / 2
        val centerY = (span.boundingBox.top + span.boundingBox.bottom) / 2
        centerX in bounds.left until bounds.right && centerY in bounds.top until bounds.bottom
    })

/** Classifies existing measured rectangles; it never creates or expands bounds. */
object CouponSurfaceCompositionPolicy {
    fun compose(
        proposals: List<RegionProposal>,
        spans: List<OcrTextSpan>,
        sourceWidth: Int,
        sourceHeight: Int,
        contentViewport: PixelBounds = PixelBounds(0, 0, sourceWidth, sourceHeight),
        bundleSeeds: List<CouponBundleSeed> = CouponBundleSeedGenerator.generate(
            spans,
            sourceWidth,
            sourceHeight
        )
    ): List<RegionProposal> {
        val viewport = contentViewport
        val classified = proposals.map { proposal ->
            if (proposal.isSentinel()) return@map proposal.copy(
                completeness = CandidateCompleteness.OCCLUDED,
                surfaceComposition = CouponSurfaceComposition.FRAGMENT,
                boundarySupported = false
            )
            val completeness = CouponEnclosureCompletenessPolicy.classify(
                proposal,
                viewport,
                PixelBounds(0, 0, sourceWidth, sourceHeight)
            )
            val text = spans.textInside(proposal.bounds)
            val coherent = CouponOcrRoleClassifier.hasCoherentCouponBundle(text)
            val containedBundles = bundleSeeds.count { seed ->
                proposal.bounds.contains(seed.bounds)
            }
            val mixed = containedBundles > 1
            proposal.copy(
                // Geometry, not OCR quality, determines whether a measured surface is clipped.
                completeness = completeness,
                regionType = if (completeness in setOf(
                        CandidateCompleteness.PARTIAL_TOP,
                        CandidateCompleteness.PARTIAL_BOTTOM
                    )
                ) CandidateRegionType.PARTIAL_CARD else proposal.regionType,
                surfaceComposition = if (mixed) {
                    CouponSurfaceComposition.MIXED
                } else if (completeness == CandidateCompleteness.COMPLETE) {
                    CouponSurfaceComposition.OUTER_SURFACE
                } else CouponSurfaceComposition.FRAGMENT,
                visualRoleSupported = proposal.visualRoleSupported || coherent,
                // OCR coherence classifies the surface role; it must not erase
                // the independent fact that pixels measured all four sides.
                boundarySupported = !mixed && proposal.boundarySupported &&
                    completeness == CandidateCompleteness.COMPLETE
            )
        }
        val outer = classified.filter {
            it.surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE &&
                it.boundarySupported && it.visualRoleSupported
        }
        return classified.map { proposal ->
            val enclosing = outer
                .filter { it.proposalId != proposal.proposalId }
                .filter { hasPositiveGutter(it.bounds, proposal.bounds) }
                .minByOrNull { it.bounds.area }
            if (enclosing != null) {
                proposal.copy(
                    regionType = CandidateRegionType.NON_COUPON,
                    completeness = CandidateCompleteness.OCCLUDED,
                    boundarySupported = false,
                    surfaceComposition = CouponSurfaceComposition.NESTED_PANEL
                )
            } else proposal
        }
    }

    private fun hasPositiveGutter(outer: PixelBounds, inner: PixelBounds): Boolean =
        outer.left < inner.left && outer.top < inner.top &&
            outer.right > inner.right && outer.bottom > inner.bottom

    private fun RegionProposal.isSentinel(): Boolean =
        regionType == CandidateRegionType.FULL_IMAGE_SENTINEL ||
            source == RegionProposalSource.FULL_IMAGE_FALLBACK
}

object CouponEnclosureCompletenessPolicy {
    fun classify(
        proposal: RegionProposal,
        viewport: PixelBounds,
        sourceBounds: PixelBounds
    ): CandidateCompleteness {
        if (!proposal.boundarySupported || !hasMeasuredSurfaceOrigin(proposal)) {
            return CandidateCompleteness.OCCLUDED
        }
        return classifyMeasuredBounds(
            proposal.bounds,
            proposal.directMeasurement?.closure == FullSurfaceClosure.FULL_SURFACE,
            viewport,
            sourceBounds
        )
    }

    internal fun classifyMeasuredBounds(
        bounds: PixelBounds,
        fullClosure: Boolean,
        viewport: PixelBounds,
        sourceBounds: PixelBounds
    ): CandidateCompleteness {
        // Pixel edge scans commonly settle one or two pixels inside a hard
        // viewport transition. Treat that bounded measurement error as edge
        // contact so a clipped card cannot become COMPLETE by rounding alone.
        val edgeTolerance = maxOf(
            MIN_EDGE_TOLERANCE_PX,
            (minOf(viewport.width, viewport.height) * EDGE_TOLERANCE_RATIO).toInt()
        )
        return when {
            bounds.top <= viewport.top + edgeTolerance &&
                (!fullClosure || viewport.top == sourceBounds.top) ->
                CandidateCompleteness.PARTIAL_TOP
            bounds.bottom >= viewport.bottom - edgeTolerance ->
                CandidateCompleteness.PARTIAL_BOTTOM
            (bounds.left <= viewport.left + edgeTolerance &&
                (!fullClosure || viewport.left == sourceBounds.left)) ||
                (bounds.right >= viewport.right - edgeTolerance &&
                    (!fullClosure || viewport.right == sourceBounds.right)) ->
                CandidateCompleteness.OCCLUDED
            fullClosure -> CandidateCompleteness.COMPLETE
            else -> CandidateCompleteness.OCCLUDED
        }
    }

    private fun hasMeasuredSurfaceOrigin(proposal: RegionProposal): Boolean =
        proposal.directMeasurement?.let { measurement ->
            measurement.bounds == proposal.bounds &&
                measurement.source in setOf(
                    RegionProposalSource.CONTOUR,
                    RegionProposalSource.VISUAL_SURFACE,
                    RegionProposalSource.MODAL_FOREGROUND
                ) &&
                measurement.source.name in proposal.boundaryProvenance
        } == true

    private const val MIN_EDGE_TOLERANCE_PX = 2
    private const val EDGE_TOLERANCE_RATIO = 0.005
}

object CouponOcrRoleClassifier {
    enum class Role { STORE, OFFER, CODE, EXPIRY, CTA, RATING, CHROME }

    fun roles(text: String): Set<Role> {
        val lines = text.lineSequence().map(String::trim).filter(String::isNotBlank).toList()
        if (lines.isEmpty()) return emptySet()
        return buildSet {
            val resolved = CandidateCropFieldResolver.resolve(text)
            if (resolved.store != null) add(Role.STORE)
            if (resolved.offer != null) add(Role.OFFER)
            if (lines.any(CODE_LINE::containsMatchIn) || NO_CODE.containsMatchIn(text)) add(Role.CODE)
            if (lines.any(EXPIRY_LINE::containsMatchIn)) add(Role.EXPIRY)
            if (lines.any(CTA_LINE::matches)) add(Role.CTA)
            if (lines.any(RATING_LINE::matches)) add(Role.RATING)
            if (lines.any(CHROME_LINE::matches)) add(Role.CHROME)
        }
    }

    fun hasCoherentCouponBundle(text: String): Boolean {
        val roles = roles(text)
        return Role.OFFER in roles && roles.any {
            it in setOf(Role.STORE, Role.CODE, Role.EXPIRY)
        }
    }

    fun hasOfferAndRedemptionStructure(text: String): Boolean {
        val roles = roles(text)
        return Role.OFFER in roles && roles.any {
            it in setOf(Role.CODE, Role.EXPIRY, Role.CTA)
        }
    }

    fun hasPromotionAndRedemptionStructure(text: String): Boolean =
        hasGenericPromotion(text) && hasRedemptionCue(text)

    // Expiry describes the offer; it cannot stand in for the redemption area.
    internal fun hasOfferWithRedemptionArea(text: String): Boolean {
        if (!hasCandidateOffer(text)) return false
        val lines = text.lines()
        val actions = lines.mapNotNull(::redemptionAction)
        // The same action on separate rows can be the footer of a neighboring card.
        if (actions.size != actions.distinct().size) return false
        return actions.isNotEmpty() || lines.any { NO_CODE.containsMatchIn(it) || isStandaloneCodeToken(it) }
    }

    internal fun redemptionAction(text: String): String? =
        ACTION_NOW.find(text)?.groupValues?.get(1)?.lowercase()
            ?: text.takeIf {
                CTA_LINE.matches(it) && !it.startsWith("view ", ignoreCase = true) &&
                    !hasCandidateOffer(it)
            }?.substringBefore(' ')?.lowercase()

    internal fun hasCandidateOffer(text: String): Boolean =
        hasGenericPromotion(text) || text.lineSequence().any {
            PRICED_BENEFIT.containsMatchIn(it) || MULTIPLIED_BENEFIT.containsMatchIn(it)
        }

    private fun hasGenericPromotion(text: String): Boolean {
        val normalized = text.replace(Regex("""\s+"""), " ").trim()
        return CandidateCropFieldResolver.resolve(text).offer != null ||
            PERCENT_OFF.containsMatchIn(normalized) ||
            MULTIBUY.containsMatchIn(normalized) ||
            QUANTITY_AT_AMOUNT.containsMatchIn(normalized) ||
            SERVICE_AT_PRICE.containsMatchIn(normalized)
    }

    private fun hasRedemptionCue(text: String): Boolean {
        val normalized = text.replace(Regex("""\s+"""), " ").trim()
        return REDEMPTION_ACTION.containsMatchIn(normalized) ||
            EXPIRY_LINE.containsMatchIn(normalized) ||
            NO_CODE.containsMatchIn(normalized) ||
            text.lineSequence().any(::isStandaloneCodeToken)
    }

    internal fun isStandaloneCodeToken(text: String): Boolean = STANDALONE_CODE.matches(text.trim())

    fun isOfferExcluded(line: String): Boolean =
        CODE_LINE.containsMatchIn(line) || EXPIRY_LINE.containsMatchIn(line) ||
            CTA_LINE.matches(line) || RATING_LINE.matches(line) ||
            CHROME_LINE.matches(line) || STATUS_LINE.matches(line)

    private val CODE_LINE = Regex("""(?i)\b(?:coupon\s+|promo\s+)?code\s*[:#-]?""")
    private val NO_CODE = Regex("""(?i)\bno\s+(?:coupon\s+)?code\s+(?:needed|required)\b""")
    private val EXPIRY_LINE = Regex(
        """(?i)\b(?:expires?|expiry|valid\s+(?:until|through|for|in)|validity)\b"""
    )
    private val CTA_LINE = Regex(
        """(?i)^(?:shop|buy|avail|redeem|subscribe|claim|collect|book|copy|apply|activate|view)\s+.*$"""
    )
    private val RATING_LINE = Regex(
        """(?i)^(?:★|⭐)?\s*[0-5](?:[.,][0-9]{1,2})?(?:\s*/\s*5)?$|^[\p{L}][\p{L}\p{N}&.' -]{1,30}\s+[0-5][.,][0-9]{1,2}$"""
    )
    private val CHROME_LINE = Regex(
        """(?i)^(?:\d{1,2}:\d{2}|\d{1,3}%|[.·•]+|(?:wifi|5g|4g|lte|volte))$"""
    )
    private val STATUS_LINE = Regex(
        """(?i)^(?:active|inactive|expired|lifetime|vouchers?|coupons?|offers?)\s*(?::\s*\d+)?$"""
    )
    private val MULTIBUY = Regex("""(?i)\bbuy\s+\d+\s+(?:and\s+)?get\s+\d+\b""")
    private val PERCENT_OFF = Regex("""(?i)\b(?:extra\s+|flat\s+|up\s+to\s+)?\d{1,3}\s*%\s*off\b""")
    private val QUANTITY_AT_AMOUNT = Regex(
        """(?i)\b\d+\s+at\s+(?:₹|rs\.?\s*)?[\p{L}\d]{2,}\b"""
    )
    private val SERVICE_AT_PRICE = Regex(
        """(?i)\b[\p{L}][\p{L}\d .&'-]{1,32}@(?:₹|rs\.?\s*)?[\p{L}\d]{2,}\b"""
    )
    private val PRICED_BENEFIT = Regex(
        """(?i)\b\p{L}{2,}\s+at\s+(?:₹\s*|rs\.?\s*)?\d[\d,]*(?:\.\d+)?\b"""
    )
    private val MULTIPLIED_BENEFIT = Regex("""(?i)\b\d+(?:\.\d+)?[x×]\s+\p{L}{2,}\b""")
    private val ACTION_NOW = Regex("""(?i)\b(shop|buy|avail|redeem|subscribe|claim|collect|book|copy|apply|activate)\s+now\b""")
    private val REDEMPTION_ACTION = Regex(
        """(?i)\b(?:claim|redeem|apply|copy|activate)(?:\s+now)?\b"""
    )
    private val STANDALONE_CODE = Regex(
        """(?=[A-Z0-9]{6,20}$)(?=.*[A-Z])(?=.*\d)[A-Z0-9]+"""
    )
}
