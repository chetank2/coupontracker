package com.example.coupontracker.worker

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkerParameters
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.model.ModelExtractionResult
import com.example.coupontracker.extraction.ownership.CouponGroupType
import com.example.coupontracker.extraction.ownership.CouponOwnershipGroup
import com.example.coupontracker.extraction.ownership.CouponOwnershipSignal
import com.example.coupontracker.extraction.rules.TextExtractor
import com.example.coupontracker.extraction.vision.VisionCouponCard
import com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicy
import com.example.coupontracker.extraction.vision.VisionFieldExtraction
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.extraction.vision.VisionVerificationConfig
import com.example.coupontracker.model.ModelCatalog
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ocr.OcrTextSpan
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.TimeoutException

@RunWith(RobolectricTestRunner::class)
class VerifyCouponWorkerTest {

    private val worker = VerifyCouponWorker(
        appContext = ApplicationProvider.getApplicationContext(),
        workerParams = mockk<WorkerParameters>(relaxed = true),
        couponRepository = mockk<CouponRepository>(relaxed = true),
        ocrEngine = mockk<OcrEngine>(relaxed = true),
        gemmaVisionCouponModel = mockk<GemmaVisionCouponModel>(relaxed = true),
        securePreferencesManager = mockk<SecurePreferencesManager>(relaxed = true)
    )

    @Test
    fun `crop NOT_VISIBLE expiry clears old expiry and fails review`() {
        val current = coupon(
            storeName = "IDFC FIRST Bank",
            description = "No cost EMI on credit card",
            redeemCode = null,
            rawOcrText = "IDFC FIRST Bank\nNo cost EMI on credit card\nNo coupon code required",
            expiryDate = java.sql.Date.valueOf("2026-06-01"),
            expiryState = Coupon.ExpiryState.PRESENT
        )
        val vision = extraction(
            card(
                storeName = "IDFC FIRST Bank",
                description = "No cost EMI on credit card",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = "store: IDFC FIRST Bank\noffer: No cost EMI on credit card"
            )
        )

        val merged = worker.mergeVisionFieldLabels(current, vision, current.rawOcrText, cropInput())

        assertNull(merged.expiryDate)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, merged.expiryState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertNull(merged.lastCleanedBy)
    }

    @Test
    fun `crop UNKNOWN expiry preserves old expiry as inconclusive`() {
        val existingExpiry = java.sql.Date.valueOf("2026-06-01")
        val current = coupon(
            storeName = "IDFC FIRST Bank",
            description = "No cost EMI on credit card",
            redeemCode = null,
            rawOcrText = "IDFC FIRST Bank\nNo cost EMI on credit card\nNo coupon code required",
            expiryDate = existingExpiry,
            expiryState = Coupon.ExpiryState.PRESENT
        )
        val vision = extraction(
            card(
                storeName = "IDFC FIRST Bank",
                description = "No cost EMI on credit card",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.UNKNOWN,
                evidence = "store: IDFC FIRST Bank\noffer: No cost EMI on credit card"
            )
        )

        val merged = worker.mergeVisionFieldLabels(current, vision, current.rawOcrText, cropInput())

        assertEquals(existingExpiry, merged.expiryDate)
        assertEquals(Coupon.ExpiryState.PRESENT, merged.expiryState)
    }

    @Test
    fun `unsupported old code is removed and cannot become vision verified`() {
        val current = coupon(
            storeName = "MakeMyTrip",
            description = "Flat 15% off",
            redeemCode = "BACKGROUND123",
            rawOcrText = "MakeMyTrip\nFlat 15% off",
            codeState = Coupon.CodeState.PRESENT
        )
        val vision = extraction(
            card(
                storeName = "MakeMyTrip",
                description = "Flat 15% off",
                redeemCode = "BACKGROUND123",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = "store: MakeMyTrip\noffer: Flat 15% off\ncode: BACKGROUND123"
            )
        )

        val merged = worker.mergeVisionFieldLabels(current, vision, current.rawOcrText, cropInput())

        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertEquals(Coupon.ExtractionSource.OCR_VERIFIED, merged.extractionSource)
    }

    @Test
    fun `unsupported current store cannot be trusted from targeted crop`() {
        val current = coupon(
            storeName = "Background Store",
            description = "Flat 15% off",
            redeemCode = null,
            rawOcrText = "Foreground Store\nFlat 15% off\nNo code needed",
            codeState = Coupon.CodeState.UNKNOWN,
            expiryState = Coupon.ExpiryState.UNKNOWN
        )
        val vision = extraction(
            card(
                storeName = null,
                description = "Flat 15% off",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = "offer: Flat 15% off\ncodeState: NO_CODE_NEEDED\nexpiryState: NOT_VISIBLE"
            )
        )

        val merged = worker.mergeVisionFieldLabels(current, vision, current.rawOcrText, cropInput())

        assertEquals("Background Store", merged.storeName)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertNull(merged.lastCleanedBy)
        assertEquals(Coupon.ExtractionSource.OCR_VERIFIED, merged.extractionSource)
    }

