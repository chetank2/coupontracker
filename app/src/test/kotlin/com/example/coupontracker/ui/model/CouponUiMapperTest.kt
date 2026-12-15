package com.example.coupontracker.ui.model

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
}
