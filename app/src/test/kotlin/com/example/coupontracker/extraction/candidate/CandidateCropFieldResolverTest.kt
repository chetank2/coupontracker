package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateCropFieldResolverTest {
    @Test
    fun `merchant logo and title must occupy distinct boxes`() {
        val logo = CandidateOcrSpanRef("logo", "Cedar", 10, 20, 50, 32)
        val heading = CandidateOcrSpanRef("heading", "CEDAR", 80, 60, 200, 92)
        val offer = CandidateOcrSpanRef("offer", "Up", 80, 110, 120, 140)
        assertEquals("CEDAR", CandidateCropFieldResolver.repeatedMerchant(
            listOf(logo, heading, offer), "Up to 2X speeds"
        ))
        assertNull(CandidateCropFieldResolver.repeatedMerchant(
            listOf(heading, heading.copy(id = "duplicate"), offer), "Up to 2X speeds"
        ))
    }

    @Test
    fun `merchant label and expiry stay outside the offer`() {
        val fields = CandidateCropFieldResolver.resolve(
            "example.com | pharmacy\nGET UP TO ₹400 BACK\n20% offer, Min order: 1500\nValid till 06 May Details\nCollect Now"
        )
        assertEquals("pharmacy", fields.store)
        assertEquals("GET UP TO ₹400 BACK 20% offer, Min order: 1500", fields.offer)
    }

    @Test
    fun awardedPriceStopsAtMerchantRating() {
        for (prefix in listOf("you won", "you've won", "you’ve won", "you have won")) {
            val offer = "$prefix a stand at 230"
            val crop = "EXPIRES IN 13 HOURS\n$offer\nACME Acme* 4.2\nDetails Shop now"
            assertEquals(offer, CandidateCropFieldResolver.resolve(crop).offer)
            assertTrue(CandidateCropFieldResolver.isCompleteOffer(offer, crop))
        }
        assertFalse(CandidateCropFieldResolver.isCompleteOffer("stand at 230", "stand at 230"))
    }

    @Test
    fun `offer stops before a separately confirmed code row`() {
        val crop = "Service Plan\nUp to 2X speeds\nABCD1234 [j]\nClaim Now"
        assertEquals("Up to 2X speeds", CandidateCropFieldResolver.resolve(crop, "ABCD1234").offer)
        val mixed = "Service Plan\nUp to 2X speeds ABCD1234\nClaim Now"
        assertTrue(CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(
            CandidateCropFieldResolver.resolve(mixed, "ABCD1234").offer, "ABCD1234"
        ))
    }

    @Test
    fun spatialDiscountKeepsTiltedAmountTogetherWithoutRedeemWords() {
        val rows = listOf(
            CandidateOcrSpanRef("a", "OFF", 205, 46, 300, 118),
            CandidateOcrSpanRef("b", "₹850", 105, 55, 210, 125),
            CandidateOcrSpanRef("c", "SAVE85", 190, 123, 277, 145)
        )
        val selected = CandidateCropFieldResolver.discountRows(rows)
        assertEquals(listOf("b", "a"), selected.map { it.id })
        assertEquals("₹850 OFF", CandidateCropFieldResolver.discountText(selected))
        assertFalse(CandidateCropFieldResolver.isCompleteOffer("FLAT", "FLAT\n₹850 SAVE85 OFF", selected))
    }

    @Test
    fun discountSelectionIncludesTheGroundedAmountAndUnit() {
        for (discount in listOf("₹300 OFF", "$25 off", "40% OFF", "550 off")) {
            val crop = "FLAT\n$discount\nUse code SAVE10"
            assertTrue(CandidateCropFieldResolver.isCompleteOffer(discount, crop))
            assertFalse(CandidateCropFieldResolver.isCompleteOffer("FLAT", crop))
            assertFalse(CandidateCropFieldResolver.isCompleteOffer("50% OFF", crop))
        }
    }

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
