package com.example.coupontracker.util

import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageMetadataExtractorTest {
    @Test
    fun `missing EXIF dates produce no EXIF evidence`() {
        assertNull(
            ImageMetadataExtractor.classifyExifCaptureEvidence(
                ImageMetadataExtractor.ExifDates(null, null, null)
            )
        )
    }

    @Test
    fun `generic EXIF modification date is not capture evidence`() {
        val modified = Date(1234L)

        val evidence = ImageMetadataExtractor.classifyExifCaptureEvidence(
            ImageMetadataExtractor.ExifDates(null, null, modified)
        )

        assertNull(evidence)
    }

    @Test
    fun `original EXIF capture date is high confidence`() {
        val original = Date(5678L)

        val evidence = ImageMetadataExtractor.classifyExifCaptureEvidence(
            ImageMetadataExtractor.ExifDates(original, null, Date(9999L))
        )

        assertEquals(original, evidence?.timestamp)
        assertEquals("EXIF_HIGH", evidence?.source)
        assertEquals(1.0, evidence?.confidence ?: 0.0, 0.0)
    }
}
