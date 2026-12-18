package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class RoughSeedSurfaceRefinerTest {
    @Test
    fun `rough coordinates remain only search hints for a measured surface`() {
        val bitmap = surfaceBitmap(240, 240, PixelBounds(20, 30, 220, 210))
        val transform = LayoutInferenceTransform(240, 240, 120, 120)
        val result = RoughSeedSurfaceRefiner.refine(
            bitmap = bitmap,
            transform = transform,
            seeds = listOf(
                RoughLayoutSeed(
                    seedId = "G1",
                    normalizedBounds = NormalizedBounds(0.12, 0.16, 0.88, 0.84)
                )
            ),
            ocrSpans = listOf(OcrTextSpan("Offer", Rect(80, 80, 150, 110), 0.9f)),
            evidenceId = { "span-$it" }
        )

        val proposal = result.proposals.single()
        assertTrue(proposal.bounds.left in 18..22)
        assertTrue(proposal.bounds.right in 218..222)
        assertTrue(proposal.bounds.top in 28..32)
        assertTrue(proposal.bounds.bottom in 208..212)
        assertEquals(RegionProposalSource.VISUAL_SURFACE, proposal.source)
        assertEquals(CandidateRegionType.CARD, proposal.regionType)
        assertFalse(proposal.visualRoleSupported)
        assertFalse(proposal.visualModalSupported)
        assertFalse(proposal.visualForegroundSupported)
        assertEquals(0, proposal.foregroundRank)
        assertEquals(setOf(RegionProposalSource.VISUAL_SURFACE.name), proposal.boundaryProvenance)
        assertEquals(RegionProposalSource.VISUAL_SURFACE, proposal.directMeasurement?.source)
        assertFalse(proposal.boundaryProvenance.contains(RegionProposalSource.GEMMA_LAYOUT.name))
        assertEquals(setOf("span-0"), proposal.ocrSpanIds)
        bitmap.recycle()
    }

    @Test
    fun `flat pixels cannot promote a rough seed into candidate geometry`() {
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GRAY)
        }
        val result = RoughSeedSurfaceRefiner.refine(
            bitmap,
            LayoutInferenceTransform(200, 200, 100, 100),
            listOf(
                RoughLayoutSeed(
                    "G1",
                    NormalizedBounds(0.2, 0.2, 0.8, 0.8)
                )
            ),
            emptyList()
        ) { "span-$it" }

        assertTrue(result.proposals.isEmpty())
        assertTrue(result.rejections.isNotEmpty())
        bitmap.recycle()
    }

    @Test
    fun `duplicate model seeds produce one measured proposal`() {
        val bitmap = surfaceBitmap(240, 240, PixelBounds(30, 40, 210, 200))
        val seed = RoughLayoutSeed(
            "G1",
            NormalizedBounds(0.16, 0.20, 0.84, 0.80)
        )
        val result = RoughSeedSurfaceRefiner.refine(
            bitmap,
            LayoutInferenceTransform(240, 240, 120, 120),
            listOf(seed, seed.copy(seedId = "G2")),
            emptyList()
        ) { "span-$it" }

        assertEquals(1, result.proposals.size)
        assertTrue(result.rejections.any {
            it.reason == SurfaceProposalRejectionReason.DUPLICATE_MEASUREMENT
        })
        bitmap.recycle()
    }

    @Test
    fun `an oversized outer hint prefers the nearby closed card over a distant enclosing panel`() {
        val bitmap = surfaceBitmap(400, 400, PixelBounds(50, 50, 350, 350))
        val pixels = IntArray(400 * 400)
        bitmap.getPixels(pixels, 0, 400, 0, 0, 400, 400)
        for (y in 85 until 315) for (x in 85 until 315) {
            pixels[y * 400 + x] = Color.DKGRAY
        }
        bitmap.setPixels(pixels, 0, 400, 0, 0, 400, 400)

        // An OCR component inside a panel still follows the outward-first search.
        val ocr = VisualSurfaceBoundaryDetector.detect(pixels, 400, 400, PixelBounds(80, 80, 320, 320))
        assertTrue(requireNotNull(ocr).bounds.left in 48..52)
        val rough = RoughSeedSurfaceRefiner.refine(
            bitmap, LayoutInferenceTransform(400, 400, 200, 200),
            listOf(RoughLayoutSeed("G1", NormalizedBounds(0.2, 0.2, 0.8, 0.8))),
            emptyList()
        ) { "span-$it" }
        val card = rough.proposals.single().bounds
        assertTrue(card.toString(), card.left in 83..87 && card.top in 83..87)
        assertTrue(card.toString(), card.right in 313..317 && card.bottom in 313..317)
        bitmap.recycle()
    }

    @Test
    fun `equidistant measured choices cannot establish a unique exterior`() {
        val seed = PixelBounds(25, 25, 175, 175)
        val alternatives = mapOf(
            SurfaceSide.LEFT to listOf(
                BoundaryPositionCandidate(20, 30.0),
                BoundaryPositionCandidate(30, 50.0, inwardFallback = true)
            ),
            SurfaceSide.RIGHT to listOf(BoundaryPositionCandidate(175, 40.0)),
            SurfaceSide.TOP to listOf(BoundaryPositionCandidate(25, 40.0)),
            SurfaceSide.BOTTOM to listOf(BoundaryPositionCandidate(175, 40.0))
        )
        assertEquals(null, SeedRelativeBoundarySelector.select(
            seed, alternatives, qualifies = { true }, requireUniqueNearest = true
        ))
    }

    @Test
    fun `a partial surface cannot borrow a closing edge from a neighboring card`() {
        val bitmap = surfaceBitmap(320, 480, PixelBounds(30, 0, 290, 180))
        val pixels = IntArray(320 * 480)
        bitmap.getPixels(pixels, 0, 320, 0, 0, 320, 480)
        for (y in 215 until 445) for (x in 30 until 290) pixels[y * 320 + x] = Color.WHITE
        bitmap.setPixels(pixels, 0, 320, 0, 0, 320, 480)
        val rough = RoughSeedSurfaceRefiner.refine(
            bitmap, LayoutInferenceTransform(320, 480, 160, 240),
            listOf(RoughLayoutSeed("G1", NormalizedBounds(0.1, 0.01, 0.9, 0.39))),
            emptyList()
        ) { "span-$it" }
        assertTrue(rough.proposals.isEmpty())
        bitmap.recycle()
    }

    @Test
    fun `rough refinement cannot close a card at an inset button edge`() {
        val bitmap = surfaceBitmap(360, 360, PixelBounds(30, 30, 330, 330))
        val pixels = IntArray(360 * 360)
        bitmap.getPixels(pixels, 0, 360, 0, 0, 360, 360)
        for (y in 300 until 318) for (x in 54 until 306) pixels[y * 360 + x] = Color.DKGRAY
        bitmap.setPixels(pixels, 0, 360, 0, 0, 360, 360)
        val result = RoughSeedSurfaceRefiner.refine(
            bitmap, LayoutInferenceTransform(360, 360, 360, 360),
            listOf(RoughLayoutSeed("G1", NormalizedBounds(0.08, 0.08, 0.92, 0.88))),
            emptyList()
        ) { "span-$it" }
        val card = result.proposals.single().bounds
        assertTrue(card.toString(), card.bottom in 328..332)
        bitmap.recycle()
    }

    private fun surfaceBitmap(width: Int, height: Int, surface: PixelBounds): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height) { 0xff101010.toInt() }
        for (y in surface.top until surface.bottom) for (x in surface.left until surface.right) {
            pixels[y * width + x] = 0xfff4f4f4.toInt()
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }
}
