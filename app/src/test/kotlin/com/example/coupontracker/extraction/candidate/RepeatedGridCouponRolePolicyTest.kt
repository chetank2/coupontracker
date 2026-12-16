package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CandidateStatus
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class RepeatedGridCouponRolePolicyTest {
    @Test fun reviewRequiresSeparateOfferSingleCodeAndActionInOrder() {
        val positive = "Save 35% off\nXYZ2489 07\nClaim Now"
        assertTrue(RepeatedGridCouponRolePolicy.hasReviewStructure(positive))
        listOf(
            "Save 35% off\nExpires tomorrow\nClaim Now",
            "Save 35% off\nXYZ2489 Claim Now", "Save 35% off\nXYZ2489\nABC459\nClaim Now",
            "Save 35% off\nClaim Now\nXYZ2489", "XYZ2489\nClaim Now", "$positive\nClaim Now"
        ).forEach { assertFalse(it, RepeatedGridCouponRolePolicy.hasReviewStructure(it)) }
    }

    @Test
    fun `direct closed peers with local offer and redemption support authorize crops only`() {
        assertTrue(
            CouponOcrRoleClassifier.hasOfferAndRedemptionStructure(
                "Get 20% off your order\nCode: SAVE20"
            )
        )
        val first = bounds(20, 20)
        val second = bounds(20, 260)
        val proposals = listOf(
            proposal("first-visual", first, RegionProposalSource.VISUAL_SURFACE),
            proposal("first-contour", first, RegionProposalSource.CONTOUR),
            proposal("second-visual", second, RegionProposalSource.VISUAL_SURFACE),
            proposal("second-contour", second, RegionProposalSource.CONTOUR)
        )
        assertTrue(proposals.all {
            it.boundarySupported &&
                it.directMeasurement?.closure == FullSurfaceClosure.FULL_SURFACE
        })
        assertTrue(first.intersection(second) == null)

        val spans = couponText(first, "SAVE20") + couponText(second, "SAVE30")
        val firstText = spans.filter {
            (it.boundingBox.left + it.boundingBox.right) / 2 in first.left until first.right &&
                (it.boundingBox.top + it.boundingBox.bottom) / 2 in first.top until first.bottom
        }.joinToString("\n") { it.text }
        assertTrue(firstText, CouponOcrRoleClassifier.hasOfferAndRedemptionStructure(firstText))
        val authorized = RepeatedGridCouponRolePolicy.apply(proposals, spans)

        assertTrue(authorized.all { it.visualRoleSupported })
        authorized.zip(proposals).forEach { (result, input) ->
            assertEquals(input.bounds, result.bounds)
            assertEquals(input.boundaryProvenance, result.boundaryProvenance)
            assertEquals(input.directMeasurement, result.directMeasurement)
        }
        val fused = CandidateSceneGraphFuser().fuse(authorized)
        assertEquals(2, fused.size)
        assertTrue(fused.all { it.boundaryValidated && !it.ownershipAmbiguous })
        assertTrue(CandidateSelectionPolicy.decide(fused).all {
            it.status == CandidateStatus.READY && it.selected
        })
    }

    @Test
    fun `reordering peers changes neither role decisions nor geometry`() {
        val first = proposal("first", bounds(20, 20), RegionProposalSource.VISUAL_SURFACE)
        val second = proposal("second", bounds(20, 260), RegionProposalSource.VISUAL_SURFACE)
        val spans = couponText(first.bounds, "SAVE20") + couponText(second.bounds, "SAVE30")

        val ordered = RepeatedGridCouponRolePolicy.apply(listOf(first, second), spans)
            .associateBy { it.proposalId }
        val reversed = RepeatedGridCouponRolePolicy.apply(listOf(second, first), spans)
            .associateBy { it.proposalId }

        assertEquals(ordered, reversed)
    }

    @Test
    fun `role evidence stays candidate local`() {
        val first = proposal("first", bounds(20, 20), RegionProposalSource.VISUAL_SURFACE)
        val second = proposal("second", bounds(20, 260), RegionProposalSource.VISUAL_SURFACE)

        val result = RepeatedGridCouponRolePolicy.apply(
            listOf(first, second),
            couponText(first.bounds, "SAVE20") + listOf(
                span("unrelated image", second.bounds.left + 10, second.bounds.top + 20)
            )
        ).associateBy { it.proposalId }

        assertTrue(requireNotNull(result["first"]).visualRoleSupported)
        assertFalse(requireNotNull(result["second"]).visualRoleSupported)
    }

    @Test
    fun `repeated product tiles without redemption structure remain unsupported`() {
        val first = proposal("first", bounds(20, 20), RegionProposalSource.VISUAL_SURFACE)
        val second = proposal("second", bounds(20, 260), RegionProposalSource.VISUAL_SURFACE)
        val productText = listOf(
            span("Wireless headphones", 30, 50),
            span("4.8 rating", 30, 120),
            span("Running shoes", 30, 290),
            span("4.6 rating", 30, 360)
        )

        val result = RepeatedGridCouponRolePolicy.apply(listOf(first, second), productText)

        assertTrue(result.none { it.visualRoleSupported })
    }

    @Test
    fun `overlap or non full closure cannot authorize role`() {
        val first = proposal("first", bounds(20, 20), RegionProposalSource.VISUAL_SURFACE)
        val overlapping = proposal(
            "overlap",
            PixelBounds(40, 40, 240, 240),
            RegionProposalSource.VISUAL_SURFACE
        )
        val unsupported = proposal(
            "unsupported",
            bounds(20, 260),
            RegionProposalSource.VISUAL_SURFACE
        ).copy(
            directMeasurement = DirectGeometryMeasurement(
                RegionProposalSource.VISUAL_SURFACE,
                bounds(20, 260),
                "TEST",
                FullSurfaceClosure.UNSUPPORTED
            )
        )
        val allSpans = couponText(first.bounds, "A20") +
            couponText(overlapping.bounds, "B20") + couponText(unsupported.bounds, "C20")

        val result = RepeatedGridCouponRolePolicy.apply(
            listOf(first, overlapping, unsupported),
            allSpans
        )

        assertTrue(result.none { it.visualRoleSupported })
    }

    @Test
    fun `clipped inferred bottom peer remains exclusion only`() {
        val complete = proposal("complete", bounds(20, 20), RegionProposalSource.VISUAL_SURFACE)
        val partial = proposal(
            "partial",
            PixelBounds(20, 260, 220, 500),
            RegionProposalSource.VISUAL_SURFACE
        ).copy(
            regionType = CandidateRegionType.PARTIAL_CARD,
            completeness = CandidateCompleteness.PARTIAL_BOTTOM,
            boundarySupported = false,
            directMeasurement = null,
            surfaceComposition = CouponSurfaceComposition.FRAGMENT
        )

        val result = RepeatedGridCouponRolePolicy.apply(
            listOf(complete, partial),
            couponText(complete.bounds, "SAVE20") + couponText(partial.bounds, "SAVE30")
        )

        val retained = result.single { it.proposalId == "partial" }
        assertEquals(CandidateCompleteness.PARTIAL_BOTTOM, retained.completeness)
        assertEquals(CandidateRegionType.PARTIAL_CARD, retained.regionType)
        assertFalse(retained.visualRoleSupported)
        val decision = CandidateSelectionPolicy.decide(
            CandidateSceneGraphFuser().fuse(listOf(retained))
        ).single()
        assertEquals(CandidateStatus.PARTIAL_ONLY, decision.status)
        assertFalse(decision.selected)
    }

    @Test
    fun `captured two column voucher grid validates six local crops and excludes bottom buy tile`() {
        val completeBounds = listOf(
            PixelBounds(46, 366, 496, 786),
            PixelBounds(566, 330, 1016, 833),
            PixelBounds(60, 923, 496, 1383),
            PixelBounds(580, 923, 1016, 1383),
            PixelBounds(46, 1476, 496, 1936),
            PixelBounds(580, 1476, 1016, 1936)
        )
        val clippedBuyTile = PixelBounds(580, 2030, 1016, 2343)
        val jitteredDuplicate = PixelBounds(60, 1476, 496, 1936)
        val proposals = (completeBounds + jitteredDuplicate + clippedBuyTile)
            .mapIndexed { index, candidateBounds ->
                proposal("captured-$index", candidateBounds, RegionProposalSource.VISUAL_SURFACE)
                    .let { measured ->
                        if (candidateBounds != clippedBuyTile) measured else measured.copy(
                            directMeasurement = measured.directMeasurement?.copy(
                                closure = FullSurfaceClosure.UNSUPPORTED
                            )
                        )
                    }
            }
        val capturedSpans = listOf(
            exactSpan("PUMA", 240, 518, 323, 541),
            exactSpan("Extra", 169, 567, 257, 596),
            exactSpan("33%", 268, 567, 337, 596),
            exactSpan("off", 348, 567, 393, 596),
            exactSpan("RTCTCIRQQM", 97, 667, 276, 688),
            exactSpan("Claim", 203, 741, 285, 767),
            exactSpan("Now", 294, 742, 355, 767),
            exactSpan("BOMBAY", 768, 419, 837, 435),
            exactSpan("SHAVING", 764, 432, 838, 453),
            exactSpan("BOMBAY", 597, 518, 720, 541),
            exactSpan("SHAVING", 729, 518, 858, 541),
            exactSpan("COMPANY", 596, 560, 745, 583),
            exactSpan("3", 618, 606, 629, 644),
            exactSpan("at", 626, 606, 663, 644),
            exactSpan("599", 673, 606, 734, 644),
            exactSpan("SWGKC13J7CXD", 616, 703, 830, 733),
            exactSpan("Claim", 725, 786, 806, 810),
            exactSpan("Now", 816, 786, 877, 810),
            exactSpan(")", 270, 1031, 276, 1051),
            exactSpan("5GPlus", 276, 1031, 316, 1051),
            exactSpan("AIRTEL", 145, 1113, 239, 1136),
            exactSpan("5G", 248, 1113, 288, 1136),
            exactSpan("PREPAID", 298, 1113, 413, 1136),
            exactSpan("JioHotstar@II49", 133, 1163, 429, 1198),
            exactSpan("SQB6346730327876", 96, 1262, 350, 1283),
            exactSpan("Claim", 204, 1339, 286, 1363),
            exactSpan("Now", 296, 1339, 357, 1363),
            exactSpan("icruze", 755, 1020, 844, 1066),
            exactSpan("ICRUZE", 751, 1113, 851, 1136),
            exactSpan("Up", 682, 1161, 727, 1197),
            exactSpan("to", 738, 1161, 772, 1196),
            exactSpan("70%", 783, 1160, 853, 1196),
            exactSpan("Off", 865, 1159, 919, 1195),
            exactSpan("SWGY7OOFF", 616, 1262, 782, 1283),
            exactSpan("Claim", 724, 1339, 806, 1363),
            exactSpan("Now", 816, 1339, 877, 1363),
            exactSpan("ELVER", 232, 1584, 327, 1600),
            exactSpan("ELVER", 240, 1666, 322, 1689),
            exactSpan("Flat", 177, 1715, 240, 1745),
            exactSpan("70%", 251, 1715, 321, 1745),
            exactSpan("Off", 332, 1715, 386, 1745),
            exactSpan("2P7K395", 96, 1815, 203, 1836),
            exactSpan("Claim", 203, 1890, 286, 1917),
            exactSpan("Now", 295, 1892, 356, 1919),
            exactSpan("KAPIVA", 760, 1589, 839, 1599),
            exactSpan("KAPIVA", 750, 1666, 850, 1689),
            exactSpan("Flat", 691, 1715, 755, 1745),
            exactSpan("200", 765, 1715, 832, 1745),
            exactSpan("OFF", 843, 1715, 911, 1745),
            exactSpan("KAPSWY200", 617, 1815, 780, 1836),
            exactSpan("Claim", 724, 1892, 806, 1916),
            exactSpan("Now", 816, 1892, 877, 1916),
            // A distinct bottom-left clipped peer must remain outside every complete crop.
            exactSpan("TIMES", 248, 2127, 313, 2142),
            exactSpan("PRIME", 251, 2137, 313, 2168),
            exactSpan("Flat", 155, 2268, 219, 2299),
            exactSpan("Rs.550", 231, 2268, 343, 2299),
            exactSpan("Off", 354, 2268, 408, 2299),
            // Product purchase language is not a redemption cue.
            exactSpan("THE", 760, 2219, 800, 2242),
            exactSpan("MAN", 800, 2219, 845, 2242),
            exactSpan("COMPANY", 845, 2219, 930, 2242),
            exactSpan("Buy", 659, 2264, 722, 2307),
            exactSpan("4", 731, 2263, 752, 2305),
            exactSpan("@699/", 786, 2261, 885, 2305)
        )
        val composed = CouponSurfaceCompositionPolicy.compose(
            proposals = proposals,
            spans = capturedSpans,
            sourceWidth = 1080,
            sourceHeight = 2400,
            contentViewport = PixelBounds(0, 0, 1080, 2343),
            bundleSeeds = emptyList()
        )
        val classified = RepeatedGridCouponRolePolicy.apply(composed, capturedSpans)

        val complete = classified.filter { it.completeness == CandidateCompleteness.COMPLETE }
        assertEquals(7, complete.size)
        assertTrue(complete.all { it.visualRoleSupported && it.compositeGridSupported })
        assertTrue(classified.filter {
            it.bounds == completeBounds[4] || it.bounds == jitteredDuplicate
        }.all {
            it.bounds in setOf(completeBounds[4], jitteredDuplicate) &&
                it.boundaryProvenance == setOf(RegionProposalSource.VISUAL_SURFACE.name)
        })
        val partial = classified.single { it.bounds == clippedBuyTile }
        assertEquals(CandidateCompleteness.PARTIAL_BOTTOM, partial.completeness)
        assertEquals(CandidateRegionType.PARTIAL_CARD, partial.regionType)
        assertFalse(partial.visualRoleSupported)
        assertFalse(partial.compositeGridSupported)

        val fused = CandidateSceneGraphFuser().fuse(classified)
        assertEquals(6, fused.count { it.boundaryValidated && !it.ownershipAmbiguous })
        assertTrue(fused.filter { it.completeness == CandidateCompleteness.COMPLETE }.all {
            it.boundaryOrigins == setOf(RegionProposalSource.VISUAL_SURFACE)
        })
        assertEquals(
            CandidateStatus.PARTIAL_ONLY,
            CandidateSelectionPolicy.decide(fused)
                .single { decision ->
                    fused.single { it.candidateId == decision.candidateId }.completeness ==
                        CandidateCompleteness.PARTIAL_BOTTOM
                }
                .status
        )
    }

    @Test fun mixedCellsRequireACompleteLatticeAndAnExplicitExpiredSection() {
        val cells = listOf(20, 250).flatMap { y -> listOf(20, 250).map { x -> bounds(x, y) } }
        val proposals = cells.mapIndexed { i, cell -> proposal("p$i", cell, RegionProposalSource.VISUAL_SURFACE) }
        val validated = RepeatedGridCouponRolePolicy.corroborateActiveGrid(proposals)
        assertEquals(cells, validated.map { it.bounds })
        assertTrue(validated.all { it.visualRoleSupported && it.compositeGridSupported })
        for (bad in listOf(proposals.take(2), proposals + proposals.first(),
            proposals.dropLast(1) + proposals.last().copy(boundarySupported = false))) {
            assertTrue(RepeatedGridCouponRolePolicy.corroborateActiveGrid(bad).isEmpty())
        }

        val viewport = PixelBounds(0, 0, 480, 800)
        val expired = listOf(bounds(20, 520), bounds(250, 520))
        val clipped = PixelBounds(20, 735, 220, 799)
        val heading = span("Expired coupons", 20, 470)
        val labels = expired.map { span("Already expired", it.left, it.top + 120) }
        val evidence = listOf(heading) + labels
        fun active(ocr: List<OcrTextSpan>, extra: PixelBounds = clipped) = MixedReviewGridPolicy.activeCells(
            cells + expired + extra, cells + expired, ocr, viewport, viewport, 8)
        assertEquals(cells, active(evidence))
        assertEquals(null, active(labels))
        assertEquals(null, active(evidence.dropLast(1)))
        assertEquals(null, active(evidence + span("Claim now", 20, 550)))
        assertEquals(null, active(evidence, clipped.copy(bottom = 770)))
        assertEquals(null, active(evidence, clipped.copy(top = 710)))
    }

    private fun bounds(left: Int, top: Int) = PixelBounds(left, top, left + 200, top + 200)

    private fun proposal(
        id: String,
        bounds: PixelBounds,
        source: RegionProposalSource
    ) = RegionProposal(
        proposalId = id,
        source = source,
        bounds = bounds,
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        confidence = 0.9,
        boundaryProvenance = setOf(source.name),
        boundarySupported = true,
        surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE,
        directMeasurement = DirectGeometryMeasurement(
            source,
            bounds,
            "TEST_FULL_SURFACE",
            FullSurfaceClosure.FULL_SURFACE
        )
    )

    private fun couponText(bounds: PixelBounds, code: String) = listOf(
        span("Get 20% off your order", bounds.left + 10, bounds.top + 30),
        span("Code: $code", bounds.left + 10, bounds.top + 100),
        span("Claim Now", bounds.left + 10, bounds.top + 150)
    )

    private fun span(text: String, left: Int, top: Int) = OcrTextSpan(
        text = text,
        boundingBox = Rect().apply {
            this.left = left
            this.top = top
            this.right = left + 150
            this.bottom = top + 30
        },
        confidence = 0.9f
    )

    private fun exactSpan(
        text: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ) = OcrTextSpan(
        text = text,
        boundingBox = Rect().apply {
            this.left = left
            this.top = top
            this.right = right
            this.bottom = bottom
        },
        confidence = 0.9f
    )
}
