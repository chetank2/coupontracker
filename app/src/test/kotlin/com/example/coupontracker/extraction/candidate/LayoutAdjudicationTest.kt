package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutAdjudicationTest {
    private val parser = LayoutAdjudicationJsonParser()

    @Test
    fun `layout prompts do not contain copyable example decisions`() {
        assertFalse(Regex("""\[\d+,\d+,\d+,\d+]""")
            .containsMatchIn(GemmaVisionPrompts.roughLayoutSeeds(8)))
        assertFalse(GemmaVisionPrompts.layoutAdjudication(listOf("R1", "R2")).contains("\"r\":\"COUPON\""))
    }

    @Test
    fun `rough recovery preserves existing crops and admits only independently proven additions`() {
        val existing = region().copy(boundaryValidated = true, ownershipAmbiguous = false)
        val sentinel = region().copy(
            candidateId = "sentinel",
            bounds = PixelBounds(0, 0, 400, 800),
            regionType = CandidateRegionType.FULL_IMAGE_SENTINEL,
            completeness = CandidateCompleteness.OCCLUDED
        )
        val adjacent = existing.copy(candidateId = "new", bounds = PixelBounds(10, 510, 300, 700))
        val overlap = adjacent.copy(candidateId = "overlap", bounds = PixelBounds(10, 200, 300, 640))
        val prior = listOf(existing, sentinel)

        assertEquals(prior, mergeRecoveredSurfaces(prior, emptyList()))
        assertEquals(prior, mergeRecoveredSurfaces(prior, listOf(overlap)))
        assertEquals(prior, mergeRecoveredSurfaces(prior, listOf(adjacent.copy(boundaryValidated = false))))
        assertEquals(prior + adjacent, mergeRecoveredSurfaces(prior, listOf(adjacent)))
    }

    @Test
    fun `strict parser accepts every supplied ID exactly once`() {
        val parsed = parser.parse(
            raw = """{"v":4,"p":[
                ["R2",false,"OCCLUDED",false,true],
                ["R1",true,"COMPLETE",true,false]
            ]}""",
            expectedProposalIds = setOf("R1", "R2")
        )

        assertEquals(
            listOf(
                ProposalAdjudication("R2", VisualRole.NON_COUPON, CandidateCompleteness.OCCLUDED, false, true, null),
                ProposalAdjudication("R1", VisualRole.COUPON, CandidateCompleteness.COMPLETE, true, false, null)
            ), parsed.proposals
        )
    }

    @Test
    fun `rows without confidence preserve both coupon and non coupon decisions`() {
        val measured = region().copy(surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE)
        val unrelated = measured.copy(candidateId = "unrelated", bounds = PixelBounds(10, 520, 300, 700))
        val regions = listOf(measured, unrelated)
        val proposals = regions.toGemmaAdjudicationProposals(400, 800)
        val parsed = parser.parse(
            """{"v":4,"p":[
                ["R1",true,"COMPLETE",true,false],
                ["R2",false,"COMPLETE",false,false]
            ]}""",
            setOf("R1", "R2")
        )
        parsed.proposals.forEach { assertNull(it.confidence) }
        val adjudicated = ProposalAdjudicationPolicy.apply(
            regions, proposals, parsed, corroboratedCouponIds = setOf(measured.candidateId)
        )
        val decisions = CandidateSelectionPolicy.decide(adjudicated)
        assertTrue(decisions.single { it.candidateId == measured.candidateId }.selected)
        assertEquals("NON_COUPON_REGION", decisions.single { it.candidateId == unrelated.candidateId }.reason)
    }

    @Test
    fun `only a JSON boolean or null can express the visible role`() {
        val request = """{"v":4,"p":[["R1",null,"COMPLETE",false,false]]}"""
        assertEquals(VisualRole.UNKNOWN, parser.parse(request, setOf("R1")).proposals.single().visualRole)
        assertFails { parser.parse(request.replace("null", "\"true\""), setOf("R1")) }
        assertFails { parser.parse(request.replace("null", "\"COUPON\""), setOf("R1")) }
    }

    @Test
    fun `malformed or mixed contracts reject the complete batch`() {
        val good = item("R1")
        val valid = item("R2")
        val legacy = """{"id":"R2","r":true,"c":"COMPLETE","f":false,"m":false}"""
        val ids = setOf("R1", "R2")
        for (invalid in listOf(
            legacy, """["R2",true,"COMPLETE",false]""", valid.replace("false", "null"),
            valid.replace("false", "\"false\""), valid.replace("COMPLETE", "UNKNOWN"),
            valid.replace("COMPLETE", "complete"), valid.replace("true", "1"),
            valid.replace("R2", "R1"), valid.replace("R2", "R3"),
            valid.dropLast(1) + ",0.9]"
        )) {
            assertFails { parser.parse("""{"v":4,"p":[$good,$invalid]}""", ids) }
        }
        assertFails { parser.parse("""{"v":3,"p":[$legacy]}""", setOf("R2")) }
        assertFails { parser.parse("""{"v":4,"v":4,"p":[$good,$valid]}""", ids) }
        assertFails { parser.parse("""{"v":"4","p":[$good,$valid]}""", ids) }
        assertFails { parser.parse("""{"v":4,"p":[$good,$valid],"q":1}""", ids) }
        assertFails { parser.parse(response("R1") + " trailing", setOf("R1")) }
    }

    @Test
    fun `compact response cost and partial labels are bounded`() {
        for ((count, previousBytes) in listOf(1 to 69, 4 to 237, 12 to 688)) {
            val ids = (1..count).map { "R$it" }
            val rows = ids.joinToString(",") { item(it) }
            val reply = """{"v":4,"p":[$rows]}"""
            assertTrue(reply.toByteArray().size < previousBytes)
            assertEquals(count, parser.parse(reply, ids.toSet()).proposals.size)
        }
        for (edge in CandidateCompleteness.entries) {
            val reply = response("R1").replace("COMPLETE", edge.name)
            assertEquals(edge, parser.parse(reply, setOf("R1")).proposals.single().completeness)
        }
    }

    @Test
    fun `fragment and mixed geometry select recovery instead of ID classification`() {
        val fragment = region().copy(surfaceComposition = CouponSurfaceComposition.FRAGMENT)
        val mixed = region().copy(
            candidateId = "mixed",
            surfaceComposition = CouponSurfaceComposition.MIXED
        )

        assertTrue(listOf(fragment, mixed).toGemmaAdjudicationProposals(400, 800).isEmpty())
        assertEquals(
            1,
            listOf(region().copy(surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE))
                .toGemmaAdjudicationProposals(400, 800)
                .size
        )
        assertTrue(
            listOf(region().copy(
                surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE,
                ownershipRejectionReason = PEER_BOUNDARY_OVERLAP
            )).toGemmaAdjudicationProposals(400, 800).isEmpty()
        )
    }

    @Test
    fun `unknown duplicate and missing IDs fail closed`() {
        assertFails {
            parser.parse("""{"v":1,"p":[${item("R1")}]}""", setOf("R1"))
        }
        assertFails {
            parser.parse(response("UNKNOWN"), setOf("R1"))
        }
        assertFails {
            parser.parse(
                """{"v":4,"p":[${item("R1")},${item("R1")}]}""",
                setOf("R1")
            )
        }
        assertFails {
            parser.parse(response("R1"), setOf("R1", "R2"))
        }
    }

    @Test
    fun `coordinates and exact coupon fields are forbidden`() {
        assertFails {
            parser.parse(
                """{"v":4,"p":[["R1",true,"COMPLETE",false,false,{"bounds":{"x":0}}]]}""",
                setOf("R1")
            )
        }
        assertFails {
            parser.parse(
                """{"v":4,"p":[["R1",true,"COMPLETE",false,false,{"redeemCode":"BAD"}]]}""",
                setOf("R1")
            )
        }
    }

    @Test
    fun `short stable proposal IDs do not depend on list ordering`() {
        val first = StableAdjudicationProposalIds.fromCandidateIds(
            listOf("candidate-b", "candidate-a")
        )
        val reordered = StableAdjudicationProposalIds.fromCandidateIds(
            listOf("candidate-a", "candidate-b")
        )

        assertEquals(first, reordered)
        assertEquals(2, first.values.toSet().size)
        assertEquals(setOf("R1", "R2"), first.values.toSet())
    }

    @Test
    fun `adjudication ranks measured geometry without changing bounds`() {
        val measured = region()
        val proposal = proposalFor(measured)
        val result = LayoutAdjudication(
            listOf(
                ProposalAdjudication(
                    proposalId = proposal.proposalId,
                    visualRole = VisualRole.COUPON,
                    completeness = CandidateCompleteness.COMPLETE,
                    foreground = true,
                    modal = true,
                    confidence = 0.9
                )
            )
        )

        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            result,
            corroboratedCouponIds = setOf(measured.candidateId)
        ).single()

        assertEquals(measured.bounds, adjudicated.bounds)
        assertEquals(CandidateRegionType.MODAL, adjudicated.regionType)
        assertEquals(CouponSurfaceComposition.OUTER_SURFACE, adjudicated.surfaceComposition)
        assertTrue(adjudicated.boundaryValidated)
        assertFalse(adjudicated.ownershipAmbiguous)
    }

    @Test
    fun `model confidence is diagnostic and cannot lower measured geometry trust`() {
        val measured = region().copy(boundaryConfidence = 0.82)
        val proposal = proposalFor(measured)
        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposal.proposalId,
                        VisualRole.COUPON,
                        CandidateCompleteness.COMPLETE,
                        foreground = true,
                        modal = true,
                        confidence = 0.01
                    )
                )
            ),
            corroboratedCouponIds = setOf(measured.candidateId)
        ).single()

        assertEquals(0.82, adjudicated.boundaryConfidence, 0.0)
        assertEquals(CandidateRegionType.MODAL, adjudicated.regionType)
        assertTrue(adjudicated.boundaryValidated)
    }

    @Test
    fun `visual result cannot upgrade a partial measured surface`() {
        val measured = region().copy(completeness = CandidateCompleteness.PARTIAL_BOTTOM)
        val proposal = proposalFor(measured)
        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposal.proposalId,
                        VisualRole.COUPON,
                        CandidateCompleteness.COMPLETE,
                        foreground = false,
                        modal = false,
                        confidence = 0.99
                    )
                )
            ),
            corroboratedCouponIds = setOf(measured.candidateId)
        ).single()

        assertEquals(CandidateCompleteness.PARTIAL_BOTTOM, adjudicated.completeness)
        assertFalse(adjudicated.boundaryValidated)
        assertTrue(adjudicated.ownershipAmbiguous)
        assertEquals(measured.surfaceComposition, adjudicated.surfaceComposition)
    }

    @Test
    fun `visual partial label cannot downgrade independently owned complete measurement`() {
        val measured = region().copy(boundaryValidated = true, ownershipAmbiguous = false)
        val proposal = proposalFor(measured)
        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposal.proposalId,
                        VisualRole.COUPON,
                        CandidateCompleteness.PARTIAL_BOTTOM,
                        foreground = false,
                        modal = false,
                        confidence = 0.99
                    )
                )
            )
        ).single()

        assertEquals(CandidateCompleteness.COMPLETE, adjudicated.completeness)
        assertTrue(adjudicated.boundaryValidated)
        assertFalse(adjudicated.ownershipAmbiguous)
    }

    @Test
    fun `an isolated rechecked closure can resolve a partial label only with local coupon proof`() {
        val measured = region().copy(surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE)
        val proposal = proposalFor(measured)
        val partial = ProposalAdjudication(
            proposal.proposalId, VisualRole.COUPON, CandidateCompleteness.PARTIAL_BOTTOM,
            foreground = false, modal = false, confidence = null
        )
        val ids = setOf(measured.candidateId)
        fun decide(region: FusedCandidateRegion, decision: ProposalAdjudication, evidence: Set<String>) =
            ProposalAdjudicationPolicy.apply(
                listOf(region), listOf(proposal), LayoutAdjudication(listOf(decision)), evidence, ids
            ).single()

        assertTrue(decide(measured, partial, ids).boundaryValidated)
        assertFalse(decide(measured, partial, emptySet()).boundaryValidated)
        assertFalse(decide(measured, partial.copy(completeness = CandidateCompleteness.OCCLUDED), ids).boundaryValidated)
        assertFalse(decide(measured.copy(completeness = CandidateCompleteness.PARTIAL_BOTTOM), partial, ids).boundaryValidated)
    }

    @Test
    fun `Gemma cannot newly admit a coupon without local offer and redemption evidence`() {
        val measured = region()
        val proposal = proposalFor(measured)
        val coupon = parser.parse(response(proposal.proposalId), setOf(proposal.proposalId))
        val adjudicated = ProposalAdjudicationPolicy.apply(listOf(measured), listOf(proposal), coupon).single()

        assertFalse(adjudicated.boundaryValidated)
        assertTrue(adjudicated.ownershipAmbiguous)
        assertFalse(CouponOcrRoleClassifier.hasOfferWithRedemptionArea("Folder name\nCANCEL\nOK"))
        assertFalse(CouponOcrRoleClassifier.hasOfferWithRedemptionArea("Flat ₹300 off\nValid till 31 May"))
        assertTrue(CouponOcrRoleClassifier.hasOfferWithRedemptionArea("Flat ₹300 off\nCollect now"))
    }

    @Test
    fun `local corroboration accepts priced and quantified benefits but excludes repeated footers`() {
        val price = "won a kettle at 1100\nDetails Shop now"
        assertTrue(CouponOcrRoleClassifier.hasOfferWithRedemptionArea(price))
        assertTrue(CouponOcrRoleClassifier.hasOfferWithRedemptionArea("2X speeds\nClaim now"))
        assertFalse(CouponOcrRoleClassifier.hasOfferWithRedemptionArea("Details Shop now\n$price"))
        assertFalse(CouponOcrRoleClassifier.hasOfferWithRedemptionArea("2X speeds\nFolder name\nOK"))
    }

    @Test
    fun `Gemma role cannot promote weak measured geometry`() {
        val measured = region().copy(boundaryConfidence = 0.5)
        val proposal = proposalFor(measured)
        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposal.proposalId,
                        VisualRole.COUPON,
                        CandidateCompleteness.COMPLETE,
                        foreground = false,
                        modal = false,
                        confidence = 0.99
                    )
                )
            )
        ).single()

        assertFalse(adjudicated.boundaryValidated)
        assertTrue(adjudicated.ownershipAmbiguous)
        assertEquals(measured.surfaceComposition, adjudicated.surfaceComposition)
    }

    @Test
    fun `high confidence coupon role cannot promote a hard rejected region`() {
        val measured = region().copy(
            ownershipRejectionReason = PEER_BOUNDARY_OVERLAP,
            surfaceComposition = CouponSurfaceComposition.FRAGMENT
        )
        val proposal = proposalFor(measured)

        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposal.proposalId,
                        VisualRole.COUPON,
                        CandidateCompleteness.COMPLETE,
                        foreground = false,
                        modal = false,
                        confidence = 0.99
                    )
                )
            )
        ).single()

        assertEquals(measured, adjudicated)
        assertEquals(PEER_BOUNDARY_OVERLAP, adjudicated.ownershipRejectionReason)
    }

    @Test
    fun `foreground modal role cannot promote a hard rejected region`() {
        val measured = region().copy(
            ownershipRejectionReason = PEER_BOUNDARY_OVERLAP,
            surfaceComposition = CouponSurfaceComposition.FRAGMENT
        )
        val proposal = proposalFor(measured)

        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposal.proposalId,
                        VisualRole.COUPON,
                        CandidateCompleteness.COMPLETE,
                        foreground = true,
                        modal = true,
                        confidence = 0.99
                    )
                )
            )
        ).single()

        assertEquals(measured, adjudicated)
        assertEquals(CandidateRegionType.CARD, adjudicated.regionType)
        assertEquals(0, adjudicated.foregroundRank)
    }

    @Test
    fun `unknown visual role cannot erase independently proven ownership`() {
        val measured = region().copy(boundaryValidated = true, ownershipAmbiguous = false)
        val proposal = proposalFor(measured)
        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposal.proposalId,
                        VisualRole.UNKNOWN,
                        CandidateCompleteness.COMPLETE,
                        foreground = false,
                        modal = false,
                        confidence = 0.99
                    )
                )
            )
        ).single()

        assertTrue(adjudicated.boundaryValidated)
        assertFalse(adjudicated.ownershipAmbiguous)
    }

    @Test
    fun `non coupon role cannot erase an independently proven complete bundle`() {
        val measured = region().copy(
            sources = setOf(
                RegionProposalSource.ISOLATED_FIELD_CLUSTER,
                RegionProposalSource.VISUAL_SURFACE
            ),
            boundaryOrigins = setOf(RegionProposalSource.VISUAL_SURFACE),
            boundaryValidated = true,
            ownershipAmbiguous = false
        )
        val proposal = proposalFor(measured)

        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposal.proposalId,
                        VisualRole.NON_COUPON,
                        CandidateCompleteness.COMPLETE,
                        foreground = false,
                        modal = false,
                        confidence = 0.99
                    )
                )
            )
        ).single()

        assertEquals(CandidateRegionType.CARD, adjudicated.regionType)
        assertTrue(adjudicated.boundaryValidated)
        assertFalse(adjudicated.ownershipAmbiguous)
    }

    @Test
    fun `non coupon role still rejects ordinary measured geometry`() {
        val measured = region().copy(boundaryValidated = true, ownershipAmbiguous = false)
        val proposal = proposalFor(measured)

        val adjudicated = ProposalAdjudicationPolicy.apply(
            listOf(measured),
            listOf(proposal),
            LayoutAdjudication(
                listOf(
                    ProposalAdjudication(
                        proposal.proposalId,
                        VisualRole.NON_COUPON,
                        CandidateCompleteness.COMPLETE,
                        foreground = false,
                        modal = false,
                        confidence = 0.99
                    )
                )
            )
        ).single()

        assertEquals(CandidateRegionType.NON_COUPON, adjudicated.regionType)
        assertFalse(adjudicated.boundaryValidated)
        assertTrue(adjudicated.ownershipAmbiguous)
    }

    private fun response(id: String): String = """{"v":4,"p":[${item(id)}]}"""

    private fun item(id: String): String =
        """["$id",true,"COMPLETE",false,false]"""

    private fun region() = FusedCandidateRegion(
        candidateId = "candidate-card-10-20-300-500",
        bounds = PixelBounds(10, 20, 300, 500),
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        sources = setOf(RegionProposalSource.CONTOUR),
        boundaryOrigins = setOf(RegionProposalSource.CONTOUR),
        ocrSpanIds = emptySet(),
        foregroundRank = 0,
        boundaryConfidence = 0.92,
        boundaryValidated = false,
        ownershipAmbiguous = true
    )

    private fun proposalFor(region: FusedCandidateRegion) = AdjudicationProposal(
        proposalId = StableAdjudicationProposalIds
            .fromCandidateIds(listOf(region.candidateId))
            .getValue(region.candidateId),
        candidateId = region.candidateId,
        normalizedBounds = NormalizedBounds(0.01, 0.01, 0.3, 0.5),
        directSources = region.boundaryOrigins,
        edgeCompleteness = region.completeness
    )

    private fun assertFails(block: () -> Unit) {
        assertTrue(runCatching(block).isFailure)
    }
}
