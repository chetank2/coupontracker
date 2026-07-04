package com.example.coupontracker.extraction.vision

import com.example.coupontracker.data.model.Coupon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionFieldJsonParserTest {
    private val parser = VisionFieldJsonParser()

    @Test
    fun `accepts valid cards and states`() {
        val parsed = parser.parse(
            """
            {
              "confidence": 0.92,
              "cards": [
                {
                  "active": true,
                  "storeName": "IDFC FIRST Bank",
                  "description": "Monthly Interest",
                  "redeemCode": null,
                  "codeState": "NO_CODE_NEEDED",
                  "expiryState": "NOT_VISIBLE",
                  "layoutState": "MODAL_FOREGROUND",
                  "confidence": 0.91,
                  "evidence": "No code needed"
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(1, parsed.cards.size)
        assertEquals("IDFC FIRST Bank", parsed.activeCard?.storeName)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, parsed.activeCard?.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, parsed.activeCard?.expiryState)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, parsed.activeCard?.layoutState)
    }

    @Test
    fun `rejects malformed state tokens`() {
        assertThrows(IllegalArgumentException::class.java) {
            parser.parse(
                """
                {
                  "cards": [
                    {
                      "codeState": "MAYBE",
                      "expiryState": "NOT_VISIBLE",
                      "layoutState": "COMPLETE"
                    }
                  ]
                }
                """.trimIndent()
            )
        }
    }

    @Test
    fun `accepts compact field label schema`() {
        val parsed = parser.parse(
            """
            {"ls":"MODAL_FOREGROUND","sv":true,"s":"IXIGO","dv":true,"d":"Up to 30% Off","cs":"PRESENT","cv":true,"c":"SWGG224CYNU9SPA","es":"NOT_VISIBLE","ev":false,"e":null,"conf":0.8}
            """.trimIndent()
        )

        assertEquals("IXIGO", parsed.activeCard?.storeName)
        assertEquals("Up to 30% Off", parsed.activeCard?.description)
        assertEquals("SWGG224CYNU9SPA", parsed.activeCard?.redeemCode)
        assertEquals(Coupon.CodeState.PRESENT, parsed.activeCard?.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, parsed.activeCard?.expiryState)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, parsed.activeCard?.layoutState)
        assertTrue(parsed.activeCard?.fieldVisibility?.get("store") == true)
        assertTrue(parsed.activeCard?.fieldVisibility?.get("description") == true)
        assertTrue(parsed.activeCard?.fieldVisibility?.get("code") == true)
        assertFalse(parsed.activeCard?.fieldVisibility?.get("expiry") == true)
    }

    @Test
    fun `accepts compact no-code labels with boolean expiry state`() {
        val parsed = parser.parse(
            """
            {"ls":"MODAL_FOREGROUND","sv":true,"dv":true,"cs":"NO_CODE_NEEDED","cv":true,"es":true,"ev":true,"conf":0.95}
            """.trimIndent()
        )

        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, parsed.activeCard?.codeState)
        assertEquals(Coupon.ExpiryState.PRESENT, parsed.activeCard?.expiryState)
        assertNull(parsed.activeCard?.redeemCode)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, parsed.activeCard?.layoutState)
        assertTrue(parsed.activeCard?.fieldVisibility?.get("code") == true)
        assertTrue(parsed.activeCard?.fieldVisibility?.get("expiry") == true)
    }

    @Test
    fun `compact low confidence placeholder response parses as reviewable unknowns`() {
        val parsed = parser.parse(
            """
            {"cs":null,"conf":"LOW_CONFIDENCE","s":"store","d":"offer"}
            """.trimIndent()
        )

        assertEquals(0f, parsed.confidence)
        assertEquals(Coupon.LayoutState.LOW_CONFIDENCE, parsed.activeCard?.layoutState)
        assertEquals(Coupon.CodeState.UNKNOWN, parsed.activeCard?.codeState)
        assertEquals(Coupon.ExpiryState.UNKNOWN, parsed.activeCard?.expiryState)
        assertNull(parsed.activeCard?.storeName)
        assertNull(parsed.activeCard?.description)
        assertNull(parsed.activeCard?.redeemCode)
        assertNull(parsed.activeCard?.expiryText)
    }

    @Test
    fun `compact placeholder code and expiry are not accepted as field values`() {
        val parsed = parser.parse(
            """
            {"ls":"MODAL_FOREGROUND","cs":"PRESENT","cv":true,"c":"code","es":"PRESENT","ev":true,"e":"expiry","conf":0.8}
            """.trimIndent()
        )

        assertEquals(Coupon.CodeState.PRESENT, parsed.activeCard?.codeState)
        assertEquals(Coupon.ExpiryState.PRESENT, parsed.activeCard?.expiryState)
        assertNull(parsed.activeCard?.redeemCode)
        assertNull(parsed.activeCard?.expiryText)
    }

    @Test
    fun `nested field labels reject placeholder present text`() {
        assertThrows(IllegalArgumentException::class.java) {
            parser.parseFieldLabels(
                """
                {
                  "layoutState": "MODAL_FOREGROUND",
                  "confidence": 0.8,
                  "fields": {
                    "store": {"state":"PRESENT","text":"store","evidence":["store"],"confidence":0.8},
                    "description": {"state":"PRESENT","text":"offer","evidence":["offer"],"confidence":0.8},
                    "code": {"state":"UNKNOWN","text":null,"evidence":[],"confidence":0.8},
                    "expiry": {"state":"UNKNOWN","text":null,"evidence":[],"confidence":0.8}
                  }
                }
                """.trimIndent()
            )
        }
    }

    @Test
    fun `compact low confidence no-code state is preserved for OCR verification`() {
        val parsed = parser.parse(
            """
            {"ls":"MODAL_FOREGROUND","cs":"NO_CODE_NEEDED","cv":true,"sv":true,"dv":true,"es":true,"ev":true,"conf":"LOW_CONFIDENCE"}
            """.trimIndent()
        )

        assertEquals(0f, parsed.confidence)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, parsed.activeCard?.layoutState)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, parsed.activeCard?.codeState)
        assertEquals(Coupon.ExpiryState.UNKNOWN, parsed.activeCard?.expiryState)
        assertNull(parsed.activeCard?.redeemCode)
        assertTrue(parsed.activeCard?.fieldVisibility?.get("code") == true)
    }

    @Test
    fun `layout intent preserves foreground signal from low confidence layout`() {
        val intent = parser.parseLayoutIntent(
            """
            {
              "layoutState": "MODAL_FOREGROUND",
              "confidence": 0,
              "cards": [
                {
                  "active": true,
                  "foreground": true,
                  "confidence": 0,
                  "bounds": { "x": 0.2, "y": 0.2, "w": 0.8, "h": 0.8 }
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, intent.layoutState)
        assertTrue(intent.foregroundOrModal)
        assertEquals(0f, intent.confidence)
    }

    @Test
    fun `layout intent does not infer foreground from plain multi card layout`() {
        val intent = parser.parseLayoutIntent(
            """
            {
              "layoutState": "MULTI_CARD",
              "confidence": 0.82,
              "cards": [
                { "layoutState": "COMPLETE", "confidence": 0.8 }
              ]
            }
            """.trimIndent()
        )

        assertEquals(Coupon.LayoutState.MULTI_CARD, intent.layoutState)
        assertFalse(intent.foregroundOrModal)
    }
}
