package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs
import kotlin.math.sqrt

internal fun drawTicket(
    bitmap: Bitmap, slope: Double, cx: Int, cy: Int, width: Int, height: Int,
    ink: Int = -1, doubleOutline: Boolean = false
) {
    val cos = 1 / sqrt(1 + slope * slope)
    val pixels = IntArray(bitmap.width * bitmap.height) { i ->
        val x = i % bitmap.width - cx
        val y = i / bitmap.width - cy
        val inset = minOf(width / 2 - abs((x + y * slope) * cos), height / 2 - abs((y - x * slope) * cos))
        if (inset >= 0 && (!doubleOutline || inset !in 5.0..14.0)) ink else 0xff101010.toInt()
    }
    bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
}

@RunWith(RobolectricTestRunner::class)
class ClosedCouponContourProposerTest {
    private val offer = OcrTextSpan("50% off", Rect(205, 316, 301, 344), 1f)
    private val code = OcrTextSpan("Use code - GIFT", Rect(202, 362, 311, 386), 1f)
    private val action = code.copy(text = "Redeem now")
    private val labels = listOf(offer, code)

    private fun proposal(
        spans: List<OcrTextSpan> = labels,
        previous: FusedCandidateRegion? = null,
        viewport: PixelBounds = PixelBounds(0, 0, 500, 700),
        beside: FusedCandidateRegion? = null,
        draw: (Bitmap) -> Unit = { drawTicket(it, 0.0, 250, 350, 300, 190) }
    ): FusedCandidateRegion? {
        val image = Bitmap.createBitmap(500, 700, Bitmap.Config.ARGB_8888)
        return try {
            draw(image)
            val context = ProposalContext("s", 0, image, spans, emptyList(), null, contentViewport = viewport)
            if (beside == null) ClosedCouponContourProposer.propose(context, previous)
            else ClosedCouponContourProposer.proposeBeside(context, beside)
        } finally {
            image.recycle()
        }
    }

    @Test fun measuredOuterBorderUsesOriginalAxesAndOneUnownedOrigin() {
        for (slope in listOf(0.0, -0.12, 0.15)) {
            val r = requireNotNull(proposal { drawTicket(it, slope, 250, 350, 300, 190, doubleOutline = true) }) {
                "no measurement at slope $slope"
            }
            val dx = ((150 + 95 * abs(slope)) / sqrt(1 + slope * slope)).toInt()
            val dy = ((95 + 150 * abs(slope)) / sqrt(1 + slope * slope)).toInt()
            val expected = PixelBounds(250 - dx, 350 - dy, 250 + dx, 350 + dy)
            assertTrue(r.bounds.toString(), r.bounds.contains(expected, 4) && expected.contains(r.bounds, 4))
            assertEquals(setOf(RegionProposalSource.VISUAL_SURFACE), r.boundaryOrigins)
            assertFalse(r.boundaryValidated)
            assertTrue(r.ownershipAmbiguous)
            assertNull(r.measuredClosure)
            assertTrue(CandidateSelectionPolicy.decide(listOf(r)).none { it.selected })
        }
        val shifted = proposal(listOf(offer, action)) {
            drawTicket(it, 0.08, 274, 328, 264, 164, 0xff42887a.toInt())
        }
        assertTrue(requireNotNull(shifted).bounds.contains(PixelBounds(165, 268, 375, 385)))
    }

    @Test fun weakCardMustShareTheSameAnchorsAndCannotBeReused() {
        val old = requireNotNull(proposal())
        assertNull(proposal(previous = old))
        assertNull(proposal(previous = old.copy(bounds = PixelBounds(170, 310, 318, 378))))
        assertNull(proposal(previous = old.copy(bounds = PixelBounds(170, 310, 318, 392), ocrSpanIds = setOf("foreign"))))
        val shared = old.copy(bounds = PixelBounds(170, 310, 318, 392))
        assertNull(proposal(listOf(offer, action), shared))
        assertEquals(old, proposal(previous = shared))
    }

    @Test fun separateTiltedTicketHasAnIndependentStableIdentityAndLocalAnchors() {
        val peer = requireNotNull(proposal()).copy(
            candidateId = "upper", bounds = PixelBounds(70, 40, 405, 181), ocrSpanIds = setOf("unrelated")
        )
        for (sign in listOf(-1, 1)) {
            val spans = labels + action.copy(boundingBox = Rect(82, 70, 134, 96))
            val draw = { bitmap: Bitmap ->
                drawTicket(bitmap, sign * 0.11, 250 + 9 * sign, 350 - 7 * sign, 295 + sign * 21, 187, doubleOutline = true)
            }
            val result = requireNotNull(proposal(spans, beside = peer, draw = draw))
            assertEquals(result, proposal(spans, beside = peer, draw = draw))
            assertTrue(result.candidateId != peer.candidateId)
            assertTrue(result.ocrSpanIds.intersect(peer.ocrSpanIds).isEmpty())
            assertFalse(CandidateSelectionPolicy.decide(listOf(peer, result)).any { it.selected })
        }
    }

