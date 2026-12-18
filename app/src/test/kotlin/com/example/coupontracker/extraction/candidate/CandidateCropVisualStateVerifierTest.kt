package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.model.ModelExtractionResult
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateCropVisualStateVerifierTest {
    private val crop = mockk<Bitmap>(relaxed = true)

    @Test
    fun `visible promotion supports code absence independently of a bad offer row`() = runTest {
        val refs = listOf("Fresh Mart", "Flat 50 off").mapIndexed { index, value ->
            CandidateOcrSpanRef("s-c-crop-primary-$index", value, 10, index * 20, 150, index * 20 + 18)
        }
        val response = """{"codeArea":"OFFER_ONLY","layout":"COMPLETE","store":[1],"offer":[99],"expiryPrinted":false}"""
        val grounded = overflowAuthority(refs).copy(groundedOffer = "Flat 50 off")
        suspend fun codeRow(raw: String, ocr: CandidateCropOcrAuthority) =
            CandidateVisualEvidenceMapper.toEvidence("session", "candidate", verifier(raw).verify(crop, ocr))
                .single { it.fieldType == "CODE" }

        val code = codeRow(response, grounded)
        assertEquals(Coupon.CodeState.NOT_VISIBLE, code.absenceState)
        assertEquals("ACCEPTED", code.status)
        assertEquals("REJECTED", codeRow(response, grounded.copy(groundedOffer = null)).status)
        assertEquals("REJECTED", codeRow(response.replace("COMPLETE", "PARTIAL"), grounded).status)
        for (observation in listOf("UNCLEAR", "TOKEN_VISIBLE", "NO_CODE_NEEDED")) {
            assertEquals("REJECTED", codeRow(response.replace("OFFER_ONLY", observation), grounded).status)
        }
    }

    @Test
    fun `bad offer rows preserve the independent code result only for a trusted crop`() = runTest {
        val refs = listOf("Fresh Mart", "Flat 50 off").mapIndexed { index, value ->
            CandidateOcrSpanRef("s-c-crop-primary-$index", value, 10, index * 20, 150, index * 20 + 18)
        }
        for (badOffer in listOf("true", "[99]")) {
            val response = """{"layout":"COMPLETE","store":[1],"offer":$badOffer,"expiryPrinted":false,"codePrinted":false}"""
            val result = verifier(response).verify(crop, overflowAuthority(refs))
            assertTrue(result is CandidateVisualVerification.ReviewRequired)
            val rows = CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result)
            assertEquals("REJECTED", rows.single { it.fieldType == "OFFER_VISIBILITY" }.status)
            val code = rows.single { it.fieldType == "CODE" }
            assertEquals("ACCEPTED", code.status)
            assertEquals(Coupon.CodeState.NOT_VISIBLE, code.absenceState)

            val partial = verifier(response.replace("COMPLETE", "PARTIAL")).verify(crop, overflowAuthority(refs))
            assertEquals("REJECTED", CandidateVisualEvidenceMapper.toEvidence("session", "candidate", partial)
                .single { it.fieldType == "CODE" }.status)
        }
    }

    @Test
    fun `verified visual states contain no exact VLM values`() = runTest {
        val result = verifier(validPresentCodeResponse()).verify(
            crop,
            authority(exactCode = "SAVE50")
        )

        assertTrue(result is CandidateVisualVerification.Verified)
        assertEquals(VisualDiagnosticOutcome.SUCCESS_WITH_RESULT, result.toDiagnostic().outcome)
        val rows = CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result, now = 10L)
        assertEquals(7, rows.size)
        assertTrue(rows.all { it.source == CandidateVisualEvidenceMapper.SOURCE })
        assertTrue(rows.all { it.proposedValue == null })
        assertTrue(rows.all { it.status == "ACCEPTED" })
        assertEquals(
            Coupon.CodeState.PRESENT,
            rows.first { it.fieldType == "CODE" }.absenceState
        )
    }

    @Test
    fun `OCR exact code contradicting VLM no-code routes to review`() = runTest {
        val result = verifier(
            compactResponse(codeState = Coupon.CodeState.NO_CODE_NEEDED, codeVisible = true)
        ).verify(crop, authority(exactCode = "SAVE50"))

        assertTrue(result is CandidateVisualVerification.ReviewRequired)
        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.reason.contains("OCR_CODE_CONTRADICTS_VLM_NO_CODE_STATE"))
        val rows = CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result)
        assertTrue(rows.all { it.status == "REJECTED" })
        assertTrue(rows.all { it.proposedValue == null })
    }

    @Test
    fun `visual no-code and expiry visibility remain diagnostic without exact values`() = runTest {
        val result = verifier(
            compactResponse(codeState = Coupon.CodeState.NO_CODE_NEEDED, codeVisible = true)
        ).verify(
            crop,
            CandidateCropOcrAuthority(
                rawText = "Fresh Mart\nFlat 50 off groceries\nNo code needed",
                exactCode = null,
                noCodeGrounded = true,
                expiryGrounded = false
            )
        )

        assertTrue(result is CandidateVisualVerification.Verified)
        val rows = CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result)
        assertEquals(
            Coupon.CodeState.NO_CODE_NEEDED,
            rows.first { it.fieldType == "CODE" }.absenceState
        )
        assertEquals(
            "NOT_VISIBLE",
            rows.first { it.fieldType == "EXPIRY_VISIBILITY" }.absenceState
        )
        assertTrue(rows.all { it.proposedValue == null })
    }

    @Test
    fun `OCR expiry contradicting VLM not-visible routes to review`() = runTest {
        val result = verifier(validPresentCodeResponse()).verify(
            crop,
            authority(exactCode = "SAVE50", expiryGrounded = true)
        )

        assertTrue(result is CandidateVisualVerification.ReviewRequired)
        assertTrue(
            (result as CandidateVisualVerification.ReviewRequired).reason
                .contains("OCR_EXPIRY_CONTRADICTS_VLM_NOT_VISIBLE_STATE")
        )
    }

    @Test
    fun `unknown visual expiry state remains review`() = runTest {
        val response = """
            {"ls":"COMPLETE","sv":true,"dv":true,"cs":"PRESENT","cv":true,
             "es":"UNKNOWN","ev":false,"conf":0.9,
             "sr":[],"dr":[],"cr":[],"er":[]}
        """.trimIndent()

        val result = verifier(response).verify(crop, authority(exactCode = "SAVEXY"))

        assertTrue(result is CandidateVisualVerification.ReviewRequired)
        assertTrue(
            (result as CandidateVisualVerification.ReviewRequired).reason
                .contains("VLM_EXPIRY_STATE_UNRESOLVED")
        )
    }

    @Test
    fun `crop layout contamination partial and abstention have distinct review reasons`() = runTest {
        val expected = mapOf(
            Coupon.LayoutState.MULTI_CARD to "VLM_CROP_MULTI_CARD_CONTAMINATION",
            Coupon.LayoutState.PARTIAL to "VLM_CROP_PARTIAL",
            Coupon.LayoutState.LOW_CONFIDENCE to "VLM_CROP_LAYOUT_ABSTAINED"
        )

        expected.forEach { (layout, reason) ->
            val response = compactResponse(
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                codeVisible = true
            ).replace("\"COMPLETE\"", "\"$layout\"")
            val result = verifier(response).verify(
                crop,
                CandidateCropOcrAuthority(
                    rawText = "Fresh Mart\nFlat 50 off\nNo code needed",
                    exactCode = null,
                    noCodeGrounded = true,
                    expiryGrounded = false
                )
            )

            val review = result as CandidateVisualVerification.ReviewRequired
            assertEquals(reason, review.reason)
            assertEquals(CandidateVisualDisposition.REVIEW, review.disposition)
            assertTrue(review.state?.contradictionReasons?.contains(reason) == true)
        }
    }

    @Test
    fun `field schema rejects unsupported VLM exact code key`() = runTest {
        val response = """
            {"ls":"COMPLETE","sv":true,"dv":true,"cs":"PRESENT","cv":true,
             "c":"HALLUCINATED99","es":"NOT_VISIBLE","ev":false,"conf":0.9}
        """.trimIndent()

        val result = verifier(response).verify(crop, authority(exactCode = null))

        assertTrue(result is CandidateVisualVerification.ReviewRequired)
        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.reason.startsWith("VLM_MALFORMED_RESPONSE"))
        assertEquals(CandidateVisualDisposition.REVIEW, review.disposition)
        CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result).forEach {
            assertNull(it.proposedValue)
        }
    }

    @Test
    fun `field schema rejects VLM exact text even when matching crop OCR`() = runTest {
        val response = """
            {"ls":"COMPLETE","sv":true,"dv":true,"cs":"PRESENT","cv":true,
             "c":"SAVE50","es":"NOT_VISIBLE","ev":false,"conf":0.9}
        """.trimIndent()

        val result = verifier(response).verify(crop, authority(exactCode = "SAVE50"))

        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.reason.startsWith("VLM_MALFORMED_RESPONSE"))
        assertEquals(CandidateVisualDisposition.REVIEW, review.disposition)
    }

    @Test
    fun `strict role array schema violation reviews immediately with zero writes`() = runTest {
        val response =
            """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"UNKNOWN","cv":false,"es":"UNKNOWN","ev":false,"conf":0,"sr":"private-span","dr":[],"cr":[],"er":[]}"""

        val result = verifier(response).verify(crop, authority(exactCode = null))
        val review = result as CandidateVisualVerification.ReviewRequired

        assertEquals(CandidateVisualDisposition.REVIEW, review.disposition)
        assertEquals(
            "VLM_MALFORMED_RESPONSE:ROLE_ARRAY_KIND_INVALID:sr:STRING",
            review.reason
        )
        assertTrue(!review.reason.contains("private-span"))
        assertTrue(
            CandidateVisualEvidenceMapper.toEvidence("session", "candidate", result)
                .all { it.proposedValue == null && it.status == "REJECTED" }
        )
    }

    @Test
    fun `native inference failure remains retryable`() = runTest {
        val verifier = CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Available },
            inference = { _, _ -> throw IllegalStateException("private transport detail") }
        )

        val result = verifier.verify(crop, authority(exactCode = null))
        val review = result as CandidateVisualVerification.ReviewRequired

        assertEquals(CandidateVisualDisposition.RETRYABLE_FAILURE, review.disposition)
        assertEquals("VLM_INFERENCE_FAILED:IllegalStateException", review.reason)
        assertTrue(!review.reason.contains("private transport detail"))
    }

    @Test
    fun `numeric model confidence cannot change a valid categorical role decision`() = runTest {
        val refs = listOf(
            CandidateOcrSpanRef("s-c-crop-primary-store-0", "Fresh Mart", 0, 0, 100, 20),
            CandidateOcrSpanRef("s-c-crop-primary-offer-0", "Flat 50 off groceries", 0, 25, 180, 45),
            CandidateOcrSpanRef("s-c-crop-primary-code-0", "Code SAVE50", 0, 50, 120, 70)
        )
        val authority = CandidateCropOcrAuthority(
            rawText = refs.joinToString("\n") { it.text },
            exactCode = "SAVE50",
            noCodeGrounded = false,
            expiryGrounded = false,
            spanRefs = refs,
            candidateSpanPrefix = "s-c-crop",
            roleAdjudicationRequired = true
        )
        fun response(confidence: Double) = """
            {"ls":"COMPLETE","sv":true,"dv":true,"cs":"PRESENT","cv":true,
             "es":"NOT_VISIBLE","ev":false,"conf":$confidence,
             "sr":["S1"],"dr":["S2"],"cr":["S3"],"er":[]}
        """.trimIndent()

        val high = verifier(response(0.99)).verify(crop, authority)
        val low = verifier(response(0.01)).verify(crop, authority)

        assertTrue(high is CandidateVisualVerification.Verified)
        assertTrue(low is CandidateVisualVerification.Verified)
        assertEquals(
            (high as CandidateVisualVerification.Verified).state.roleSpanIds,
            (low as CandidateVisualVerification.Verified).state.roleSpanIds
        )
        assertEquals(refs[0].id, high.state.roleSpanIds.store.single())
        assertEquals(refs[1].id, high.state.roleSpanIds.offer.single())
        assertEquals(refs[2].id, high.state.roleSpanIds.code.single())
    }

    @Test
    fun `field inference receives aliases and never durable OCR ids`() = runTest {
        val refs = listOf(
            CandidateOcrSpanRef("s-c-crop-primary-store-0", "Fresh Mart", 0, 0, 100, 20),
            CandidateOcrSpanRef("s-c-crop-primary-offer-0", "Flat 50 off", 0, 25, 140, 45)
        )
        var request = ""
        val verifier = CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Available },
            inference = { _, prompt ->
                request = prompt
                """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"NOT_VISIBLE","cv":false,"es":"NOT_VISIBLE","ev":false,"conf":0.8,"sr":["S1"],"dr":["S2"],"cr":[],"er":[]}"""
            }
        )

        val result = verifier.verify(
            crop,
            CandidateCropOcrAuthority(
                rawText = refs.joinToString("\n") { it.text },
                exactCode = null,
                noCodeGrounded = false,
                expiryGrounded = false,
                spanRefs = refs,
                candidateSpanPrefix = "s-c-crop",
                roleAdjudicationRequired = true
            )
        )

        assertTrue(result is CandidateVisualVerification.Verified)
        assertTrue(request.contains("S1|0,0,100,20|Fresh Mart"))
        assertTrue(request.contains("S2|0,25,140,45|Flat 50 off"))
        assertTrue(!request.contains("s-c-crop-primary"))
    }

    @Test
    fun `unknown or cross role response aliases route to durable review`() = runTest {
        val ref = CandidateOcrSpanRef(
            "s-c-crop-primary-store-0", "Fresh Mart", 0, 0, 100, 20
        )
        fun authority() = CandidateCropOcrAuthority(
            rawText = ref.text,
            exactCode = null,
            noCodeGrounded = false,
            expiryGrounded = false,
            spanRefs = listOf(ref),
            candidateSpanPrefix = "s-c-crop",
            roleAdjudicationRequired = true
        )
        fun response(store: String, offer: String) =
            """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"NOT_VISIBLE","cv":false,"es":"NOT_VISIBLE","ev":false,"conf":0.8,"sr":["$store"],"dr":["$offer"],"cr":[],"er":[]}"""

        val unknown = verifier(response("S9", "S1")).verify(crop, authority())
        val crossRole = verifier(response("S1", "S1")).verify(crop, authority())

        assertEquals(
            "VLM_ROLE_UNKNOWN_ALIAS",
            (unknown as CandidateVisualVerification.ReviewRequired).reason
        )
        assertEquals(CandidateVisualDisposition.REVIEW, unknown.disposition)
        assertEquals(
            "VLM_ROLE_ALIAS_DUPLICATE_OR_CROSS_ROLE",
            (crossRole as CandidateVisualVerification.ReviewRequired).reason
        )
        assertEquals(CandidateVisualDisposition.REVIEW, crossRole.disposition)
    }

    @Test
    fun `nonexact response alias emits typed content free diagnostic`() = runTest {
        val privateOcrText = "Private Merchant"
        val ref = CandidateOcrSpanRef(
            "s-c-crop-primary-store-0", privateOcrText, 0, 0, 100, 20
        )
        val result = verifier(
            """{"ls":"COMPLETE","sv":true,"dv":false,"cs":"NOT_VISIBLE","cv":false,"es":"NOT_VISIBLE","ev":false,"conf":0.8,"sr":["s1"],"dr":[],"cr":[],"er":[]}"""
        ).verify(
            crop,
            CandidateCropOcrAuthority(
                rawText = privateOcrText,
                exactCode = null,
                noCodeGrounded = false,
                expiryGrounded = false,
                spanRefs = listOf(ref),
                candidateSpanPrefix = "s-c-crop",
                roleAdjudicationRequired = true
            )
        )

        val review = result as CandidateVisualVerification.ReviewRequired
        val failureCode = review.toDiagnostic().failureCode.orEmpty()
        assertTrue(failureCode.startsWith("VLM_ROLE_ALIAS_INVALID:"))
        assertTrue(failureCode.contains("lowercase=1"))
        assertTrue(failureCode.contains("transmitted=1"))
        assertTrue(!failureCode.contains("s1"))
        assertTrue(!failureCode.contains(privateOcrText))
    }

    @Test
    fun `Gemma confirms visibility while OCR binds the unique exact code row`() = runTest {
        val refs = listOf("Fresh Mart", "Flat 50 off", "Redeem", "SAVE50").mapIndexed { index, value ->
            CandidateOcrSpanRef("s-c-crop-primary-$index", value, 10, index * 20, 150, index * 20 + 18)
        }
        val model = mockk<GemmaVisionCouponModel>()
        val control = mockk<GemmaVisionControl>()
        var prompt = ""
        var code = "true"
        every { control.gate() } returns GemmaVisionGateDecision(requested = true, allowed = true)
        coEvery { model.extractRawFromImage(image = crop, ocrText = any(), prompt = any(), options = any()) } coAnswers {
            prompt = arg(2)
            ModelExtractionResult(
                canonicalJson = """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"codePrinted":$code,"expiryPrinted":false}""",
                latencyMs = 1L,
                usedFallback = false
            )
        }
        val verifier = CandidateCropVisualStateVerifier(model, control)
        val authority = overflowAuthority(refs).copy(exactCode = "SAVE50", roleAdjudicationRequired = true)
        val result = verifier.verify(crop, authority) as CandidateVisualVerification.Verified

        assertTrue(prompt.contains("Check S4"))
        assertTrue(GemmaVisionCouponModel.isFieldLabelPrompt(prompt))
        assertEquals(listOf(refs[3].id), result.state.roleSpanIds.code)
        assertTrue(verifier.verify(crop, authority.copy(exactCode = null)) is CandidateVisualVerification.ReviewRequired)
        code = "\"SAVE50\""
        val echo = verifier.verify(crop, authority) as CandidateVisualVerification.Verified
        assertEquals(listOf(refs[3].id), echo.state.roleSpanIds.code)
        code = "\"UNSUPPORTED\""
        assertTrue(verifier.verify(crop, authority) is CandidateVisualVerification.ReviewRequired)
    }

    @Test
    fun `OCR presence alone does not validate an incomplete merchant or offer`() = runTest {
        val refs = listOf("YOU", "FLAT", "300 OFF", "SAVE50", "Fresh Mart").mapIndexed { index, value ->
            CandidateOcrSpanRef("s-c-crop-primary-$index", value, 10, index * 20, 150, index * 20 + 18)
        }
        val result = verifier(
            """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"code":["S4"],"expiry":"NOT_VISIBLE"}"""
        ).verify(crop, overflowAuthority(refs).copy(exactCode = "SAVE50", roleAdjudicationRequired = true))

        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.toString(), review.state?.contradictionReasons.orEmpty().containsAll(
            listOf("VLM_STORE_ROLE_INCOMPLETE", "VLM_OFFER_ROLE_INCOMPLETE")
        ))
    }

    @Test
    fun `an isolated merchant rejects an unrelated headline word`() = runTest {
        val refs = listOf(
            CandidateOcrSpanRef("s-c-crop-primary-0", "Exclusive", 10, 10, 100, 30),
            CandidateOcrSpanRef("s-c-crop-primary-1", "Free shipping", 10, 50, 150, 75),
            CandidateOcrSpanRef("s-c-crop-primary-2", "SHIPFREE", 10, 100, 140, 125),
            CandidateOcrSpanRef("s-c-crop-primary-3", "Paperlane", 10, 200, 90, 225)
        )
        val result = verifier(
            """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"code":"PRESENT","expiry":"NOT_VISIBLE"}"""
        ).verify(crop, overflowAuthority(refs).copy(exactCode = "SHIPFREE", roleAdjudicationRequired = true))

        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.toString(), review.state?.contradictionReasons.orEmpty().contains("VLM_STORE_ROLE_INCOMPLETE"))
    }

    @Test
    fun `named fields cannot replace a corroborated code with another selected word`() = runTest {
        val refs = listOf("Example Store", "Flat 50 off", "SAVE50", "Redeem").mapIndexed { index, value ->
            CandidateOcrSpanRef("s-c-crop-primary-$index", value, 10, index * 20, 150, index * 20 + 18)
        }
        val result = verifier(
            """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"code":["S4"],"expiry":"NOT_VISIBLE"}"""
        ).verify(crop, overflowAuthority(refs).copy(exactCode = "SAVE50"))

        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.reason.contains("VLM_CODE_ROLE_CONTRADICTS_EXACT_CROP_OCR"))
    }

    @Test
    fun `overflowed role request is accepted when every required role is resolved`() = runTest {
        val refs = overflowRefs()
        val result = verifier(
            """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"NOT_VISIBLE","cv":false,"es":"NOT_VISIBLE","ev":false,"conf":0.8,"sr":["S1"],"dr":["S2"],"cr":[],"er":[]}"""
        ).verify(crop, overflowAuthority(refs))

        assertTrue(result is CandidateVisualVerification.Verified)
        val state = (result as CandidateVisualVerification.Verified).state
        assertEquals(refs[0].id, state.roleSpanIds.store.single())
        assertEquals(refs[2].id, state.roleSpanIds.offer.single())
    }

    @Test
    fun `overflowed role request cannot authorize when a required role is unresolved`() = runTest {
        val refs = overflowRefs()
        val result = verifier(
            """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"NOT_VISIBLE","cv":false,"es":"NOT_VISIBLE","ev":false,"conf":0.8,"sr":["S1"],"dr":[],"cr":[],"er":[]}"""
        ).verify(crop, overflowAuthority(refs))

        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.state?.roleSpanIds?.store?.isNotEmpty() == true)
        assertEquals(
            "VLM_VISUAL_STATE_CONTRADICTION:VLM_ROLE_REQUEST_OVERFLOW_UNRESOLVED",
            review.reason
        )
        assertEquals(CandidateVisualDisposition.REVIEW, review.disposition)
    }

    @Test
    fun `overflow with crop OCR code cannot accept VLM not-visible and empty code role`() = runTest {
        val refs = overflowRefs()
        val result = verifier(
            """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"NOT_VISIBLE","cv":false,"es":"NOT_VISIBLE","ev":false,"conf":0.8,"sr":["S1"],"dr":["S2"],"cr":[],"er":[]}"""
        ).verify(
            crop,
            overflowAuthority(refs).copy(exactCode = "SAVE50")
        )

        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.reason.contains("OCR_CODE_CONTRADICTS_VLM_NOT_VISIBLE_STATE"))
        assertTrue(review.state?.contradictionReasons?.contains("VLM_ROLE_REQUEST_OVERFLOW_UNRESOLVED") == true)
        assertEquals(CandidateVisualDisposition.REVIEW, review.disposition)
    }

    @Test
    fun `overflow with crop OCR expiry cannot accept VLM not-visible and empty expiry role`() = runTest {
        val refs = overflowRefs()
        val result = verifier(
            """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"NOT_VISIBLE","cv":false,"es":"NOT_VISIBLE","ev":false,"conf":0.8,"sr":["S1"],"dr":["S2"],"cr":[],"er":[]}"""
        ).verify(
            crop,
            overflowAuthority(refs).copy(expiryGrounded = true)
        )

        val review = result as CandidateVisualVerification.ReviewRequired
        assertTrue(review.reason.contains("OCR_EXPIRY_CONTRADICTS_VLM_NOT_VISIBLE_STATE"))
        assertTrue(review.state?.contradictionReasons?.contains("VLM_ROLE_REQUEST_OVERFLOW_UNRESOLVED") == true)
        assertEquals(CandidateVisualDisposition.REVIEW, review.disposition)
    }

    @Test
    fun `role adjudication requires each state-required role rather than any role`() = runTest {
        val refs = listOf(
            CandidateOcrSpanRef("s-c-crop-primary-store-0", "Fresh Mart", 0, 0, 100, 20),
            CandidateOcrSpanRef("s-c-crop-primary-offer-0", "Flat 50 off", 0, 25, 140, 45)
        )
        val result = verifier(
            """{"ls":"COMPLETE","sv":true,"dv":true,"cs":"NOT_VISIBLE","cv":false,"es":"NOT_VISIBLE","ev":false,"conf":0.8,"sr":["S1"],"dr":[],"cr":[],"er":[]}"""
        ).verify(
            crop,
            CandidateCropOcrAuthority(
                rawText = refs.joinToString("\n") { it.text },
                exactCode = null,
                noCodeGrounded = false,
                expiryGrounded = false,
                spanRefs = refs,
                candidateSpanPrefix = "s-c-crop",
                roleAdjudicationRequired = true
            )
        )

        assertTrue(
            (result as CandidateVisualVerification.ReviewRequired).reason
                .contains("VLM_OFFER_ROLE_ID_REQUIRED")
        )
    }

    @Test
    fun `default wire preserves budget durable alias mapping and separate image requests`() = runTest {
        val refs = listOf("Fresh Mart", "Flat 50 off").mapIndexed { index, value ->
            CandidateOcrSpanRef("s-c-crop-primary-$index", value, 10, index * 20, 150, index * 20 + 18)
        }
        val authority = overflowAuthority(refs)
        val runtime = mockk<GemmaVisionRuntime>()
        val control = mockk<GemmaVisionControl>()
        every { control.gate() } returns GemmaVisionGateDecision(true, true)
        val verifier = CandidateCropVisualStateVerifier(GemmaVisionCouponModel(runtime), control)
        val prompts = mutableListOf<String>()
        val counts = mutableListOf<Int>()
        coEvery { runtime.runVisionInferenceOrThrow(crop, any(), any<GemmaVisionRuntime.VisionRequestOptions>()) } coAnswers {
            prompts += arg<String>(1)
            counts += arg<GemmaVisionRuntime.VisionRequestOptions>(2).generationBudget.maxItems
            when (prompts.size) {
                1 -> """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"expiryPrinted":false}"""
                2 -> """{"codeArea":"READABLE_NO_TOKEN"}"""
                else -> throw kotlinx.coroutines.CancellationException()
            }
        }
        val accepted = verifier.verify(crop, authority) as CandidateVisualVerification.Verified
        assertEquals(listOf(2, 0), counts)
        assertEquals("S1|Fresh Mart\nS2|Flat 50 off", prompts[0].substringAfter("\nOCR:\n"))
        assertEquals(com.example.coupontracker.extraction.vision.GemmaVisionPrompts.CODE_AREA_IMAGE_ONLY, prompts[1])
        assertEquals(listOf(refs[0].id), accepted.state.roleSpanIds.store)
        assertEquals(listOf(refs[1].id), accepted.state.roleSpanIds.offer)
        assertTrue(runCatching { verifier.verify(crop, authority) }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertEquals(3, prompts.size)
    }

    @Test
    fun `field budget counts transmitted aliases and code area receives only the image`() = runTest {
        val refs = overflowRefs()
        val authority = overflowAuthority(refs)
        val expectedAliasCount = requireNotNull(authority.roleRequest()).transmittedSpanCount
        val model = mockk<GemmaVisionCouponModel>()
        val control = mockk<GemmaVisionControl>()
        var options: GemmaVisionRuntime.VisionRequestOptions? = null
        every { control.gate() } returns GemmaVisionGateDecision(requested = true, allowed = true)
        coEvery {
            model.extractRawFromImage(
                image = crop,
                ocrText = any(),
                prompt = any(),
                options = any()
            )
        } coAnswers {
            options = arg(3)
            ModelExtractionResult(
                canonicalJson = """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"expiryPrinted":false}""",
                latencyMs = 1L,
                usedFallback = false
            )
        }
        coEvery {
            model.extractRawFromImage(
                image = crop,
                ocrText = null,
                prompt = com.example.coupontracker.extraction.vision.GemmaVisionPrompts.CODE_AREA_IMAGE_ONLY,
                options = match { it.stage == "code_area" && it.generationBudget.maxItems == 0 }
            )
        } returns ModelExtractionResult(
            canonicalJson = """{"codeArea":"READABLE_NO_TOKEN"}""",
            latencyMs = 1L,
            usedFallback = false
        )

        val result = CandidateCropVisualStateVerifier(model, control).verify(crop, authority)

        assertTrue(result is CandidateVisualVerification.Verified)
        assertEquals(Coupon.CodeState.NOT_VISIBLE, (result as CandidateVisualVerification.Verified).state.codeState)
        assertEquals(expectedAliasCount, options?.generationBudget?.maxItems)
    }

    @Test
    fun `offer card observation recovers only a grounded offer and checks uncertain expiry independently`() = runTest {
        val refs = listOf("Fresh Mart", "Flat 50 off").mapIndexed { index, value ->
            CandidateOcrSpanRef("s-c-crop-primary-$index", value, 10, index * 20, 150, index * 20 + 18)
        }
        var expiryCalls = 0
        val verifier = CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Available },
            inference = { _, _, _, _ ->
                """{"layout":"COMPLETE","store":["S1"],"offer":[999],"expiryPrinted":null}"""
            },
            imageOnlyCodeArea = { _, _ -> """{"codeArea":"OFFER_ONLY"}""" },
            imageOnlyExpiry = { _, _ ->
                expiryCalls++
                """{"expiry":"NOT_VISIBLE"}"""
            }
        )
        val grounded = overflowAuthority(refs).copy(groundedOffer = "Flat 50 off")
        val accepted = verifier.verify(crop, grounded) as CandidateVisualVerification.Verified
        assertTrue(accepted.state.offerVisible)
        assertEquals(Coupon.CodeState.NOT_VISIBLE, accepted.state.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, accepted.state.expiryState)
        assertTrue(verifier.verify(crop, grounded.copy(groundedOffer = null)) is CandidateVisualVerification.ReviewRequired)
        assertTrue(verifier.verify(crop, grounded.copy(expiryGrounded = true)) is CandidateVisualVerification.ReviewRequired)
        assertEquals(1, expiryCalls)
    }

    @Test
    fun `empty or incomplete offer votes preserve independently confirmed crop OCR`() = runTest {
        val refs = listOf("Fresh Mart", "Flat 50 off", "Sitewide").mapIndexed { index, value ->
            CandidateOcrSpanRef("s-c-crop-primary-$index", value, 10, index * 20, 150, index * 20 + 18)
        }
        val grounded = overflowAuthority(refs).copy(groundedOffer = "Flat 50 off")

        for (selection in listOf("[]", """["S3"]""")) {
            val verifier = CandidateCropVisualStateVerifier(
                availability = { CandidateVlmAvailability.Available },
                inference = { _, _, _, _ ->
                    """{"layout":"COMPLETE","store":["S1"],"offer":$selection,"expiryPrinted":false}"""
                },
                imageOnlyCodeArea = { _, _ -> """{"codeArea":"OFFER_ONLY"}""" }
            )
            val accepted = verifier.verify(crop, grounded) as CandidateVisualVerification.Verified
            assertTrue(accepted.state.offerVisible)
            assertEquals(Coupon.CodeState.NOT_VISIBLE, accepted.state.codeState)
            assertTrue(accepted.state.roleSpanIds.offer.isEmpty())
            assertTrue(verifier.verify(
                crop, grounded.copy(groundedOffer = null)
            ) is CandidateVisualVerification.ReviewRequired)
        }
    }

    @Test
    fun `disabled VLM routes to review without inference`() = runTest {
        var called = false
        val verifier = CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Unavailable(com.example.coupontracker.llm.gemma.GemmaVisionBlockReason.USER_DISABLED) },
            inference = { _, _ -> called = true; validPresentCodeResponse() }
        )

        val result = verifier.verify(crop, authority(exactCode = "SAVE50"))

        assertEquals("GEMMA_GATE_USER_DISABLED", (result as CandidateVisualVerification.ReviewRequired).reason)
        assertEquals(VisualDiagnosticOutcome.DISABLED, result.toDiagnostic().outcome)
        assertTrue(!called)
    }

    @Test
    fun `missing VLM model routes to review`() = runTest {
        val verifier = CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Unavailable(com.example.coupontracker.llm.gemma.GemmaVisionBlockReason.MODEL_NOT_INSTALLED) },
            inference = { _, _ -> validPresentCodeResponse() }
        )

        val result = verifier.verify(crop, authority(exactCode = "SAVE50"))

        assertEquals("GEMMA_GATE_MODEL_NOT_INSTALLED", (result as CandidateVisualVerification.ReviewRequired).reason)
        assertEquals(VisualDiagnosticOutcome.UNAVAILABLE, result.toDiagnostic().outcome)
    }

    @Test
    fun `malformed VLM response routes to review`() = runTest {
        val result = verifier("not-json").verify(crop, authority(exactCode = "SAVE50"))

        val reason = (result as CandidateVisualVerification.ReviewRequired).reason
        assertEquals("VLM_MALFORMED_RESPONSE:JSON_FRAMING_INVALID", reason)
        assertEquals(VisualDiagnosticOutcome.MALFORMED, result.toDiagnostic().outcome)
    }

    @Test
    fun `VLM timeout routes to review`() = runTest {
        val verifier = CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Available },
            inference = { _, _ -> delay(100); validPresentCodeResponse() },
            runtimePolicy = VisionRuntimePolicy(
                fieldLabelResponseTimeoutMs = 5L,
                fieldLabelTimeoutGraceMs = 0L,
                layoutResponseTimeoutMs = 5L,
                layoutMaxImageEdge = 384,
                layoutDetectorTimeoutMs = 5L
            )
        )

        val result = verifier.verify(crop, authority(exactCode = "SAVE50"))

        val review = result as CandidateVisualVerification.ReviewRequired
        assertEquals("VLM_TIMEOUT_RECOVERY_REQUIRED", review.reason)
        assertEquals(CandidateVisualDisposition.REVIEW, review.disposition)
        assertEquals(
            com.example.coupontracker.llm.gemma.GemmaVisionBlockReason.RECOVERY_REQUIRED,
            review.blockReason
        )
        assertEquals(VisualDiagnosticOutcome.TIMEOUT, result.toDiagnostic().outcome)
    }

    @Test
    fun `timeout recovery gate makes sibling skip field inference`() = runTest {
        var recoveryRequired = false
        var inferenceCount = 0
        val verifier = CandidateCropVisualStateVerifier(
            availability = {
                if (recoveryRequired) {
                    CandidateVlmAvailability.Unavailable(
                        com.example.coupontracker.llm.gemma.GemmaVisionBlockReason.RECOVERY_REQUIRED
                    )
                } else {
                    CandidateVlmAvailability.Available
                }
            },
            inference = { _, _ ->
                inferenceCount++
                recoveryRequired = true
                throw java.util.concurrent.TimeoutException("field timeout")
            }
        )

        val first = verifier.verify(crop, authority(exactCode = "SAVE50"))
        val sibling = verifier.verify(crop, authority(exactCode = "SAVE50"))

        assertEquals(
            com.example.coupontracker.llm.gemma.GemmaVisionBlockReason.RECOVERY_REQUIRED,
            (first as CandidateVisualVerification.ReviewRequired).blockReason
        )
        assertEquals(
            "GEMMA_GATE_RECOVERY_REQUIRED",
            (sibling as CandidateVisualVerification.ReviewRequired).reason
        )
        assertEquals(1, inferenceCount)
    }

    @Test
    fun `exact crop owned code with trusted boundary skips visual verification`() {
        assertTrue(
            !CandidateVisualStateRequirement.isRequired(
                exactCodeCropOwned = true,
                boundaryValidated = true,
                ownershipAmbiguous = false
            )
        )
    }

    @Test
    fun `absence or unresolved ownership requires visual verification`() {
        assertTrue(
            CandidateVisualStateRequirement.isRequired(
                exactCodeCropOwned = false,
                boundaryValidated = true,
                ownershipAmbiguous = false
            )
        )
        assertTrue(
            CandidateVisualStateRequirement.isRequired(
                exactCodeCropOwned = true,
                boundaryValidated = false,
                ownershipAmbiguous = true
            )
        )
    }

    private fun verifier(response: String): CandidateCropVisualStateVerifier =
        CandidateCropVisualStateVerifier(
            availability = { CandidateVlmAvailability.Available },
            inference = { _, _ -> response }
        )

    private fun authority(
        exactCode: String?,
        expiryGrounded: Boolean = false
    ): CandidateCropOcrAuthority = CandidateCropOcrAuthority(
        rawText = buildString {
            append("Fresh Mart\nFlat 50 off groceries\n")
            exactCode?.let { append("Code $it\n") }
            if (expiryGrounded) append("Expires on 20 August 2026")
        },
        exactCode = exactCode,
        noCodeGrounded = false,
        expiryGrounded = expiryGrounded
    )

    private fun validPresentCodeResponse(): String = compactResponse(
        codeState = Coupon.CodeState.PRESENT,
        codeVisible = true
    )

    private fun compactResponse(codeState: String, codeVisible: Boolean): String =
        """
        {"ls":"COMPLETE","sv":true,"dv":true,"cs":"$codeState","cv":$codeVisible,
         "es":"NOT_VISIBLE","ev":false,"conf":0.9,
         "sr":[],"dr":[],"cr":[],"er":[]}
        """.trimIndent()

    private fun overflowRefs(): List<CandidateOcrSpanRef> = (0 until 20).map { index ->
        CandidateOcrSpanRef(
            id = "s-c-crop-primary-$index",
            text = when (index) {
                0 -> "Fresh Mart"
                2 -> "Free shipping"
                else -> "Visible OCR row $index"
            },
            left = 0,
            top = index * 20,
            right = 160,
            bottom = index * 20 + 18
        )
    }

    private fun overflowAuthority(refs: List<CandidateOcrSpanRef>) = CandidateCropOcrAuthority(
        rawText = refs.joinToString("\n") { it.text },
        exactCode = null,
        noCodeGrounded = false,
        expiryGrounded = false,
        spanRefs = refs,
        candidateSpanPrefix = "s-c-crop",
        roleAdjudicationRequired = false
    )
}
