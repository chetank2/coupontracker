package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutAdjudicationTest {
    private val parser = LayoutAdjudicationJsonParser()

    @Test
    fun `strict parser accepts every supplied ID exactly once`() {
        val parsed = parser.parse(
            raw = """{"proposals":[
                {"id":"R1","role":"COUPON","completeness":"COMPLETE","foreground":true,"modal":true,"confidence":0.91},
                {"id":"R2","role":"NON_COUPON","completeness":"OCCLUDED","foreground":false,"modal":false,"confidence":0.88}
            ]}""",
            expectedProposalIds = setOf("R1", "R2")
        )

        assertEquals(setOf("R1", "R2"), parsed.proposals.map { it.proposalId }.toSet())
    }

    @Test
    fun `unknown duplicate and missing IDs fail closed`() {
        assertFails {
            parser.parse(response("UNKNOWN"), setOf("R1"))
        }
        assertFails {
            parser.parse(
                """{"proposals":[${item("R1")},${item("R1")}]}""",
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
                """{"proposals":[{"id":"R1","role":"COUPON","completeness":"COMPLETE","foreground":false,"modal":false,"confidence":0.9,"bounds":{"x":0}}]}""",
                setOf("R1")
            )
        }
        assertFails {
            parser.parse(
                """{"proposals":[{"id":"R1","role":"COUPON","completeness":"COMPLETE","foreground":false,"modal":false,"confidence":0.9,"redeemCode":"BAD"}]}""",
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
            result
        ).single()

        assertEquals(measured.bounds, adjudicated.bounds)
        assertEquals(CandidateRegionType.MODAL, adjudicated.regionType)
        assertTrue(adjudicated.boundaryValidated)
        assertFalse(adjudicated.ownershipAmbiguous)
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
            )
        ).single()

        assertEquals(CandidateCompleteness.PARTIAL_BOTTOM, adjudicated.completeness)
        assertFalse(adjudicated.boundaryValidated)
        assertTrue(adjudicated.ownershipAmbiguous)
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

    private fun response(id: String): String = """{"proposals":[${item(id)}]}"""

    private fun item(id: String): String =
        """{"id":"$id","role":"COUPON","completeness":"COMPLETE","foreground":false,"modal":false,"confidence":0.9}"""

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
