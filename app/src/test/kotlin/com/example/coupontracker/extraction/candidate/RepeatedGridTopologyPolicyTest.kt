package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatedGridTopologyPolicyTest {
    @Test
    fun `exact second device topology yields six complete and two bottom exclusions`() {
        val viewport = PixelBounds(0, 278, 1080, 2340)
        val completeBounds = listOf(
            PixelBounds(46, 366, 496, 786),
            PixelBounds(566, 330, 1016, 833),
            PixelBounds(60, 923, 496, 1383),
            PixelBounds(580, 923, 1016, 1383),
            PixelBounds(46, 1476, 496, 1936),
            PixelBounds(580, 1476, 1016, 1936)
        )
        val jitter = PixelBounds(60, 1476, 496, 1936)
        val falseComplete = PixelBounds(580, 2030, 1016, 2323)
        val broadParent = RegionProposal(
            proposalId = "broad-partial-parent",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = PixelBounds(46, 276, 1016, 1386),
            regionType = CandidateRegionType.PARTIAL_CARD,
            completeness = CandidateCompleteness.PARTIAL_TOP,
            confidence = 0.7,
            boundarySupported = false,
            surfaceComposition = CouponSurfaceComposition.MIXED
        )
        val inputs = listOf(broadParent) +
            (completeBounds + jitter + falseComplete).mapIndexed { index, bounds ->
                measured(
                    "surface-$index",
                    bounds,
                    evidenceIds = setOf(if (index == 6) "cell-4" else "cell-$index")
                )
            }
        val bottomLeftRejection = SurfaceProposalRejection(
            seedKey = "101-1836-462-2353",
            reason = SurfaceProposalRejectionReason.INVALID_MEASURED_BOUNDS,
            supportedSides = SurfaceSide.entries.toSet(),
            sidePositions = mapOf(
                SurfaceSide.LEFT to 46,
                SurfaceSide.TOP to 1833,
                SurfaceSide.RIGHT to 496,
                // This invalid interior bottom is intentionally ignored only
                // after peer continuation proves viewport clipping.
                SurfaceSide.BOTTOM to 2323
            )
        )

        val topology = RepeatedGridTopologyPolicy.apply(
            proposals = inputs,
            rejections = listOf(bottomLeftRejection),
            viewport = viewport,
            ocrSpans = listOf(span("Flat Rs.550 Off", 120, 2150))
        )

        assertEquals(8, topology.proposals.size)
        assertEquals(6, topology.proposals.count {
            it.completeness == CandidateCompleteness.COMPLETE
        })
        assertEquals(2, topology.proposals.count {
            it.completeness == CandidateCompleteness.PARTIAL_BOTTOM &&
                it.regionType == CandidateRegionType.PARTIAL_CARD && !it.boundarySupported
        })
        assertFalse(topology.proposals.any { it.proposalId == broadParent.proposalId })
        assertFalse(topology.proposals.any { it.bounds == jitter })
        assertTrue(topology.proposals.any {
            it.bounds == falseComplete && it.completeness == CandidateCompleteness.PARTIAL_BOTTOM
        })
        assertTrue(topology.proposals.any {
            it.bounds == PixelBounds(46, 2030, 496, 2340) &&
                it.completeness == CandidateCompleteness.PARTIAL_BOTTOM
        })
        val retainedLeft = topology.proposals.single {
            it.bounds == PixelBounds(46, 2030, 496, 2340)
        }
        assertTrue(completeBounds.none { it.intersection(retainedLeft.bounds) != null })
        assertTrue("${topology.diagnostics}", "topology_core=6" in topology.diagnostics)
        assertTrue("${topology.diagnostics}", "topology_same_cell_removed=1" in topology.diagnostics)
        assertTrue("${topology.diagnostics}", "topology_rejected_bottom_retained=1" in topology.diagnostics)

        val localSpans = completeBounds.flatMap { bounds ->
            listOf(
                span("Flat 20% off", bounds.left + 20, bounds.top + 100),
                span("Claim Now", bounds.left + 20, bounds.bottom - 70)
            )
        }
        val classified = RepeatedGridCouponRolePolicy.apply(
            topology.proposals,
            localSpans,
            topology.coreBounds
        )
        val fused = CandidateSceneGraphFuser().fuse(classified)

        assertEquals(6, fused.count {
            it.completeness == CandidateCompleteness.COMPLETE &&
                it.compositeGridSupported && it.boundaryValidated && !it.ownershipAmbiguous
        })
        assertEquals(2, fused.count {
            it.completeness == CandidateCompleteness.PARTIAL_BOTTOM
        })

        val reordered = RepeatedGridTopologyPolicy.apply(
            proposals = inputs.reversed(),
            rejections = listOf(bottomLeftRejection),
            viewport = viewport,
            ocrSpans = listOf(span("Flat Rs.550 Off", 120, 2150))
        )
        assertEquals(
            topology.proposals.map { it.bounds to it.completeness },
            reordered.proposals.map { it.bounds to it.completeness }
        )
        assertEquals(topology.diagnostics, reordered.diagnostics)
    }

    @Test
    fun `three measured sides retain a peer proven bottom exclusion`() {
        val core = simpleCore()
        val topology = RepeatedGridTopologyPolicy.apply(
            proposals = core + simpleRightBottomPartialMeasurement(),
            rejections = listOf(bottomRejection(includeBottom = false)),
            viewport = PixelBounds(0, 0, 500, 600),
            ocrSpans = listOf(span("Bottom left offer", 40, 520))
        )

        val retained = topology.proposals.single { it.bounds == PixelBounds(20, 500, 220, 600) }
        assertEquals(PixelBounds(20, 500, 220, 600), retained.bounds)
        assertTrue(core.none { it.bounds.intersection(retained.bounds) != null })
        assertFalse(retained.boundarySupported)
        assertTrue(retained.boundaryProvenance.isEmpty())
        assertEquals(null, retained.directMeasurement)
        assertFalse(retained.visualRoleSupported)
        assertFalse(retained.compositeGridSupported)
    }

    @Test
    fun `missing measured side cannot retain rejected seed`() {
        val core = simpleCore()
        val topology = RepeatedGridTopologyPolicy.apply(
            proposals = core + simpleRightBottomPartialMeasurement(),
            rejections = listOf(
                bottomRejection(includeBottom = false).copy(
                    supportedSides = setOf(SurfaceSide.LEFT, SurfaceSide.TOP),
                    sidePositions = mapOf(SurfaceSide.LEFT to 20, SurfaceSide.TOP to 500)
                )
            ),
            viewport = PixelBounds(0, 0, 500, 600),
            ocrSpans = listOf(span("Bottom left offer", 40, 520))
        )

        assertEquals(5, topology.proposals.size)
        assertTrue(topology.proposals.none { it.bounds == PixelBounds(20, 500, 220, 600) })
        val wrongReason = RepeatedGridTopologyPolicy.apply(
            proposals = core + simpleRightBottomPartialMeasurement(),
            rejections = listOf(
                bottomRejection(includeBottom = true).copy(
                    reason = SurfaceProposalRejectionReason.INSUFFICIENT_DIRECT_SIDE_SUPPORT
                )
            ),
            viewport = PixelBounds(0, 0, 500, 600),
            ocrSpans = listOf(span("Bottom left offer", 40, 520))
        )
        assertTrue(wrongReason.proposals.none { it.bounds == PixelBounds(20, 500, 220, 600) })
    }

    @Test
    fun `partial parent containing one measured child is retained`() {
        val core = simpleCore()
        val oneChildParent = RegionProposal(
            proposalId = "one-child-parent",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = PixelBounds(10, 10, 230, 230),
            regionType = CandidateRegionType.PARTIAL_CARD,
            completeness = CandidateCompleteness.PARTIAL_TOP,
            confidence = 0.5,
            boundarySupported = false,
            surfaceComposition = CouponSurfaceComposition.FRAGMENT
        )

        val topology = RepeatedGridTopologyPolicy.apply(
            proposals = core + oneChildParent,
            rejections = emptyList(),
            viewport = PixelBounds(0, 0, 500, 600)
        )

        assertTrue(topology.proposals.any { it.proposalId == oneChildParent.proposalId })
    }

    @Test
    fun `inferred left exclusion requires direct row peer and local OCR occupancy`() {
        val core = simpleCore()
        val rejection = bottomRejection(includeBottom = true)
        val withoutPeer = RepeatedGridTopologyPolicy.apply(
            proposals = core,
            rejections = listOf(rejection),
            viewport = PixelBounds(0, 0, 500, 600),
            ocrSpans = listOf(span("Bottom left offer", 40, 520))
        )
        val withoutOccupancy = RepeatedGridTopologyPolicy.apply(
            proposals = core + simpleRightBottomPartialMeasurement(),
            rejections = listOf(rejection),
            viewport = PixelBounds(0, 0, 500, 600),
            ocrSpans = emptyList()
        )
        val occupancyAboveRow = RepeatedGridTopologyPolicy.apply(
            proposals = core + simpleRightBottomPartialMeasurement(),
            rejections = listOf(rejection),
            viewport = PixelBounds(0, 0, 500, 600),
            ocrSpans = listOf(span("Previous row", 40, 440))
        )

        assertTrue(withoutPeer.proposals.none { it.bounds == PixelBounds(20, 500, 220, 600) })
        assertTrue(withoutOccupancy.proposals.none {
            it.bounds == PixelBounds(20, 500, 220, 600)
        })
        assertTrue(occupancyAboveRow.proposals.none {
            it.bounds == PixelBounds(20, 500, 220, 600)
        })
    }

    @Test
    fun `lower IoU cross card overlap is not normalized into a trusted core`() {
        val first = measured("first", PixelBounds(20, 20, 220, 220))
        val overlapping = measured("overlap", PixelBounds(40, 40, 240, 240))
        val peer = measured("peer", PixelBounds(20, 260, 220, 460))

        val topology = RepeatedGridTopologyPolicy.apply(
            proposals = listOf(first, overlapping, peer),
            rejections = emptyList(),
            viewport = PixelBounds(0, 0, 500, 600)
        )
        val classified = RepeatedGridCouponRolePolicy.apply(
            topology.proposals,
            listOf(
                span("Flat 20% off", 40, 80),
                span("Claim Now", 40, 150),
                span("Flat 30% off", 40, 300),
                span("Claim Now", 40, 400)
            ),
            topology.coreBounds
        )

        assertEquals(3, topology.proposals.size)
        assertTrue("${topology.diagnostics}", "topology_core=none" in topology.diagnostics)
        assertTrue(classified.none { it.compositeGridSupported })
    }

    @Test
    fun `high IoU surfaces with disjoint OCR evidence remain separate and untrusted`() {
        val first = measured(
            "first",
            PixelBounds(20, 20, 220, 220),
            evidenceIds = setOf("ocr-first")
        )
        val second = measured(
            "second",
            PixelBounds(28, 20, 228, 220),
            evidenceIds = setOf("ocr-second")
        )

        val topology = RepeatedGridTopologyPolicy.apply(
            proposals = listOf(first, second),
            rejections = emptyList(),
            viewport = PixelBounds(0, 0, 500, 500)
        )
        val classified = RepeatedGridCouponRolePolicy.apply(
            topology.proposals,
            listOf(
                span("Flat 20% off", 40, 80),
                span("Claim Now", 40, 150)
            ),
            topology.coreBounds
        )

        assertEquals(2, topology.proposals.size)
        assertTrue(topology.coreBounds.isEmpty())
        assertTrue(classified.none { it.compositeGridSupported })
        assertTrue(CandidateSceneGraphFuser().fuse(classified).none { it.boundaryValidated })
    }

    @Test
    fun `same evidence overlap chain uses deterministic complete link groups`() {
        val proposals = listOf(
            measured("a", PixelBounds(20, 20, 220, 220), setOf("shared")),
            measured("b", PixelBounds(28, 20, 228, 220), setOf("shared")),
            measured("c", PixelBounds(36, 20, 236, 220), setOf("shared"))
        )

        val ordered = RepeatedGridTopologyPolicy.apply(
            proposals,
            emptyList(),
            PixelBounds(0, 0, 500, 500)
        )
        val reversed = RepeatedGridTopologyPolicy.apply(
            proposals.reversed(),
            emptyList(),
            PixelBounds(0, 0, 500, 500)
        )

        assertEquals(2, ordered.proposals.size)
        assertEquals(ordered.proposals, reversed.proposals)
        assertTrue(ordered.coreBounds.isEmpty())
    }

    private fun measured(
        id: String,
        bounds: PixelBounds,
        evidenceIds: Set<String> = setOf("ocr-$id")
    ) = RegionProposal(
        proposalId = id,
        source = RegionProposalSource.VISUAL_SURFACE,
        bounds = bounds,
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        confidence = 0.9,
        ocrSpanIds = evidenceIds,
        boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
        boundarySupported = true,
        surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE,
        directMeasurement = DirectGeometryMeasurement(
            RegionProposalSource.VISUAL_SURFACE,
            bounds,
            "TEST_FULL_SURFACE",
            FullSurfaceClosure.FULL_SURFACE
        )
    )

    private fun simpleCore() = listOf(
        measured("left-1", PixelBounds(20, 20, 220, 220)),
        measured("right-1", PixelBounds(260, 20, 460, 220)),
        measured("left-2", PixelBounds(20, 260, 220, 460)),
        measured("right-2", PixelBounds(260, 260, 460, 460))
    )

    private fun simpleRightBottomPartialMeasurement() =
        measured("right-bottom", PixelBounds(260, 500, 460, 570))

    private fun bottomRejection(includeBottom: Boolean): SurfaceProposalRejection {
        val sides = linkedSetOf(SurfaceSide.LEFT, SurfaceSide.RIGHT, SurfaceSide.TOP)
        val positions = linkedMapOf(
            SurfaceSide.LEFT to 20,
            SurfaceSide.TOP to 500,
            SurfaceSide.RIGHT to 220
        )
        if (includeBottom) {
            sides += SurfaceSide.BOTTOM
            positions[SurfaceSide.BOTTOM] = 570
        }
        return SurfaceProposalRejection(
            seedKey = "30-450-210-650",
            reason = SurfaceProposalRejectionReason.INVALID_MEASURED_BOUNDS,
            supportedSides = sides,
            sidePositions = positions
        )
    }

    private fun span(text: String, left: Int, top: Int) = OcrTextSpan(
        text = text,
        boundingBox = Rect().apply {
            this.left = left
            this.top = top
            this.right = left + 160
            this.bottom = top + 30
        },
        confidence = 0.9f
    )
}