    @Test fun adjacentPanelCannotDonateOrCompeteForASeparateRedemption() {
        val ticket = requireNotNull(proposal())
        val peer = ticket.copy(candidateId = "peer", bounds = PixelBounds(68, 42, 438, 184), ocrSpanIds = emptySet())
        val peerOffer = offer.copy(boundingBox = Rect(85, 70, 210, 100))
        val peerCode = code.copy(boundingBox = Rect(86, 115, 224, 145))
        val peerAction = action.copy(boundingBox = peerCode.boundingBox)
        val weakBanner = listOf(peerOffer.copy(text = "Discount"), peerAction.copy(text = "Shop now"))
        assertEquals(ticket, proposal(labels + weakBanner, beside = peer))
        for (spans in listOf(
            listOf(offer, action), listOf(offer, peerCode), listOf(peerOffer, code),
            labels + peerCode, labels + listOf(peerOffer, peerAction),
            labels + peerCode.copy(text = "Enter coupon code"), labels + peerCode.copy(text = "XY12345")
        )) assertNull(proposal(spans, beside = peer))
        assertNull(proposal(labels + listOf(
            peerOffer.copy(boundingBox = Rect(85, 510, 201, 544)),
            peerAction.copy(boundingBox = Rect(85, 565, 196, 587))
        ), beside = peer))
        assertNull(proposal(beside = peer.copy(candidateId = ticket.candidateId)))
        assertNull(proposal(beside = peer.copy(ocrSpanIds = ticket.ocrSpanIds)))
        assertNull(proposal(beside = peer, viewport = PixelBounds(0, 260, 500, 700)))
        for (gap in listOf(-1, 0, 7, 8)) {
            assertNull(proposal(beside = peer.copy(bounds = peer.bounds.copy(bottom = ticket.bounds.top - gap))))
        }
        val top = ticket.bounds.top
        assertNull(proposal(labels + code.copy(text = "Other", boundingBox = Rect(98, top - 7, 166, top - 2)), beside = peer))
    }

    @Test fun tiltedWordElementsRetainTheirSourceIndexesAndRefuseAPeerToken() {
        val words = listOf(
            OcrTextSpan("Flat", Rect(180, 290, 234, 306), 1f),
            OcrTextSpan("₹220", Rect(174, 325, 229, 353), 1f),
            OcrTextSpan("off", Rect(234, 317, 282, 344), 1f),
            OcrTextSpan("Use", Rect(164, 378, 205, 400), 1f),
            OcrTextSpan("code-", Rect(207, 374, 255, 394), 1f),
            OcrTextSpan("BONUS", Rect(259, 369, 317, 390), 1f)
        )
        val draw = { image: Bitmap -> drawTicket(image, -0.1, 250, 350, 300, 190) }
        val largeOffer = words.toMutableList().also {
            it[0] = it[0].copy(boundingBox = Rect(191, 271, 258, 288))
            it[1] = it[1].copy(boundingBox = Rect(150, 298, 235, 378))
            it[2] = it[2].copy(boundingBox = Rect(239, 294, 329, 370))
        }
        assertTrue(proposal(largeOffer, draw = draw) != null)
        val result = requireNotNull(proposal(words, draw = draw))
        assertTrue((3..5).all { OcrEvidenceId.global("s", 0, it) in result.ocrSpanIds })
        assertNull(proposal(words.dropLast(1), draw = draw))
        assertNull(proposal(words.dropLast(1) + words.last().copy(boundingBox = Rect(332, 370, 387, 393)), draw = draw))
        val splitAction = listOf(words[3].copy(text = "Redeem"), words[4].copy(text = "now"))
        assertTrue(proposal(words.take(3) + splitAction, draw = draw) != null)
    }

    @Test fun invalidOrCompetingAnchorsNeverLocateATicket() {
        val expiry = code.copy(text = "Expires 1 Dec 2030")
        for (rows in listOf(
            listOf(code), listOf(offer), listOf(offer, expiry),
            listOf(offer, code.copy(text = "Use code: ")), listOf(offer, code.copy(text = "Redeem code:")),
            labels + code.copy(text = "AB12345"),
            listOf(offer, action, action.copy(boundingBox = Rect(200, 390, 300, 416))),
            listOf(offer, action, code.copy(text = "Enter coupon code")),
            listOf(offer, code.copy(boundingBox = Rect(220, 319, 303, 345))),
            labels + code.copy(text = "Redeem code: OTHER", boundingBox = Rect(120, 390, 320, 416)),
            labels + offer.copy(text = "10% off", boundingBox = Rect(205, 275, 315, 296))
        )) assertNull(proposal(rows))
    }

    @Test fun outerConflictCannotLeaveOnlyAnInnerPanelEligible() {
        val extra = code.copy(text = "Redeem code: OTHER", boundingBox = Rect(161, 262, 288, 268))
        assertNull(proposal(labels + extra) {
            drawTicket(it, 0.0, 250, 350, 300, 190, doubleOutline = true)
        })
    }

    @Test fun clippedContinuedOpenOrContaminatedBordersAreExcluded() {
        assertNull(proposal(viewport = PixelBounds(0, 260, 500, 700)))
        assertNull(proposal {
            drawTicket(it, 0.0, 250, 350, 300, 190, doubleOutline = true)
            it.setPixels(IntArray(10 * 170) { 0xff101010.toInt() }, 0, 10, 396, 265, 10, 170)
        })
        assertNull(proposal { drawTicket(it, 0.0, 250, 350, 490, 690) })
        assertNull(proposal { drawTicket(it, 0.0, 185, 350, 390, 240) })
        assertNull(proposal {
            drawTicket(it, 0.0, 250, 350, 300, 190)
            it.setPixels(IntArray(40 * 170) { 0xff101010.toInt() }, 0, 40, 374, 265, 40, 170)
        })
        assertNull(proposal {
            drawTicket(it, 0.0, 250, 350, 300, 190)
            for (x in listOf(100, 395)) it.setPixels(IntArray(6 * 60) { -1 }, 0, 6, x, 440, 6, 60)
        })
        assertNull(proposal(labels + code.copy(text = "Other", boundingBox = Rect(89, 241, 102, 250))) {
            drawTicket(it, -0.15, 250, 350, 300, 190)
        })
    }
}
