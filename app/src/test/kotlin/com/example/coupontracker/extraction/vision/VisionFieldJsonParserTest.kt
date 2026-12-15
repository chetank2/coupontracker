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
    fun `crop printed states preserve uncertainty and only confirm independently grounded echoes`() {
        val raw = """{"layout":"COMPLETE","offer":[2],"expiryPrinted":"6 May","codePrinted":false}"""
        val parsed = parser.parseStrictFieldLabels(
            raw, storeGrounded = true, printedExpiryEvidence = setOf("6 May")
        )
        assertTrue(parsed.fields.store.visible == true)
        assertTrue(parsed.roleSpanIds.store.isEmpty())
        assertEquals(Coupon.CodeState.NOT_VISIBLE, parsed.fields.code.state)
        assertEquals(Coupon.ExpiryState.PRESENT, parsed.fields.expiry.state)
        assertNull(parsed.fields.expiry.text)
        assertEquals(Coupon.CodeState.UNKNOWN, parser.parseStrictFieldLabels(
            raw.replace("false", "null"), storeGrounded = true, printedExpiryEvidence = setOf("6 May")
        ).fields.code.state)
        assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(raw, storeGrounded = true, printedExpiryEvidence = setOf("7 May"))
        }
        assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(raw, printedExpiryEvidence = setOf("6 May"))
        }
    }

    @Test
    fun `numeric row selections become exact request aliases`() {
        val raw = """{"layout":"COMPLETE","store":[1],"offer":[2,3],"code":false,"expiry":false}"""
        val parsed = parser.parseStrictFieldLabels(raw)
        assertEquals(listOf("S1"), parsed.roleSpanIds.store)
        assertEquals(listOf("S2", "S3"), parsed.roleSpanIds.offer)
        for (invalid in listOf("[0]", "[-2]", "[2.5]", "[true]")) {
            assertThrows(VisionFieldLabelSchemaException::class.java) {
                parser.parseStrictFieldLabels(raw.replace("[2,3]", invalid))
            }
        }
    }

    @Test
    fun `positive role visibility only confirms bound crop aliases`() {
        val raw = """{"layout":"COMPLETE","store":true,"offer":true,"code":false,"expiry":false}"""
        assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(raw)
        }
        val parsed = parser.parseStrictFieldLabels(raw, boundStore = listOf("S1"), boundOffer = listOf("S2", "S3"))
        assertEquals(listOf("S1"), parsed.roleSpanIds.store)
        assertEquals(listOf("S2", "S3"), parsed.roleSpanIds.offer)
        assertEquals(Coupon.CodeState.NOT_VISIBLE, parsed.fields.code.state)
        val grouped = raw.replace(""""offer":true""", """"offer":["S2, S3"]""")
        assertEquals(listOf("S2", "S3"), parser.parseStrictFieldLabels(grouped, boundStore = listOf("S1")).roleSpanIds.offer)
    }

    @Test
    fun `named visibility fields accept exact aliases and preserve uncertainty`() {
        val raw = """{"layout":"COMPLETE","store":"S1","offer":["S2"],"code":null,"expiry":true}"""
        val parsed = parser.parseStrictFieldLabels(raw)
        assertEquals(Coupon.CodeState.UNKNOWN, parsed.fields.code.state)
        assertEquals(Coupon.ExpiryState.PRESENT, parsed.fields.expiry.state)
        assertEquals(listOf("S1"), parsed.roleSpanIds.store)
        assertNull(parsed.fields.expiry.text)
        assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(raw.replace("S1", "Merchant"))
        }
    }

    @Test
    fun `crop evidence binds visibility and uniquely assigned OCR aliases`() {
        val raw = """{"layout":"COMPLETE","store":["S1"],"offer":["S2","S2"],"codeVisible":false,"expiryVisible":true}"""
        val parsed = parser.parseStrictFieldLabels(raw)
        assertEquals(Coupon.CodeState.NOT_VISIBLE, parsed.fields.code.state)
        assertEquals(Coupon.ExpiryState.PRESENT, parsed.fields.expiry.state)
        assertTrue(parsed.expiryUsesCropOcr)
        assertTrue(parsed.roleSpanIds.expiry.isEmpty())
        assertNull(parsed.fields.expiry.text)
        assertEquals(listOf("S2"), parsed.roleSpanIds.offer)
        assertEquals(Coupon.CodeState.UNKNOWN, parser.parseStrictFieldLabels(
            raw.replace("false", "null")
        ).fields.code.state)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, parser.parseStrictFieldLabels(
            raw, noCodeGrounded = true
        ).fields.code.state)
        for (invalid in listOf(
            raw.replace("true", "\"31 May\"")
        )) {
            assertThrows(VisionFieldLabelSchemaException::class.java) { parser.parseStrictFieldLabels(invalid) }
        }
        assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(raw, confirmedCodeAlias = "S2")
        }
    }

    @Test
    fun `only grounded OCR roles resolve an overlap between store and offer`() {
        val selection = VisionRoleSpanIds(store = listOf("S1", "S2", "S3"), offer = listOf("S1", "S2", "S3"))
        val resolved = selection.resolveGroundedStoreOfferOverlap("S1", setOf("S2"))
        assertEquals(listOf("S1", "S3"), resolved.store)
        assertEquals(listOf("S2", "S3"), resolved.offer)
    }

    @Test
    fun `deferred code request keeps OCR roles while rejecting injected code`() {
        val raw = """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"expiry":"NOT_VISIBLE"}"""
        val parsed = parser.parseStrictFieldLabels(raw, deferCodeRole = true)
        assertEquals(Coupon.CodeState.UNKNOWN, parsed.fields.code.state)
        assertTrue(parsed.roleSpanIds.code.isEmpty())
        assertEquals(listOf("S2"), parsed.roleSpanIds.offer)
        assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(raw.dropLast(1) + ""","code":["S3"]}""", deferCodeRole = true)
        }
    }

    @Test
    fun `named expiry presence can confirm one OCR signal without supplying a date or roles`() {
        val raw = """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"code":["S3"],"expiry":"PRESENT"}"""
        assertThrows(VisionFieldLabelSchemaException::class.java) { parser.parseStrictFieldLabels(raw) }
        val parsed = parser.parseStrictFieldLabels(raw, hasUniqueExpiryOcr = true)
        assertEquals(Coupon.ExpiryState.PRESENT, parsed.fields.expiry.state)
        assertNull(parsed.fields.expiry.text)
        assertTrue(parsed.roleSpanIds.expiry.isEmpty())
        assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(raw.replace("PRESENT", "29 days"), hasUniqueExpiryOcr = true)
        }
    }

    @Test
    fun `named fields preserve strict states and OCR role arrays`() {
        val raw = """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"code":["S3"],"expiry":"NOT_VISIBLE"}"""
        val parsed = parser.parseStrictFieldLabels(raw)
        assertEquals(Coupon.LayoutState.COMPLETE, parsed.layoutState)
        assertEquals(Coupon.CodeState.PRESENT, parsed.fields.code.state)
        assertEquals(listOf("S3"), parsed.roleSpanIds.code)
        assertNull(parsed.fields.code.text)
        assertFalse(requireNotNull(parsed.fields.expiry.visible))

        for (invalid in listOf(
            raw.replace("""["S3"]""", """"S3""""),
            raw.replace(""","expiry":"NOT_VISIBLE" """.trimEnd(), ""),
            raw.dropLast(1) + ""","extra":true}"""
        )) {
            assertThrows(VisionFieldLabelSchemaException::class.java) { parser.parseStrictFieldLabels(invalid) }
        }
    }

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

    @Test
    fun `compact field labels parse only typed role span IDs`() {
        val result = parser.parseFieldLabels(
            """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"PRESENT","cv":true,"es":"UNKNOWN","ev":false,"conf":0.9,"sr":["s-c-crop-0"],"dr":["s-c-crop-1"],"cr":["s-c-crop-2"],"er":[]}"""
        )

        assertEquals(listOf("s-c-crop-0"), result.roleSpanIds.store)
        assertEquals(listOf("s-c-crop-1"), result.roleSpanIds.offer)
        assertEquals(listOf("s-c-crop-2"), result.roleSpanIds.code)
        assertTrue(result.roleSpanIds.expiry.isEmpty())
    }

    @Test
    fun `strict field labels expose content-free root schema code`() {
        val error = assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(
                """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"PRESENT","cv":true,"es":"NOT_VISIBLE","ev":false,"conf":0.9,"sr":[],"dr":[],"cr":[],"er":[],"code":"PRIVATE"}"""
            )
        }

        assertEquals(VisionFieldLabelSchemaFailureCode.ROOT_KEYS_MISMATCH, error.failureCode)
        assertEquals("ROOT_KEYS_MISMATCH", error.message)
    }

    @Test
    fun `strict field labels expose typed value failures without response content`() {
        val badVisibility = assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(
                """{"ls":"COMPLETE","sv":"true","dv":true,"cs":"PRESENT","cv":true,"es":"NOT_VISIBLE","ev":false,"conf":0.9,"sr":[],"dr":[],"cr":[],"er":[]}"""
            )
        }

        assertEquals(
            VisionFieldLabelSchemaFailureCode.VISIBILITY_TYPE_INVALID,
            badVisibility.failureCode
        )
    }

    @Test
    fun `strict role arrays identify key and JSON kind without content or coercion`() {
        val wrongKinds = listOf(
            "null" to VisionRoleArrayJsonKind.NULL,
            "\"private-span\"" to VisionRoleArrayJsonKind.STRING,
            "7" to VisionRoleArrayJsonKind.NUMBER,
            "true" to VisionRoleArrayJsonKind.BOOLEAN,
            "{}" to VisionRoleArrayJsonKind.OBJECT
        )
        val roleKeys = listOf("sr", "dr", "cr", "er")

        roleKeys.forEach { roleKey ->
            wrongKinds.forEach { (rawValue, expectedKind) ->
                val json = strictFieldJson(
                    sr = if (roleKey == "sr") rawValue else "[]",
                    dr = if (roleKey == "dr") rawValue else "[]",
                    cr = if (roleKey == "cr") rawValue else "[]",
                    er = if (roleKey == "er") rawValue else "[]"
                )
                val error = assertThrows(VisionFieldLabelSchemaException::class.java) {
                    parser.parseStrictFieldLabels(json)
                }

                assertEquals(
                    VisionFieldLabelSchemaFailureCode.ROLE_ARRAY_KIND_INVALID,
                    error.failureCode
                )
                assertEquals(roleKey, error.roleKey)
                assertEquals(expectedKind, error.roleJsonKind)
                assertEquals(
                    "ROLE_ARRAY_KIND_INVALID:$roleKey:${expectedKind.name}",
                    error.diagnosticCode
                )
                assertFalse(error.diagnosticCode.contains("private-span"))
                assertFalse(error.diagnosticCode.contains(rawValue))
            }
        }
    }

    @Test
    fun `strict field labels accept only direct or otherwise empty supported fences`() {
        val json = strictFieldJson()
        listOf(
            json,
            "```json\n$json\n```",
            "```\n$json\n```"
        ).forEach { raw ->
            val parsed = parser.parseStrictFieldLabels(raw)
            assertEquals(Coupon.LayoutState.COMPLETE, parsed.layoutState)
            assertEquals(json, parsed.rawEvidence)
        }
    }

    @Test
    fun `strict field labels reject prose suffix and concatenated objects as framing`() {
        listOf(
            "preamble ${strictFieldJson()}",
            "${strictFieldJson()} trailing",
            "${strictFieldJson()}${strictFieldJson()}"
        ).forEach { raw ->
            val error = assertThrows(VisionFieldLabelSchemaException::class.java) {
                parser.parseStrictFieldLabels(raw)
            }
            assertEquals(
                VisionFieldLabelSchemaFailureCode.JSON_FRAMING_INVALID,
                error.failureCode
            )
        }
    }

    @Test
    fun `strict field labels reject incomplete and balanced malformed syntax`() {
        listOf(
            strictFieldJson().dropLast(1),
            strictFieldJson().replace("\"conf\":0.9", "\"conf\":")
        ).forEach { raw ->
            val error = assertThrows(VisionFieldLabelSchemaException::class.java) {
                parser.parseStrictFieldLabels(raw)
            }
            assertEquals(
                VisionFieldLabelSchemaFailureCode.JSON_SYNTAX_INVALID,
                error.failureCode
            )
        }
    }

    @Test
    fun `strict field labels return typed enum failures`() {
        val cases = listOf(
            strictFieldJson(ls = "STACKED") to
                VisionFieldLabelSchemaFailureCode.LAYOUT_STATE_INVALID,
            strictFieldJson(cs = "MAYBE") to
                VisionFieldLabelSchemaFailureCode.CODE_STATE_INVALID,
            strictFieldJson(es = "SOMEDAY") to
                VisionFieldLabelSchemaFailureCode.EXPIRY_STATE_INVALID
        )

        cases.forEach { (raw, expected) ->
            val error = assertThrows(VisionFieldLabelSchemaException::class.java) {
                parser.parseStrictFieldLabels(raw)
            }
            assertEquals(expected, error.failureCode)
        }
    }

    @Test
    fun `strict field labels return typed confidence failures`() {
        val wrongType = assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(strictFieldJson(conf = "\"HIGH\""))
        }
        val outOfRange = assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(strictFieldJson(conf = "1.1"))
        }

        assertEquals(
            VisionFieldLabelSchemaFailureCode.CONFIDENCE_TYPE_INVALID,
            wrongType.failureCode
        )
        assertEquals(
            VisionFieldLabelSchemaFailureCode.CONFIDENCE_RANGE_INVALID,
            outOfRange.failureCode
        )
    }

    @Test
    fun `strict field labels reject blank role IDs and missing arrays`() {
        val blankRole = assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(strictFieldJson(sr = "[\"\"]"))
        }
        val missingArray = assertThrows(VisionFieldLabelSchemaException::class.java) {
            parser.parseStrictFieldLabels(strictFieldJson().replace(",\"er\":[]", ""))
        }

        assertEquals(VisionFieldLabelSchemaFailureCode.ROLE_ID_INVALID, blankRole.failureCode)
        assertEquals(
            VisionFieldLabelSchemaFailureCode.ROOT_KEYS_MISMATCH,
            missingArray.failureCode
        )
    }

    private fun strictFieldJson(
        ls: String = "COMPLETE",
        cs: String = "PRESENT",
        es: String = "NOT_VISIBLE",
        conf: String = "0.9",
        sr: String = "[]",
        dr: String = "[]",
        cr: String = "[]",
        er: String = "[]"
    ): String =
        """{"ls":"$ls","sv":true,"dv":true,"cs":"$cs","cv":true,"es":"$es","ev":false,"conf":$conf,"sr":$sr,"dr":$dr,"cr":$cr,"er":$er}"""
}
