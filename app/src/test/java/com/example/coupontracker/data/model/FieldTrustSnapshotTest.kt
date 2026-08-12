package com.example.coupontracker.data.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.sql.Date

class FieldTrustSnapshotTest {

    @Test
    fun `accepted owned crop OCR marks supported exact fields verified`() {
        val trustJson = FieldTrustSnapshot.ownedCropOcr(
            storePresent = true,
            descriptionPresent = true,
            codePresent = true,
            expiryPresent = true
        )

        assertEquals(FieldTrust.OCR_VERIFIED, FieldTrustSnapshot.trustFor(trustJson, CouponFieldKey.STORE_NAME))
        assertEquals(FieldTrust.OCR_VERIFIED, FieldTrustSnapshot.trustFor(trustJson, CouponFieldKey.DESCRIPTION))
        assertEquals(FieldTrust.OCR_VERIFIED, FieldTrustSnapshot.trustFor(trustJson, CouponFieldKey.REDEEM_CODE))
        assertEquals(FieldTrust.OCR_VERIFIED, FieldTrustSnapshot.trustFor(trustJson, CouponFieldKey.EXPIRY_DATE))
    }

    @Test
    fun `ocr initialization marks populated fields as guesses and missing expiry as unknown`() {
        val coupon = Coupon(
            storeName = "PUI",
            description = "Flat 40% Off",
            expiryDate = null,
            redeemCode = "RZ4KFBXGGFG",
            imageUri = null
        )

        val trustJson = FieldTrustSnapshot.initializeOcrGuess(coupon)

        assertEquals(FieldTrust.OCR_GUESS, FieldTrustSnapshot.trustFor(trustJson, CouponFieldKey.STORE_NAME))
        assertEquals(FieldTrust.OCR_GUESS, FieldTrustSnapshot.trustFor(trustJson, CouponFieldKey.DESCRIPTION))
        assertEquals(FieldTrust.OCR_GUESS, FieldTrustSnapshot.trustFor(trustJson, CouponFieldKey.REDEEM_CODE))
        assertEquals(FieldTrust.UNKNOWN, FieldTrustSnapshot.trustFor(trustJson, CouponFieldKey.EXPIRY_DATE))
    }

    @Test
    fun `vision merge upgrades verified values without inventing exact code trust`() {
        val initial = FieldTrustSnapshot.initializeOcrGuess(
            Coupon(
                storeName = "PUI",
                description = "Flat 40% Off",
                expiryDate = null,
                redeemCode = "RZ4KFBXGGFG",
                imageUri = null
            )
        )

        val upgraded = FieldTrustSnapshot.markVisionMerge(
            existingJson = initial,
            storeVerified = true,
            descriptionVerified = true,
            codeVerified = false,
            expiryValueVerified = false,
            codeStateVerified = true,
            expiryStateVerified = true
        )

        assertEquals(FieldTrust.VISION_VALUE_VERIFIED, FieldTrustSnapshot.trustFor(upgraded, CouponFieldKey.STORE_NAME))
        assertEquals(FieldTrust.VISION_VALUE_VERIFIED, FieldTrustSnapshot.trustFor(upgraded, CouponFieldKey.DESCRIPTION))
        assertEquals(FieldTrust.VISION_STATE_VERIFIED, FieldTrustSnapshot.trustFor(upgraded, CouponFieldKey.REDEEM_CODE))
        assertEquals(FieldTrust.VISION_STATE_VERIFIED, FieldTrustSnapshot.trustFor(upgraded, CouponFieldKey.EXPIRY_DATE))
    }

    @Test
    fun `merge preserves stronger user confirmed trust over incoming ocr guess`() {
        val userConfirmed = FieldTrustSnapshot.markUserConfirmed(null)
        val ocrGuess = FieldTrustSnapshot.initializeOcrGuess(
            Coupon(
                storeName = "PUI",
                description = "Flat 40% Off",
                expiryDate = Date.valueOf("2026-01-01"),
                redeemCode = "RZ4KFBXGGFG",
                imageUri = null
            )
        )

        val merged = FieldTrustSnapshot.mergePreservingStronger(userConfirmed, ocrGuess)

        assertEquals(FieldTrust.USER_CONFIRMED, FieldTrustSnapshot.trustFor(merged, CouponFieldKey.STORE_NAME))
        assertEquals(FieldTrust.USER_CONFIRMED, FieldTrustSnapshot.trustFor(merged, CouponFieldKey.REDEEM_CODE))
        assertEquals(FieldTrust.USER_CONFIRMED, FieldTrustSnapshot.trustFor(merged, CouponFieldKey.EXPIRY_DATE))
    }
}
