package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.Color
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class PixelContentViewportPolicyTest {
    @Test
    fun `pixel edge chrome derives viewport and keeps both clipped peers as bottom exclusions`() {
        val bitmap = Bitmap.createBitmap(360, 760, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xffeeeeee.toInt())
        fill(bitmap, 0, 0, 360, 40, Color.WHITE)
        fill(bitmap, 0, 700, 360, 760, Color.BLACK)
        fill(bitmap, 20, 480, 170, 700, Color.WHITE)
        fill(bitmap, 190, 480, 340, 700, Color.WHITE)
        val viewport = PixelContentViewportPolicy.derive(bitmap)
        val seeds = listOf(
            SurfaceSearchSeed(PixelBounds(45, 540, 145, 650), emptySet()),
            SurfaceSearchSeed(PixelBounds(215, 540, 315, 650), emptySet())
        )

        val measured = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            ProposalContext(
                sessionId = "viewport",
                layoutRevision = 0,
                bitmap = bitmap,
                globalOcrSpans = emptyList(),
                hybridRegions = emptyList(),
                heuristicDetection = null,
                ocrOwnershipSeeds = seeds,
                contentViewport = viewport
            ),
            originalResolution = true
        ).proposals
        val composed = CouponSurfaceCompositionPolicy.compose(
            measured,
            emptyList(),
            bitmap.width,
            bitmap.height,
            viewport,
            emptyList()
        )

        assertEquals(PixelBounds(0, 40, 360, 700), viewport)
        assertEquals(2, composed.size)
        assertTrue(composed.toString(), composed.all {
            it.regionType == CandidateRegionType.PARTIAL_CARD
        })
        assertTrue(composed.toString(), composed.all {
            it.completeness == CandidateCompleteness.PARTIAL_BOTTOM
        })
        assertTrue(CandidateSelectionPolicy.decide(CandidateSceneGraphFuser().fuse(composed)).all {
            !it.selected && it.status.name == "PARTIAL_ONLY"
        })
    }

    private fun fill(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        color: Int
    ) {
        val width = right - left
        val row = IntArray(width) { color }
        repeat(bottom - top) { offset ->
            bitmap.setPixels(row, 0, width, left, top + offset, width, 1)
        }
    }
}
