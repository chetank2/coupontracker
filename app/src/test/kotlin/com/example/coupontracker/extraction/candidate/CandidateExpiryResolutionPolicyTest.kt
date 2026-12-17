package com.example.coupontracker.extraction.candidate

import java.util.Calendar
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateExpiryResolutionPolicyTest {
    @Test
    fun `absolute crop OCR date uses parser result without capture metadata`() {
        val parsed = Date(1_800_000_000_000L)

        val result = CandidateExpiryResolutionPolicy.resolve(
            cropOcr = "Valid till 31/12/2026",
            parsedDate = parsed,
            captureTimestamp = null,
            timestampSource = "IMPORT_TIME_LOW",
            timestampConfidence = 0.1
        )

        assertEquals(parsed, result.date)
        assertFalse(result.relative)
        assertNull(result.reviewReason)
        assertEquals(CandidateExpirySignalState.ABSOLUTE_DATE, result.signalState)
    }

    @Test
    fun `relative days resolve from EXIF and MediaStore capture time`() {
        val capture = Date(1_700_000_000_000L)
        listOf("EXIF_HIGH" to 1.0, "MEDIASTORE_MEDIUM" to 0.7).forEach { (source, confidence) ->
            val result = CandidateExpiryResolutionPolicy.resolve(
                cropOcr = "Expires in 3 days",
                parsedDate = null,
                captureTimestamp = capture,
                timestampSource = source,
                timestampConfidence = confidence
            )
            val days = Calendar.getInstance().apply { time = capture; add(Calendar.DAY_OF_YEAR, 3) }.time

            assertEquals(days, result.date)
            assertTrue(result.relative)
            assertNull(result.reviewReason)
            assertEquals(CandidateExpirySignalState.RELATIVE_DAYS, result.signalState)
        }
    }

    @Test
    fun `relative days without reliable capture metadata require review`() {
        val result = CandidateExpiryResolutionPolicy.resolve(
            cropOcr = "Valid for 2 days",
            parsedDate = Date(1_800_000_000_000L),
            captureTimestamp = Date(1_700_000_000_000L),
            timestampSource = "FILESYSTEM_LOW",
            timestampConfidence = 0.35
        )

        assertNull(result.date)
        assertEquals("RELATIVE_EXPIRY_TIMESTAMP_WEAK", result.reviewReason)
    }

    @Test
    fun `relative hours resolve against reliable capture time`() {
        val result = CandidateExpiryResolutionPolicy.resolve(
            cropOcr = "Expires in 4 hours",
            parsedDate = Date(1_800_000_000_000L),
            captureTimestamp = Date(1_700_000_000_000L),
            timestampSource = "EXIF_HIGH",
            timestampConfidence = 1.0
        )

        assertEquals(Date(1_700_000_000_000L + 4 * 3_600_000L), result.date)
        assertTrue(result.relative)
        assertNull(result.reviewReason)
        assertEquals(CandidateExpirySignalState.RELATIVE_HOURS, result.signalState)
    }

    @Test
    fun `yearless labeled date uses the reliable capture year`() {
        val capture = Calendar.getInstance().apply {
            clear()
            set(2025, Calendar.MAY, 4, 10, 0)
        }
        val expected = Calendar.getInstance().apply {
            clear()
            set(2025, Calendar.MAY, 7)
            add(Calendar.MILLISECOND, -1)
        }.time
        val result = CandidateExpiryResolutionPolicy.resolve(
            "Valid till 06 MAY Details", null, capture.time, "EXIF_HIGH", 1.0
        )

        assertEquals(expected, result.date)
        assertTrue(result.relative)
        assertNull(CandidateExpiryResolutionPolicy.resolve(
            "Valid till 06 MAY Details", null, capture.time, "IMPORT_TIME_LOW", 0.1
        ).date)
    }

    @Test
    fun `multiple expiry signals are one typed conflict regardless of parser date`() {
        val result = CandidateExpiryResolutionPolicy.resolve(
            cropOcr = "Valid till 31/12/2026 or expires in 3 days",
            parsedDate = Date(1_800_000_000_000L),
            captureTimestamp = Date(1_700_000_000_000L),
            timestampSource = "EXIF_HIGH",
            timestampConfidence = 1.0
        )

        assertNull(result.date)
        assertEquals(CandidateExpirySignalState.CONFLICTING, result.signalState)
        assertEquals("EXPIRY_SIGNALS_CONFLICT", result.reviewReason)
    }

    @Test fun labelledClockMustAgreeWithTheParsedDay() {
        val midnight = Calendar.getInstance().apply { clear(); set(2027, Calendar.JUNE, 12) }
        fun result(clock: String) = CandidateExpiryResolutionPolicy.resolve(
            "© Expires on 12 Jun, 2027, $clock", midnight.time, null, "", 0.0
        ).date
        assertEquals(midnight.time, result("12:00 AM"))
        assertEquals(midnight.timeInMillis + 12 * 3600000L, result("12:00 PM")?.time)
        assertEquals(midnight.timeInMillis + 1439 * 60000L, result("11:59 PM")?.time)
        assertNull(result("13:12 AM"))
        assertNull(result("11:59 PM or 10:00 AM"))
        midnight.add(Calendar.DAY_OF_YEAR, 1)
        assertNull(result("11:59 PM"))
    }

    @Test fun compactDayBadgeNeedsReviewGridHeaderAndCapture() {
        val capture = Date(1_700_000_000_000L)
        fun result(text: String, grid: Boolean = true, source: String = "EXIF_HIGH") =
            CandidateExpiryResolutionPolicy.resolve(text, null, capture, source, 1.0, grid).date
        val text = "8 4d\nMerchant\nSave 20%"
        assertEquals(Calendar.getInstance().apply { time = capture; add(Calendar.DATE, 4) }.time, result(text))
        assertNull(result(text, false))
        assertNull(result(text, source = "IMPORT_TIME_LOW"))
        assertNull(result("Merchant\n4d"))
        assertNull(result("4d\n2d\nMerchant"))
        assertNull(result("4d trial\nMerchant"))
    }
}
