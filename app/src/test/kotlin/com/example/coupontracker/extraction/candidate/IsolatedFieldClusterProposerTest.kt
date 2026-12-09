package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class IsolatedFieldClusterProposerTest {
    private val proposer = IsolatedFieldClusterProposer()

    @Test
    fun `one coherent exact field cluster proposes only a non owning search seed`() {
        val proposal = proposer.propose(
            sourceWidth = 1080,
            sourceHeight = 2400,
            spans = listOf(
                span("Kapiva", 130, 760, 320, 820),
                span("Get Upto 40% Off", 50, 830, 880, 920),
                span("Code:", 160, 1010, 285, 1080),
                span("KAPW1M3LAFAHSE", 300, 1010, 790, 1080),
                span("BUY NOW", 390, 1120, 680, 1190),
                span("Expires on 31 May, 2025, 11:59 PM", 170, 1260, 900, 1330)
            ),
            evidenceId = { OcrEvidenceId.global("session", 2, it) }
        )

        assertNotNull(proposal)
        assertEquals(RegionProposalSource.ISOLATED_FIELD_CLUSTER, proposal!!.source)
        assertTrue(!proposal.boundarySupported)
        assertTrue(proposal.boundaryProvenance.isEmpty())
        assertEquals(6, proposal.ocrSpanIds.size)
        assertTrue(CandidateSceneGraphFuser().fuse(listOf(proposal)).isEmpty())
    }

    @Test
    fun `multiple labeled codes are never collapsed into one candidate`() {
        val proposal = proposer.propose(
            sourceWidth = 1080,
            sourceHeight = 2400,
            spans = listOf(
                span("Offer one", 80, 400, 500, 480),
                span("Code: FIRST50", 80, 550, 500, 620),
                span("Expires in 3 days", 80, 650, 500, 720),
                span("Offer two", 80, 1300, 500, 1380),
                span("Code: SECOND50", 80, 1450, 500, 1520),
                span("Expires in 6 days", 80, 1550, 500, 1620)
            ),
            evidenceId = { OcrEvidenceId.global("session", 2, it) }
        )

        assertNull(proposal)
    }

    @Test
    fun `unlabeled exact-looking text is not promoted to ownership proof`() {
        val proposal = proposer.propose(
            sourceWidth = 1080,
            sourceHeight = 2400,
            spans = listOf(
                span("Kapiva", 100, 700, 400, 760),
                span("KAPW1M3LAFAHSE", 100, 900, 700, 970),
                span("Expires on 31 May, 2025", 100, 1100, 800, 1170),
                span("BUY NOW", 100, 1250, 500, 1320)
            ),
            evidenceId = { OcrEvidenceId.global("session", 2, it) }
        )

        assertNull(proposal)
    }

    private fun span(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrTextSpan(text, Rect(left, top, right, bottom), 0.95f)
}
