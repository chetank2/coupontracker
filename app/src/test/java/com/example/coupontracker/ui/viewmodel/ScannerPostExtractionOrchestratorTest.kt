package com.example.coupontracker.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.domain.usecase.GuardedFullImageFallbackResult
import com.example.coupontracker.domain.usecase.GuardedFullImageFallbackUseCase
import com.example.coupontracker.domain.usecase.SaveScannedCouponResult
import com.example.coupontracker.domain.usecase.SaveScannedCouponUseCase
import com.example.coupontracker.domain.usecase.SingleScanExtractionOutcome
import com.example.coupontracker.extraction.ExtractionValidator
import com.example.coupontracker.extraction.MultiCouponExtractionService
import com.example.coupontracker.extraction.capture.DetectedCropCouponBuilder
import com.example.coupontracker.extraction.capture.DetectedCropFieldExtractor
import com.example.coupontracker.extraction.capture.FullImageFallbackDecision
import com.example.coupontracker.extraction.capture.FullImageFallbackProbeResult
import com.example.coupontracker.extraction.capture.LlmProgress
import com.example.coupontracker.extraction.capture.OcrFirstExtractionResult
import com.example.coupontracker.ml.ScreenshotClassifier
import com.example.coupontracker.universal.UniversalExtractionResult
import com.example.coupontracker.util.AnalyticsTracker
import com.example.coupontracker.util.ExtractionPerformanceMonitor
import com.example.coupontracker.util.UriPersistenceManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Date

