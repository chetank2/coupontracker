package com.example.coupontracker.ui.model

import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.components.CouponCardState
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CouponUiMapperTest {
    @Test
    fun `home card keeps the complete extracted description`() {
        val description = "Get Upto 50% Off* + Extra 33% Off at PUMA"

        assertEquals(description, normalizeCouponCardDescription(description))
    }

    @Test
    fun `home card normalizes whitespace without synthesizing an offer summary`() {
        assertEquals(
            "Get Upto 40% Off* on Kapiva's Strength and Stamina Range",
            normalizeCouponCardDescription(
                "Get Upto 40% Off*  \n on Kapiva's Strength and Stamina Range"
            )
        )
    }

    @Test
    fun `generic placeholder remains eligible for localized fallback`() {
        assertNull(normalizeCouponCardDescription("Coupon offer"))
    }
    @Test
    fun shortOffersKeepTheirOriginalWordingAndSeparateTerms() {
        assertEquals(TicketOffer("₹300 off", "On orders above ₹1,499", null),
            ticketOffer("₹300 off\nOn orders above ₹1,499", 1499.0))
        assertEquals(TicketOffer("₹300 off", "on orders above ₹1,499", null),
            ticketOffer("₹300 off on orders above ₹1,499", 1499.0))
        assertEquals(TicketOffer("₹300 off", null, "₹1,499"), ticketOffer("₹300 off", 1499.0))
        assertEquals(TicketOffer("20% off", null, "49.5"), ticketOffer("20% off", 49.5))
        assertEquals("Free", normalizeCouponCardDescription("Free"))
        assertNull(normalizeCouponCardDescription("123"))
        assertNull(ticketOffer("20% off", Double.NaN).minimum)
        assertNull(ticketOffer("20% off", -1.0).minimum)
    }

    @Test
    fun relativeExpiryUsesCalendarBoundaries() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = Date.from(Instant.parse("2026-04-02T18:29:00Z"))
        assertEquals(0L, calendarDaysUntil(now, Date(now.time + 1L), zone))
        assertEquals(1L, calendarDaysUntil(now, Date(now.time + 60_000L), zone))
        assertEquals(3L, calendarDaysUntil(now, Date.from(Instant.parse("2026-04-04T18:30:00Z")), zone))
    }

    @Test
    fun exactExpiryBelongsInHistoryAndUsedTakesPrecedence() {
        val now = Date(5000)
        val coupon = Coupon(storeName = "Store", description = "Free", redeemCode = null, imageUri = null)
        assertEquals(CouponCardState.Default, coupon.cardState(now))
        assertEquals(CouponCardState.Expired, coupon.copy(expiryDate = now).cardState(now))
        assertEquals(CouponCardState.Redeemed, coupon.copy(expiryDate = now, status = Coupon.Status.USED).cardState(now))
    }
}
