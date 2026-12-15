package com.example.coupontracker.extraction.capture

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.TextBlock
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.universal.UniversalExtractionService
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.sql.Date

@RunWith(RobolectricTestRunner::class)
class OcrFirstCouponExtractorTest {

    @Test
    fun `owned foreground no-code group is extracted before broad multi-coupon rejection`() = runTest {
        val extractor = OcrFirstCouponExtractor(
            context = ApplicationProvider.getApplicationContext(),
            ocrEngine = mockk<OcrEngine>(relaxed = true),
            universalExtractionService = mockk<UniversalExtractionService>(relaxed = true)
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val rawOcr = """
            BE 10X
            Free AI Webinar
            NO CODE NEEDED
            Claim Now
            LENSKART
            Free Home Eye
            NO CODE NEEDED
            Book Now
            MAKEMYTRIP FLIGHTS
            FLYMARTO
        """.trimIndent()

        val result = extractor.extractFromOcr(
            bitmap = bitmap,
            ocrText = rawOcr,
            ocrBlocks = listOf(
                block("BE 10X", 620, 340, 800, 380),
                block("Free AI Webinar", 610, 410, 860, 450),
                block("NO CODE NEEDED", 610, 480, 880, 520),
                block("Claim Now", 660, 585, 820, 625),
                block("LENSKART", 315, 880, 765, 930),
                block("Free Home Eye", 330, 975, 750, 1025),
                block("NO CODE NEEDED", 325, 1085, 760, 1135),
                block("Book Now", 430, 1210, 650, 1260),
                block("MAKEMYTRIP FLIGHTS", 620, 1500, 940, 1545),
                block("FLYMARTO", 650, 1585, 820, 1625)
            ),
            imageUri = "content://test/lenskart"
        )

        assertTrue(result.success)
        assertEquals("LENSKART", result.coupon.storeName)
        assertEquals("Free Home Eye", result.coupon.description)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, result.coupon.codeState)
        assertNull(result.coupon.redeemCode)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, result.coupon.layoutState)
        assertEquals("owned_ocr_candidate_capture", result.coupon.extractionRunPath)
        assertTrue(result.coupon.debugVisionEvidence.orEmpty().contains("owned_ocr_candidate_field_extraction"))
        assertTrue(result.coupon.debugVisionEvidence.orEmpty().contains("NO CODE NEEDED"))
        assertNull(result.failureReason)
        bitmap.recycle()
    }

    @Test
    fun `owned code candidates do not bypass multi coupon review without foreground proof`() = runTest {
        val extractor = OcrFirstCouponExtractor(
            context = ApplicationProvider.getApplicationContext(),
            ocrEngine = mockk<OcrEngine>(relaxed = true),
            universalExtractionService = mockk<UniversalExtractionService>(relaxed = true)
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val rawOcr = """
            WALLET REWARDS
            MEGAMART
            Save 20% on groceries
            Code SAVE20
            Expires in 4 days
            Claim Now
            HOTEL DEALS
            Save 40% on stays
            Code STAY40
        """.trimIndent()

        val result = extractor.extractFromOcr(
            bitmap = bitmap,
            ocrText = rawOcr,
            ocrBlocks = listOf(
                block("WALLET REWARDS", 40, 80, 420, 130),
                block("MEGAMART", 290, 820, 790, 870),
                block("Save 20% on groceries", 300, 930, 780, 980),
                block("Code SAVE20", 330, 1030, 720, 1080),
                block("Expires 31 Dec 2026", 320, 1130, 760, 1180),
                block("Claim Now", 430, 1240, 650, 1290),
                block("HOTEL DEALS", 260, 1720, 800, 1770),
                block("Save 40% on stays", 300, 1830, 760, 1880),
                block("Code STAY40", 330, 1930, 720, 1980)
            ),
            imageUri = "content://test/megamart"
        )

        assertEquals(false, result.success)
        assertTrue(result.coupon.needsAttention)
        assertEquals(null, result.coupon.extractionRunPath)
        assertEquals("Scanned text incomplete", result.failureReason)
        bitmap.recycle()
    }

    @Test
    fun `full image OCR groups cannot bypass ownership proof on multi-card screenshots`() = runTest {
        val extractor = OcrFirstCouponExtractor(
            context = ApplicationProvider.getApplicationContext(),
            ocrEngine = mockk<OcrEngine>(relaxed = true),
            universalExtractionService = mockk<UniversalExtractionService>(relaxed = true)
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val rawOcr = """
            WALLET REWARDS
            BE 10X
            Free AI Webinar
            NO CODE NEEDED
            Claim Now
            LENSKART
            Free Home Eye
            NO CODE NEEDED
            Book Now
        """.trimIndent()

        val result = extractor.extractFromOcr(
            bitmap = bitmap,
            ocrText = rawOcr,
            ocrBlocks = listOf(
                block("WALLET REWARDS", 40, 80, 420, 130),
                block("BE 10X", 330, 260, 760, 310),
                block("Free AI Webinar", 325, 350, 770, 400),
                block("NO CODE NEEDED", 315, 455, 790, 505),
                block("Claim Now", 430, 590, 650, 640),
                block("LENSKART", 330, 1780, 760, 1830),
                block("Free Home Eye", 325, 1870, 770, 1920),
                block("NO CODE NEEDED", 315, 1975, 790, 2025),
                block("Book Now", 430, 2110, 650, 2160)
            ),
            imageUri = "content://test/full-image-multi-card-no-ownership"
        )

        assertEquals(false, result.success)
        assertTrue(result.coupon.needsAttention)
        assertNull(result.coupon.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, result.coupon.codeState)
        assertNull(result.coupon.extractionRunPath)
        assertTrue(!result.coupon.debugVisionEvidence.orEmpty().contains("owned_ocr_candidate_field_extraction"))
        bitmap.recycle()
    }

    @Test
    fun `owned exact-code group attaches expiry only when expiry belongs to same group`() = runTest {
        val extractor = OcrFirstCouponExtractor(
            context = ApplicationProvider.getApplicationContext(),
            ocrEngine = mockk<OcrEngine>(relaxed = true),
            universalExtractionService = mockk<UniversalExtractionService>(relaxed = true)
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val rawOcr = """
            MEGAMART
            Save 20% on groceries
            Code SAVE20
            Expires in 4 days
            Claim Now
        """.trimIndent()

        val result = extractor.extractFromOcr(
            bitmap = bitmap,
            ocrText = rawOcr,
            ocrBlocks = listOf(
                block("MEGAMART", 290, 820, 790, 870),
                block("Save 20% on groceries", 300, 930, 780, 980),
                block("Code SAVE20", 330, 1030, 720, 1080),
                block("Expires in 4 days", 320, 1120, 760, 1170),
                block("Claim Now", 430, 1240, 650, 1290)
            ),
            imageUri = "content://test/megamart-owned-expiry",
            captureTimestamp = Date.valueOf("2026-07-01"),
            inputScope = OcrInputScope.SCOPED_CROP
        )

        assertTrue(result.success)
        assertEquals("MEGAMART", result.coupon.storeName)
        assertEquals("SAVE20", result.coupon.redeemCode)
        assertEquals(Coupon.CodeState.PRESENT, result.coupon.codeState)
        assertEquals(Coupon.ExpiryState.PRESENT, result.coupon.expiryState)
        assertEquals(Date.valueOf("2026-07-05"), result.coupon.expiryDate)
        assertEquals("owned_ocr_candidate_capture", result.coupon.extractionRunPath)
        bitmap.recycle()
    }

    @Test
    fun `owned exact-code group does not attach previous card expiry`() = runTest {
        val extractor = OcrFirstCouponExtractor(
            context = ApplicationProvider.getApplicationContext(),
            ocrEngine = mockk<OcrEngine>(relaxed = true),
            universalExtractionService = mockk<UniversalExtractionService>(relaxed = true)
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val rawOcr = """
            UBER
            Expires in 29 days
            IKEA
            Get flat 15% off
            Code HOME15
            Claim Now
        """.trimIndent()

        val result = extractor.extractFromOcr(
            bitmap = bitmap,
            ocrText = rawOcr,
            ocrBlocks = listOf(
                block("UBER", 330, 610, 720, 660),
                block("Expires in 29 days", 320, 700, 760, 750),
                block("IKEA", 330, 900, 720, 950),
                block("Get flat 15% off", 310, 990, 770, 1040),
                block("Code HOME15", 330, 1080, 720, 1130),
                block("Claim Now", 430, 1200, 650, 1250)
            ),
            imageUri = "content://test/ikea-owned-no-foreign-expiry",
            inputScope = OcrInputScope.SCOPED_CROP
        )

        assertTrue(result.success)
        assertEquals("IKEA", result.coupon.storeName)
        assertEquals("HOME15", result.coupon.redeemCode)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, result.coupon.expiryState)
        assertNull(result.coupon.expiryDate)
        assertTrue(result.coupon.debugVisionEvidence.orEmpty().contains("HOME15"))
        assertTrue(!result.coupon.debugVisionEvidence.orEmpty().contains("Expires in 29 days"))
        bitmap.recycle()
    }

    private fun block(text: String, left: Int, top: Int, right: Int, bottom: Int): TextBlock {
        return TextBlock(
            text = text,
            bounds = RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()),
            confidence = 0.95f
        )
    }
}
