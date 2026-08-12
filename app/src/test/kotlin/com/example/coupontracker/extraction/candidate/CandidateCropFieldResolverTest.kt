package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateCropFieldResolverTest {
    @Test
    fun resolvesCommercialRoleInsteadOfDiscountModifier() {
        val fields = CandidateCropFieldResolver.resolve(
            """
            Get Upto 50% Off* +
            Extra 33% Off
            at PUMA
            Code: KQSKLBLBIR COPY
            SHOP NOW
            """.trimIndent()
        )

        assertEquals("PUMA", fields.store)
        assertEquals("Get Upto 50% Off* + Extra 33% Off at PUMA", fields.offer)
    }

    @Test
    fun resolvesMerchantFromPurchaseAndTrailingCommercialPhrases() {
        assertEquals(
            "ACWO",
            CandidateCropFieldResolver.resolve(
                "Flat 75% Off*\non purchase of ACWO Earbuds and BT-Calling\nSmartwatches\nCode: APR25PPM20P6ZZ"
            ).store
        )
        assertEquals(
            "aha",
            CandidateCropFieldResolver.resolve(
                "Get Flat 20% Off*\non purchase of any aha Telugu Annual Plan\nCode: ahappe20"
            ).store
        )
        assertEquals(
            "AJIO",
            CandidateCropFieldResolver.resolve(
                "Upto 80% + Flat 11% Off*\non Minimum Order Value of 999 on AJIO\nCode: TEST123"
            ).store
        )
        assertEquals(
            "Fastrack",
            CandidateCropFieldResolver.resolve(
                "Flat 60% Off*\non Tees By Fastrack Sunglasses\nCode: FLAT60"
            ).store
        )
    }

    @Test
    fun requiresMerchantRoleRatherThanArbitraryProminentNoun() {
        val fields = CandidateCropFieldResolver.resolve(
            """
            Enjoy 30+ OTTs at Just 149
            includes SonyLIV, ZEE5 and Sun NXT
            Code: OTTPHONEBUFF
            SUBSCRIBE NOW
            """.trimIndent()
        )

        assertNull(fields.store)
        assertEquals(
            "Enjoy 30+ OTTs at Just 149 includes SonyLIV, ZEE5 and Sun NXT",
            fields.offer
        )
    }

    @Test
    fun usesNearestCommercialPrepositionBeforeWebsite() {
        val fields = CandidateCropFieldResolver.resolve(
            "Flat 10% Off*\non purchase from Virgio Website\nCode: PPVIRGIO"
        )

        assertEquals("Virgio", fields.store)
    }

    @Test
    fun excludesStatusExpiryRatingAndActionsFromOffer() {
        val fields = CandidateCropFieldResolver.resolve(
            """
            active : 25
            EXPIRES IN 01 HOUR
            you won 750 off on streaming
            Times Prime 4.35
            Details
            Redeem Now
            """.trimIndent()
        )

        assertEquals("you won 750 off on streaming", fields.offer)
    }
}
