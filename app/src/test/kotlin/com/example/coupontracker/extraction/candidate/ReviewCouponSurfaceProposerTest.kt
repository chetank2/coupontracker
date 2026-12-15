package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

internal fun Bitmap.paintBox(x: Int, y: Int, w: Int, h: Int, color: Int) {
    setPixels(IntArray(w * h) { color }, 0, w, x, y, w, h)
}

internal fun drawReviewPanel(
    image: Bitmap, attached: Boolean, scale: Int = 1, shift: Int = 0, wrapper: Boolean = false
) {
    image.eraseColor(0xff101010.toInt())
    if (wrapper) image.paintBox(12, 32, 296, 576, 0xff454545.toInt())
    image.paintBox(40 * scale, 160 * scale + shift, 240 * scale, 160 * scale,
        if (scale == 1) -1 else 0xff7ee8f8.toInt())
    image.paintBox(40 * scale, (if (attached) 320 else 362) * scale + shift,
        240 * scale, 52 * scale, 0xffdb8052.toInt())
}

internal val reviewLabels = listOf(
    OcrTextSpan("Flat 50% off", Rect(82, 210, 230, 236), 1f),
    OcrTextSpan("Expires 31 Dec 2027", Rect(62, 330, 236, 350), 1f),
    OcrTextSpan("Collect now", Rect(100, 374, 220, 399), 1f)
)

@RunWith(RobolectricTestRunner::class)
class ReviewCouponSurfaceProposerTest {
    private val divider = FusedCandidateRegion(
        "prior", PixelBounds(40, 160, 280, 320), CandidateRegionType.MODAL, CandidateCompleteness.COMPLETE,
        setOf(RegionProposalSource.VISUAL_SURFACE), setOf(RegionProposalSource.VISUAL_SURFACE),
        emptySet(), 0, 1.0, true, true, surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE
    )
    private val dated = reviewLabels.take(2)

    private fun measure(
        labels: List<OcrTextSpan>, attached: Boolean = false, scale: Int = 1, shift: Int = 0,
        prior: FusedCandidateRegion? = if (attached) divider else null,
        wrapper: Boolean = false, edit: (Bitmap) -> Unit = {}
    ): FusedCandidateRegion? {
        val image = Bitmap.createBitmap(320 * scale, 640 * scale, Bitmap.Config.ARGB_8888)
        try {
            drawReviewPanel(image, attached, scale, shift, wrapper)
            edit(image)
            val spans = labels.map {
                val r = it.boundingBox
                it.copy(boundingBox = Rect(r.left * scale, r.top * scale + shift, r.right * scale, r.bottom * scale + shift))
            }
            val viewport = if (wrapper) PixelBounds(0, 30, 320, 610) else PixelBounds(0, 0, image.width, image.height)
            val ctx = ProposalContext("s", 0, image, spans, emptyList(), null, contentViewport = viewport)
            return ReviewCouponSurfaceProposer.propose(ctx, prior)
        } finally {
            image.recycle()
        }
    }

    @Test fun stripAndSeparatedActionAreOnlyUnownedSuggestionsIncludingWordOcr() {
        for (attached in listOf(true, false)) {
            val lines = if (attached) dated else reviewLabels
            val words = lines.flatMap { line ->
                val r = line.boundingBox
                val tokens = line.text.split(" ")
                val unit = r.width() / tokens.size
                tokens.mapIndexed { i, word ->
                    OcrTextSpan(word, Rect(r.left + unit * i, r.top, r.left + unit * (i + 1) - 2, r.bottom), 1f)
                }
            }
            for (labels in listOf(lines, words)) {
                val candidate = requireNotNull(measure(labels, attached)) { "attached=$attached n=${labels.size}" }
                assertTrue(candidate.bounds.contains(PixelBounds(40, 160, 280, if (attached) 372 else 414)))
                assertTrue(candidate.ownershipAmbiguous)
                assertFalse(candidate.boundaryValidated)
                assertNull(candidate.measuredClosure)
                assertFalse(CandidateSelectionPolicy.decide(listOf(candidate)).single().selected)
            }
        }
    }

    @Test fun panelCanMoveResizeChangeColorAndUseOtherStandaloneActions() {
        for (cta in listOf("Claim", "Redeem", "Shop now")) {
            val candidate = requireNotNull(measure(dated + reviewLabels.last().copy(text = cta), scale = 2, shift = 101))
            assertTrue(candidate.bounds.contains(PixelBounds(80, 421, 560, 929), 4))
        }
    }

    @Test fun noGroupingAcrossFormsCompetingOffersAmbiguousGapsAndUnrelatedPaddedText() {
        assertNull(measure(dated))
        assertNull(measure(reviewLabels.drop(1)))
        assertNull(measure(reviewLabels - reviewLabels[1]))
        assertNull(measure(dated + reviewLabels.last().copy(text = "Read now")))
        for (suffix in listOf("31 Maybe", "31 Dec 2027 free shipping", "00/00/2027")) {
            assertNull(measure(listOf(reviewLabels.first(), reviewLabels[1].copy(text = "Expires $suffix"),
                reviewLabels.last())))
        }
        assertNull(measure(reviewLabels + OcrTextSpan("Terms", Rect(89, 415, 152, 427), 1f)))
        for (text in listOf("Enter code", "Free delivery", "Terms apply", "Claim now", "Expires 15 Jan")) {
            val top = if (text.startsWith("Expires")) 323 else 255
            assertNull(text, measure(reviewLabels + OcrTextSpan(text, Rect(65, top, 203, top + 12), 1f)))
        }
        assertNull(measure(reviewLabels) { it.paintBox(0, 362, 200, 52, -1) })
        assertNull(measure(reviewLabels + OcrTextSpan("30% off", Rect(60, 531, 148, 553), 1f)) {
            it.paintBox(40, 492, 240, 148, -1)
        })
    }

    @Test fun ordinaryExpiryDetachedFooterOrMissingDividerDoesNotProveAnExtension() {
        assertNull(measure(dated, true, prior = null))
        assertNull(measure(dated, true, prior = divider.copy(bounds = PixelBounds(40, 160, 280, 273))))
        assertNull(measure(dated, true) { it.paintBox(40, 320, 240, 52, -1) })
        assertNull(measure(dated, true) { it.paintBox(40, 320, 240, 8, 0xff101010.toInt()) })
        assertNull(measure(dated, true) { it.paintBox(40, 372, 240, 268, -1) })
    }

    @Test fun onlyNavigationWithNoOtherOfferCanExplainAFullHeightBackdrop() {
        val ui = listOf(OcrTextSpan("Share", Rect(80, 411, 140, 432), 1f),
            OcrTextSpan("View menu", Rect(75, 484, 165, 500), 1f))
        assertNull(measure(dated, true, wrapper = true))
        assertNull(measure(dated + ui.take(1), true, wrapper = true))
        requireNotNull(measure(dated + ui, true, wrapper = true))
        for (text in listOf("You won free shipping!", "15% off", "Use code: ABC", "Expires 25 Jul")) {
            assertNull(text, measure(dated + ui + OcrTextSpan(text, Rect(62, 86, 241, 114), 1f), true, wrapper = true))
        }
    }
}
