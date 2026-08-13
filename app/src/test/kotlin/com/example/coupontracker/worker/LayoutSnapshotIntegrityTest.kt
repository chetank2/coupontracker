package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LayoutSnapshotIntegrityTest {
    @Test
    fun `complete snapshot requires marker counters boundary evidence and readable crop`() {
        val crop = cropFile("layout-snapshot")
        val candidate = candidate(crop.toURI().toString())
        val session = session()
        val evidence = listOf(boundary())

        assertTrue(LayoutSnapshotIntegrity.isComplete(session, listOf(candidate), evidence, spans(), manifest(), filesDir()))
        assertFalse(
            LayoutSnapshotIntegrity.isComplete(
                session.copy(lastCompletedStage = "CROPS_PERSISTED"),
                listOf(candidate),
                evidence,
                spans(),
                manifest(),
                filesDir()
            )
        )
        assertFalse(LayoutSnapshotIntegrity.isComplete(session, listOf(candidate), emptyList(), spans(), manifest(), filesDir()))
        assertFalse(LayoutSnapshotIntegrity.isComplete(session.copy(detectedCandidateCount = 2), listOf(candidate), evidence, spans(), manifest(), filesDir()))
        crop.delete()
        assertFalse(LayoutSnapshotIntegrity.isComplete(session, listOf(candidate), evidence, spans(), manifest(), filesDir()))
    }

    @Test
    fun `candidate only evidence only and marker only states are incomplete`() {
        val crop = cropFile("layout-partial")
        val candidate = candidate(crop.toURI().toString())
        val evidence = listOf(boundary())
        val session = session()

        assertFalse(LayoutSnapshotIntegrity.isComplete(session.copy(detectedCandidateCount = 0, readyCandidateCount = 0), listOf(candidate), emptyList(), spans(), manifest(), filesDir()))
        assertFalse(LayoutSnapshotIntegrity.isComplete(session, emptyList(), evidence, spans(), manifest(), filesDir()))
        assertFalse(LayoutSnapshotIntegrity.isComplete(session, emptyList(), emptyList(), spans(), manifest(), filesDir()))
        crop.delete()
    }

    private fun session() = CouponProcessingSession(
        sessionId = SESSION,
        sourceType = "GALLERY",
        status = "EXTRACTING",
        detectedCandidateCount = 1,
        readyCandidateCount = 1,
        lastCompletedStage = "LAYOUT_PERSISTED"
    )

    private fun candidate(cropUri: String) = CouponProcessingCandidate(
        sessionId = SESSION,
        candidateId = CANDIDATE,
        status = "SELECTED",
        boundaryValidated = true,
        cropArtifactUri = cropUri
    )

    private fun boundary() = CouponCandidateBoundaryEvidence(
        evidenceId = "boundary",
        sessionId = SESSION,
        candidateId = CANDIDATE,
        layoutRevision = 0,
        source = "CONTOUR",
        normalizedLeft = 0.0,
        normalizedTop = 0.0,
        normalizedRight = 1.0,
        normalizedBottom = 1.0,
        pixelLeft = 0,
        pixelTop = 0,
        pixelRight = 10,
        pixelBottom = 10,
        confidence = 0.9,
        status = "ACCEPTED"
    )

    private fun spans() = listOf(
        com.example.coupontracker.data.local.CouponProcessingGlobalOcrSpan(
            spanId = "span",
            sessionId = SESSION,
            layoutRevision = 0,
            text = "Offer",
            pixelLeft = 0,
            pixelTop = 0,
            pixelRight = 10,
            pixelBottom = 10,
            confidence = 0.9,
            engine = "GLOBAL_OCR"
        )
    )

    private fun manifest() = com.example.coupontracker.data.local.CouponProcessingLayoutSnapshot(
        sessionId = SESSION,
        layoutRevision = 0,
        state = "COMPLETE",
        candidateCount = 1,
        boundaryEvidenceCount = 1,
        cropArtifactCount = 1,
        globalOcrSpanCount = 1
    )

    private fun cropFile(prefix: String): File {
        val root = File(filesDir(), "candidate_crops/$SESSION/r0")
            .apply { mkdirs() }
        return File.createTempFile(prefix, ".jpg", root).apply { writeBytes(byteArrayOf(1)) }
    }

    private fun filesDir() = File(System.getProperty("java.io.tmpdir"))

    private companion object {
        const val SESSION = "session"
        const val CANDIDATE = "candidate"
    }
}
