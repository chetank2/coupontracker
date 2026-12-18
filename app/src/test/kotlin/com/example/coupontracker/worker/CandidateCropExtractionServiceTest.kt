package com.example.coupontracker.worker

import android.graphics.Rect
import com.example.coupontracker.extraction.candidate.FieldReader
import com.example.coupontracker.extraction.candidate.HybridCodeSource
import com.example.coupontracker.extraction.candidate.ReviewReading
import androidx.test.core.app.ApplicationProvider
import com.example.couponprototype.CropOcr
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.extraction.candidate.CandidateCropVisualStateVerifier
import com.example.coupontracker.extraction.candidate.CandidateVisualState
import com.example.coupontracker.extraction.candidate.CandidateVisualVerification
import com.example.coupontracker.extraction.candidate.CandidateFieldProposal
import com.example.coupontracker.extraction.candidate.CandidateFieldProposalSource
import com.example.coupontracker.extraction.candidate.CandidateOcrSpanRef
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.ocr.BoxedOcrResult
import com.example.coupontracker.extraction.vision.VisionRoleSpanIds
import io.mockk.mockk
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.test.runTest
import android.graphics.Bitmap
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

@RunWith(RobolectricTestRunner::class)
class CandidateCropExtractionServiceTest {
    private val ocrEngine = mockk<OcrEngine>()
    private val visualVerifier = mockk<CandidateCropVisualStateVerifier>()
    private val service = CandidateCropExtractionService(ocrEngine, visualVerifier)

