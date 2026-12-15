package com.example.coupontracker.extraction.model

import android.graphics.Bitmap
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.extraction.candidate.*
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationBudgetPolicy
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.LiteRtVisionRequest
import com.example.coupontracker.model.CouponVisionModel
import com.example.coupontracker.model.CouponVisionModelStore
import com.example.coupontracker.model.ModelInputException
import com.example.coupontracker.model.VisionCapability
import com.example.coupontracker.model.VisionSelection
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SelectedCouponVisionTest {
    private val file = "a".repeat(64) + ".litertlm"
    private val selected = VisionSelection(CouponVisionModel(file, 20, VisionCapability.LAYOUT_AND_FIELDS, true))
    private val store = mockk<CouponVisionModelStore>()
    private val preferences = mockk<SecurePreferencesManager>()
    private val runtime = mockk<GemmaVisionRuntime>()
    private val router = SelectedCouponVision(store, preferences, runtime)
    private val positive = """{"v":3,"p":[{"id":"R1","r":true,"c":"COMPLETE","f":false,"m":false}]}"""
    private val negative = positive.replace("true", "false")

    init {
        every { preferences.isGemmaVisionVerifierEnabled() } returns true
        every { store.selection } returns selected
        coEvery { store.current(any()) } coAnswers { firstArg<VisionSelection>() == store.selection }
    }

    @Test fun capabilityProbesRejectUnchangingResponsesWrongIdsAndContradictoryFields() = runBlocking {
        val probe = VisionCapabilityCheck(runtime, file)
        for (sequence in listOf(listOf(positive, positive), listOf(positive.replace("R1", "R2")))) {
            coEvery { runtime.inferLiteRt(any(), any(), any(), any()) } returnsMany sequence
            assertTrue(runCatching { probe.verify(VisionCapability.LAYOUT) }.exceptionOrNull() is ModelInputException)
        }
        val field = """{"layout":"COMPLETE","store":true,"offer":true,"expiryPrinted":true}"""
        val first = listOf(field, """{"codeArea":"TOKEN_VISIBLE"}""", """{"expiry":"PRESENT"}""",
            """{"description":["sample:1"]}""")
        val second = listOf(field.replace("Printed\":true", "Printed\":false"),
            """{"codeArea":"OFFER_ONLY"}""", """{"expiry":"NOT_VISIBLE"}""", first.last())
        coEvery { runtime.inferLiteRt(any(), any(), any(), any()) } returnsMany (first + first)
        assertTrue(runCatching { probe.verify(VisionCapability.FIELDS) }.isFailure)
        coEvery { runtime.inferLiteRt(any(), any(), any(), any()) } returnsMany
            (listOf(positive, negative) + first + second)
        probe.verify(VisionCapability.LAYOUT_AND_FIELDS)
    }

    @Test fun optOutOrUnsupportedRoleNeverCallsEitherBackend() = runBlocking {
        val limited = selected.copy(installed = selected.active!!.copy(capability = VisionCapability.OFFER_ONLY))
        every { store.selection } returns limited
        assertEquals(GemmaVisionBlockReason.INCOMPATIBLE_RUNTIME, router.gate(limited, VisionCapability.LAYOUT).blockReason)
        assertTrue(router.gate(limited, VisionCapability.OFFER_ONLY).allowed)
        every { preferences.isGemmaVisionVerifierEnabled() } returns false
        assertEquals(GemmaVisionBlockReason.USER_DISABLED, router.gate(limited, VisionCapability.OFFER_ONLY).blockReason)
        coVerify(exactly = 0) { runtime.inferLiteRt(any(), any(), any(), any()) }
    }

    @Test fun measuredLayoutUsesOnlyCurrentModelAndDropsStaleAcquisitionOrCompletion() = runBlocking {
        val image = Bitmap.createBitmap(90, 80, Bitmap.Config.ARGB_8888)
        val request = LayoutAdjudicationRequest("session", image, listOf(AdjudicationProposal(
            "R1", "local", NormalizedBounds(0.1, 0.1, 0.9, 0.9), setOf(RegionProposalSource.VISUAL_SURFACE),
            CandidateCompleteness.COMPLETE
        )), vision = selected)
        val adapter = GemmaLayoutAdjudicator(mockk(), mockk(), router)
        assertTrue(adapter.prepareLayoutSessionInference().allowed)
        var requests = 0
        for (change in listOf("none", "before", "after")) {
            var current = selected
            every { store.selection } answers { current }
            coEvery { runtime.inferLiteRt(any(), any(), any(), any()) } coAnswers {
                val options = arg<LiteRtVisionRequest>(1)
                assertEquals(file, options.filename)
                assertEquals(GemmaVisionPrompts.layoutAdjudication(listOf("R1")), options.prompt)
                assertEquals(GemmaVisionGenerationBudgetPolicy.measuredClassification(1).maxOutputTokens, options.maxOutputTokens)
                if (change == "before") current = VisionSelection(selected.active)
                arg<suspend () -> Unit>(3).invoke()
                if (change == "after") current = VisionSelection(selected.active)
                positive
            }
            val result = runCatching { adapter.adjudicateAfterGate(request) { requests++ } }
            if (change == "none") {
                val parsed = result.getOrThrow()
                assertEquals(VisualRole.COUPON, parsed.proposals.single().visualRole)
                assertTrue("model=LITERT_VISION" in parsed.diagnostics)
            } else assertTrue(result.isFailure)
        }
        assertEquals(2, requests)
        image.recycle()
    }

    @Test fun imageOnlyCodeAndExpiryStayOnOneModelAndMalformedFirstReplyStopsTheSequence() = runBlocking {
        val image = Bitmap.createBitmap(210, 120, Bitmap.Config.ARGB_8888)
        val refs = listOf("Fresh Mart", "Flat 50 off").mapIndexed { index, value ->
            CandidateOcrSpanRef("s-c-crop-primary-$index", value, 10, index * 20, 150, index * 20 + 18)
        }
        val authority = CandidateCropOcrAuthority(
            "Fresh Mart\nFlat 50 off", null, false, false, refs, "s-c-crop", true,
            groundedOffer = "Flat 50 off", vision = selected
        )
        val verifier = CandidateCropVisualStateVerifier(mockk<GemmaVisionCouponModel>(), mockk(), router)
        val prompts = mutableListOf<String>()
        var calls = 0
        coEvery { runtime.inferLiteRt(image, any(), any(), any()) } coAnswers {
            arg<suspend () -> Unit>(3).invoke()
            val request = arg<LiteRtVisionRequest>(1)
            assertEquals(file, request.filename)
            prompts += request.prompt
            when (prompts.size) {
                1 -> """{"layout":"COMPLETE","store":["S1"],"offer":["S2"],"expiryPrinted":null}"""
                2 -> """{"codeArea":"OFFER_ONLY"}"""
                3 -> """{"expiry":"NOT_VISIBLE"}"""
                else -> "{}"
            }
        }
        val checked = verifier.verify(image, authority) { calls++ }
        assertTrue(checked is CandidateVisualVerification.Verified)
        assertTrue(prompts[0].contains("ALIASES:"))
        assertEquals(GemmaVisionPrompts.CODE_AREA_IMAGE_ONLY, prompts[1])
        assertEquals(GemmaVisionPrompts.EXPIRY_IMAGE_ONLY, prompts[2])
        val refused = verifier.verify(image, authority) { calls++ }
        assertTrue(refused is CandidateVisualVerification.ReviewRequired)
        assertEquals(4, calls)
        image.recycle()
    }
}
