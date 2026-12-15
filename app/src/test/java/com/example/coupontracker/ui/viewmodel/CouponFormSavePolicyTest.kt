package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.data.model.Coupon
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Date

class CouponFormSavePolicyTest {

    @Test
    fun `unchanged OCR baseline keeps OCR extraction source`() {
        val now = Date(1_735_689_600_000L)
        val baseline = Coupon(
            storeName = "IKEA",
            description = "Flat 10% off",
            redeemCode = "563X9XFYDUR604GD",
            imageUri = "content://coupon/ikea",
            rawOcrText = "IKEA\nFlat 10% off\n563X9XFYDUR604GD",
            extractionSource = Coupon.ExtractionSource.OCR_FAST,
            needsAttention = true
        )

        val saved = buildCouponForFormSave(
            baseline = baseline,
            storeName = "IKEA",
            description = "Flat 10% off",
            code = "563X9XFYDUR604GD",
            expiryDate = null,
            category = "",
            imageUri = null,
            now = now
        )

        assertEquals(Coupon.ExtractionSource.OCR_FAST, saved.extractionSource)
        assertEquals("content://coupon/ikea", saved.imageUri)
    }

    @Test
    fun `changed OCR baseline becomes user edited`() {
        val now = Date(1_735_689_600_000L)
        val baseline = Coupon(
            storeName = "POSTPAID",
            description = "Mixed OCR text",
            redeemCode = null,
            imageUri = "content://coupon/postpaid",
            rawOcrText = "Airtel Postpaid\nKJK1440601533631",
            extractionSource = Coupon.ExtractionSource.OCR_FAST,
            needsAttention = true
        )

        val saved = buildCouponForFormSave(
            baseline = baseline,
            storeName = "AIRTEL POSTPAID",
            description = "Up to 2X speeds",
            code = "KJK1440601533631",
            expiryDate = null,
            category = "",
            imageUri = null,
            now = now
        )

        assertEquals(Coupon.ExtractionSource.USER_EDITED, saved.extractionSource)
    }
}
