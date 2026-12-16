package com.example.coupontracker.extraction.model

import android.graphics.Bitmap
import com.example.coupontracker.extraction.vision.VisionVerificationConfig
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationBudgetPolicy
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionRequestKind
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
    fun `only the final default field request omits redundant aliases and bounds`() = runTest {
        val base = GemmaVisionPrompts.cropEvidenceLabels(null, "S1", listOf("S3"), false)
        val rows = """
            ALIASES:["S1","S3","S6"]
            S1|16,11,281,56|Café & Co.
            S3|22,115,512,166|₹300 off — 20%!
            S6|20,174,440,202|On orders above ₹1,499
        """.trimIndent()
        val full = "$base\nOCR:\n$rows"
        val expected = "$base\nOCR:\nS1|Café & Co.\nS3|₹300 off — 20%!\nS6|On orders above ₹1,499"
        val actual = outgoing(base, rows)
        assertEquals(expected, actual)
        assertTrue(actual.length < full.length)
        println("Default field request characters: ${full.length} -> ${actual.length}")
        assertEquals(full, GemmaVisionCouponModel.buildMultimodalPrompt(base, rows))
        assertEquals(full, outgoing(base, rows, stage = "vision"))
        assertEquals(full, outgoing(base, rows, count = 2))
        assertEquals(GemmaVisionPrompts.CODE_AREA_IMAGE_ONLY, outgoing(GemmaVisionPrompts.CODE_AREA_IMAGE_ONLY, null))
        assertEquals(GemmaVisionPrompts.EXPIRY_IMAGE_ONLY, outgoing(GemmaVisionPrompts.EXPIRY_IMAGE_ONLY, null))
    }

    @Test
    fun `ambiguous malformed overflow and legacy rows retain their previous transport`() = runTest {
        val base = GemmaVisionPrompts.cropEvidenceLabels(null, null, emptyList(), false)
        val rows = """ALIASES:["S1","S2"]
S1|1,2,10,20|Fresh Mart
S2|2,26,95,49|20% off"""
        for (input in listOf(
            rows.replace("20% off", "FRESH  mart"), rows.replace("20% off", "Fresh Mart"),
            rows.replace("20% off", "S1|Other"), rows.replace("20% off", "ALIASES:[S3]"),
            rows.replace("20% off", "S1"), rows.replace("S2|", "S3|"),
            rows.replace("2,26,95,49", "2,26,1,49"), rows.replace("2,26,95,49", "2,26,95"),
            rows + "\nS2|1,3,40,95|Other", rows + "x".repeat(360), rows.substringBeforeLast('\n'), null
        )) {
            assertEquals(GemmaVisionCouponModel.buildMultimodalPrompt(base, input), outgoing(base, input))
        }
        val legacy = GemmaVisionPrompts.CROP_FIELD_LABELS
        assertEquals(GemmaVisionCouponModel.buildMultimodalPrompt(legacy, rows), outgoing(legacy, rows))
    }

    private suspend fun outgoing(
        base: String, rows: String?, stage: String = "field_labels",
        count: Int = GemmaVisionCouponModel.fieldRoleAliasCount(rows.orEmpty())
    ): String {
        val runtime = mockk<GemmaVisionRuntime>()
        val bitmap = mockk<Bitmap>()
        val options = GemmaVisionRuntime.VisionRequestOptions(
            stage = stage, generationBudget = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(count)
        )
        var actual = ""
        coEvery { runtime.runVisionInferenceOrThrow(bitmap, any(), options) } coAnswers {
            actual = arg(1)
            "{}"
        }
        GemmaVisionCouponModel(runtime).extractRawFromImage(bitmap, rows, base, options)
        return actual
    }

    @Test
    fun `mixed field instructions reserve code area for a separate request`() {
        val row = "S1|10,50,200,70|Flat 50 percent off"
        val base = GemmaVisionPrompts.cropEvidenceLabels(
            codeAlias = null, merchantAlias = null,
            offerAliases = listOf("S1"), storeGrounded = false
        )
        val prompt = GemmaVisionCouponModel.buildMultimodalPrompt(base, "ALIASES:[\"S1\"]\n$row")

        assertTrue(prompt.contains("ALIASES:"))
        assertTrue(prompt.contains(row))
        assertTrue(prompt.startsWith(base))
        assertFalse(base.contains("codeArea"))
    }

    @Test
    fun `field prompt requires exact typed span id schema`() {
        val prompt = GemmaVisionPrompts.CROP_FIELD_LABELS

        assertTrue(prompt.contains("{\"layout\":\"COMPLETE\",\"store\":[\"S1\"]"))
        assertTrue(GemmaVisionCouponModel.isFieldLabelPrompt(prompt))
        assertTrue(prompt.contains("Copy only IDs from ALIASES"))
        assertTrue(prompt.contains("Each ID at most once"))
        assertTrue(prompt.contains("Never output field text or prose"))
    }

    @Test
    fun `field role transport keeps complete alias rows and drops durable identifiers`() {
        val completeRow = "S2|10,50,200,70|Flat 50 percent off"
        val durableRow = "candidate-crop-r1-secret|10,80,200,100|Code SAVE50"

        val compact = GemmaVisionCouponModel.compactOcrAnchors(
            listOf("ALIASES:[\"S2\"]", completeRow, durableRow).joinToString("\n"),
            preserveFieldLabelContext = true
        )

        assertTrue(compact.contains("ALIASES:[\"S2\"]"))
        assertTrue(compact.contains(completeRow))
        assertFalse(compact.contains("candidate-crop-r1-secret"))
        assertEquals(1, GemmaVisionCouponModel.fieldRoleAliasCount(compact))
        assertTrue(compact.lineSequence().filter(String::isNotBlank).drop(1).all {
            it.count { c -> c == '|' } == 2
        })
    }

    @Test
    fun `field role transport preserves spatial alias rows without generic coupon filtering`() {
        val rows = """
            ALIASES:["S1","S2","S3"]
            S1|0,0,100,20|IDFC FIRST BANK
            S2|0,25,150,45|Monthly Interest
            S3|0,50,140,70|No code needed
        """.trimIndent()

        val compact = GemmaVisionCouponModel.compactOcrAnchors(
            rows,
            preserveFieldLabelContext = true
        )

        assertTrue(compact.contains("S1|0,0,100,20|IDFC FIRST BANK"))
        assertTrue(compact.contains("S2|0,25,150,45|Monthly Interest"))
        assertTrue(compact.contains("S3|0,50,140,70|No code needed"))
        assertEquals(3, GemmaVisionCouponModel.fieldRoleAliasCount(compact))
    }

    @Test
    fun `max anchor field prompt stays within proven device envelope`() {
        val maxAnchorInput = (1..20).joinToString("\n") { index ->
            "code: TEST${index.toString().padStart(2, '0')}-ABCDEFGHIJKLMNOPQRSTUVWXYZ-50-OFF"
        }

        val prompt = GemmaVisionCouponModel.buildMultimodalPrompt(
            basePrompt = GemmaVisionPrompts.CROP_FIELD_LABELS,
            ocrText = maxAnchorInput
        )

        assertTrue(prompt.contains("\nOCR:"))
        assertTrue("prompt chars=${prompt.length}", prompt.length <= 1_136)
    }

    @Test
    fun `max alias row field prompt stays within proven device envelope without partial rows`() {
        val aliases = (1..8).joinToString(",") { "\"S$it\"" }
        val rows = buildString {
            append("ALIASES:[$aliases]")
            (1..8).forEach { index ->
                append("\nS$index|10,${index * 20},500,${index * 20 + 18}|T$index")
            }
        }

        val prompt = GemmaVisionCouponModel.buildMultimodalPrompt(
            basePrompt = GemmaVisionPrompts.CROP_FIELD_LABELS,
            ocrText = rows
        )
        val transported = prompt.substringAfter("\nOCR:")

        assertTrue("prompt chars=${prompt.length}", prompt.length <= 1_136)
        assertTrue(transported.lineSequence().filter(String::isNotBlank).drop(1).all { row ->
            row.matches(Regex("""S[1-9][0-9]*\|-?\d+,-?\d+,-?\d+,-?\d+\|[^\r\n]+"""))
        })
    }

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
        assertTrue(prompt.contains("Never invent aliases"))
        assertTrue(prompt.contains("output OCR text/values/coordinates"))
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
        var capturedOptions: GemmaVisionRuntime.VisionRequestOptions? = null
        coEvery {
            runtime.runVisionInferenceOrThrow(
                bitmap,
                any(),
                any<GemmaVisionRuntime.VisionRequestOptions>()
            )
        } coAnswers {
            capturedPrompt = arg(1)
            capturedOptions = arg(2)
            """{"cards":[],"confidence":0}"""
        }

        GemmaVisionCouponModel(runtime).extractLayoutFromImage(
            image = bitmap,
            prompt = "layout geometry",
            ocrText = "code: NEIGHBOR123 expires tomorrow"
        )

        assertEquals("layout geometry", capturedPrompt)
        assertEquals(
            GemmaVisionRequestKind.ROUGH_LAYOUT,
            capturedOptions?.generationBudget?.requestKind
        )
        assertEquals(432, capturedOptions?.generationBudget?.maxOutputTokens)
    }

    private fun fieldLabelPrompt(): String {
        return "Field labels. Return tiny JSON with keys ls,s,d,cs,c,es,e,conf. " +
            "cs one of PRESENT, NO_CODE_NEEDED, NOT_VISIBLE, UNKNOWN. " +
            "es one of PRESENT, NOT_VISIBLE, UNKNOWN."
    }
}