    @Test
    fun `fully supported crop can be vision verified`() {
        val current = coupon(
            storeName = "MakeMyTrip",
            description = "Flat 15% off",
            redeemCode = null,
            rawOcrText = "MakeMyTrip\nFlat 15% off\nNo code needed",
            codeState = Coupon.CodeState.UNKNOWN,
            expiryState = Coupon.ExpiryState.UNKNOWN
        )
        val vision = extraction(
            card(
                storeName = "MakeMyTrip",
                description = "Flat 15% off",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = "store: MakeMyTrip\noffer: Flat 15% off\ncodeState: NO_CODE_NEEDED"
            )
        )

        val merged = worker.mergeVisionFieldLabels(current, vision, current.rawOcrText, cropInput())

        assertNull(merged.redeemCode)
        assertNull(merged.expiryDate)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, merged.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, merged.expiryState)
        assertEquals(Coupon.CleanupStatus.CLEANED, merged.cleanupStatus)
        assertEquals(ModelCatalog.GEMMA_VISION_READER_NAME, merged.lastCleanedBy)
        assertEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
    }

    @Test
    fun `full image vision input cannot become vision verified`() {
        val current = coupon(
            storeName = "Sample Store",
            description = "Save 10%",
            redeemCode = "SAVE10",
            rawOcrText = "Sample Store\nSave 10%\ncode SAVE10",
            codeState = Coupon.CodeState.PRESENT,
            expiryState = Coupon.ExpiryState.UNKNOWN
        )
        val vision = extraction(
            card(
                storeName = "Sample Store",
                description = "Save 10%",
                redeemCode = "SAVE10",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = "store: Sample Store\noffer: Save 10%\ncode: SAVE10"
            )
        )

        val merged = worker.mergeVisionFieldLabels(
            current = current,
            vision = vision,
            rawOcr = current.rawOcrText,
            visionInput = fullImageInput()
        )

        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertNull(merged.lastCleanedBy)
        assertEquals(Coupon.ExtractionSource.OCR_VERIFIED, merged.extractionSource)
    }

    @Test
    fun `ocr targeted fallback spanning multiple coupon sections is marked ambiguous`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val preparer = VisionCropPreparer(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser(),
            visionEvidenceMergePolicy = VisionEvidenceMergePolicy(),
            textExtractor = TextExtractor()
        )
        val bitmap = Bitmap.createBitmap(1000, 1600, Bitmap.Config.ARGB_8888)
        val coupon = coupon(
            storeName = "Fresh Mart",
            description = "Flat 50 off groceries",
            redeemCode = "ACTIVE50",
            rawOcrText = """
                Previous voucher
                Flat 10 off
                Code OLD10
                Fresh Mart
                Flat 50 off groceries
                Code ACTIVE50
                More voucher deals
            """.trimIndent()
        )
        coEvery { gemma.prepareVisionRuntime("layout") } returns Unit
        coEvery { gemma.extractLayoutFromImage(bitmap, any()) } returns ModelExtractionResult(
            canonicalJson = """{"cards":[{"active":true,"bounds":{"x":0.05,"y":0.2,"w":0.9,"h":0.5},"confidence":0.4}],"confidence":0.4}""",
            latencyMs = 10L,
            usedFallback = false
        )
        coEvery { ocrEngine.recognizeWithBoxes(bitmap) } returns listOf(
            span("Previous voucher", 40, 230, 300, 260),
            span("Flat 10 off", 40, 270, 260, 300),
            span("Code OLD10", 40, 310, 260, 340),
            span("Fresh Mart", 40, 780, 260, 810),
            span("Flat 50 off groceries", 40, 820, 360, 850),
            span("Code ACTIVE50", 40, 860, 300, 890),
            span("More voucher deals", 40, 930, 340, 960)
        )

        val input = preparer.prepareTwoPassVisionInput(bitmap, coupon, coupon.rawOcrText.orEmpty())

        assertEquals("ocr_targeted_fallback", input?.source)
        assertEquals(Coupon.LayoutState.MULTI_CARD, input?.layoutState)
        assertTrue(input?.debugEvidence.orEmpty().contains("\"ambiguous\":true"))
        assertTrue(input?.debugEvidence.orEmpty().contains("multiple_code_like_tokens"))
        input?.bitmap?.recycle()
        bitmap.recycle()
    }

    @Test
    fun `ocr targeted fallback without multiple markers records no single card boundary proof`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val preparer = VisionCropPreparer(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser(),
            visionEvidenceMergePolicy = VisionEvidenceMergePolicy(),
            textExtractor = TextExtractor()
        )
        val bitmap = Bitmap.createBitmap(1000, 1200, Bitmap.Config.ARGB_8888)
        val coupon = coupon(
            storeName = "Fresh Mart",
            description = "Flat 50 off groceries",
            redeemCode = "ACTIVE50",
            rawOcrText = """
                Fresh Mart
                Flat 50 off groceries
                Code ACTIVE50
            """.trimIndent()
        )
        coEvery { gemma.prepareVisionRuntime("layout") } returns Unit
        coEvery { gemma.extractLayoutFromImage(bitmap, any()) } returns ModelExtractionResult(
            canonicalJson = """{"cards":[{"active":true,"bounds":{"x":0.05,"y":0.2,"w":0.9,"h":0.5},"confidence":0.4}],"confidence":0.4}""",
            latencyMs = 10L,
            usedFallback = false
        )
        coEvery { ocrEngine.recognizeWithBoxes(bitmap) } returns listOf(
            span("Fresh Mart", 40, 420, 260, 450),
            span("Flat 50 off groceries", 40, 460, 360, 490),
            span("Code ACTIVE50", 40, 500, 300, 530)
        )

        val input = preparer.prepareTwoPassVisionInput(bitmap, coupon, coupon.rawOcrText.orEmpty())

        assertEquals("ocr_targeted_fallback", input?.source)
        assertNull(input?.layoutState)
        assertTrue(input?.debugEvidence.orEmpty().contains("\"ambiguous\":false"))
        assertTrue(input?.debugEvidence.orEmpty().contains("\"singleCardBoundaryProven\":false"))
        input?.bitmap?.recycle()
        bitmap.recycle()
    }

    @Test
    fun `layout runtime prepare timeout falls back to OCR targeted crop`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val preparer = VisionCropPreparer(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser(),
            visionEvidenceMergePolicy = VisionEvidenceMergePolicy(),
            textExtractor = TextExtractor(),
            layoutDetectorTimeoutMs = 25L
        )
        val bitmap = Bitmap.createBitmap(1000, 1200, Bitmap.Config.ARGB_8888)
        val coupon = coupon(
            storeName = "Fresh Mart",
            description = "Flat 50 off groceries",
            redeemCode = "ACTIVE50",
            rawOcrText = """
                Fresh Mart
                Flat 50 off groceries
                Code ACTIVE50
            """.trimIndent()
        )
        coEvery { gemma.prepareVisionRuntime("layout") } coAnswers {
            delay(Long.MAX_VALUE)
        }
        coEvery { ocrEngine.recognizeWithBoxes(bitmap) } returns listOf(
            span("Fresh Mart", 40, 420, 260, 450),
            span("Flat 50 off groceries", 40, 460, 360, 490),
            span("Code ACTIVE50", 40, 500, 300, 530)
        )

        val input = preparer.prepareTwoPassVisionInput(bitmap, coupon, coupon.rawOcrText.orEmpty())

        assertEquals("ocr_targeted_fallback", input?.source)
        assertTrue(input?.debugEvidence.orEmpty().contains("layout_timeout"))
        input?.bitmap?.recycle()
        bitmap.recycle()
    }

    @Test
    fun `modal layout with unusable Gemma bounds recovers foreground surface crop from visual geometry`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val preparer = VisionCropPreparer(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser(),
            visionEvidenceMergePolicy = VisionEvidenceMergePolicy(),
            textExtractor = TextExtractor()
        )
        val bitmap = foregroundModalBitmap()
        assertEquals(Color.WHITE, bitmap.getPixel(500, 1100))
        val coupon = coupon(
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Ownership review pending",
            redeemCode = null,
            rawOcrText = """
                IXIGO
                AIRTEL POSTPAID
                Up to 2X speeds
                KJKI440601533631
                UNI GOLDX CARD
            """.trimIndent()
        )
        coEvery { gemma.prepareVisionRuntime("layout") } returns Unit
        coEvery { gemma.extractLayoutFromImage(bitmap, any()) } returns ModelExtractionResult(
            canonicalJson = """
                {"layoutState":"MODAL_FOREGROUND","confidence":0,"cards":[{"active":true,"confidence":0,"bounds":{"x":0.0,"y":0.0,"w":0.0,"h":0.0}}]}
            """.trimIndent(),
            latencyMs = 10L,
            usedFallback = false
        )
        coEvery { ocrEngine.recognizeWithBoxes(bitmap) } returns listOf(
            span("IXIGO", 190, 760, 320, 805),
            span("AIRTEL POSTPAID", 350, 1010, 730, 1060),
            span("Up to 2X speeds", 310, 1120, 790, 1185),
            span("KJKI440601533631", 300, 1260, 780, 1315),
            span("Claim Now", 400, 1420, 690, 1485),
            span("UNI GOLDX CARD", 180, 1880, 430, 1930)
        )

        val input = preparer.prepareTwoPassVisionInput(bitmap, coupon, coupon.rawOcrText.orEmpty())

        assertEquals("layout", input?.source)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, input?.layoutState)
        assertTrue((input?.pixelCrop?.top ?: 0) in 780..950)
        assertTrue((input?.pixelCrop?.bottom ?: 0) in 1550..1700)
        assertTrue(input?.normalizedBoundsJson.orEmpty().contains("\"w\""))
        input?.bitmap?.recycle()
        bitmap.recycle()
    }

    @Test
    fun `owned layout crop remains valid when padding expands it beyond width threshold`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val preparer = VisionCropPreparer(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser(),
            visionEvidenceMergePolicy = VisionEvidenceMergePolicy(),
            textExtractor = TextExtractor()
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val coupon = coupon(
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Ownership review pending",
            redeemCode = null,
            rawOcrText = "code: CREDBASS\nZepto Cafe\ncode: CAFE50"
        )
        coEvery { gemma.prepareVisionRuntime("layout") } returns Unit
        coEvery { gemma.extractLayoutFromImage(bitmap, any()) } returns ModelExtractionResult(
            canonicalJson = """
                {
                  "layoutState":"MODAL_FOREGROUND",
                  "confidence":0.95,
                  "cards":[{
                    "active":true,
                    "confidence":0.95,
                    "layoutState":"MODAL_FOREGROUND",
                    "bounds":{"x":0.0667,"y":0.565,"w":0.9,"h":0.2475}
                  }]
                }
            """.trimIndent(),
            latencyMs = 10L,
            usedFallback = false
        )

        val input = preparer.prepareTwoPassVisionInput(bitmap, coupon, coupon.rawOcrText.orEmpty())

        assertEquals("layout", input?.source)
        assertTrue((input?.pixelCrop?.width() ?: 0) > bitmap.width * 0.92f)
        assertTrue(input?.ownershipProof?.proven == true)
        assertEquals(CouponOwnershipSignal.VLM_LAYOUT, input?.ownershipProof?.source)
        input?.bitmap?.recycle()
        bitmap.recycle()
    }

    @Test
    fun `ocr targeted fallback proves foreground modal boundary from store offer code and action cluster`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val preparer = VisionCropPreparer(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser(),
            visionEvidenceMergePolicy = VisionEvidenceMergePolicy(),
            textExtractor = TextExtractor()
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val coupon = coupon(
            storeName = "MAKEMYTRIP FLIGHTS",
            description = "Flat 15% off",
            redeemCode = "FLYMART",
            rawOcrText = """
                IDFC FIRST BANK
                Monthly Interest
                NO CODE NEEDED
                OPEN N NOW >
                MAKEMYTRIP FLIGHTS
                Flat 15% off*
                FLYMART
                Book Now!
            """.trimIndent()
        )
        coEvery { gemma.prepareVisionRuntime("layout") } returns Unit
        coEvery { gemma.extractLayoutFromImage(bitmap, any()) } returns ModelExtractionResult(
            canonicalJson = """{"cards":[{"active":true,"bounds":{"x":0.05,"y":0.2,"w":0.9,"h":0.5},"confidence":0.4}],"confidence":0.4}""",
            latencyMs = 10L,
            usedFallback = false
        )
        coEvery { ocrEngine.recognizeWithBoxes(bitmap) } returns listOf(
            span("IDFC FIRST BANK", 120, 740, 360, 780),
            span("Monthly Interest", 130, 800, 380, 840),
            span("NO CODE NEEDED", 130, 860, 380, 900),
            span("OPEN N NOW >", 130, 960, 380, 1000),
            span("MAKEMYTRIP FLIGHTS", 320, 1180, 760, 1225),
            span("Flat 15% off*", 350, 1260, 730, 1315),
            span("FLYMART", 325, 1370, 520, 1410),
            span("Book Now!", 420, 1480, 660, 1530)
        )

        val input = preparer.prepareTwoPassVisionInput(bitmap, coupon, coupon.rawOcrText.orEmpty())

        assertEquals("ocr_targeted_fallback", input?.source)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, input?.layoutState)
        assertTrue(input?.debugEvidence.orEmpty().contains("\"ambiguous\":false"))
        assertTrue(input?.debugEvidence.orEmpty().contains("\"singleCardBoundaryProven\":true"))
        assertTrue(input?.debugEvidence.orEmpty().contains("ocr_modal_cluster"))
        input?.bitmap?.recycle()
        bitmap.recycle()
    }

    @Test
    fun `ocr targeted fallback proves foreground no-code modal even when baseline store is background`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val preparer = VisionCropPreparer(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser(),
            visionEvidenceMergePolicy = VisionEvidenceMergePolicy(),
            textExtractor = TextExtractor()
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val coupon = coupon(
            storeName = "MAKEMYTRIP",
            description = "MAKEMYTRIP FLIGHTS Flat 15% off",
            redeemCode = null,
            rawOcrText = """
                BE 10X
                Free AI Webinar
                NO CODE NEEDED
                CLAIM NOW >
                MAKEMYTRIP FLIGHTS
                Flat 15% off*
                FLYMART
                Book Now!
            """.trimIndent()
        )
        coEvery { gemma.prepareVisionRuntime("layout") } returns Unit
        coEvery { gemma.extractLayoutFromImage(bitmap, any()) } returns ModelExtractionResult(
            canonicalJson = """{"cards":[{"active":true,"bounds":{"x":0.05,"y":0.2,"w":0.9,"h":0.5},"confidence":0.4}],"confidence":0.4}""",
            latencyMs = 10L,
            usedFallback = false
        )
        coEvery { ocrEngine.recognizeWithBoxes(bitmap) } returns listOf(
            span("BE 10X", 650, 300, 800, 340),
            span("Free AI Webinar", 620, 370, 840, 410),
            span("NO CODE NEEDED", 620, 440, 850, 480),
            span("CLAIM NOW >", 650, 535, 830, 575),
            span("MAKEMYTRIP FLIGHTS", 615, 830, 900, 875),
            span("Flat 15% off*", 650, 905, 860, 950),
            span("FLYMART", 650, 980, 780, 1020),
            span("Book Now!", 680, 1060, 820, 1100),
            span("BE 10X", 420, 1210, 590, 1260),
            span("Free AI Webinar", 320, 1300, 760, 1360),
            span("NO CODE NEEDED", 315, 1420, 760, 1475),
            span("Claim Now", 410, 1540, 670, 1600)
        )

        val input = preparer.prepareTwoPassVisionInput(bitmap, coupon, coupon.rawOcrText.orEmpty())

        assertEquals("ocr_targeted_fallback", input?.source)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, input?.layoutState)
        assertTrue(input?.debugEvidence.orEmpty().contains("\"ambiguous\":false"))
        assertTrue(input?.debugEvidence.orEmpty().contains("\"singleCardBoundaryProven\":true"))
        assertTrue(input?.debugEvidence.orEmpty().contains("ocr_no_code_ownership_group"))
        assertTrue(input?.pixelCrop?.top ?: 0 > 1000)
        input?.bitmap?.recycle()
        bitmap.recycle()
    }

    @Test
    fun `ocr targeted fallback proves Lenskart foreground no-code modal despite background code baseline`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val preparer = VisionCropPreparer(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser(),
            visionEvidenceMergePolicy = VisionEvidenceMergePolicy(),
            textExtractor = TextExtractor()
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val coupon = coupon(
            storeName = "MAKEMYTRIP",
            description = "MAKEMYTRIP FLIGHTS",
            redeemCode = "FLYMARTO",
            rawOcrText = """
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
        )
        coEvery { gemma.prepareVisionRuntime("layout") } returns Unit
        coEvery { gemma.extractLayoutFromImage(bitmap, any()) } returns ModelExtractionResult(
            canonicalJson = """{"cards":[{"active":true,"bounds":{"x":0.05,"y":0.2,"w":0.9,"h":0.5},"confidence":0.4}],"confidence":0.4}""",
            latencyMs = 10L,
            usedFallback = false
        )
        coEvery { ocrEngine.recognizeWithBoxes(bitmap) } returns listOf(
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

        val input = preparer.prepareTwoPassVisionInput(bitmap, coupon, coupon.rawOcrText.orEmpty())

        assertEquals("ocr_targeted_fallback", input?.source)
        assertEquals(Coupon.LayoutState.MODAL_FOREGROUND, input?.layoutState)
        assertTrue(input?.debugEvidence.orEmpty().contains("\"ambiguous\":false"))
        assertTrue(input?.debugEvidence.orEmpty().contains("\"singleCardBoundaryProven\":true"))
        assertTrue(input?.debugEvidence.orEmpty().contains("ocr_no_code_ownership_group"))
        assertTrue(input?.pixelCrop?.top ?: 0 > 700)
        assertTrue(input?.pixelCrop?.bottom ?: 0 < 1400)
        input?.bitmap?.recycle()
        bitmap.recycle()
    }

    @Test
    fun `ocr targeted fallback with second background code does not prove modal boundary`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val preparer = VisionCropPreparer(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser(),
            visionEvidenceMergePolicy = VisionEvidenceMergePolicy(),
            textExtractor = TextExtractor()
        )
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val coupon = coupon(
            storeName = "MAKEMYTRIP FLIGHTS",
            description = "Flat 15% off",
            redeemCode = "FLYMART",
            rawOcrText = """
                IDFC FIRST BANK
                Code BG12345
                MAKEMYTRIP FLIGHTS
                Flat 15% off*
                FLYMART
                Book Now!
            """.trimIndent()
        )
        coEvery { gemma.prepareVisionRuntime("layout") } returns Unit
        coEvery { gemma.extractLayoutFromImage(bitmap, any()) } returns ModelExtractionResult(
            canonicalJson = """{"cards":[{"active":true,"bounds":{"x":0.05,"y":0.2,"w":0.9,"h":0.5},"confidence":0.4}],"confidence":0.4}""",
            latencyMs = 10L,
            usedFallback = false
        )
        coEvery { ocrEngine.recognizeWithBoxes(bitmap) } returns listOf(
            span("IDFC FIRST BANK", 120, 740, 360, 780),
            span("Code BG12345", 130, 1040, 380, 1080),
            span("MAKEMYTRIP FLIGHTS", 320, 1180, 760, 1225),
            span("Flat 15% off*", 350, 1260, 730, 1315),
            span("FLYMART", 325, 1370, 520, 1410),
            span("Book Now!", 420, 1480, 660, 1530)
        )

        val input = preparer.prepareTwoPassVisionInput(bitmap, coupon, coupon.rawOcrText.orEmpty())

        assertEquals("ocr_targeted_fallback", input?.source)
        assertEquals(Coupon.LayoutState.MULTI_CARD, input?.layoutState)
        assertTrue(input?.debugEvidence.orEmpty().contains("\"ambiguous\":true"))
        assertTrue(input?.debugEvidence.orEmpty().contains("\"singleCardBoundaryProven\":false"))
        assertTrue(input?.debugEvidence.orEmpty().contains("competing_code_like_token"))
        input?.bitmap?.recycle()
        bitmap.recycle()
    }

    @Test
    fun `vision json missing key errors are not reported as model setup failures`() {
        val message = worker.userFacingFailure("Vision field response missing cards[]")

        assertEquals(
            "Gemma Vision could not return a usable structured result. The OCR result is still saved for review.",
            message
        )
    }

    @Test
    fun `field label reader returns parsed labels with crop OCR evidence`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val reader = VisionFieldLabelReader(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser()
        )
        val input = cropInput()
        every { input.bitmap.width } returns 20
        every { input.bitmap.height } returns 20
        coEvery { ocrEngine.recognize(input.bitmap) } returns "MakeMyTrip\nFlat 15% off\nNo code needed"
        coEvery {
            gemma.extractRawFromImage(
                input.bitmap,
                any(),
                any(),
                VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS
            )
        } returns ModelExtractionResult(
            canonicalJson = """{"cards":[{"active":true,"storeName":"MakeMyTrip","description":"Flat 15% off","codeState":"NO_CODE_NEEDED","expiryState":"NOT_VISIBLE","layoutState":"MODAL_FOREGROUND","confidence":0.95}],"confidence":0.95}""",
            latencyMs = 5L,
            usedFallback = false
        )

        val result = reader.read(couponId = 42L, visionInput = input)

        assertTrue(result is VisionFieldLabelReadResult.Success)
        result as VisionFieldLabelReadResult.Success
        assertEquals("MakeMyTrip", result.fieldLabels.activeCard?.storeName)
        assertEquals("MakeMyTrip\nFlat 15% off\nNo code needed", result.rawOcr)
        coVerify {
            gemma.extractRawFromImage(
                image = input.bitmap,
                ocrText = "MakeMyTrip\nFlat 15% off\nNo code needed",
                prompt = any(),
                responseTimeoutMs = VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS
            )
        }
    }

    @Test
    fun `field label reader uses owned OCR group and skips Gemma labels`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>(relaxed = true)
        val reader = VisionFieldLabelReader(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser()
        )
        val input = cropInput(
            ownershipGroup = CouponOwnershipGroup(
                groupId = "ocr_no_code_lenskart",
                bounds = Rect(250, 820, 830, 1320),
                ocrSpans = listOf(
                    OcrTextSpan("LENSKART", Rect(315, 880, 765, 930), 0.95f),
                    OcrTextSpan("Free Home Eye", Rect(330, 975, 750, 1025), 0.95f),
                    OcrTextSpan("NO CODE NEEDED", Rect(325, 1085, 760, 1135), 0.95f),
                    OcrTextSpan("Book Now", Rect(430, 1210, 650, 1260), 0.95f)
                ),
                groupType = CouponGroupType.MODAL,
                signal = CouponOwnershipSignal.OCR_NO_CODE_CLUSTER,
                couponLikeScore = 42,
                ownershipConfidence = 0.82f,
                proofReason = "store_offer_no_code_action_group"
            )
        )
        coEvery { ocrEngine.recognize(input.bitmap) } returns ""

        val result = reader.read(couponId = 42L, visionInput = input)

        assertTrue(result is VisionFieldLabelReadResult.Success)
        result as VisionFieldLabelReadResult.Success
        assertEquals("LENSKART", result.fieldLabels.activeCard?.storeName)
        assertEquals("Free Home Eye", result.fieldLabels.activeCard?.description)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, result.fieldLabels.activeCard?.codeState)
        assertEquals("LENSKART\nFree Home Eye\nNO CODE NEEDED\nBook Now", result.rawOcr)
        coVerify(exactly = 0) {
            gemma.extractRawFromImage(
                image = any(),
                ocrText = any(),
                prompt = any(),
                responseTimeoutMs = any()
            )
        }
    }

    @Test
    fun `field label reader preserves Gemma no-code state when crop OCR phrase is split`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val reader = VisionFieldLabelReader(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser()
        )
        val input = cropInput()
        coEvery { ocrEngine.recognize(input.bitmap) } returns """
            DDE
            NEEDED
            LENSKART
            NO
            CODE
            NEEDED
            Free Home Eye
            Book Now
        """.trimIndent()
        coEvery {
            gemma.extractRawFromImage(
                image = input.bitmap,
                ocrText = any(),
                prompt = any(),
                responseTimeoutMs = VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS
            )
        } returns ModelExtractionResult(
            canonicalJson = """{"ls":"MODAL_FOREGROUND","cs":"NO_CODE_NEEDED","cv":true,"sv":true,"dv":true,"es":"NOT_VISIBLE","ev":false,"conf":0.95}""",
            latencyMs = 20L,
            usedFallback = false
        )

        val result = reader.read(couponId = 42L, visionInput = input)

        assertTrue(result is VisionFieldLabelReadResult.Success)
        result as VisionFieldLabelReadResult.Success
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, result.fieldLabels.activeCard?.codeState)
        assertNull(result.fieldLabels.activeCard?.redeemCode)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, result.fieldLabels.activeCard?.expiryState)
    }

    @Test
    fun `field label reader packages parse failure for worker status update`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val reader = VisionFieldLabelReader(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser()
        )
        val input = cropInput()
        coEvery { ocrEngine.recognize(input.bitmap) } returns ""
        coEvery {
            gemma.extractRawFromImage(
                input.bitmap,
                null,
                any(),
                VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS
            )
        } returns ModelExtractionResult(
            canonicalJson = """{"notCards":[]}""",
            latencyMs = 5L,
            usedFallback = false
        )

        val result = reader.read(couponId = 42L, visionInput = input)

        assertTrue(result is VisionFieldLabelReadResult.Failure)
        result as VisionFieldLabelReadResult.Failure
        assertEquals("field_label_parse_failed", result.stage)
        assertEquals("""{"notCards":[]}""", result.rawVisionJson)
        assertNull(result.rawOcr)
    }

    @Test
    fun `field label reader packages timeout with crop OCR evidence`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val reader = VisionFieldLabelReader(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser()
        )
        val input = cropInput()
        coEvery { ocrEngine.recognize(input.bitmap) } returns "Fresh Mart\nCode ACTIVE50"
        coEvery {
            gemma.extractRawFromImage(
                input.bitmap,
                "Fresh Mart\nCode ACTIVE50",
                any(),
                VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS
            )
        } coAnswers {
            withTimeout<ModelExtractionResult>(1) {
                delay(Long.MAX_VALUE)
                error("unreachable")
            }
        }

        val result = reader.read(couponId = 42L, visionInput = input)

        assertTrue(result is VisionFieldLabelReadResult.Failure)
        result as VisionFieldLabelReadResult.Failure
        assertEquals("field_label_timeout", result.stage)
        assertEquals("Fresh Mart\nCode ACTIVE50", result.rawOcr)
        assertNull(result.rawVisionJson)
    }

    @Test
    fun `field label reader packages runtime response timeout with crop OCR evidence`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val reader = VisionFieldLabelReader(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser()
        )
        val input = cropInput()
        coEvery { ocrEngine.recognize(input.bitmap) } returns "Fresh Mart\nCode ACTIVE50"
        coEvery {
            gemma.extractRawFromImage(
                input.bitmap,
                "Fresh Mart\nCode ACTIVE50",
                any(),
                VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS
            )
        } throws TimeoutException("Gemma Vision vision timed out after 130000ms")

        val result = reader.read(couponId = 42L, visionInput = input)

        assertTrue(result is VisionFieldLabelReadResult.Failure)
        result as VisionFieldLabelReadResult.Failure
        assertEquals("field_label_timeout", result.stage)
        assertEquals("Fresh Mart\nCode ACTIVE50", result.rawOcr)
        assertNull(result.rawVisionJson)
    }

    @Test
    fun `field label reader rethrows external cancellation`() = runTest {
        val ocrEngine = mockk<OcrEngine>()
        val gemma = mockk<GemmaVisionCouponModel>()
        val reader = VisionFieldLabelReader(
            ocrEngine = ocrEngine,
            gemmaVisionCouponModel = gemma,
            visionFieldJsonParser = VisionFieldJsonParser()
        )
        val input = cropInput()
        val cancellation = CancellationException("worker stopped")
        coEvery { ocrEngine.recognize(input.bitmap) } returns "Fresh Mart\nCode ACTIVE50"
        coEvery {
            gemma.extractRawFromImage(
                input.bitmap,
                "Fresh Mart\nCode ACTIVE50",
                any(),
                VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS
            )
        } throws cancellation

        try {
            reader.read(couponId = 42L, visionInput = input)
            error("Expected external cancellation to be rethrown")
        } catch (error: CancellationException) {
            assertEquals("worker stopped", error.message)
        }
    }

    @Test
    fun `field label failure evidence keeps raw OCR and crop source`() {
        val input = cropInput()
        val evidence = VisionEvidenceMergePolicy().buildFailureEvidence(
            stage = "field_label_model_failed",
            visionInput = input.toMergeInput(),
            error = IllegalStateException("Gemma crashed"),
            rawVisionJson = null,
            rawOcr = "Fresh Mart\nCode ACTIVE50"
        )
        val json = JSONObject(evidence)

        assertEquals("field_label_model_failed", json.getString("stage"))
        assertEquals("layout", json.getString("source"))
        assertEquals("Fresh Mart\nCode ACTIVE50", json.getString("rawOcrText"))
        assertEquals(0, json.getJSONObject("pixelCrop").getInt("left"))
        assertEquals(20, json.getJSONObject("pixelCrop").getInt("right"))
    }

    private fun cropInput(ownershipGroup: CouponOwnershipGroup? = null): VisionInput {
        return VisionInput(
            bitmap = mockk(relaxed = true),
            usedTargetedCrop = true,
            source = "layout",
            normalizedBoundsJson = null,
            pixelCrop = Rect(0, 0, 20, 20),
            layoutState = Coupon.LayoutState.MODAL_FOREGROUND,
            debugEvidence = null,
            ownershipGroup = ownershipGroup
        )
    }

    private fun fullImageInput(): VisionInput {
        return VisionInput(
            bitmap = mockk(relaxed = true),
            usedTargetedCrop = false,
            source = "full_image",
            normalizedBoundsJson = null,
            pixelCrop = null,
            layoutState = null,
            debugEvidence = null
        )
    }

    private fun extraction(card: VisionCouponCard): VisionFieldExtraction {
        return VisionFieldExtraction(
            cards = listOf(card),
            activeCard = card,
            confidence = 0.95f,
            rawEvidence = card.evidence.orEmpty()
        )
    }

    private fun card(
        storeName: String?,
        description: String?,
        redeemCode: String? = null,
        codeState: String,
        expiryState: String,
        evidence: String
    ): VisionCouponCard {
        return VisionCouponCard(
            storeName = storeName,
            description = description,
            redeemCode = redeemCode,
            expiryText = null,
            codeState = codeState,
            expiryState = expiryState,
            layoutState = Coupon.LayoutState.MODAL_FOREGROUND,
            confidence = 0.95f,
            evidence = evidence,
            bounds = null,
            active = true
        )
    }

    private fun coupon(
        storeName: String,
        description: String,
        redeemCode: String?,
        rawOcrText: String,
        expiryDate: java.util.Date? = null,
        codeState: String = Coupon.CodeState.UNKNOWN,
        expiryState: String = Coupon.ExpiryState.UNKNOWN
    ): Coupon {
        return Coupon(
            storeName = storeName,
            description = description,
            redeemCode = redeemCode,
            imageUri = null,
            rawOcrText = rawOcrText,
            expiryDate = expiryDate,
            codeState = codeState,
            expiryState = expiryState,
            extractionSource = Coupon.ExtractionSource.OCR_VERIFIED
        )
    }

    private fun span(text: String, left: Int, top: Int, right: Int, bottom: Int): OcrTextSpan {
        return OcrTextSpan(
            text = text,
            boundingBox = Rect(left, top, right, bottom),
            confidence = 0.95f
        )
    }

    private fun foregroundModalBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                bitmap.setPixel(x, y, Color.rgb(82, 82, 82))
            }
        }
        for (y in 900 until 1580) {
            for (x in 250 until 830) {
                bitmap.setPixel(x, y, Color.WHITE)
            }
        }
        return bitmap
    }
}
