package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan

/** Classifies existing measured rectangles; it never creates or expands bounds. */
object CouponSurfaceCompositionPolicy {
    fun compose(
        proposals: List<RegionProposal>,
        spans: List<OcrTextSpan>,
        sourceWidth: Int,
        sourceHeight: Int,
        bundleSeeds: List<CouponBundleSeed> = CouponBundleSeedGenerator.generate(
            spans,
            sourceWidth,
            sourceHeight
        )
    ): List<RegionProposal> {
        val viewport = PixelBounds(0, 0, sourceWidth, sourceHeight)
        val classified = proposals.map { proposal ->
            if (proposal.isSentinel()) return@map proposal.copy(
                completeness = CandidateCompleteness.OCCLUDED,
                surfaceComposition = CouponSurfaceComposition.FRAGMENT,
                boundarySupported = false
            )
            val completeness = CouponEnclosureCompletenessPolicy.classify(proposal, viewport)
            val text = spans.inside(proposal.bounds).joinToString("\n") { it.text }
            val coherent = CouponOcrRoleClassifier.hasCoherentCouponBundle(text)
            val containedBundles = bundleSeeds.count { seed ->
                proposal.bounds.contains(seed.bounds)
            }
            val mixed = containedBundles > 1
            proposal.copy(
                // Geometry, not OCR quality, determines whether a measured surface is clipped.
                completeness = completeness,
                surfaceComposition = if (mixed) {
                    CouponSurfaceComposition.MIXED
                } else if (
                    coherent && completeness == CandidateCompleteness.COMPLETE
                ) CouponSurfaceComposition.OUTER_SURFACE else CouponSurfaceComposition.FRAGMENT,
                boundarySupported = !mixed && proposal.boundarySupported && coherent &&
                    completeness == CandidateCompleteness.COMPLETE
            )
        }
        val outer = classified.filter {
            it.surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE && it.boundarySupported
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

    private fun List<OcrTextSpan>.inside(bounds: PixelBounds): List<OcrTextSpan> = filter { span ->
        val centerX = (span.boundingBox.left + span.boundingBox.right) / 2
        val centerY = (span.boundingBox.top + span.boundingBox.bottom) / 2
        centerX in bounds.left until bounds.right && centerY in bounds.top until bounds.bottom
    }

    private fun hasPositiveGutter(outer: PixelBounds, inner: PixelBounds): Boolean =
        outer.left < inner.left && outer.top < inner.top &&
            outer.right > inner.right && outer.bottom > inner.bottom

    private fun RegionProposal.isSentinel(): Boolean =
        regionType == CandidateRegionType.FULL_IMAGE_SENTINEL ||
            source == RegionProposalSource.FULL_IMAGE_FALLBACK
}

object CouponEnclosureCompletenessPolicy {
    fun classify(proposal: RegionProposal, viewport: PixelBounds): CandidateCompleteness {
        if (!proposal.boundarySupported || !hasMeasuredSurfaceOrigin(proposal)) {
            return CandidateCompleteness.OCCLUDED
        }
        val bounds = proposal.bounds
        return when {
            bounds.top <= viewport.top -> CandidateCompleteness.PARTIAL_TOP
            bounds.bottom >= viewport.bottom -> CandidateCompleteness.PARTIAL_BOTTOM
            bounds.left <= viewport.left || bounds.right >= viewport.right ->
                CandidateCompleteness.OCCLUDED
            else -> CandidateCompleteness.COMPLETE
        }
    }

    private fun hasMeasuredSurfaceOrigin(proposal: RegionProposal): Boolean =
        proposal.boundaryProvenance.any {
            it == RegionProposalSource.CONTOUR.name ||
                it == RegionProposalSource.VISUAL_SURFACE.name
        }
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
        """(?i)^(?:shop|buy|avail|redeem|subscribe|claim|book|copy|apply|activate|view)\s+.*$"""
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
}
