package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingCandidate
import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateVerificationSequencePolicyTest {
    @Test
    fun `remaining candidates are deterministic and terminal members are excluded`() {
        val candidates = listOf(
            candidate("right", 10, 50),
            candidate("terminal", 0, 0, "FAILED"),
            candidate("bottom", 40, 0),
            candidate("left", 10, 5)
        )

        assertEquals(
            listOf("left", "right", "bottom"),
            CandidateVerificationSequencePolicy.remaining(candidates).map { it.candidateId }
        )
    }

    private fun candidate(
        id: String,
        top: Int,
        left: Int,
        status: String = "SELECTED"
    ) = CouponProcessingCandidate(
        sessionId = "session",
        candidateId = id,
        status = status,
        cropArtifactUri = "file:///$id.jpg",
        pixelTop = top,
        pixelLeft = left,
        layoutRevision = 2
    )
}
