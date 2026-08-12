package com.example.coupontracker.extraction.model

import android.graphics.Bitmap
import com.example.coupontracker.extraction.vision.VisionVerificationConfig
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.worker.VisionVerificationPrompts
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaVisionCouponModelTest {

    @Test
    fun `compact OCR anchors keep coupon lines and drop chrome or actions`() {
        val ocr = """
            5:27
            Paytm
            Gmail
            5G
            100%
            vouchers active: 25 lifetime: 279
            you won 100% cashback on skincare essentials from Mamaearth
            Mamaearth 4.27
            code: C1C4A129JPB7OBE
            Details
            Redeem now
            EXPIRES IN 14 DAYS
        """.trimIndent()

        val compact = GemmaVisionCouponModel.compactOcrAnchors(ocr)

        assertTrue(compact.contains("you won 100% cashback on skincare essentials from Mamaearth"))
        assertTrue(compact.contains("code: C1C4A129JPB7OBE"))
        assertTrue(compact.contains("EXPIRES IN 14 DAYS"))
        assertFalse(compact.contains("Paytm"))
        assertFalse(compact.contains("Gmail"))
        assertFalse(compact.contains("Redeem now"))
    }

    @Test
    fun `multimodal prompt stays compact for long mixed OCR`() {
        val longOcr = buildString {
            repeat(20) { appendLine("Sunscreen WAIR FALL COTOo MEW alMeOYED") }
            appendLine("you won 5 products at ₹999 + ₹150 cashback via CRED pay on XYXX")
            appendLine("code: CRDLUKES799")
            appendLine("EXPIRES IN 14 HOURS")
            repeat(20) { appendLine("Details Redeem now 5G LTE") }
        }

        val prompt = GemmaVisionCouponModel.buildMultimodalPrompt(
            basePrompt = "Read coupon. Return JSON only.",
            ocrText = longOcr
        )

        assertTrue(prompt.length < 520)
        assertTrue(prompt.contains("EXPIRES IN 14 HOURS"))
        assertTrue(prompt.contains("₹150 cashback"))
        assertFalse(prompt.contains("WAIR FALL"))
    }

    @Test
    fun `field label prompt preserves store title and no-code anchors`() {
        val ocr = """
            IDFC FIRST BANK
            Monthly Interest
            No code needed
            Redeem
        """.trimIndent()

        val prompt = GemmaVisionCouponModel.buildMultimodalPrompt(
            basePrompt = fieldLabelPrompt(),
            ocrText = ocr
        )

        assertTrue(prompt.contains("IDFC FIRST BANK"))
        assertTrue(prompt.contains("Monthly Interest"))
        assertTrue(prompt.contains("No code needed"))
        assertFalse(prompt.contains("Redeem"))
    }

    @Test
    fun `field label prompt keeps Gemma scoped to visible crop OCR text`() {
        val prompt = GemmaVisionCouponModel.buildMultimodalPrompt(
            basePrompt = VisionVerificationPrompts.fieldLabels(),
            ocrText = """
                BE 10X
                Free AI Webinar
                NO CODE NEEDED
                Claim Now
                MAKEMYTRIP FLIGHTS
                FLYMART
            """.trimIndent()
        )

        assertTrue(prompt.contains("OCR owns exact text"))
        assertTrue(prompt.contains("Do not invent text"))
        assertTrue(prompt.contains("BE 10X"))
        assertTrue(prompt.contains("NO CODE NEEDED"))
    }

    @Test
    fun `layout extraction uses fast layout vision profile`() = runTest {
        val runtime = mockk<GemmaVisionRuntime>()
        val bitmap = mockk<Bitmap>()
        var capturedOptions: GemmaVisionRuntime.VisionRequestOptions? = null
        coEvery {
            runtime.runVisionInferenceOrThrow(
                bitmap = bitmap,
                prompt = any(),
                options = any()
            )
        } coAnswers {
            capturedOptions = arg(2)
            """{"cards":[],"confidence":0}"""
        }

        GemmaVisionCouponModel(runtime).extractLayoutFromImage(
            image = bitmap,
            prompt = "layout"
        )

        coVerify {
            runtime.runVisionInferenceOrThrow(
                bitmap = bitmap,
                prompt = "layout",
                options = any()
            )
        }
        assertEquals("layout", capturedOptions?.stage)
        assertEquals(VisionVerificationConfig.LAYOUT_MAX_IMAGE_EDGE, capturedOptions?.maxImageEdge)
        assertEquals(VisionVerificationConfig.LAYOUT_RESPONSE_TIMEOUT_MS, capturedOptions?.responseTimeoutMs)
    }

    @Test
    fun `layout extraction excludes global OCR from visual topology prompt`() = runTest {
        val runtime = mockk<GemmaVisionRuntime>()
        val bitmap = mockk<Bitmap>()
        var capturedPrompt = ""
        coEvery {
            runtime.runVisionInferenceOrThrow(
                bitmap,
                any(),
                any<GemmaVisionRuntime.VisionRequestOptions>()
            )
        } coAnswers {
            capturedPrompt = arg(1)
            """{"cards":[],"confidence":0}"""
        }

        GemmaVisionCouponModel(runtime).extractLayoutFromImage(
            image = bitmap,
            prompt = "layout geometry",
            ocrText = "code: NEIGHBOR123 expires tomorrow"
        )

        assertEquals("layout geometry", capturedPrompt)
        assertEquals(1536, GemmaVisionRuntime.DEFAULT_MAX_TOKENS)
    }

    private fun fieldLabelPrompt(): String {
        return "Field labels. Return tiny JSON with keys ls,s,d,cs,c,es,e,conf. " +
            "cs one of PRESENT, NO_CODE_NEEDED, NOT_VISIBLE, UNKNOWN. " +
            "es one of PRESENT, NOT_VISIBLE, UNKNOWN."
    }
}
