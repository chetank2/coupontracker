package com.example.coupontracker.extraction.ownership

import android.graphics.Bitmap
import android.graphics.Rect
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CouponOwnershipGrouperTest {

    private val grouper = CouponOwnershipGrouper()

    @Test
    fun `selects foreground no-code group without using background baseline coupon`() {
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val group = grouper.selectBestNoCodeGroup(
            source = bitmap,
            spans = listOf(
                span("BE 10X", 620, 340, 800, 380),
                span("Free AI Webinar", 610, 410, 860, 450),
                span("NO CODE NEEDED", 610, 480, 880, 520),
                span("Claim Now", 660, 585, 820, 625),
                span("LENSKART", 315, 880, 765, 930),
                span("Free Home Eye", 330, 975, 750, 1025),
                span("NO CODE NEEDED", 325, 1085, 760, 1135),
                span("Book Now", 430, 1210, 650, 1260),
                span("MAKEMYTRIP FLIGHTS", 620, 1500, 940, 1545),
                span("FLYMARTO", 650, 1585, 820, 1625)
            )
        )

        assertNotNull(group)
        group!!
        assertFalse(group.ambiguous)
        assertEquals(CouponGroupType.MODAL, group.groupType)
        assertEquals(CouponOwnershipSignal.OCR_NO_CODE_CLUSTER, group.signal)
        val groupText = group.ocrSpans.joinToString("\n") { it.text }
        assertTrue(groupText.contains("LENSKART"))
        assertTrue(groupText.contains("Free Home Eye"))
        assertTrue(groupText.contains("NO CODE NEEDED"))
        assertTrue(groupText.contains("Book Now"))
        assertFalse(groupText.contains("MAKEMYTRIP"))
        assertFalse(groupText.contains("FLYMARTO"))
        assertTrue(group.bounds.top > 700)
        assertTrue(group.bounds.bottom < 1400)
        bitmap.recycle()
    }

    @Test
    fun `marks ownership ambiguous when two no-code groups are equally plausible`() {
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val group = grouper.selectBestNoCodeGroup(
            source = bitmap,
            spans = listOf(
                span("BRAND ONE", 320, 520, 760, 570),
                span("Free service check", 330, 605, 750, 655),
                span("NO CODE NEEDED", 325, 710, 760, 760),
                span("Claim Now", 430, 830, 650, 880),
                span("BRAND TWO", 320, 1520, 760, 1570),
                span("Free service check", 330, 1605, 750, 1655),
                span("NO CODE NEEDED", 325, 1710, 760, 1760),
                span("Claim Now", 430, 1830, 650, 1880)
            )
        )

        assertNotNull(group)
        assertTrue(group!!.ambiguous)
        assertTrue(group.ownershipConfidence < 0.5f)
        bitmap.recycle()
    }

    private fun span(text: String, left: Int, top: Int, right: Int, bottom: Int): OcrTextSpan {
        return OcrTextSpan(
            text = text,
            boundingBox = Rect(left, top, right, bottom),
            confidence = 0.95f
        )
    }
}
