package com.example.couponprototype

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SurfaceClosureVerifierTest {
    private val box = Rect(20, 20, 80, 80)

    @Test fun innerFragmentPrecedesEdgesAndTopFailureSkipsOtherSides() {
        var reads = 0
        val verifier = SurfaceClosureVerifier(100, 100, 1) { _, _ -> reads++; 0 }
        assertEquals(AdmissionBasis.INNER_FRAGMENT, verifier.verify(box, listOf(Rect(10, 10, 90, 90))).basis)
        assertEquals(0, reads)
        assertEquals(
            SurfaceClosureVerdict(FieldAdmission.MEASURE_ONLY, AdmissionBasis.EDGE_UNMEASURED_TOP, null),
            verifier.verify(box, emptyList())
        )
        // Only the top side. Each neighbouring pair shares one sampled pixel.
        assertEquals(box.width() * (2 * verifier.radius + 2), reads)
    }

    @Test fun edgeThresholdAndStrictMajorityPreserveExactStrideSpans() {
        fun verify(start: Int, color: Int) = SurfaceClosureVerifier(100, 100, 2) { x, y ->
            if (box.contains(x, y) && (x >= start || y >= 30)) color else 0
        }.verify(box, emptyList())
        assertEquals(AdmissionBasis.EDGE_UNMEASURED_TOP, verify(20, 2).basis)
        assertEquals(AdmissionBasis.EDGE_UNMEASURED_TOP, verify(50, 3).basis)
        assertEquals(
            SurfaceClosureVerdict(
                FieldAdmission.TRUSTED, AdmissionBasis.SURFACE_CLOSURE_VERIFIED,
                SurfaceClosureEvidence(
                    Rect(20, 30, 21, 79), Rect(79, 20, 80, 79),
                    Rect(48, 20, 79, 21), Rect(20, 79, 79, 80)
                )
            ),
            verify(48, 3)
        )
    }

    @Test fun firstStepStopsAcrossScanButKeepsAllAlongSamples() {
        var reads = 0
        val verdict = SurfaceClosureVerifier(100, 100, 1) { x, y ->
            reads++
            if (box.contains(x, y)) 0xffffff else 0
        }.verify(box, emptyList())
        assertEquals(AdmissionBasis.SURFACE_CLOSURE_VERIFIED, verdict.basis)
        // Four steps to the boundary require five pixels, then two ring samples per position.
        assertEquals(4 * 60 * (5 + 2), reads)
    }

    @Test fun clippedSurroundRemainsInDenominatorAndOutOfRangePixelsAreNeverRead() {
        val clipped = Rect(20, 1, 80, 80)
        val verdict = SurfaceClosureVerifier(100, 100, 1) { x, y ->
            check(x in 0..99 && y in 0..99)
            if (clipped.contains(x, y)) 0xffffff else 0
        }.verify(clipped, emptyList()) { true }
        assertEquals(AdmissionBasis.SURROUND_INCONSISTENT_TOP, verdict.basis)
    }

    @Test fun surroundToleranceAndForegroundExceptionStillRequireAllEdges() {
        fun verify(top: Int, inside: Int, foreground: Boolean) =
            SurfaceClosureVerifier(100, 100, 1) { x, y ->
                when {
                    box.contains(x, y) -> inside
                    y < box.top -> top
                    else -> 0
                }
            }.verify(box, emptyList()) { foreground }.basis
        assertEquals(AdmissionBasis.SURFACE_CLOSURE_VERIFIED, verify(4, 0xffffff, false))
        assertEquals(AdmissionBasis.SURROUND_INCONSISTENT_TOP, verify(5, 0xffffff, false))
        assertEquals(AdmissionBasis.FOREGROUND_DIMMED_SURROUND, verify(5, 0xffffff, true))
        assertEquals(AdmissionBasis.EDGE_UNMEASURED_TOP, verify(0xffffff, 0xffffff, true))
        assertEquals(AdmissionBasis.SURROUND_INCONSISTENT_TOP, verify(0xaaaaaa, 0xffffff, true))
    }
}
