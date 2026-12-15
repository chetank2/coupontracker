package com.example.coupontracker.extraction.layout

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CouponLayoutJsonParserTest {

    private val parser = CouponLayoutJsonParser()

    @Test
    fun `parses vlm layout json with visible fields`() {
        val detection = parser.parse(
            """
            {
              "confidence": 0.91,
              "cards": [
                {
                  "box": {"x": 12, "y": 80, "width": 300, "height": 180},
                  "completeness": "complete",
                  "confidence": 0.88,
                  "visibleFields": ["merchant", "offer", "code", "expiry"],
                  "reason": "full card visible"
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(LayoutDetectionSource.VLM, detection.source)
        assertEquals(1, detection.cards.size)
        assertEquals(CardCompleteness.COMPLETE, detection.cards[0].completeness)
        assertEquals(Rect(12, 80, 312, 260), detection.cards[0].bounds)
        assertTrue(detection.cards[0].visibleFields.contains(VisibleCouponField.CODE))
    }

    @Test
    fun `extracts first json object from surrounding model text`() {
        val detection = parser.parse(
            """
            Here is the result:
            {"cards":[{"box":{"x":0,"y":10,"width":100,"height":120},"completeness":"partial","confidence":0.7}]}
            Done.
            """.trimIndent()
        )

        assertEquals(1, detection.cards.size)
        assertEquals(CardCompleteness.PARTIAL, detection.cards[0].completeness)
    }

    @Test
    fun `missing bounds remain diagnostic-only and cannot create ownership region`() {
        val detection = parser.parse(
            """{"cards":[{"active":true,"confidence":0.99}],"confidence":0.99}"""
        )

        assertTrue(detection.cards.isEmpty())
        assertEquals("layout-v2", detection.diagnostics.contractVersion)
        assertEquals("legacy_pixel_bounds", detection.diagnostics.parserPath)
        assertTrue(detection.diagnostics.rejectedReasons.contains("card_0_missing_or_invalid_bounds"))
    }

    @Test
    fun `non-positive bounds cannot create ownership region`() {
        val detection = parser.parse(
            """{"cards":[{"box":{"x":10,"y":20,"width":0,"height":120}}]}"""
        )

        assertTrue(detection.cards.isEmpty())
        assertTrue(detection.diagnostics.rejectedReasons.contains("card_0_missing_or_invalid_bounds"))
    }

    @Test
    fun `layout contract rejects final coupon fields even when bounds exist`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            parser.parse(
                """{"cards":[{"box":{"x":10,"y":20,"width":100,"height":120},"code":"SAVE20"}]}"""
            )
        }

        assertTrue(error.message.orEmpty().contains("forbidden final field"))
    }
}
