package com.example.coupontracker.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedOcrSpatialSegmenterTest {
    private val segmenter = BoundedOcrSpatialSegmenter()

    @Test
    fun `uses OCR geometry instead of line-index coordinates`() {
        val result = segmenter.segment(
            sourceWidth = 1080,
            sourceHeight = 2400,
            spans = listOf(
                span(0, "Get 40% off", 80, 820, 650, 875),
                span(1, "Use coupon code", 80, 910, 480, 960),
                span(2, "Valid until tomorrow", 80, 1000, 600, 1050)
            )
        )

        assertEquals(1, result.size)
        assertTrue(result.single().top > 600)
        assertTrue(result.single().bottom < 1300)
        assertEquals(setOf(0, 1, 2), result.single().spanIndexes)
    }

    @Test
    fun `keeps peer grid cards as separate spatial proposals`() {
        val result = segmenter.segment(
            sourceWidth = 1000,
            sourceHeight = 1600,
            spans = listOf(
                span(0, "20% off", 60, 420, 380, 470),
                span(1, "Redeem offer", 60, 520, 360, 570),
                span(2, "Free deal", 620, 420, 900, 470),
                span(3, "Claim now", 620, 520, 900, 570)
            )
        )

        assertEquals(2, result.size)
        assertEquals(setOf(0, 1), result[0].spanIndexes)
        assertEquals(setOf(2, 3), result[1].spanIndexes)
    }

    @Test
    fun `retains an edge-touching partial as an exclusion proposal`() {
        val result = segmenter.segment(
            sourceWidth = 1000,
            sourceHeight = 1600,
            spans = listOf(
                span(0, "Coupon offer", 80, 5, 520, 45),
                span(1, "20% off", 80, 55, 400, 95)
            )
        )

        assertEquals(1, result.size)
        assertEquals(0, result.single().top)
    }

    @Test
    fun `does not turn unrelated bounded chrome into a coupon region`() {
        val result = segmenter.segment(
            sourceWidth = 1000,
            sourceHeight = 1600,
            spans = listOf(
                span(0, "12 30", 20, 10, 120, 45),
                span(1, "Rewards", 60, 120, 300, 170),
                span(2, "Home Profile Settings", 40, 1500, 900, 1550)
            )
        )

        assertTrue(result.isEmpty())
    }

    @Test
    fun `raw components expose geometry without changing legacy lexical filtering`() {
        val spans = listOf(
            span(0, "Monthly entertainment", 80, 420, 380, 470),
            span(1, "First two months", 80, 500, 360, 550)
        )

        assertTrue(segmenter.segment(1000, 1600, spans).isEmpty())
        val raw = segmenter.rawComponents(1000, 1600, spans).single()
        assertEquals(80, raw.left)
        assertEquals(420, raw.top)
        assertEquals(380, raw.right)
        assertEquals(550, raw.bottom)
        assertEquals(setOf(0, 1), raw.spanIndexes)
    }

    private fun span(
        index: Int,
        text: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ) = BoundedOcrSpatialSegmenter.Span(index, text, left, top, right, bottom)
}
