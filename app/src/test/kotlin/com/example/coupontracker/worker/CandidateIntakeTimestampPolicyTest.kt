package com.example.coupontracker.worker

import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.util.ImageMetadataExtractor
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateIntakeTimestampPolicyTest {
    @Test
    fun `metadata-free source uses immutable session intake time`() {
        val session = session(createdAt = 1_700_000_000_000L)

        val resolved = CandidateIntakeTimestampPolicy.resolve(session, null)

        assertEquals(session.createdAt, resolved.timestamp)
        assertEquals("IMPORT_TIME_LOW", resolved.source)
        assertEquals(0.1, resolved.confidence, 0.0)
    }

    @Test
    fun `retry preserves already persisted timestamp evidence`() {
        val session = session(createdAt = 100L).copy(
            captureTimestamp = 200L,
            timestampSource = "MEDIASTORE_MEDIUM",
            timestampConfidence = 0.7
        )
        val laterEvidence = ImageMetadataExtractor.CaptureTimestampEvidence(
            timestamp = Date(300L),
            source = "EXIF_HIGH",
            confidence = 1.0
        )

        val resolved = CandidateIntakeTimestampPolicy.resolve(session, laterEvidence)

        assertEquals(200L, resolved.timestamp)
        assertEquals("MEDIASTORE_MEDIUM", resolved.source)
        assertEquals(0.7, resolved.confidence, 0.0)
    }

    @Test
    fun `first processing attempt persists supplied capture evidence`() {
        val evidence = ImageMetadataExtractor.CaptureTimestampEvidence(
            timestamp = Date(400L),
            source = "EXIF_HIGH",
            confidence = 1.0
        )

        val resolved = CandidateIntakeTimestampPolicy.resolve(session(createdAt = 100L), evidence)

        assertEquals(400L, resolved.timestamp)
        assertEquals("EXIF_HIGH", resolved.source)
        assertEquals(1.0, resolved.confidence, 0.0)
    }

    private fun session(createdAt: Long) = CouponProcessingSession(
        sessionId = "session",
        sourceType = "GALLERY",
        status = "ACCEPTED",
        createdAt = createdAt,
        updatedAt = createdAt
    )
}
