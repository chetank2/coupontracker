package com.example.coupontracker.extraction.ownership

import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CouponFieldCandidateExtractorTest {

    private val extractor = CouponFieldCandidateExtractor()

    @Test
    fun `extracts ranked field candidates with OCR span evidence`() {
        val candidates = extractor.extract(
            listOf(
                group(
                    spans = listOf(
                        span("LENSKART", 100, 100, 300, 140),
                        span("Free Home Eye Test", 100, 180, 420, 220),
                        span("Code: SAVE20", 100, 260, 320, 300),
                        span("Expires in 2 days", 100, 340, 360, 380),
                        span("Copy Code", 100, 420, 260, 460)
                    )
                )
            )
        )

        val store = candidates.first { it.field == CouponFieldType.STORE }
        val code = candidates.first { it.field == CouponFieldType.CODE }
        val expiry = candidates.first { it.field == CouponFieldType.EXPIRY }
        val description = candidates.first { it.field == CouponFieldType.DESCRIPTION }

        assertEquals("LENSKART", store.text)
        assertEquals("group_1", store.sourceGroupId)
        assertEquals(listOf("LENSKART"), store.ocrSpans.map { it.text })
        assertEquals(1, store.supportCount)
        assertNull(store.rejectionReason)
        assertEquals("owned_store_line", store.strategyId)
        assertEquals(CouponCandidateTrust.PRIMARY_ELIGIBLE, store.trust)
        assertEquals("first_owned_non_noise_line", store.evidenceKind)

        assertEquals("SAVE20", code.text)
        assertTrue(code.exactCodeEvidence)
        assertEquals(listOf("Code: SAVE20"), code.ocrSpans.map { it.text })
        assertFalse(code.ambiguous)
        assertEquals("code_line", code.strategyId)
        assertEquals(CouponCandidateTrust.PRIMARY_ELIGIBLE, code.trust)
        assertEquals("labeled_line", code.evidenceKind)

        assertEquals("Expires in 2 days", expiry.text)
        assertEquals("owned_expiry_line", expiry.strategyId)
        assertEquals(CouponCandidateTrust.PRIMARY_ELIGIBLE, expiry.trust)
        assertEquals("owned_expiry_text", expiry.evidenceKind)
        assertEquals("Free Home Eye Test", description.text)
        assertEquals("owned_offer_line", description.strategyId)
        assertEquals(CouponCandidateTrust.PRIMARY_ELIGIBLE, description.trust)
        assertEquals("owned_offer_text", description.evidenceKind)
    }

    @Test
    fun `no-code candidate keeps supporting span and review rejection reason`() {
        val candidates = extractor.extract(
            listOf(
                group(
                    spans = listOf(
                        span("LENSKART", 100, 100, 300, 140),
                        span("Free Home Eye Test", 100, 180, 420, 220),
                        span("NO CODE NEEDED", 100, 260, 360, 300)
                    )
                )
            )
        )

        val code = candidates.first { it.field == CouponFieldType.CODE }

        assertEquals("NO CODE NEEDED", code.text)
        assertEquals(listOf("NO CODE NEEDED"), code.ocrSpans.map { it.text })
        assertEquals(1, code.supportCount)
        assertEquals("no_code_required", code.rejectionReason)
        assertFalse(code.exactCodeEvidence)
        assertEquals("no_code_state", code.strategyId)
        assertEquals(CouponCandidateTrust.REVIEW_ONLY, code.trust)
        assertEquals("no_code_phrase", code.evidenceKind)
    }

    @Test
    fun `ambiguous ownership group marks all candidates rejected`() {
        val candidates = extractor.extract(
            listOf(
                group(
                    ambiguous = true,
                    ownershipConfidence = 0.49f,
                    spans = listOf(
                        span("LENSKART", 100, 100, 300, 140),
                        span("Free Home Eye Test", 100, 180, 420, 220),
                        span("Code: SAVE20", 100, 260, 320, 300)
                    )
                )
            )
        )

        assertTrue(candidates.isNotEmpty())
        assertTrue(candidates.all { it.ambiguous })
        assertTrue(candidates.all { it.rejectionReason == "ambiguous_ownership_group" })
    }

    @Test
    fun `mixed owned groups keep code candidates scoped to source group`() {
        val candidates = extractor.extract(
            listOf(
                group(
                    groupId = "group_be10x",
                    spans = listOf(
                        span("BE 10X", 100, 100, 300, 140),
                        span("Free AI Webinar", 100, 180, 420, 220),
                        span("NO CODE NEEDED", 100, 260, 360, 300)
                    )
                ),
                group(
                    groupId = "group_mmt",
                    spans = listOf(
                        span("MAKEMYTRIP FLIGHTS", 100, 500, 520, 540),
                        span("Flat 15% off", 100, 580, 420, 620),
                        span("FLYMART", 100, 660, 300, 700),
                        span("Book Now", 100, 740, 300, 780)
                    )
                )
            )
        )

        val noCode = candidates.first { it.field == CouponFieldType.CODE && it.sourceGroupId == "group_be10x" }
        val exactCode = candidates.first { it.field == CouponFieldType.CODE && it.sourceGroupId == "group_mmt" }

        assertEquals("NO CODE NEEDED", noCode.text)
        assertEquals("no_code_state", noCode.strategyId)
        assertEquals(CouponCandidateTrust.REVIEW_ONLY, noCode.trust)
        assertEquals("FLYMART", exactCode.text)
        assertEquals("foreground_modal_alpha", exactCode.strategyId)
        assertEquals(CouponCandidateTrust.PRIMARY_ELIGIBLE, exactCode.trust)
        assertTrue(exactCode.exactCodeEvidence)
    }

    private fun group(
        groupId: String = "group_1",
        spans: List<OcrTextSpan>,
        ambiguous: Boolean = false,
        ownershipConfidence: Float = 0.82f
    ): CouponOwnershipGroup {
        return CouponOwnershipGroup(
            groupId = groupId,
            bounds = Rect(80, 80, 500, 500),
            ocrSpans = spans,
            groupType = CouponGroupType.CARD,
            signal = CouponOwnershipSignal.VLM_LAYOUT,
            couponLikeScore = 82,
            ownershipConfidence = ownershipConfidence,
            proofReason = "layout_region_vlm",
            ambiguous = ambiguous
        )
    }

    private fun span(text: String, left: Int, top: Int, right: Int, bottom: Int): OcrTextSpan {
        return OcrTextSpan(
            text = text,
            boundingBox = Rect(left, top, right, bottom),
            confidence = 0.95f
        )
    }
}
