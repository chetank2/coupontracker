package com.example.coupontracker.ui.components

import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Test

class DateFormatterTest {
    private val india = ZoneId.of("Asia/Kolkata")
    private val newYork = ZoneId.of("America/New_York")

    private fun date(time: String, zone: ZoneId) = Date.from(LocalDateTime.parse(time).atZone(zone).toInstant())

    private fun assertBadge(
        current: String,
        end: String?,
        text: String,
        status: StatusType = StatusType.WARNING,
        zone: ZoneId = india,
    ) {
        val now = date(current, zone)
        val expiry = end?.let { date(it, zone) }
        assertEquals(text, DateFormatter.getExpiryText(expiry, now, zone))
        assertEquals(status, DateFormatter.getExpiryStatus(expiry, now, zone))
    }

    @Test fun countsCalendarDatesInsteadOfCompleteDays() {
        assertBadge("2026-12-17T20:00", "2026-12-20T00:00", "Expires in 3 days")
        assertBadge("2026-12-17T23:59", "2026-12-18T00:00", "Expires tomorrow")
        assertBadge("2026-12-17T20:00", "2026-12-17T20:01", "Expires today")
    }

    @Test fun respectsExactInstantAndUnknownExpiry() {
        assertBadge("2026-12-17T20:00", "2026-12-17T20:00", "Expired", StatusType.ERROR)
        assertBadge("2026-12-17T20:00", "2026-12-17T19:59", "Expired", StatusType.ERROR)
        assertBadge("2026-12-17T20:00", null, "Unknown", StatusType.INFO)
    }

    @Test fun warningEndsAfterSevenCalendarDays() {
        assertBadge("2026-12-17T20:00", "2026-12-24T23:00", "Expires in 7 days")
        val end = "2026-12-25T00:00"
        val formatted = DateFormatter.formatShort(date(end, india))
        assertBadge("2026-12-17T20:00", end, "Expires $formatted", StatusType.SUCCESS)
    }

    @Test fun daylightSavingChangesDoNotChangeTheCount() {
        assertBadge("2026-03-08T00:00", "2026-03-09T00:00", "Expires tomorrow", zone = newYork)
        assertBadge("2026-11-01T00:00", "2026-11-01T23:30", "Expires today", zone = newYork)
    }
}
