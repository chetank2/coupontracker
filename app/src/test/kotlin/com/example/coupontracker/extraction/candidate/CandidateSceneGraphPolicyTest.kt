package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CandidateStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateSceneGraphPolicyTest {
    @Test
    fun `Gemma coordinates cannot own candidate geometry`() {
        val candidates = CandidateSceneGraphFuser().fuse(
            listOf(
                proposal(
                    id = "gemma-box",
                    source = RegionProposalSource.GEMMA_LAYOUT,
                    bounds = PixelBounds(100, 200, 900, 1200)
                )
            )
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `candidate identity is stable when proposal order changes`() {
        val contour = proposal(
            id = "contour",
            source = RegionProposalSource.CONTOUR,
            bounds = PixelBounds(100, 300, 900, 1200)
        )
        val ocr = proposal(
            id = "ocr",
            source = RegionProposalSource.OCR_ANCHOR,
            bounds = PixelBounds(100, 300, 900, 1200)
        )
        val fuser = CandidateSceneGraphFuser()

        val first = fuser.fuse(listOf(contour, ocr)).single().candidateId
        val reordered = fuser.fuse(listOf(ocr, contour)).single().candidateId

        assertEquals(first, reordered)
    }

    @Test
    fun `one fused detector result cannot impersonate independent boundary proof`() {
        val candidate = CandidateSceneGraphFuser().fuse(
            listOf(
                proposal(
                    id = "hybrid-fused",
                    source = RegionProposalSource.HYBRID_FUSED,
                    bounds = PixelBounds(100, 300, 900, 1200)
                )
            )
        ).single()

        assertFalse(candidate.boundaryValidated)
        assertTrue(candidate.ownershipAmbiguous)
    }

    @Test
    fun `derived list-grid proposal does not impersonate an independent OCR boundary`() {
        val bounds = PixelBounds(100, 300, 900, 1200)
        val candidates = CandidateSceneGraphFuser().fuse(
            listOf(
                proposal(
                    id = "ocr",
                    source = RegionProposalSource.OCR_ANCHOR,
                    bounds = bounds
                ),
                proposal(
                    id = "derived-grid",
                    source = RegionProposalSource.LIST_GRID,
                    bounds = bounds
                ).copy(boundaryProvenance = setOf(RegionProposalSource.OCR_ANCHOR.name))
            )
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `non boundary provenance labels cannot validate ownership`() {
        val bounds = PixelBounds(100, 300, 900, 1200)
        val candidates = CandidateSceneGraphFuser().fuse(
            listOf(
                proposal("ocr", RegionProposalSource.OCR_ANCHOR, bounds),
                proposal("grid", RegionProposalSource.LIST_GRID, bounds).copy(
                    boundaryProvenance = setOf(RegionProposalSource.LIST_GRID.name, "DERIVED_COPY")
                )
            )
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `direct provenance label without a matching measurement cannot own geometry`() {
        val bounds = PixelBounds(100, 300, 900, 1200)
        val candidates = CandidateSceneGraphFuser().fuse(
            listOf(
                proposal("surface", RegionProposalSource.VISUAL_SURFACE, bounds).copy(
                    directMeasurement = null,
                    boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name)
                )
            )
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `OCR band contributes spans but surface owns candidate geometry`() {
        val surfaceBounds = PixelBounds(80, 260, 920, 1260)
        val ocrBand = proposal(
            id = "ocr-band",
            source = RegionProposalSource.OCR_ANCHOR,
            bounds = PixelBounds(120, 820, 880, 940)
        ).copy(
            confidence = 0.99,
            ocrSpanIds = setOf("global-4", "global-5")
        )
        val surface = proposal(
            id = "surface",
            source = RegionProposalSource.CONTOUR,
            bounds = surfaceBounds
        ).copy(
            confidence = 0.82,
            ocrSpanIds = setOf("global-4", "global-5")
        )
        val independentSurface = proposal(
            id = "visual-surface",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = surfaceBounds
        ).copy(confidence = 0.8)

        val candidate = CandidateSceneGraphFuser()
            .fuse(listOf(ocrBand, surface, independentSurface))
            .single()

        assertEquals(surfaceBounds, candidate.bounds)
        assertEquals(setOf("global-4", "global-5"), candidate.ocrSpanIds)
        assertTrue(candidate.boundaryValidated)
        assertFalse(candidate.ownershipAmbiguous)
        assertEquals(0.82, candidate.boundaryConfidence, 0.0)
    }

    @Test
    fun `complete OCR text bands alone do not become candidate rectangles`() {
        val candidates = CandidateSceneGraphFuser().fuse(
            listOf(
                proposal(
                    id = "offer-band",
                    source = RegionProposalSource.OCR_ANCHOR,
                    bounds = PixelBounds(60, 400, 430, 470)
                ),
                proposal(
                    id = "expiry-band",
                    source = RegionProposalSource.OCR_ANCHOR,
                    bounds = PixelBounds(570, 400, 920, 470)
                )
            )
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `nested surfaces with very different area do not collapse through shared OCR spans`() {
        val broad = proposal(
            id = "broad-surface",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = PixelBounds(20, 300, 980, 1300)
        ).copy(ocrSpanIds = setOf("global-4"), confidence = 0.80)
        val local = proposal(
            id = "local-surface",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = PixelBounds(20, 320, 620, 500)
        ).copy(ocrSpanIds = setOf("global-4"), confidence = 0.92)

        val candidates = CandidateSceneGraphFuser().fuse(listOf(broad, local))

        assertEquals(2, candidates.size)
        assertTrue(candidates.any { it.bounds == broad.bounds })
        assertTrue(candidates.any { it.bounds == local.bounds })
    }

    @Test
    fun `one measured surface plus isolated OCR bundle remains ambiguous`() {
        val enclosingBounds = PixelBounds(20, 300, 980, 1300)
        val bundle = proposal(
            id = "isolated-bundle",
            source = RegionProposalSource.ISOLATED_FIELD_CLUSTER,
            bounds = PixelBounds(10, 310, 990, 1400)
        ).copy(
            boundarySupported = false,
            boundaryProvenance = emptySet(),
            ocrSpanIds = setOf("code", "expiry"),
            confidence = 0.90
        )
        val enclosing = proposal(
            id = "enclosing-surface",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = enclosingBounds
        ).copy(ocrSpanIds = setOf("code", "expiry"), confidence = 0.92)
        val nested = proposal(
            id = "nested-control",
            source = RegionProposalSource.VISUAL_SURFACE,
            // A large nested control can exceed the generic overlap ambiguity threshold.
            bounds = PixelBounds(40, 340, 700, 600)
        ).copy(confidence = 0.95)

        val candidates = CandidateSceneGraphFuser().fuse(listOf(bundle, enclosing, nested))
        val enclosure = candidates.single { it.bounds == enclosingBounds }
        assertFalse(enclosure.boundaryValidated)
        assertTrue(enclosure.ownershipAmbiguous)
        val nestedCandidate = candidates.single { it.bounds == nested.bounds }
        assertFalse(nestedCandidate.boundaryValidated)
        assertTrue(nestedCandidate.ownershipAmbiguous)
        assertTrue(CandidateLayoutResolutionPolicy.isUnresolved(candidates))
    }

    @Test
    fun `unresolved peer surface still requires layout adjudication`() {
        val trusted = fused("trusted", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(20, 300, 480, 900),
            boundaryValidated = true,
            ownershipAmbiguous = false
        )
        val peer = fused("peer", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(520, 300, 980, 900),
            boundaryValidated = false,
            ownershipAmbiguous = true
        )

        assertTrue(CandidateLayoutResolutionPolicy.isUnresolved(listOf(trusted, peer)))
    }

    @Test
    fun `small adjacent control sharing owned spans does not reopen resolved layout`() {
        val trusted = fused("trusted", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(20, 300, 980, 1000),
            boundaryValidated = true,
            ownershipAmbiguous = false,
            ocrSpanIds = setOf("code", "expiry", "details")
        )
        val adjacentControl = fused("details-control", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(80, 1000, 380, 1170),
            boundaryValidated = false,
            ownershipAmbiguous = true,
            ocrSpanIds = setOf("details")
        )

        assertFalse(
            CandidateLayoutResolutionPolicy.isUnresolved(listOf(trusted, adjacentControl))
        )
    }

    @Test
    fun `adjacent repeated peer is not suppressed by isolated detail envelope`() {
        val trusted = fused("trusted", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(20, 300, 980, 1000),
            sources = setOf(
                RegionProposalSource.VISUAL_SURFACE,
                RegionProposalSource.ISOLATED_FIELD_CLUSTER
            ),
            boundaryValidated = true,
            ownershipAmbiguous = false
        )
        val repeatedPeer = fused("peer", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(80, 1000, 380, 1170),
            sources = setOf(RegionProposalSource.VISUAL_SURFACE, RegionProposalSource.LIST_GRID),
            boundaryValidated = false,
            ownershipAmbiguous = true
        )

        assertTrue(CandidateLayoutResolutionPolicy.isUnresolved(listOf(trusted, repeatedPeer)))
    }

    @Test
    fun `partial OCR region remains an ambiguous exclusion zone`() {
        val partialBounds = PixelBounds(60, 0, 940, 160)
        val partial = proposal(
            id = "partial-ocr",
            source = RegionProposalSource.OCR_ANCHOR,
            bounds = partialBounds
        ).copy(completeness = CandidateCompleteness.PARTIAL_TOP)

        val candidate = CandidateSceneGraphFuser().fuse(listOf(partial)).single()

        assertEquals(partialBounds, candidate.bounds)
        assertEquals(CandidateCompleteness.PARTIAL_TOP, candidate.completeness)
        assertFalse(candidate.boundaryValidated)
        assertTrue(candidate.ownershipAmbiguous)
    }

    @Test
    fun `standalone partial exclusion does not force layout when complete owner is trusted`() {
        val trusted = fused("trusted", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(20, 300, 980, 1000),
            boundaryValidated = true,
            ownershipAmbiguous = false
        )
        val partialTop = fused("partial-top", CandidateCompleteness.PARTIAL_TOP).copy(
            bounds = PixelBounds(700, 0, 1000, 140),
            boundaryValidated = false,
            ownershipAmbiguous = true
        )

        assertFalse(CandidateLayoutResolutionPolicy.isUnresolved(listOf(trusted, partialTop)))
    }

    @Test
    fun `partial exclusion overlapping complete owner still requires layout`() {
        val trusted = fused("trusted", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(20, 300, 980, 1000),
            boundaryValidated = true,
            ownershipAmbiguous = false
        )
        val overlappingPartial = fused("partial", CandidateCompleteness.PARTIAL_TOP).copy(
            bounds = PixelBounds(700, 250, 1000, 450),
            boundaryValidated = false,
            ownershipAmbiguous = true
        )

        assertTrue(
            CandidateLayoutResolutionPolicy.isUnresolved(listOf(trusted, overlappingPartial))
        )
    }

    @Test
    fun `full image sentinel never merges into or owns a real candidate`() {
        val fuser = CandidateSceneGraphFuser()
        val result = fuser.fuse(
            listOf(
                proposal(
                    id = "fallback",
                    source = RegionProposalSource.FULL_IMAGE_FALLBACK,
                    bounds = PixelBounds(0, 0, 1000, 2000),
                    type = CandidateRegionType.FULL_IMAGE_SENTINEL
                ),
                proposal(
                    id = "contour",
                    source = RegionProposalSource.CONTOUR,
                    bounds = PixelBounds(100, 300, 900, 1200)
                ),
                proposal(
                    id = "ocr",
                    source = RegionProposalSource.OCR_ANCHOR,
                    bounds = PixelBounds(100, 300, 900, 1200)
                ),
                proposal(
                    id = "visual",
                    source = RegionProposalSource.VISUAL_SURFACE,
                    bounds = PixelBounds(100, 300, 900, 1200)
                )
            )
        )

        assertEquals(2, result.size)
        val sentinel = result.single { it.regionType == CandidateRegionType.FULL_IMAGE_SENTINEL }
        assertFalse(sentinel.boundaryValidated)
        assertTrue(sentinel.ownershipAmbiguous)
        val card = result.single { it.regionType == CandidateRegionType.CARD }
        assertTrue(card.boundaryValidated)
        assertFalse(card.ownershipAmbiguous)
    }

    @Test
    fun `partial cards remain exclusion zones and are never selected`() {
        val complete = fused("complete", CandidateCompleteness.COMPLETE)
        val partial = fused("partial", CandidateCompleteness.PARTIAL_BOTTOM).copy(
            regionType = CandidateRegionType.PARTIAL_CARD
        )

        val decisions = CandidateSelectionPolicy.decide(listOf(complete, partial))

        assertTrue(decisions.single { it.candidateId == "complete" }.selected)
        val partialDecision = decisions.single { it.candidateId == "partial" }
        assertFalse(partialDecision.selected)
        assertEquals(CandidateStatus.PARTIAL_ONLY, partialDecision.status)
    }

    @Test
    fun `complete unresolved role is review required rather than partial`() {
        val unresolved = fused("unresolved", CandidateCompleteness.COMPLETE).copy(
            surfaceComposition = CouponSurfaceComposition.FRAGMENT,
            boundaryValidated = false,
            ownershipAmbiguous = true,
            visualRoleSupported = false
        )

        val decision = CandidateSelectionPolicy.decide(listOf(unresolved)).single()

        assertEquals(CandidateStatus.REVIEW_REQUIRED, decision.status)
        assertFalse(decision.selected)
        assertEquals("OUTER_ENCLOSURE_NOT_PROVEN", decision.reason)
    }

    @Test
    fun `occluded non viewport candidate is review required rather than partial`() {
        val unresolved = fused("occluded", CandidateCompleteness.OCCLUDED)

        val decision = CandidateSelectionPolicy.decide(listOf(unresolved)).single()

        assertEquals(CandidateStatus.REVIEW_REQUIRED, decision.status)
        assertFalse(decision.selected)
    }

    @Test
    fun `proven foreground modal outranks background peers`() {
        val background = fused("background", CandidateCompleteness.COMPLETE)
        val modal = fused("modal", CandidateCompleteness.COMPLETE).copy(
            regionType = CandidateRegionType.MODAL,
            foregroundRank = 100
        )

        val decisions = CandidateSelectionPolicy.decide(listOf(background, modal))

        assertFalse(decisions.single { it.candidateId == "background" }.selected)
        assertTrue(decisions.single { it.candidateId == "modal" }.selected)
    }

    @Test
    fun `bounded active modal is valid structural ownership proof`() {
        val candidate = CandidateSceneGraphFuser().fuse(
            listOf(
                proposal(
                    id = "vlm-modal",
                    source = RegionProposalSource.MODAL_FOREGROUND,
                    bounds = PixelBounds(180, 360, 820, 1280),
                    type = CandidateRegionType.MODAL
                ).copy(
                    boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
                    foregroundRank = 100,
                    visualRoleSupported = true,
                    visualModalSupported = true,
                    visualForegroundSupported = true
                )
            )
        ).single()

        assertEquals(CandidateRegionType.MODAL, candidate.regionType)
        assertTrue(candidate.boundaryValidated)
        assertFalse(candidate.ownershipAmbiguous)
    }

    @Test
    fun `modal label without foreground rank is not ownership proof`() {
        val candidate = CandidateSceneGraphFuser().fuse(
            listOf(
                proposal(
                    id = "unranked-modal",
                    source = RegionProposalSource.MODAL_FOREGROUND,
                    bounds = PixelBounds(180, 360, 820, 1280),
                    type = CandidateRegionType.MODAL
                ).copy(foregroundRank = 0)
            )
        ).single()

        assertFalse(candidate.boundaryValidated)
        assertTrue(candidate.ownershipAmbiguous)
    }

    @Test
    fun `modal proof keeps its measured geometry when weaker peer overlaps`() {
        val modalBounds = PixelBounds(200, 400, 800, 1200)
        val candidate = CandidateSceneGraphFuser().fuse(
            listOf(
                proposal(
                    id = "broad-ocr",
                    source = RegionProposalSource.OCR_ANCHOR,
                    bounds = PixelBounds(160, 360, 840, 1240)
                ).copy(confidence = 0.98),
                proposal(
                    id = "vlm-modal",
                    source = RegionProposalSource.MODAL_FOREGROUND,
                    bounds = modalBounds,
                    type = CandidateRegionType.MODAL
                ).copy(
                    confidence = 0.9,
                    boundaryProvenance = setOf(RegionProposalSource.VISUAL_SURFACE.name),
                    foregroundRank = 100,
                    visualRoleSupported = true,
                    visualModalSupported = true,
                    visualForegroundSupported = true
                )
            )
        ).single()

        assertEquals(CandidateRegionType.MODAL, candidate.regionType)
        assertEquals(modalBounds, candidate.bounds)
        assertTrue(candidate.boundaryValidated)
    }

    @Test
    fun `fusion cannot replace structural outer geometry with a stronger internal box`() {
        val outerBounds = PixelBounds(20, 30, 270, 330)
        val envelope = PixelBounds(60, 80, 230, 290)
        val outer = proposal(
            id = "structural-outer",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = outerBounds
        ).copy(
            confidence = 0.80,
            surfaceComposition = CouponSurfaceComposition.FRAGMENT,
            requiredEnvelope = envelope
        )
        val internal = proposal(
            id = "legacy-internal",
            source = RegionProposalSource.VISUAL_SURFACE,
            bounds = PixelBounds(20, 70, 270, 270)
        ).copy(
            confidence = 0.95,
            surfaceComposition = CouponSurfaceComposition.FRAGMENT
        )

        val fused = CandidateSceneGraphFuser().fuse(listOf(internal, outer)).single()

        assertEquals(outerBounds, fused.bounds)
        assertTrue(fused.bounds.contains(envelope))
    }

    @Test
    fun `padding cannot cross neighboring candidate boundary`() {
        val owned = PixelBounds(100, 100, 400, 500)
        val neighbor = PixelBounds(405, 100, 800, 500)

        val padded = CropPaddingPolicy.padded(
            owned = owned,
            sourceWidth = 1000,
            sourceHeight = 1000,
            exclusionZones = listOf(neighbor),
            requestedPaddingPx = 30
        )

        assertEquals(405, padded.right)
        assertTrue(padded.right <= neighbor.left)
    }

    @Test
    fun `positive area overlap invalidates complete same plane peers`() {
        val first = fused("first", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(100, 100, 500, 500)
        )
        val second = fused("second", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(450, 100, 850, 500)
        )

        val isolated = invalidatePeerBoundaryOverlap(listOf(first, second))

        assertTrue(isolated.all { !it.boundaryValidated && it.ownershipAmbiguous })
        assertTrue(isolated.all { it.ownershipRejectionReason == PEER_BOUNDARY_OVERLAP })
    }

    @Test
    fun `final overlap check invalidates peers after measured refinement changes bounds`() {
        val firstBeforeRefinement = fused("first", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(100, 100, 400, 500)
        )
        val second = fused("second", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(450, 100, 850, 500)
        )
        val firstAfterRefinement = firstBeforeRefinement.copy(
            bounds = PixelBounds(100, 100, 500, 500)
        )

        val finalRegions = invalidatePeerBoundaryOverlap(
            listOf(firstAfterRefinement, second)
        )

        assertTrue(finalRegions.all { !it.boundaryValidated && it.ownershipAmbiguous })
        assertTrue(finalRegions.all {
            it.ownershipRejectionReason == PEER_BOUNDARY_OVERLAP
        })
    }

    @Test
    fun `edge touching complete peers retain ownership`() {
        val first = fused("first", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(100, 100, 500, 500)
        )
        val second = fused("second", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(500, 100, 900, 500)
        )

        assertTrue(invalidatePeerBoundaryOverlap(listOf(first, second)).all {
            it.boundaryValidated && !it.ownershipAmbiguous
        })
    }

    @Test
    fun `proven foreground modal may overlap a background surface`() {
        val background = fused("background", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(100, 100, 800, 800),
            foregroundRank = 100
        )
        val modal = fused("modal", CandidateCompleteness.COMPLETE).copy(
            bounds = PixelBounds(250, 250, 700, 650),
            regionType = CandidateRegionType.MODAL,
            foregroundRank = 100
        )

        assertTrue(invalidatePeerBoundaryOverlap(listOf(background, modal)).all {
            it.boundaryValidated && !it.ownershipAmbiguous
        })
    }

    @Test
    fun `overlapping exclusion makes padded crop impossible`() {
        val owned = PixelBounds(100, 100, 400, 500)
        val overlap = PixelBounds(399, 200, 700, 600)

        assertEquals(
            null,
            CropPaddingPolicy.paddedOrNull(
                owned,
                sourceWidth = 1000,
                sourceHeight = 1000,
                exclusionZones = listOf(overlap),
                requestedPaddingPx = 30
            )
        )
    }

    private fun proposal(
        id: String,
        source: RegionProposalSource,
        bounds: PixelBounds,
        type: CandidateRegionType = CandidateRegionType.CARD
    ) = RegionProposal(
        proposalId = id,
        source = source,
        bounds = bounds,
        regionType = type,
        completeness = CandidateCompleteness.COMPLETE,
        confidence = 0.9,
        boundarySupported = type != CandidateRegionType.FULL_IMAGE_SENTINEL,
        visualRoleSupported = type != CandidateRegionType.FULL_IMAGE_SENTINEL,
        directMeasurement = when (source) {
            RegionProposalSource.CONTOUR ->
                DirectGeometryMeasurement(RegionProposalSource.CONTOUR, bounds, "TEST_CONTOUR")
            RegionProposalSource.VISUAL_SURFACE ->
                DirectGeometryMeasurement(RegionProposalSource.VISUAL_SURFACE, bounds, "TEST_SURFACE")
            RegionProposalSource.MODAL_FOREGROUND ->
                DirectGeometryMeasurement(RegionProposalSource.VISUAL_SURFACE, bounds, "TEST_MODAL_SURFACE")
            RegionProposalSource.HYBRID_FUSED ->
                DirectGeometryMeasurement(RegionProposalSource.CONTOUR, bounds, "TEST_CONTOUR_FUSION")
            else -> null
        },
        surfaceComposition = if (type == CandidateRegionType.FULL_IMAGE_SENTINEL) {
            CouponSurfaceComposition.FRAGMENT
        } else {
            CouponSurfaceComposition.OUTER_SURFACE
        }
    )

    private fun fused(
        id: String,
        completeness: CandidateCompleteness
    ) = FusedCandidateRegion(
        candidateId = id,
        bounds = PixelBounds(100, 100, 500, 500),
        regionType = CandidateRegionType.CARD,
        completeness = completeness,
        sources = setOf(RegionProposalSource.CONTOUR, RegionProposalSource.OCR_ANCHOR),
        ocrSpanIds = emptySet(),
        foregroundRank = 0,
        boundaryConfidence = 0.95,
        boundaryValidated = true,
        ownershipAmbiguous = false,
        visualRoleSupported = true,
        surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE
    )
}
