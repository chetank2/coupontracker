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
    fun `strict parser accepts every supplied ID exactly once`() {
        val parsed = parser.parse(
            raw = """{"v":3,"p":[
                {"id":"R1","r":true,"c":"COMPLETE","f":true,"m":true,"q":0.91},
                {"id":"R2","r":false,"c":"OCCLUDED","f":false,"m":false,"q":0.88}
            ]}""",
            expectedProposalIds = setOf("R1", "R2")
        )

        assertEquals(setOf("R1", "R2"), parsed.proposals.map { it.proposalId }.toSet())
    }

    @Test
    fun `omitted and null confidence preserve both coupon and non coupon decisions`() {
        val measured = region().copy(surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE)
        val unrelated = measured.copy(candidateId = "unrelated", bounds = PixelBounds(10, 520, 300, 700))
        val regions = listOf(measured, unrelated)
        val proposals = regions.toGemmaAdjudicationProposals(400, 800)
        val parsed = parser.parse(
            """{"v":3,"p":[
                {"id":"R1","r":true,"c":"COMPLETE","f":true,"m":false},
                {"id":"R2","r":false,"c":"COMPLETE","f":false,"m":false,"q":null}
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
        val request = """{"v":3,"p":[{"id":"R1","r":null,"c":"COMPLETE","f":false,"m":false}]}"""
        assertEquals(VisualRole.UNKNOWN, parser.parse(request, setOf("R1")).proposals.single().visualRole)
        assertFails { parser.parse(request.replace("null", "\"true\""), setOf("R1")) }
        assertFails { parser.parse(request.replace("null", "\"COUPON\""), setOf("R1")) }
    }

    @Test
    fun `malformed modal flags preserve the positive role without granting foreground`() {
        val raw = """{"v":3,"p":[{"id":"R1","r":true,"c":"COMPLETE","f":"FOREGROUND","m":true}]}"""
        val parsed = parser.parse(raw, setOf("R1")).proposals.single()
        assertEquals(VisualRole.COUPON, parsed.visualRole)
        assertFalse(parsed.foreground)
        assertTrue(parsed.modal)
    }

    @Test
    fun `fragment and mixed geometry are excluded from ID classification`() {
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
    fun schemaRefusalsExposeOnlyABoundedReason() {
        fun refused(raw: String, reason: LayoutSchemaReason) {
            val error = runCatching { parser.parse(raw, setOf("R1")) }.exceptionOrNull()
            assertTrue(error is LayoutSchemaException)
            assertEquals(reason, (error as LayoutSchemaException).reason)
            assertEquals(reason.name, error.message)
        }
        val row = item("R1")
        val good = response("R1")
        refused("""{"v":3,"p":[],"unexpected":"secret"}""", LayoutSchemaReason.ROOT_KEYS)
        refused(good.replace("\"v\":3", "\"v\":2"), LayoutSchemaReason.VERSION)
        refused("""{"v":3,"p":{}}""", LayoutSchemaReason.ITEMS_TYPE)
        refused("""{"v":3,"p":[false]}""", LayoutSchemaReason.ITEM_TYPE)
        for (key in listOf("id", "r", "c", "f", "m")) {
            val missing = org.json.JSONObject(row).apply { remove(key) }
            refused("""{"v":3,"p":[$missing]}""", LayoutSchemaReason.MISSING_KEYS)
        }
        refused(good.replace("\"q\"", "\"secret\""), LayoutSchemaReason.EXTRA_KEYS)
        refused(response("secret"), LayoutSchemaReason.UNEXPECTED_ID)
        refused("""{"v":3,"p":[$row,$row]}""", LayoutSchemaReason.DUPLICATE_ID)
        refused("""{"v":3,"p":[]}""", LayoutSchemaReason.MISSING_ID)
        refused(good.replace("true", "\"secret\""), LayoutSchemaReason.ROLE_TYPE)
        refused(good.replace("COMPLETE", "secret"), LayoutSchemaReason.COMPLETENESS)
        for (edge in CandidateCompleteness.entries) {
            val parsed = parser.parse(good.replace("COMPLETE", edge.name), setOf("R1")).proposals.single()
            assertEquals(edge, parsed.completeness)
            assertFalse(parsed.foreground || parsed.modal)
        }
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
                """{"v":3,"p":[${item("R1")},${item("R1")}]}""",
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
                """{"v":3,"p":[{"id":"R1","r":true,"c":"COMPLETE","f":false,"m":false,"q":0.9,"bounds":{"x":0}}]}""",
                setOf("R1")
            )
        }
        assertFails {
            parser.parse(
                """{"v":3,"p":[{"id":"R1","r":true,"c":"COMPLETE","f":false,"m":false,"q":0.9,"redeemCode":"BAD"}]}""",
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

    private fun response(id: String): String = """{"v":3,"p":[${item(id)}]}"""

    private fun item(id: String): String =
        """{"id":"$id","r":true,"c":"COMPLETE","f":false,"m":false,"q":0.9}"""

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