@RunWith(RobolectricTestRunner::class)
class ScannerPostExtractionOrchestratorTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val couponRepository = mockk<CouponRepository>()
    private val saveScannedCouponUseCase = mockk<SaveScannedCouponUseCase>()
    private val guardedFullImageFallbackUseCase = mockk<GuardedFullImageFallbackUseCase>()
    private val sink = RecordingSink()
    private val orchestrator = ScannerPostExtractionOrchestrator(
        context = context,
        couponRepository = couponRepository,
        performanceMonitor = mockk<ExtractionPerformanceMonitor>(relaxed = true),
        analyticsTracker = mockk<AnalyticsTracker>(relaxed = true),
        uriPersistenceManager = UriPersistenceManager(context),
        saveScannedCouponUseCase = saveScannedCouponUseCase,
        guardedFullImageFallbackUseCase = guardedFullImageFallbackUseCase,
        detectedCropFieldExtractor = mockk<DetectedCropFieldExtractor>(),
        detectedCropCouponBuilder = DetectedCropCouponBuilder(),
        finalizeCoupon = { coupon, _, _ -> coupon },
        persistCouponCrop = { null },
        releaseCouponInstance = {},
        sink = sink
    )

    @Test
    fun `single layout coupon in review mode becomes pending preview success`() = runTest {
        val captureTimestamp = Date(1_735_689_600_000L)
        val coupon = coupon(description = "Single layout offer")

        val handedBitmap = orchestrator.handleOutcome(
            outcome = SingleScanExtractionOutcome.LayoutCoupons(
                multiResult = multiCouponResult(
                    coupons = listOf(couponWithConfidence(coupon = coupon)),
                    totalDetected = 1
                ),
                events = emptyList()
            ),
            originalBitmap = mockk<Bitmap>(relaxed = true),
            imageUri = Uri.parse("content://coupon/source"),
            persistImmediately = false,
            captureTimestamp = captureTimestamp,
            routeStartTime = 0L
        )

        assertFalse(handedBitmap)
        assertEquals(captureTimestamp, sink.pendingPreview?.coupon?.createdAt)
        assertEquals(LlmProgress.SUCCESS, sink.pendingPreview?.llmStatus)
        assertEquals(emptyList<CouponProcessingSummary>(), sink.pendingMultiCouponPreview)
        val state = sink.lastUiState
        assertTrue(state is ScannerUiState.Success)
        assertEquals("Single layout offer", (state as ScannerUiState.Success).coupon.description)
    }

    @Test
    fun `multiple layout coupons in review mode become multi preview without single pending preview`() = runTest {
        val coupons = listOf(
            couponWithConfidence(coupon = coupon(description = "First")),
            couponWithConfidence(coupon = coupon(description = "Second"), warnings = listOf("check details"))
        )

        val handedBitmap = orchestrator.handleOutcome(
            outcome = SingleScanExtractionOutcome.LayoutCoupons(
                multiResult = multiCouponResult(coupons = coupons, totalDetected = 2),
                events = emptyList()
            ),
            originalBitmap = mockk<Bitmap>(relaxed = true),
            imageUri = Uri.parse("content://coupon/source"),
            persistImmediately = false,
            captureTimestamp = null,
            routeStartTime = 0L
        )

        assertFalse(handedBitmap)
        assertNull(sink.pendingPreview)
        assertEquals(2, sink.pendingMultiCouponPreview.size)
        assertEquals(LlmProgress.SUCCESS, sink.pendingMultiCouponPreview[0].llmStatus)
        assertEquals(LlmProgress.NEEDS_REVIEW, sink.pendingMultiCouponPreview[1].llmStatus)
        assertTrue(sink.lastUiState is ScannerUiState.MultiCouponPreview)
    }

    @Test
    fun `multiple layout coupons in immediate mode persist and present saved summaries`() = runTest {
        val first = coupon(description = "First")
        val second = coupon(description = "Second")
        coEvery {
            saveScannedCouponUseCase(any(), any(), LlmProgress.SUCCESS.name, null)
        } returnsMany listOf(
            saveResult(11L, first.copy(id = 11L)),
            saveResult(12L, second.copy(id = 12L))
        )
        coEvery { couponRepository.getCouponById(11L) } returns first.copy(id = 11L)
        coEvery { couponRepository.getCouponById(12L) } returns second.copy(id = 12L)

        orchestrator.handleOutcome(
            outcome = SingleScanExtractionOutcome.LayoutCoupons(
                multiResult = multiCouponResult(
                    coupons = listOf(
                        couponWithConfidence(coupon = first),
                        couponWithConfidence(coupon = second)
                    ),
                    totalDetected = 2
                ),
                events = emptyList()
            ),
            originalBitmap = mockk<Bitmap>(relaxed = true),
            imageUri = Uri.parse("content://coupon/source"),
            persistImmediately = true,
            captureTimestamp = null,
            routeStartTime = 0L
        )

        val state = sink.lastUiState
        assertTrue(state is ScannerUiState.AllCouponsSaved)
        assertEquals(2, (state as ScannerUiState.AllCouponsSaved).processedCoupons.size)
        coVerify(exactly = 2) {
            saveScannedCouponUseCase(any(), any(), LlmProgress.SUCCESS.name, null)
        }
    }

    @Test
    fun `failed full image OCR persists review-only fallback instead of OCR fields`() = runTest {
        val imageUri = Uri.parse("content://coupon/source")
        val weakCoupon = Coupon(
            storeName = "IKEA",
            description = "mixed multi voucher OCR",
            redeemCode = "563X9XFYDUR604GD",
            imageUri = imageUri.toString(),
            needsAttention = true,
            rawOcrText = "IKEA\nUber\nExpires in 29 days\n563X9XFYDUR604GD",
            extractionSource = Coupon.ExtractionSource.OCR_FAST
        )
        val reviewCoupon = Coupon(
            id = 21L,
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Multiple coupons could not be isolated",
            redeemCode = null,
            imageUri = imageUri.toString(),
            needsAttention = true
        )
        coEvery {
            guardedFullImageFallbackUseCase(
                imageUri = imageUri,
                rawOcrText = "IKEA\nUber\nExpires in 29 days\n563X9XFYDUR604GD",
                reason = "Scanned text incomplete",
                persistImmediately = true
            )
        } returns GuardedFullImageFallbackResult.Persisted(
            saveResult = saveResult(21L, reviewCoupon),
            coupon = reviewCoupon,
            normalizedDescription = "multiple coupons could not be isolated"
        )

        orchestrator.handleOutcome(
            outcome = SingleScanExtractionOutcome.FullImageOcr(
                extraction = OcrFirstExtractionResult(
                    coupon = weakCoupon,
                    rawOcrText = weakCoupon.rawOcrText.orEmpty(),
                    confidence = 0.2f,
                    success = false,
                    failureReason = "Scanned text incomplete"
                ),
                probeResult = FullImageFallbackProbeResult(
                    rawOcrText = weakCoupon.rawOcrText.orEmpty(),
                    decision = FullImageFallbackDecision(
                        allowDirectOcr = true,
                        reason = "guarded_full_image_ocr"
                    )
                ),
                events = emptyList()
            ),
            originalBitmap = mockk<Bitmap>(relaxed = true),
            imageUri = imageUri,
            persistImmediately = true,
            captureTimestamp = null,
            routeStartTime = 0L
        )

        coVerify(exactly = 0) {
            saveScannedCouponUseCase(
                match { it.storeName == "IKEA" || it.redeemCode == "563X9XFYDUR604GD" },
                any(),
                any(),
                any()
            )
        }
        coVerify(exactly = 1) {
            guardedFullImageFallbackUseCase(
                imageUri = imageUri,
                rawOcrText = weakCoupon.rawOcrText.orEmpty(),
                reason = "Scanned text incomplete",
                persistImmediately = true
            )
        }
        assertTrue(sink.lastUiState is ScannerUiState.Saved)
        assertEquals(Coupon.Defaults.UNKNOWN_STORE, (sink.lastUiState as ScannerUiState.Saved).coupon.storeName)
    }

    @Test
    fun `review-required full image OCR does not direct save even when parser reports success`() = runTest {
        val imageUri = Uri.parse("content://coupon/source")
        val weakCoupon = Coupon(
            storeName = "AIRTEL",
            description = "POSTPAID mixed background OCR",
            redeemCode = "KJK1440601533631",
            imageUri = imageUri.toString(),
            needsAttention = true,
            rawOcrText = "AIRTEL\nPOSTPAID\nKJK1440601533631\nbackground offers",
            extractionSource = Coupon.ExtractionSource.OCR_FAST
        )
        val reviewCoupon = Coupon(
            id = 22L,
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Scanned text incomplete",
            redeemCode = null,
            imageUri = imageUri.toString(),
            needsAttention = true
        )
        coEvery {
            guardedFullImageFallbackUseCase(
                imageUri = imageUri,
                rawOcrText = weakCoupon.rawOcrText.orEmpty(),
                reason = "Scanned text incomplete",
                persistImmediately = true
            )
        } returns GuardedFullImageFallbackResult.Persisted(
            saveResult = saveResult(22L, reviewCoupon),
            coupon = reviewCoupon,
            normalizedDescription = "scanned text incomplete"
        )

        orchestrator.handleOutcome(
            outcome = SingleScanExtractionOutcome.FullImageOcr(
                extraction = OcrFirstExtractionResult(
                    coupon = weakCoupon,
                    rawOcrText = weakCoupon.rawOcrText.orEmpty(),
                    confidence = 0.62f,
                    success = true,
                    failureReason = null
                ),
                probeResult = FullImageFallbackProbeResult(
                    rawOcrText = weakCoupon.rawOcrText.orEmpty(),
                    decision = FullImageFallbackDecision(
                        allowDirectOcr = true,
                        reason = "guarded_full_image_ocr"
                    )
                ),
                events = emptyList()
            ),
            originalBitmap = mockk<Bitmap>(relaxed = true),
            imageUri = imageUri,
            persistImmediately = true,
            captureTimestamp = null,
            routeStartTime = 0L
        )

        coVerify(exactly = 0) {
            saveScannedCouponUseCase(
                match { it.storeName == "AIRTEL" || it.redeemCode == "KJK1440601533631" },
                any(),
                any(),
                any()
            )
        }
        coVerify(exactly = 1) {
            guardedFullImageFallbackUseCase(
                imageUri = imageUri,
                rawOcrText = weakCoupon.rawOcrText.orEmpty(),
                reason = "Scanned text incomplete",
                persistImmediately = true
            )
        }
    }

    @Test
    fun `successful provisional full image OCR without ownership proof is review only`() = runTest {
        val imageUri = Uri.parse("content://coupon/source")
        val backgroundCoupon = Coupon(
            storeName = "MAKEMYTRIP",
            description = "BE 10X MAKEMYTRIP FLIGHTS Free AI Webinar Flat 15% off",
            redeemCode = null,
            imageUri = imageUri.toString(),
            needsAttention = false,
            rawOcrText = "BE 10X\nFree AI Webinar\nNO CODE NEEDED\nMAKEMYTRIP FLIGHTS\nFlat 15% off",
            extractionSource = Coupon.ExtractionSource.OCR_FAST
        )
        val reviewCoupon = Coupon(
            id = 25L,
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Multiple coupons could not be isolated",
            redeemCode = null,
            imageUri = imageUri.toString(),
            needsAttention = true
        )
        coEvery {
            guardedFullImageFallbackUseCase(
                imageUri = imageUri,
                rawOcrText = backgroundCoupon.rawOcrText.orEmpty(),
                reason = "likely_single_coupon_ownership_not_proven",
                persistImmediately = true
            )
        } returns GuardedFullImageFallbackResult.Persisted(
            saveResult = saveResult(25L, reviewCoupon),
            coupon = reviewCoupon,
            normalizedDescription = "multiple coupons could not be isolated"
        )

        orchestrator.handleOutcome(
            outcome = SingleScanExtractionOutcome.FullImageOcr(
                extraction = OcrFirstExtractionResult(
                    coupon = backgroundCoupon,
                    rawOcrText = backgroundCoupon.rawOcrText.orEmpty(),
                    confidence = 0.82f,
                    success = true,
                    failureReason = null
                ),
                probeResult = FullImageFallbackProbeResult(
                    rawOcrText = backgroundCoupon.rawOcrText.orEmpty(),
                    decision = FullImageFallbackDecision(
                        allowDirectOcr = true,
                        reason = "likely_single_coupon"
                    )
                ),
                events = emptyList()
            ),
            originalBitmap = mockk<Bitmap>(relaxed = true),
            imageUri = imageUri,
            persistImmediately = true,
            captureTimestamp = null,
            routeStartTime = 0L
        )

        coVerify(exactly = 0) {
            saveScannedCouponUseCase(
                match { it.storeName == "MAKEMYTRIP" },
                any(),
                any(),
                any()
            )
        }
        coVerify(exactly = 1) {
            guardedFullImageFallbackUseCase(
                imageUri = imageUri,
                rawOcrText = backgroundCoupon.rawOcrText.orEmpty(),
                reason = "likely_single_coupon_ownership_not_proven",
                persistImmediately = true
            )
        }
    }

    private fun coupon(description: String): Coupon = Coupon(
        storeName = "Store",
        description = description,
        redeemCode = null,
        imageUri = "content://coupon/image"
    )

    private fun couponWithConfidence(
        coupon: Coupon,
        warnings: List<String> = emptyList()
    ): MultiCouponExtractionService.CouponWithConfidence {
        return MultiCouponExtractionService.CouponWithConfidence(
            coupon = coupon,
            confidence = 0.8f,
            extractionQuality = ExtractionValidator.ExtractionQuality.GOOD,
            warnings = warnings
        )
    }

    private fun multiCouponResult(
        coupons: List<MultiCouponExtractionService.CouponWithConfidence>,
        totalDetected: Int
    ): MultiCouponExtractionService.MultiCouponResult {
        return MultiCouponExtractionService.MultiCouponResult(
            coupons = coupons,
            screenshotType = ScreenshotClassifier.ScreenshotType.SINGLE_SCREENSHOT,
            totalDetected = totalDetected,
            totalExtracted = coupons.size,
            totalFiltered = 0
        )
    }

    private fun saveResult(id: Long, coupon: Coupon): SaveScannedCouponResult {
        return SaveScannedCouponResult(
            savedCouponId = id,
            couponForUi = coupon,
            kind = SaveScannedCouponResult.Kind.SAVED,
            analyticsResult = "created",
            persisted = true
        )
    }

    private class RecordingSink : ScannerPostExtractionOrchestrator.Sink {
        override var pendingPreview: PendingPreview? = null
        override var pendingMultiCouponPreview: List<CouponProcessingSummary> = emptyList()
        override var lastExtractionResult: Pair<UniversalExtractionResult, String>? = null
        var lastUiState: ScannerUiState = ScannerUiState.Initial

        override fun setUiState(state: ScannerUiState) {
            lastUiState = state
        }
    }
}
