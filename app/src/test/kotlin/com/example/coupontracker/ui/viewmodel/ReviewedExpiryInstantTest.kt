package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.ui.components.pickerDateFormat
import java.time.ZoneId
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ReviewedExpiryInstantTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")

    @Test
    fun `same local day keeps the persisted relative instant`() {
        val persisted = Date(RELATIVE_PERSISTED_MS)
        val submittedMidnight = Date(MIDNIGHT_2025_05_08_IST_MS)

        val kept = preserveUneditedExpiryInstant(persisted, submittedMidnight, kolkata)

        assertSame(persisted, kept)
        assertEquals(RELATIVE_PERSISTED_MS, kept?.time)
    }

    @Test
    fun `short date end of day is kept`() {
        val persisted = Date(SHORT_DATE_PERSISTED_MS)

        val kept = preserveUneditedExpiryInstant(
            persisted,
            Date(MIDNIGHT_2025_05_08_IST_MS),
            kolkata
        )

        assertEquals(SHORT_DATE_PERSISTED_MS, kept?.time)
    }

    @Test
    fun `different day, cleared date, or no prefill passes the submitted value`() {
        val persisted = Date(RELATIVE_PERSISTED_MS)
        val nextDay = Date(MIDNIGHT_2025_05_08_IST_MS + DAY_MS)
        val previousDay = Date(MIDNIGHT_2025_05_08_IST_MS - 1)

        assertSame(nextDay, preserveUneditedExpiryInstant(persisted, nextDay, kolkata))
        assertSame(previousDay, preserveUneditedExpiryInstant(persisted, previousDay, kolkata))
        assertNull(preserveUneditedExpiryInstant(persisted, null, kolkata))
        val submitted = Date(MIDNIGHT_2025_05_08_IST_MS)
        assertSame(submitted, preserveUneditedExpiryInstant(null, submitted, kolkata))
    }

    @Test fun materialPickerUsesUtcMidnightForTheDisplayedCalendarDay() {
        val formatter = pickerDateFormat()
        val millis = java.time.Instant.parse("2025-05-08T00:00:00Z").toEpochMilli()
        assertEquals(millis, formatter.parse("05/08/2025")?.time)
        assertEquals("05/08/2025", formatter.format(Date(millis)))
    }

    private companion object {
        const val RELATIVE_PERSISTED_MS = 1746714999648L // 2025-05-08T20:06:39.648+05:30
        const val SHORT_DATE_PERSISTED_MS = 1746728999999L // 2025-05-08T23:59:59.999+05:30
        const val MIDNIGHT_2025_05_08_IST_MS = 1746642600000L // what MM/dd/yyyy re-parses to
        const val DAY_MS = 86_400_000L
    }
}