    @Test
    fun `visible expiry triggers exactly one alternate OCR and one re-adjudication`() = runTest {
        val firstSpans = listOf(
            OcrTextSpan("PUMA", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Upto 50% off", Rect(10, 45, 250, 70), 0.95f),
            OcrTextSpan("No code needed", Rect(10, 80, 230, 105), 0.95f)
        )
        val secondSpans = firstSpans +
            OcrTextSpan("Valid till 31/12/2026", Rect(10, 115, 270, 140), 0.95f)
        coEvery { ocrEngine.recognizeBoxed(any()) } returnsMany listOf(
            BoxedOcrResult(firstSpans.joinToString("\n") { it.text }, firstSpans, "PRIMARY"),
            BoxedOcrResult(secondSpans.joinToString("\n") { it.text }, secondSpans, "ALTERNATE")
        )
        var preparations = 0
        var visualCall = 0
        val visualBatches = mutableListOf<List<CandidateOcrSpanRef>>()
        coEvery { visualVerifier.verify(any(), any(), any()) } coAnswers {
            val authority = secondArg<com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority>()
            visualBatches += authority.spanRefs
            visualCall += 1
            verified(
                spanRefs = authority.spanRefs,
                expirySpanIds = if (visualCall == 1) emptyList() else listOf(authority.spanRefs.last().id)
            )
        }
        val bitmap = Bitmap.createBitmap(300, 180, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap = bitmap,
            baseDate = null,
            boundaryValidated = true,
            ownershipAmbiguous = false,
            spanIdPrefix = "s-c-crop",
            beforeVisualVerification = { preparations++; null }
        ) as CandidateCropReadyAnalysis
        bitmap.recycle()

        assertEquals(1, preparations)
        assertEquals(2, visualBatches.size)
        assertTrue(visualBatches.first().all { "-primary-" in it.id })
        assertTrue(analysis.spanRefs.all { "-alternate-" in it.id })
        assertEquals("ALTERNATE", analysis.ocrEngineIdentity)
        assertTrue(analysis.expirySupported)
        assertNotNull(analysis.info.expiryDate)
        assertTrue(
            analysis.fieldProposals.any {
                it.fieldType == "STORE" &&
                    it.source == CandidateFieldProposalSource.VLM_SPAN_ROLE &&
                    it.status == "ACCEPTED"
            }
        )
        assertEquals("s-c-crop", analysis.ocrSpanIdPrefix)
        assertEquals(listOf(analysis.spanRefs.first().id), analysis.acceptedSpanIdsByField["STORE"])
        coVerify(exactly = 2) { ocrEngine.recognizeBoxed(any()) }
        coVerify(exactly = 2) { visualVerifier.verify(any(), any(), any()) }
    }

    @Test
    fun `mixed crop stops before visual model verification`() = runTest {
        val spans = listOf(
            OcrTextSpan("Save 20% today", Rect(20, 30, 260, 55), 0.95f),
            OcrTextSpan("Code: FIRST20", Rect(20, 70, 260, 95), 0.95f),
            OcrTextSpan("Free delivery offer", Rect(20, 330, 260, 355), 0.95f),
            OcrTextSpan("Code: SECOND22", Rect(20, 370, 260, 395), 0.95f)
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            spans.joinToString("\n") { it.text },
            spans,
            "TEST"
        )
        val bitmap = Bitmap.createBitmap(300, 450, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap,
            null,
            boundaryValidated = true,
            ownershipAmbiguous = false,
            beforeVisualVerification = { error("Mixed crops must skip preparation") }
        )
        bitmap.recycle()

        assertTrue(analysis is CandidateCropReviewAnalysis)
        analysis as CandidateCropReviewAnalysis
        assertEquals(2, analysis.boundaryDecision.bundleCount)
        assertFalse(analysis.cropOcr.isBlank())
        assertEquals(spans, analysis.spans)
        coVerify(exactly = 0) { visualVerifier.verify(any(), any()) }
    }

    @Test
    fun `offer consuming exact code invokes role adjudication and remains review when inseparable`() = runTest {
        val spans = listOf(
            OcrTextSpan("PUMA", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Get 30% off using SAVEXY", Rect(10, 45, 280, 75), 0.95f),
            OcrTextSpan("Code: SAVEXY", Rect(10, 85, 180, 110), 0.95f)
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            spans.joinToString("\n") { it.text }, spans, "PRIMARY"
        )
        coEvery { visualVerifier.verify(any(), any(), any()) } coAnswers {
            val authority = secondArg<com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority>()
            CandidateVisualVerification.Verified(
                CandidateVisualState(
                    layoutState = Coupon.LayoutState.COMPLETE,
                    storeVisible = true,
                    offerVisible = true,
                    codeState = Coupon.CodeState.PRESENT,
                    codeVisible = true,
                    expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                    expiryVisible = false,
                    confidence = 0.9,
                    contradictionReasons = emptyList(),
                    roleSpanIds = VisionRoleSpanIds(
                        store = listOf(authority.spanRefs[0].id),
                        offer = listOf(authority.spanRefs[1].id),
                        code = listOf(authority.spanRefs[2].id)
                    )
                )
            )
        }
        val bitmap = Bitmap.createBitmap(300, 140, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap = bitmap,
            baseDate = null,
            boundaryValidated = true,
            ownershipAmbiguous = false
        ) as CandidateCropReadyAnalysis
        bitmap.recycle()

        assertTrue(analysis.visualStateRequired)
        assertTrue(analysis.visualVerification is CandidateVisualVerification.ReviewRequired)
        assertEquals(
            "OFFER_CODE_ROLE_INSEPARABLE",
            (analysis.visualVerification as CandidateVisualVerification.ReviewRequired).reason
        )
        coVerify(exactly = 1) { visualVerifier.verify(any(), any(), any()) }
    }

    @Test
    fun `disjoint OCR span roles repair a contaminated deterministic offer`() = runTest {
        val spans = listOf(
            OcrTextSpan("PUMA", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Get 30% off using SAVEXY", Rect(10, 45, 280, 75), 0.95f),
            OcrTextSpan("Thirty percent discount", Rect(10, 80, 260, 105), 0.95f),
            OcrTextSpan("Code: SAVEXY", Rect(10, 115, 180, 140), 0.95f)
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            spans.joinToString("\n") { it.text }, spans, "PRIMARY"
        )
        coEvery { visualVerifier.verify(any(), any(), any()) } coAnswers {
            val authority = secondArg<com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority>()
            CandidateVisualVerification.Verified(
                CandidateVisualState(
                    layoutState = Coupon.LayoutState.COMPLETE,
                    storeVisible = true,
                    offerVisible = true,
                    codeState = Coupon.CodeState.PRESENT,
                    codeVisible = true,
                    expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                    expiryVisible = false,
                    confidence = 0.9,
                    contradictionReasons = emptyList(),
                    roleSpanIds = VisionRoleSpanIds(
                        store = listOf(authority.spanRefs[0].id),
                        offer = listOf(authority.spanRefs[2].id),
                        code = listOf(authority.spanRefs[3].id)
                    )
                )
            )
        }
        val bitmap = Bitmap.createBitmap(300, 170, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap = bitmap,
            baseDate = null,
            boundaryValidated = true,
            ownershipAmbiguous = false
        ) as CandidateCropReadyAnalysis
        bitmap.recycle()

        assertTrue(analysis.visualVerification is CandidateVisualVerification.Verified)
        assertEquals("Thirty percent discount", analysis.info.description)
        assertEquals("SAVEXY", analysis.code)
        assertFalse(analysis.info.description.contains("SAVEXY", ignoreCase = true))
        assertTrue(
            analysis.acceptedSpanIdsByField["OFFER"].orEmpty()
                .intersect(analysis.acceptedSpanIdsByField["CODE"].orEmpty().toSet())
                .isEmpty()
        )
    }

    @Test
    fun `IKEA role rows preserve the complete exact offer`() = runTest {
        val expectedOffer =
            "you won a voucher for flat 10% off up to ₹2,000 on orders above ₹4,999 from IKEA"
        val spans = listOf(
            OcrTextSpan("IKEA", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("you won a voucher for flat 10% off", Rect(10, 45, 290, 70), 0.95f),
            OcrTextSpan("up to ₹2,000 on orders above ₹4,999", Rect(10, 75, 290, 100), 0.95f),
            OcrTextSpan("from IKEA", Rect(10, 105, 180, 130), 0.95f),
            OcrTextSpan("563X9XFYDUR604GD", Rect(10, 135, 220, 160), 0.95f),
            OcrTextSpan("EXPIRES IN 29 DAYS", Rect(10, 165, 250, 190), 0.95f)
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            spans.joinToString("\n") { it.text }, spans, "PRIMARY"
        )
        coEvery { visualVerifier.verify(any(), any(), any()) } coAnswers {
            val authority = secondArg<com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority>()
            CandidateVisualVerification.Verified(
                CandidateVisualState(
                    layoutState = Coupon.LayoutState.COMPLETE,
                    storeVisible = true,
                    offerVisible = true,
                    codeState = Coupon.CodeState.PRESENT,
                    codeVisible = true,
                    expiryState = Coupon.ExpiryState.PRESENT,
                    expiryVisible = true,
                    confidence = 0.9,
                    contradictionReasons = emptyList(),
                    roleSpanIds = VisionRoleSpanIds(
                        store = listOf(authority.spanRefs[0].id),
                        offer = authority.spanRefs.subList(1, 4).map { it.id },
                        code = listOf(authority.spanRefs[4].id),
                        expiry = listOf(authority.spanRefs[5].id)
                    )
                )
            )
        }
        val bitmap = Bitmap.createBitmap(300, 210, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap = bitmap,
            baseDate = Date(1_746_144_000_000L),
            boundaryValidated = true,
            ownershipAmbiguous = false
        ) as CandidateCropReadyAnalysis
        bitmap.recycle()

        assertEquals("IKEA", analysis.info.storeName)
        assertEquals(expectedOffer, analysis.info.description)
        assertEquals("563X9XFYDUR604GD", analysis.code)
        assertTrue(analysis.offerSupported)
    }

    @Test
    fun `distinct Gemma offer and code spans remain ready without code leaking into offer`() = runTest {
        val spans = listOf(
            OcrTextSpan("PUMA", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Get 30% off", Rect(10, 45, 220, 75), 0.95f),
            OcrTextSpan("Code: SAVEXY", Rect(10, 85, 180, 110), 0.95f)
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            spans.joinToString("\n") { it.text }, spans, "PRIMARY"
        )
        coEvery { visualVerifier.verify(any(), any(), any()) } coAnswers {
            val authority = secondArg<com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority>()
            CandidateVisualVerification.Verified(
                CandidateVisualState(
                    layoutState = Coupon.LayoutState.COMPLETE,
                    storeVisible = true,
                    offerVisible = true,
                    codeState = Coupon.CodeState.PRESENT,
                    codeVisible = true,
                    expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                    expiryVisible = false,
                    confidence = 0.9,
                    contradictionReasons = emptyList(),
                    roleSpanIds = VisionRoleSpanIds(
                        store = listOf(authority.spanRefs[0].id),
                        offer = listOf(authority.spanRefs[1].id),
                        code = listOf(authority.spanRefs[2].id)
                    )
                )
            )
        }
        val bitmap = Bitmap.createBitmap(300, 140, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap = bitmap,
            baseDate = null,
            boundaryValidated = false,
            ownershipAmbiguous = false
        ) as CandidateCropReadyAnalysis
        bitmap.recycle()

        assertTrue(analysis.visualStateRequired)
        assertTrue(analysis.visualVerification is CandidateVisualVerification.Verified)
        assertEquals("Get 30% off", analysis.info.description)
        assertEquals("SAVEXY", analysis.code)
        assertFalse(analysis.info.description.contains("SAVEXY", ignoreCase = true))
        assertTrue(
            analysis.acceptedSpanIdsByField["OFFER"].orEmpty()
                .intersect(analysis.acceptedSpanIdsByField["CODE"].orEmpty().toSet())
                .isEmpty()
        )
        coVerify(exactly = 1) { visualVerifier.verify(any(), any(), any()) }
    }

    @Test
    fun `missing expiry requires visual grounding and accepts explicit not visible`() = runTest {
        val spans = listOf(
            OcrTextSpan("PUMA", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Get 30% off", Rect(10, 45, 220, 75), 0.95f),
            OcrTextSpan("Code: SAVEXY", Rect(10, 85, 180, 110), 0.95f)
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            spans.joinToString("\n") { it.text }, spans, "PRIMARY"
        )
        coEvery { visualVerifier.verify(any(), any(), any()) } returns CandidateVisualVerification
            .Verified(
                CandidateVisualState(
                    layoutState = Coupon.LayoutState.COMPLETE,
                    storeVisible = true,
                    offerVisible = true,
                    codeState = Coupon.CodeState.PRESENT,
                    codeVisible = true,
                    expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                    expiryVisible = false,
                    confidence = 0.9,
                    contradictionReasons = emptyList()
                )
            )
        val bitmap = Bitmap.createBitmap(300, 140, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap = bitmap,
            baseDate = null,
            boundaryValidated = true,
            ownershipAmbiguous = false
        ) as CandidateCropReadyAnalysis
        bitmap.recycle()

        assertTrue(analysis.visualStateRequired)
        assertNull(analysis.info.expiryDate)
        assertFalse(analysis.expirySupported)
        assertTrue(analysis.visualVerification is CandidateVisualVerification.Verified)
        assertEquals(
            Coupon.ExpiryState.NOT_VISIBLE,
            (analysis.visualVerification as CandidateVisualVerification.Verified).state.expiryState
        )
        coVerify(exactly = 1) { visualVerifier.verify(any(), any(), any()) }
    }

    @Test
    fun `relative hours keep verified visual evidence when capture time is reliable`() = runTest {
        val spans = listOf(
            OcrTextSpan("Example Store", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Get 30% off", Rect(10, 45, 220, 70), 0.95f),
            OcrTextSpan("Code: SAVE30", Rect(10, 80, 180, 105), 0.95f),
            OcrTextSpan("Expires in 4 hours", Rect(10, 115, 240, 140), 0.95f)
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            spans.joinToString("\n") { it.text }, spans, "PRIMARY"
        )
        coEvery { visualVerifier.verify(any(), any(), any()) } coAnswers {
            val authority = secondArg<com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority>()
            CandidateVisualVerification.Verified(
                CandidateVisualState(
                    layoutState = Coupon.LayoutState.COMPLETE,
                    storeVisible = true,
                    offerVisible = true,
                    codeState = Coupon.CodeState.PRESENT,
                    codeVisible = true,
                    expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                    expiryVisible = false,
                    confidence = 0.9,
                    contradictionReasons = emptyList(),
                    roleSpanIds = VisionRoleSpanIds(
                        store = listOf(authority.spanRefs[0].id),
                        offer = listOf(authority.spanRefs[1].id),
                        code = listOf(authority.spanRefs[2].id),
                        expiry = listOf(authority.spanRefs[3].id)
                    )
                )
            )
        }
        val bitmap = Bitmap.createBitmap(300, 170, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap = bitmap,
            baseDate = java.util.Date(1_700_000_000_000L),
            timestampSource = "EXIF_HIGH",
            timestampConfidence = 1.0,
            boundaryValidated = true,
            ownershipAmbiguous = false,
            spanIdPrefix = "s-c-crop"
        ) as CandidateCropReadyAnalysis
        bitmap.recycle()

        assertEquals(null, analysis.expiryReviewReason)
        assertTrue(analysis.expirySupported)
        assertEquals(java.util.Date(1_700_000_000_000L + 4 * 3_600_000L), analysis.info.expiryDate)
        assertTrue(analysis.visualVerification is CandidateVisualVerification.Verified)
        assertEquals(1, service.expirySignalCount("Expires in 4 hours"))
    }

    @Test
    fun `conflicting confusable code consumes one alternate pass and cannot become supported`() = runTest {
        val primary = listOf(
            OcrTextSpan("Example Store", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Save today", Rect(10, 45, 180, 70), 0.95f),
            OcrTextSpan("Code: GIFTI5", Rect(10, 80, 190, 105), 0.94f)
        )
        val alternate = primary.dropLast(1) +
            OcrTextSpan("Code: GIFT15", Rect(10, 80, 190, 105), 0.96f)
        coEvery { ocrEngine.recognizeBoxed(any()) } returns
            BoxedOcrResult(primary.joinToString("\n") { it.text }, primary, "MLKIT")
        coEvery { ocrEngine.recognizeIndependentBoxed(any(), any()) } returns
            BoxedOcrResult(alternate.joinToString("\n") { it.text }, alternate, "TESSERACT")
        coEvery { visualVerifier.verify(any(), any(), any()) } returns CandidateVisualVerification
            .ReviewRequired("FIELD_ROLE_REVIEW")
        val bitmap = Bitmap.createBitmap(300, 140, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap = bitmap,
            baseDate = null,
            boundaryValidated = true,
            ownershipAmbiguous = false
        ) as CandidateCropReadyAnalysis
        bitmap.recycle()

        assertNull(analysis.code)
        assertFalse(analysis.codeSupported)
        assertTrue(analysis.fieldConflictReasons.contains(
            com.example.coupontracker.extraction.candidate.CandidateCropOcrQualityPolicy.AMBIGUOUS_CODE
        ))
        assertEquals(setOf("GIFTI5", "GIFT15"), analysis.fieldProposals
            .filter { it.fieldType == "CODE" }
            .mapNotNull { it.value }
            .toSet())
        coVerify(exactly = 1) { ocrEngine.recognizeBoxed(any()) }
        coVerify(exactly = 1) { ocrEngine.recognizeIndependentBoxed(any(), any()) }
    }

    @Test
    fun focusedWordReadPrefillsCodeWhenPageReadMissesCodeAndGemmaFails() = runTest {
        val codeSpan = OcrTextSpan("MISSEDYOU", Rect(82, 80, 190, 105), 0.94f, -6f)
        val page = listOf(
            OcrTextSpan("Example Store", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Flat 300 off", Rect(10, 45, 180, 70), 0.95f)
        )
        val spans = page + listOf(
            OcrTextSpan("Use code-", Rect(10, 80, 80, 105), 0.94f),
            codeSpan
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            spans.joinToString("\n") { it.text }, spans, "MLKIT+TESSERACT",
            sourceSpans = mapOf("MLKIT" to spans, "TESSERACT" to page)
        )
        coEvery { ocrEngine.recognizeIndependentWord(any(), codeSpan) } returns "MISSEDYOU"
        coEvery { visualVerifier.verify(any(), any(), any()) } returns
            CandidateVisualVerification.ReviewRequired("VLM_TIMEOUT_RECOVERY_REQUIRED")

        val bitmap = Bitmap.createBitmap(300, 140, Bitmap.Config.ARGB_8888)
        try {
            val result = service.analyze(bitmap, null, true, false) as CandidateCropReadyAnalysis
            assertEquals("MISSEDYOU", result.code)
            assertTrue(result.codeSupported)
            assertTrue(result.visualVerification is CandidateVisualVerification.ReviewRequired)
            coVerify(exactly = 1) { ocrEngine.recognizeIndependentWord(bitmap, codeSpan) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun independentOcrAgreementKeepsCodeWhenGemmaAbstains() = runTest {
        val spans = listOf(
            OcrTextSpan("Example Store", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Save on your order", Rect(10, 45, 180, 70), 0.95f),
            OcrTextSpan("Code: Save-10", Rect(10, 80, 190, 105), 0.76f)
        )
        val text = spans.joinToString("\n") { it.text }
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(text, spans, "MLKIT")
        coEvery { ocrEngine.recognizeIndependentBoxed(any(), any()) } returns
            BoxedOcrResult(text, spans, "TESSERACT")
        coEvery { visualVerifier.verify(any(), any(), any()) } returns
            CandidateVisualVerification.ReviewRequired("VLM_CROP_LAYOUT_ABSTAINED")

        val bitmap = Bitmap.createBitmap(300, 140, Bitmap.Config.ARGB_8888)
        try {
            val result = service.analyze(bitmap, null, true, false) as CandidateCropReadyAnalysis
            assertEquals("Save-10", result.code)
            assertTrue(result.codeSupported)
            assertEquals("MLKIT+TESSERACT", result.ocrAttempt.engineIdentity)
            assertTrue(result.visualVerification is CandidateVisualVerification.ReviewRequired)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun priceReaderFailureIsOptionalButCancellationStopsAnalysis() = runTest {
        val spans = listOf(
            OcrTextSpan("Shop", Rect(15, 5, 80, 25), 1f),
            OcrTextSpan("Flat", Rect(15, 50, 55, 80), 1f),
            OcrTextSpan("R375", Rect(60, 50, 120, 80), 1f),
            OcrTextSpan("off", Rect(130, 50, 165, 80), 1f)
        )
        coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
            "Shop\nFlat R375 off", spans, "MLKIT"
        )
        coEvery { ocrEngine.recognizeIndependentBoxed(any(), any()) } returns null
        coEvery { visualVerifier.verify(any(), any(), any()) } returns
            CandidateVisualVerification.ReviewRequired("control")
        val bitmap = Bitmap.createBitmap(240, 150, Bitmap.Config.ARGB_8888)
        suspend fun analyze(ambiguous: Boolean) = service.analyze(
            bitmap, null, true, ambiguous, reviewContext = ApplicationProvider.getApplicationContext()
        ) as CandidateCropReadyAnalysis
        mockkConstructor(CropOcr::class)
        try {
            coEvery { anyConstructed<CropOcr>().reviewAmount(any(), any(), any()) } throws
                IllegalStateException("Unavailable")
            assertTrue(analyze(true).reviewReadings.isEmpty())
            coVerify(exactly = 0) { anyConstructed<CropOcr>().reviewAmount(any(), any(), any()) }
            val result = analyze(false)
            assertTrue(result.reviewReadings.isEmpty())
            assertEquals(spans, result.spans)
            coVerify(exactly = 1) { anyConstructed<CropOcr>().reviewAmount(any(), any(), "375") }
            coEvery { anyConstructed<CropOcr>().reviewAmount(any(), any(), any()) } throws
                kotlinx.coroutines.CancellationException("Cancelled")
            assertTrue(runCatching { analyze(false) }.exceptionOrNull() is CandidateCropCancellationException)
        } finally {
            unmockkConstructor(CropOcr::class)
            bitmap.recycle()
        }
    }

    @Test fun detachedCopyControlNeverBecomesPartOfTheCodeOrItsEvidence() = runTest {
        val bitmap = Bitmap.createBitmap(380, 240, Bitmap.Config.ARGB_8888)
        val primary = listOf("Shore", "Buy 3 @220/", "RIVER4", "Join Now").mapIndexed { i, text ->
            OcrTextSpan(text, Rect(20, 15 + i * 42, 145, 35 + i * 42), 1f)
        }
        suspend fun read(mark: String, left: Int): CandidateCropAnalysis {
            val items = primary + OcrTextSpan(mark, Rect(left, 98, left + 18, 120), 1f)
            coEvery { ocrEngine.recognizeBoxed(bitmap) } returns BoxedOcrResult("", items, "MLKIT")
            return service.analyze(bitmap, null, true, false, reviewGrid = true, mixedReviewGrid = true)
        }
        try {
            val result = read("10", 320) as CandidateCropReadyAnalysis
            val option = result.reviewReadings.single { it.field == "CODE" }
            assertEquals("RIVER4", option.text)
            assertEquals(listOf(result.spanRefs.single { it.text == "RIVER4" }.id), option.spanIds)
            assertTrue(read("10", 152) is CandidateCropReviewAnalysis)
            assertTrue(read("RIVER5", 320) is CandidateCropReviewAnalysis)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun activeCropsFromMixedGridRequireLocalReadingsAndNeverFillFields() = runTest {
        val bitmap = Bitmap.createBitmap(380, 380, Bitmap.Config.ARGB_8888)
        suspend fun analyze(rows: List<String>, eligible: Boolean = true): CandidateCropAnalysis {
            val spans = rows.mapIndexed { i, text ->
                OcrTextSpan(text, Rect(20, 15 + i * 42, 310, 40 + i * 42), 1f)
            }
            coEvery { ocrEngine.recognizeBoxed(bitmap) } returns BoxedOcrResult(rows.joinToString("\n"), spans, "MLKIT")
            return service.analyze(bitmap, null, true, false, reviewGrid = eligible, mixedReviewGrid = true,
                beforeVisualVerification = { error("An OCR hint cannot authorize a model request") })
        }
        try {
            val rows = listOf("Shore", "Buy 3 @220", "BLUE", "Join Now")
            for (lines in listOf(rows, listOf("Rain", "Extra Y600 off", "JUNE-7", "Redeem now"))) {
                val analysis = analyze(lines) as CandidateCropReadyAnalysis
                assertFalse(analysis.storeSupported || analysis.offerSupported || analysis.codeSupported ||
                    analysis.expirySupported || analysis.noCodeGrounded || analysis.visualStateRequired)
                assertEquals(lines.take(3), analysis.reviewReadings.map { it.text })
                val saved = service.buildEvidence("s", "cell", analysis.cropOcr, null, null, null,
                    Coupon.CodeState.UNKNOWN, null, "UNKNOWN", 0.0, analysis.spans, 380, 380, 1L,
                    ocrSpanIds = analysis.ocrSpanIds, reviewReadings = analysis.reviewReadings)
                assertEquals(listOf("RAW_CROP_OCR"), saved.filter { it.status == "ACCEPTED" }.map { it.fieldType })
                assertEquals(3, saved.count { it.extractionStrategy == "CROP_OCR_READING" &&
                    it.status == "REJECTED" && it.reason == "CONFIRM_CROP_READING" })
                val review = com.example.coupontracker.domain.usecase.CandidateFieldReviewPolicy.derive(saved)
                assertEquals(lines.take(3), listOf(review.store, review.offer, review.code).map { it.suggestion })
                assertTrue(listOf(review.store, review.offer, review.code, review.expiry).all { it.prefill == null })
            }
            assertTrue(analyze(rows, false) is CandidateCropReviewAnalysis)
            for (weak in listOf(rows.dropLast(1), rows.drop(1), rows + "Expired", listOf("50% off") + rows,
                listOf("Enter OTP") + rows, listOf("ABCD12") + rows, rows.map { if (it == "BLUE") "8888" else it })) {
                assertTrue(analyze(weak) is CandidateCropReviewAnalysis)
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun reviewGridDefersOnlyMissingExpiryAndLeavesItUnknown() = runTest {
        val spans = listOf(
            OcrTextSpan("PUMA", Rect(20, 10, 140, 30), 1f),
            OcrTextSpan("Get 30% off", Rect(20, 45, 220, 65), 1f),
            OcrTextSpan("XYZ2468", Rect(20, 80, 180, 100), 1f),
            OcrTextSpan("Claim Now", Rect(20, 115, 180, 135), 1f)
        )
        coEvery { visualVerifier.verify(any(), any(), any()) } returns
            CandidateVisualVerification.ReviewRequired("control")
        val bitmap = Bitmap.createBitmap(300, 210, Bitmap.Config.ARGB_8888)
        var preparations = 0
        suspend fun analyze(lines: List<OcrTextSpan>, optIn: Boolean = true, ambiguous: Boolean = false): CandidateCropReadyAnalysis {
            coEvery { ocrEngine.recognizeBoxed(any()) } returns BoxedOcrResult(
                lines.joinToString("\n") { it.text }, lines, "PRIMARY"
            )
            return service.analyze(
                bitmap, null, true, ambiguous, reviewGrid = optIn,
                beforeVisualVerification = { preparations++; null }
            ) as CandidateCropReadyAnalysis
        }
        try {
            val deferred = analyze(spans)
            assertTrue(deferred.toString(), !deferred.visualStateRequired)
            assertNull(deferred.visualVerification)
            assertEquals(0, preparations)
            assertNull(deferred.info.expiryDate)
            assertFalse(deferred.expirySupported)
            coVerify(exactly = 0) { visualVerifier.verify(any(), any(), any()) }
            assertTrue(analyze(spans, optIn = false).visualStateRequired)
            assertTrue(analyze(spans, ambiguous = true).visualStateRequired)
            assertTrue(analyze(spans.dropLast(1)).visualStateRequired)
            for (heading in listOf("Expiry", "Valid till", "Expires in 3 days")) {
                assertTrue(analyze(spans + OcrTextSpan(heading, Rect(20, 150, 240, 170), 1f)).visualStateRequired)
            }
            assertEquals(6, preparations)
            coVerify(exactly = 6) { visualVerifier.verify(any(), any(), any()) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun verified(
        spanRefs: List<CandidateOcrSpanRef> = emptyList(),
        expirySpanIds: List<String>
    ) = CandidateVisualVerification.Verified(
        CandidateVisualState(
            layoutState = Coupon.LayoutState.COMPLETE,
            storeVisible = true,
            offerVisible = true,
            codeState = Coupon.CodeState.NO_CODE_NEEDED,
            codeVisible = true,
            expiryState = Coupon.ExpiryState.PRESENT,
            expiryVisible = true,
            confidence = 0.9,
            contradictionReasons = emptyList(),
            roleSpanIds = VisionRoleSpanIds(
                store = spanRefs.getOrNull(0)?.let { listOf(it.id) }.orEmpty(),
                offer = spanRefs.getOrNull(1)?.let { listOf(it.id) }.orEmpty(),
                expiry = expirySpanIds
            )
        )
    )

    @Test
    fun `blank alternate OCR text ends in review without second Gemma call`() = runTest {
        val boundedBlank = listOf(OcrTextSpan(" ", Rect(10, 10, 20, 20), 0.1f))
        assertAlternateFailure(
            alternate = { BoxedOcrResult("", boundedBlank, "ALTERNATE") },
            expectedReason = "VISIBLE_EXPIRY_ALTERNATE_OCR_UNUSABLE",
            expectedVisualCalls = 1
        )
    }

    @Test
    fun `empty alternate OCR spans end in review without second Gemma call`() = runTest {
        assertAlternateFailure(
            alternate = { BoxedOcrResult("Expiry text", emptyList(), "ALTERNATE") },
            expectedReason = "VISIBLE_EXPIRY_ALTERNATE_OCR_UNUSABLE",
            expectedVisualCalls = 1
        )
    }

    @Test
    fun `alternate OCR exception ends in review without retry loop`() = runTest {
        assertAlternateFailure(
            alternate = { throw IllegalStateException("alternate unavailable") },
            expectedReason = "VISIBLE_EXPIRY_ALTERNATE_OCR_UNUSABLE",
            expectedVisualCalls = 1
        )
    }

    @Test
    fun `unsupported alternate expiry ends in review after one re-adjudication`() = runTest {
        val unsupported = listOf(
            OcrTextSpan("PUMA", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Upto 50% off", Rect(10, 45, 250, 70), 0.95f),
            OcrTextSpan("Expiry visible below", Rect(10, 80, 250, 105), 0.95f)
        )
        assertAlternateFailure(
            alternate = { BoxedOcrResult(unsupported.joinToString("\n") { it.text }, unsupported, "ALTERNATE") },
            expectedReason = "VISIBLE_EXPIRY_OCR_MISSING_AFTER_ALTERNATE_PASS",
            expectedVisualCalls = 2
        )
    }

    private suspend fun assertAlternateFailure(
        alternate: () -> BoxedOcrResult,
        expectedReason: String,
        expectedVisualCalls: Int
    ) {
        val primary = listOf(
            OcrTextSpan("PUMA", Rect(10, 10, 180, 35), 0.95f),
            OcrTextSpan("Upto 50% off", Rect(10, 45, 250, 70), 0.95f),
            OcrTextSpan("No code needed", Rect(10, 80, 230, 105), 0.95f)
        )
        var ocrCalls = 0
        coEvery { ocrEngine.recognizeBoxed(any()) } coAnswers {
            ocrCalls += 1
            if (ocrCalls == 1) {
                BoxedOcrResult(primary.joinToString("\n") { it.text }, primary, "PRIMARY")
            } else {
                alternate()
            }
        }
        var visualCalls = 0
        coEvery { visualVerifier.verify(any(), any(), any()) } coAnswers {
            visualCalls += 1
            val authority = secondArg<com.example.coupontracker.extraction.candidate.CandidateCropOcrAuthority>()
            verified(authority.spanRefs, emptyList())
        }
        val bitmap = Bitmap.createBitmap(300, 180, Bitmap.Config.ARGB_8888)

        val analysis = service.analyze(
            bitmap = bitmap,
            baseDate = null,
            boundaryValidated = true,
            ownershipAmbiguous = false,
            spanIdPrefix = "s-c-crop"
        ) as CandidateCropReadyAnalysis
        bitmap.recycle()

        val review = analysis.visualVerification as CandidateVisualVerification.ReviewRequired
        assertEquals(expectedReason, review.reason)
        assertEquals(2, ocrCalls)
        assertEquals(expectedVisualCalls, visualCalls)
    }

    @Test
    fun `mixed crop raw evidence retains all bounded spans as diagnostic only`() {
        val spans = listOf(
            OcrTextSpan("Save 20% today", Rect(20, 30, 260, 55), 0.95f),
            OcrTextSpan("Code: FIRST20", Rect(20, 70, 260, 95), 0.95f),
            OcrTextSpan("Free delivery offer", Rect(20, 330, 260, 355), 0.95f),
            OcrTextSpan("Code: SECOND22", Rect(20, 370, 260, 395), 0.95f)
        )

        val evidence = service.buildRawCropEvidence(
            sessionId = "session",
            candidateId = "candidate",
            cropOcr = spans.joinToString("\n") { it.text },
            spans = spans,
            cropWidth = 300,
            cropHeight = 450,
            now = 123L,
            diagnosticReason = "MIXED_CANDIDATE_CROP"
        )

        assertEquals("RAW_CROP_OCR", evidence.fieldType)
        assertEquals("OBSERVED", evidence.status)
        assertEquals("MIXED_CANDIDATE_CROP", evidence.reason)
        spans.indices.forEach { index ->
            assertTrue(evidence.ocrSpanIdsJson.contains("session-candidate-crop-$index"))
        }
    }

    @Test
    fun `spatial conflict counters remain crop scoped`() {
        assertEquals(1, service.labeledCodeCandidates("Coupon code: SAVE50").size)
        assertEquals(
            2,
            service.labeledCodeCandidates("Code SAVE50\nPromo code OTHER20").size
        )
        assertEquals(
            2,
            service.expirySignalCount("Expires in 2 days\nValid till 31/12/2026")
        )
    }

    @Test
    fun `evidence references candidate crop spans and grounded absence`() {
        val spans = listOf(
            OcrTextSpan("Example Store", Rect(0, 0, 100, 20), 0.95f),
            OcrTextSpan("No code needed", Rect(0, 30, 100, 50), 0.93f)
        )

        val evidence = service.buildEvidence(
            sessionId = "session",
            candidateId = "candidate",
            cropOcr = "Example Store\nNo code needed",
            store = "Example Store",
            offer = null,
            code = null,
            codeState = Coupon.CodeState.NO_CODE_NEEDED,
            expiry = null,
            timestampSource = "EXIF_HIGH",
            timestampConfidence = 1.0,
            spans = spans,
            cropWidth = 100,
            cropHeight = 100,
            now = 123L
        )

        val code = evidence.single { it.fieldType == "CODE" }
        assertEquals("candidate", code.candidateId)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, code.absenceState)
        assertEquals("ACCEPTED", code.status)
        assertTrue(code.ocrSpanIdsJson.contains("session-candidate-crop-1"))
        assertNotNull(code.cropRelativeBoundsJson)
        assertEquals("OCR", code.source)
        assertTrue(evidence.none { it.fieldType == "EXPIRY" })
    }

    @Test
    fun `typed accepted field proposal retains crop span ownership`() {
        val spans = listOf(OcrTextSpan("Example Store", Rect(0, 0, 100, 20), 0.95f))
        val evidence = service.buildEvidence(
            sessionId = "session",
            candidateId = "candidate",
            cropOcr = "Example Store",
            store = "Example Store",
            offer = null,
            code = null,
            codeState = Coupon.CodeState.UNKNOWN,
            expiry = null,
            timestampSource = "IMPORT_TIME_LOW",
            timestampConfidence = 0.2,
            spans = spans,
            cropWidth = 100,
            cropHeight = 100,
            now = 123L,
            fieldProposals = listOf(
                CandidateFieldProposal(
                    fieldType = "STORE",
                    value = "Example Store",
                    source = CandidateFieldProposalSource.ROLE_RESOLVER,
                    supported = true,
                    status = "ACCEPTED"
                )
            )
        )

        val store = evidence.single { it.fieldType == "STORE" }
        assertTrue(store.ocrSpanIdsJson.contains("session-candidate-crop-0"))
        assertNotNull(store.cropRelativeBoundsJson)
        assertEquals("ROLE_RESOLVER", store.extractionStrategy)
    }

    @Test
    fun `VLM role evidence references only selected persisted span IDs`() {
        val spans = listOf(
            OcrTextSpan("Background Store", Rect(0, 0, 100, 20), 0.95f),
            OcrTextSpan("PUMA", Rect(0, 30, 100, 50), 0.95f)
        )

        val evidence = service.buildEvidence(
            sessionId = "session",
            candidateId = "candidate",
            cropOcr = spans.joinToString("\n") { it.text },
            store = "PUMA",
            offer = null,
            code = null,
            codeState = Coupon.CodeState.UNKNOWN,
            expiry = null,
            timestampSource = "IMPORT_TIME_LOW",
            timestampConfidence = 0.2,
            spans = spans,
            cropWidth = 100,
            cropHeight = 100,
            now = 123L,
            fieldProposals = listOf(
                CandidateFieldProposal(
                    fieldType = "STORE",
                    value = "PUMA",
                    source = CandidateFieldProposalSource.VLM_SPAN_ROLE,
                    supported = true,
                    status = "ACCEPTED"
                )
            ),
            ocrSpanIdPrefix = "session-candidate-crop-alt",
            acceptedSpanIdsByField = mapOf(
                "STORE" to listOf("session-candidate-crop-alt-1")
            ),
            ocrSpanIds = listOf(
                "session-candidate-crop-alt-0",
                "session-candidate-crop-alt-1"
            )
        )

        val store = evidence.single { it.fieldType == "STORE" }
        assertEquals("[\"session-candidate-crop-alt-1\"]", store.ocrSpanIdsJson)
        assertFalse(store.ocrSpanIdsJson.contains("alt-0"))
        assertEquals("VLM_SPAN_ROLE", store.extractionStrategy)
    }

    @Test fun identityReadingsLeaveOnlyTheRawCropAccepted() {
        val spans = listOf("Luna", "Travel kit", "Free shipping").mapIndexed { i, text ->
            OcrTextSpan(text, Rect(8, 50*i, 150, 50*i+30), 0.9f)
        }
        val ids = spans.indices.map { "local-$it" }
        val rows = service.buildEvidence("s", "c", spans.joinToString("\n") { it.text }, null, null,
            null, Coupon.CodeState.UNKNOWN, null, "IMPORT_TIME_LOW", 0.1, spans, 200, 200, 100L,
            ocrSpanIds = ids, reviewReadings = listOf(
                ReviewReading("STORE", "Luna", ids.take(1), FieldReader.GEMMA_VISION),
                ReviewReading("OFFER", "Travel kit Free shipping", ids.drop(1), FieldReader.GEMMA_VISION)
            ))
        assertEquals("RAW_CROP_OCR", rows.single { it.status == "ACCEPTED" }.fieldType)
        val hints = rows.filter { it.reason == "CONFIRM_CROP_READING" }
        assertEquals(listOf("STORE", "OFFER"), hints.map { it.fieldType })
        assertTrue(hints.all { it.status == "REJECTED" && it.extractionStrategy == "GEMMA_OCR_POINTER" })
        assertTrue(ids.drop(1).all { it in hints.last().ocrSpanIdsJson })
    }

    @Test fun isolatedCodeReadingsRemainRejectedOnOneSpan() {
        val spans = listOf(OcrTextSpan("ABC012 O", Rect(10, 20, 150, 60), 0.92f))
        val ids = listOf("token")
        val rows = service.buildEvidence("s", "c", spans.first().text, null, null,
            null, Coupon.CodeState.UNKNOWN, null, "IMPORT_TIME_LOW", 0.1, spans, 200, 200, 100L,
            ocrSpanIds = ids, reviewReadings = listOf(
                ReviewReading("CODE", "ABC012", ids, codeSource = HybridCodeSource.HYBRID_CODE_TOKEN),
                ReviewReading("CODE", "ABCO12", ids, codeSource = HybridCodeSource.HYBRID_CODE_TESSERACT)
            ))
        assertEquals("RAW_CROP_OCR", rows.single { it.status == "ACCEPTED" }.fieldType)
        val tokens = rows.filter { it.reason == "CONFIRM_CROP_READING" }
        assertEquals(listOf("HYBRID_CODE_TOKEN", "HYBRID_CODE_TESSERACT"), tokens.map { it.extractionStrategy })
        assertTrue(tokens.all { it.status == "REJECTED" && it.source == "OCR" && it.ocrSpanIdsJson == """["token"]""" })
    }

    @Test fun actionSeparatedClockIsAnExplicitReviewReadingOnly() {
        for (label in listOf(
            "Expires on 12 Jun, 2027, 11:59 PM",
            "Expiry: 12/06/2027, 11:59 PM",
            "Expiry: 12 June 2027, 11:59 PM"
        )) {
            val spans = listOf("North Store", "Flat 20% off", "Redeem now", label)
                .mapIndexed { i, text -> OcrTextSpan(text, Rect(10, i * 30, 300, i * 30 + 15), 0.9f) }
            val refs = com.example.coupontracker.extraction.candidate.CandidateOcrSpanRefFactory.create("test", "primary", spans)
            val date = java.util.Calendar.getInstance().apply { clear(); set(2027, 5, 12, 23, 59) }.time
            val reading = service.actionExpiryHint(spans, refs, listOf("North Store"), null, date)
            assertEquals(date.time.toString(), reading?.text)
            assertEquals(listOf(refs.last().id), reading?.spanIds)
            assertNull(service.actionExpiryHint(spans, refs, listOf("North Store"), null, Date(0)))
        }
    }
}
