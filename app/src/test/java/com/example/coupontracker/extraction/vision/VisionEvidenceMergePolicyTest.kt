package com.example.coupontracker.extraction.vision

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.CouponFieldKey
import com.example.coupontracker.data.model.FieldTrust
import com.example.coupontracker.data.model.FieldTrustSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

class VisionEvidenceMergePolicyTest {
    private val policy = VisionEvidenceMergePolicy()

    @Test
    fun `hallucinated code is rejected without exact OCR and evidence support`() {
        val base = coupon(
            storeName = "AJIO",
            description = "Flat 50% off on fashion",
            redeemCode = null,
            rawOcrText = """
                AJIO
                Flat 50% off on fashion
                Details
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "AJIO",
                description = "Flat 50% off on fashion",
                redeemCode = "SAVE50",
                codeState = Coupon.CodeState.PRESENT,
                evidence = """
                    store: AJIO
                    offer: Flat 50% off on fashion
                """.trimIndent()
            )
        )

        val merged = policy.merge(base, vision, base.rawOcrText)

        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertTrue(merged.needsAttention)
    }

    @Test
    fun `blank crop OCR cannot prove current or vision code`() {
        val base = coupon(
            storeName = "MakeMyTrip",
            description = "Flat 15% off",
            redeemCode = "BACKGROUND123",
            rawOcrText = ""
        )
        val vision = extraction(
            card = card(
                storeName = "MakeMyTrip",
                description = "Flat 15% off",
                redeemCode = "BACKGROUND123",
                codeState = Coupon.CodeState.PRESENT,
                evidence = """
                    store: MakeMyTrip
                    offer: Flat 15% off
                    code: BACKGROUND123
                """.trimIndent()
            )
        )

        val merged = policy.merge(base, vision, rawOcrText = "")

        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertTrue(merged.needsAttention)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
    }

    @Test
    fun `BigBasket previous 06 days and active 39 days resolves to crop evidence expiry`() {
        val captureDate = localDate(2025, 5, 2)
        val base = coupon(
            storeName = "Bigbasket",
            description = "you won flat 150 off on orders above 400 on Bigbasket",
            redeemCode = "BBNOWCRED3-GZGEZF7BAHEXFY",
            expiryDate = localDate(2025, 5, 8),
            extractionTimestamp = captureDate,
            rawOcrText = """
                vouchers
                Beardo
                O EXPIRES IN 06 DAYS
                you won flat 150 off on orders above 400 on Bigbasket
                code: BBNOWCRED3-GZGEZF7BAHEXFY
                O EXPIRES IN 39 DAYS
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "Bigbasket",
                description = "you won flat 150 off on orders above 400 on Bigbasket",
                redeemCode = "BBNOWCRED3-GZGEZF7BAHEXFY",
                expiryText = "EXPIRES IN 39 DAYS",
                evidence = """
                    store: Bigbasket
                    offer: you won flat 150 off on orders above 400 on Bigbasket
                    code: BBNOWCRED3-GZGEZF7BAHEXFY
                    previous: O EXPIRES IN 06 DAYS
                    expiry: O EXPIRES IN 39 DAYS
                """.trimIndent()
            )
        )

        val merged = policy.merge(base, vision, base.rawOcrText)

        assertEquals(LocalDate.of(2025, 6, 10), merged.expiryDate!!.toLocalDate())
        assertEquals(Coupon.ExpiryState.PRESENT, merged.expiryState)
    }

    @Test
    fun `IDFC no-code persists state`() {
        val base = coupon(
            storeName = "IDFC FIRST Bank",
            description = "No cost EMI on credit card",
            redeemCode = null,
            rawOcrText = """
                IDFC FIRST Bank
                No cost EMI on credit card
                No coupon code required
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "IDFC FIRST Bank",
                description = "No cost EMI on credit card",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: IDFC FIRST Bank
                    offer: No cost EMI on credit card
                    codeState: NO_CODE_NEEDED
                    expiryState: NOT_VISIBLE
                """.trimIndent()
            )
        )

        val merged = policy.merge(base, vision, base.rawOcrText)

        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, merged.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, merged.expiryState)
        assertEquals(false, merged.needsAttention)
    }

    @Test
    fun `layout crop reconstructs split no-code state evidence without loosening exact code`() {
        val base = coupon(
            storeName = "LENSKART",
            description = "Free Home Eye",
            redeemCode = null,
            rawOcrText = """
                DDE
                NEEDED
                LENSKART
                NO
                CODE
                NEEDED
                Free Home Eye
                Book Now
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "LENSKART",
                description = "Free Home Eye",
                redeemCode = "FLYMAR",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = "Gemma saw no-code state",
                fieldVisibility = mapOf("code" to true, "expiry" to false)
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = cropInput(),
            captureTimestamp = Date()
        )

        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, merged.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, merged.expiryState)
    }

    @Test
    fun `unproven OCR fallback cannot verify no-code state from reconstructed phrase`() {
        val base = coupon(
            storeName = "LENSKART",
            description = "Free Home Eye",
            redeemCode = null,
            rawOcrText = """
                LENSKART
                NO
                CODE
                NEEDED
                Free Home Eye
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "LENSKART",
                description = "Free Home Eye",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = "Gemma saw no-code state",
                fieldVisibility = mapOf("code" to true, "expiry" to false)
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = ocrFallbackWithoutBoundaryProofInput(),
            captureTimestamp = Date()
        )

        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertTrue(merged.needsAttention)
    }

    @Test
    fun `noise evidence is not saved as coupon data`() {
        val base = coupon(
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Offer details unavailable",
            redeemCode = null,
            rawOcrText = """
                PreviousStore
                code: OLD999
                Details Redeem Now
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "PreviousStore",
                description = "Details Redeem Now",
                redeemCode = "OLD999",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    noise: PreviousStore
                    noise: code: OLD999
                    noise: Details Redeem Now
                """.trimIndent()
            )
        )

        val merged = policy.merge(base, vision, base.rawOcrText)

        assertEquals("Offer details unavailable", merged.description)
        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertTrue(merged.needsAttention)
    }

    @Test
    fun `crop evidence rejects unsupported vision store code and expiry`() {
        val base = coupon(
            storeName = "CRED",
            description = "Flat 20% off on bill payments",
            redeemCode = null,
            rawOcrText = """
                CRED
                Flat 20% off on bill payments
                Tap to claim
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "Amazon",
                description = "Flat 20% off on bill payments",
                redeemCode = "SAVE20",
                expiryText = "EXPIRES IN 7 DAYS",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.PRESENT,
                evidence = """
                    store: Amazon
                    offer: Flat 20% off on bill payments
                    code: SAVE20
                    expiry: EXPIRES IN 7 DAYS
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = cropInput(),
            captureTimestamp = localDate(2026, 6, 28)
        )

        assertEquals("CRED", merged.storeName)
        assertNull(merged.redeemCode)
        assertNull(merged.expiryDate)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
    }

    @Test
    fun `Gemma wrong exact text preserves OCR code and routes bundle to review`() {
        val base = coupon(
            storeName = "Fresh Mart",
            description = "Flat 50 off groceries",
            redeemCode = "REAL50",
            rawOcrText = """
                Fresh Mart
                Flat 50 off groceries
                Code REAL50
                No expiry shown
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "Fresh Mart",
                description = "Flat 50 off groceries",
                redeemCode = "WRONG50",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: Fresh Mart
                    offer: Flat 50 off groceries
                    code: WRONG50
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = cropInput(),
            captureTimestamp = localDate(2026, 6, 28)
        )

        assertEquals("REAL50", merged.redeemCode)
        assertEquals(Coupon.CodeState.PRESENT, merged.codeState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        val runPath = JSONObject(merged.extractionRunPath.orEmpty())
        assertEquals("OCR_RULE", runPath.getString("redeemCode"))
        val evidence = JSONObject(merged.debugVisionEvidence.orEmpty())
        assertTrue(
            evidence.getJSONArray("contradictionReasons")
                .toString()
                .contains("VLM_EXACT_CODE_NOT_SUPPORTED_BY_CROP_OCR")
        )
    }

    @Test
    fun `crop OCR exact code contradicting VLM no-code state requires review`() {
        val rawOcr = """
            Fresh Mart
            Flat 50 off groceries
            Code REAL50
            Terms apply
        """.trimIndent()
        val base = coupon(
            storeName = "Fresh Mart",
            description = "Flat 50 off groceries",
            redeemCode = "REAL50",
            rawOcrText = rawOcr
        )
        val vision = extraction(
            card = card(
                storeName = "Fresh Mart",
                description = "Flat 50 off groceries",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = "codeState: NO_CODE_NEEDED"
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = rawOcr,
            visionInput = cropInput(),
            captureTimestamp = localDate(2026, 8, 6)
        )

        assertEquals("REAL50", merged.redeemCode)
        assertEquals(Coupon.CodeState.PRESENT, merged.codeState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertTrue(
            JSONObject(merged.debugVisionEvidence.orEmpty())
                .getJSONArray("contradictionReasons")
                .toString()
                .contains("OCR_CODE_CONTRADICTS_VLM_NO_CODE_STATE")
        )
    }

    @Test
    fun `crop OCR expiry signal contradicting VLM not-visible state requires review`() {
        val rawOcr = """
            Fresh Mart
            Flat 50 off groceries
            Code REAL50
            Expires on 20 August 2026
        """.trimIndent()
        val base = coupon(
            storeName = "Fresh Mart",
            description = "Flat 50 off groceries",
            redeemCode = "REAL50",
            rawOcrText = rawOcr
        )
        val vision = extraction(
            card = card(
                storeName = "Fresh Mart",
                description = "Flat 50 off groceries",
                redeemCode = "REAL50",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = "expiryState: NOT_VISIBLE"
            )
        )

        val indiaZone = ZoneId.of("Asia/Kolkata")
        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = rawOcr,
            visionInput = cropInput(),
            captureTimestamp = Date.from(LocalDate.of(2026, 8, 6).atStartOfDay(indiaZone).toInstant())
        )

        assertEquals(LocalDate.of(2026, 8, 20), merged.expiryDate?.toInstant()?.atZone(indiaZone)?.toLocalDate())
        assertEquals(Coupon.ExpiryState.PRESENT, merged.expiryState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertTrue(
            JSONObject(merged.debugVisionEvidence.orEmpty())
                .getJSONArray("contradictionReasons")
                .toString()
                .contains("OCR_EXPIRY_CONTRADICTS_VLM_NOT_VISIBLE_STATE")
        )
    }

    @Test
    fun `no-code modal state is not trusted without visible no-code evidence`() {
        val base = coupon(
            storeName = "IDFC FIRST Bank",
            description = "No cost EMI on credit card",
            redeemCode = null,
            rawOcrText = """
                IDFC FIRST Bank
                No cost EMI on credit card
                Terms apply
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "IDFC FIRST Bank",
                description = "No cost EMI on credit card",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: IDFC FIRST Bank
                    offer: No cost EMI on credit card
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = cropInput(),
            captureTimestamp = localDate(2026, 6, 28)
        )

        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
    }

    @Test
    fun `Gemma no-code claim requires OCR crop no-code evidence`() {
        val base = coupon(
            storeName = "IDFC FIRST Bank",
            description = "No cost EMI on credit card",
            redeemCode = null,
            rawOcrText = """
                IDFC FIRST Bank
                No cost EMI on credit card
                Terms apply
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "IDFC FIRST Bank",
                description = "No cost EMI on credit card",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: IDFC FIRST Bank
                    offer: No cost EMI on credit card
                    codeState: NO_CODE_NEEDED
                    visible text: No code needed
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = cropInput(),
            captureTimestamp = localDate(2026, 6, 28)
        )

        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertNotEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
    }

    @Test
    fun `full image vision labels without crop evidence stay review only`() {
        val base = coupon(
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Offer details unavailable",
            redeemCode = null,
            rawOcrText = null
        )
        val vision = extraction(
            card = card(
                storeName = "AJIO",
                description = "Flat 50% off on fashion",
                redeemCode = "SAVE50",
                expiryText = "EXPIRES IN 7 DAYS",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.PRESENT,
                layoutState = Coupon.LayoutState.MULTI_CARD,
                evidence = """
                    store: AJIO
                    offer: Flat 50% off on fashion
                    code: SAVE50
                    expiry: EXPIRES IN 7 DAYS
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = null,
            visionInput = fullImageInput(),
            captureTimestamp = localDate(2026, 6, 28)
        )

        assertEquals(Coupon.Defaults.UNKNOWN_STORE, merged.storeName)
        assertEquals("Offer details unavailable", merged.description)
        assertNull(merged.redeemCode)
        assertNull(merged.expiryDate)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertEquals(Coupon.ExpiryState.UNKNOWN, merged.expiryState)
        assertEquals(Coupon.LayoutState.MULTI_CARD, merged.layoutState)
        assertTrue(merged.needsAttention)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertNotEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"source\":\"full_image\""))
        assertFalse(merged.debugVisionEvidence.orEmpty().contains("\"pixelCrop\""))
    }

    @Test
    fun `ambiguous ocr targeted fallback crop cannot become vision verified`() {
        val base = coupon(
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
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "Fresh Mart",
                description = "Flat 50 off groceries",
                redeemCode = "ACTIVE50",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: Fresh Mart
                    offer: Flat 50 off groceries
                    code: ACTIVE50
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = ambiguousOcrFallbackInput(),
            captureTimestamp = localDate(2026, 6, 28)
        )

        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertNotEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"ambiguousOcrFallback\":true"))
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"rawVisionJson\""))
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("multiple_code_like_tokens"))
    }

    @Test
    fun `ambiguous ocr targeted fallback preserves saved fields while flagging review`() {
        val base = coupon(
            storeName = "MAKEMYTRIP",
            description = "MAKEMYTRIP FLIGHTS Flat 15% off",
            redeemCode = null,
            rawOcrText = """
                My vouchers
                BE 10X
                Free AI Webinar
                NO CODE NEEDED
                Claim Now
                MAKEMYTRIP FLIGHTS
                Flat 15% off*
                FLYMART
                Book Now!
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "BE 10X",
                description = "Free AI Webinar",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: BE 10X
                    offer: Free AI Webinar
                    codeState: NO_CODE_NEEDED
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = ambiguousOcrFallbackInput(),
            captureTimestamp = localDate(2026, 6, 30)
        )

        assertEquals("MAKEMYTRIP", merged.storeName)
        assertEquals("MAKEMYTRIP FLIGHTS Flat 15% off", merged.description)
        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertNotEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"ambiguousOcrFallback\":true"))
    }

    @Test
    fun `ambiguous mixed-card fallback cannot create a cross-card Zepto bundle`() {
        val base = coupon(
            storeName = Coupon.Defaults.UNKNOWN_STORE,
            description = "Multiple coupons found - choose a coupon to review",
            redeemCode = null,
            rawOcrText = """
                code: CREDBASS
                Zepto
                Zepto Cafe
                code: CAFE50
                you won flat 50 off on your next Zepto Cafe order
                EXPIRES IN 13 DAYS
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "Zepto",
                description = "you won flat 50 off on your next",
                redeemCode = "CREDBASS",
                expiryText = "EXPIRES IN 13 DAYS",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.PRESENT,
                evidence = "code: CREDBASS\nEXPIRES IN 13 DAYS"
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = vision.activeCard?.evidence,
            visionInput = ambiguousOcrFallbackInput(),
            captureTimestamp = localDate(2025, 9, 24)
        )

        assertEquals(base.storeName, merged.storeName)
        assertEquals(base.description, merged.description)
        assertNull(merged.redeemCode)
        assertNull(merged.expiryDate)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertEquals(Coupon.ExpiryState.UNKNOWN, merged.expiryState)
        assertEquals(Coupon.LayoutState.MULTI_CARD, merged.layoutState)
        assertEquals(base.extractionSource, merged.extractionSource)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"fieldMutationAllowed\":false"))
    }

    @Test
    fun `ocr targeted fallback crop without boundary proof stays review only even when not ambiguous`() {
        val base = coupon(
            storeName = "Fresh Mart",
            description = "Flat 50 off groceries",
            redeemCode = "ACTIVE50",
            rawOcrText = """
                Fresh Mart
                Flat 50 off groceries
                Code ACTIVE50
                No expiry shown
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "Fresh Mart",
                description = "Flat 50 off groceries",
                redeemCode = "ACTIVE50",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: Fresh Mart
                    offer: Flat 50 off groceries
                    code: ACTIVE50
                    expiryState: NOT_VISIBLE
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = ocrFallbackWithoutBoundaryProofInput(),
            captureTimestamp = localDate(2026, 6, 28)
        )

        assertEquals("ACTIVE50", merged.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, merged.codeState)
        assertEquals(Coupon.ExpiryState.UNKNOWN, merged.expiryState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertNotEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"ambiguousOcrFallback\":false"))
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"singleCardBoundaryProven\":false"))
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"rawVisionJson\""))
    }

    @Test
    fun `preserved expiry does not upgrade existing expiry guess trust`() {
        val expiryDate = localDate(2026, 8, 15)
        val initial = coupon(
            storeName = "Fresh Mart",
            description = "Flat 50 off groceries",
            redeemCode = "ACTIVE50",
            expiryDate = expiryDate,
            rawOcrText = """
                Fresh Mart
                Flat 50 off groceries
                Code ACTIVE50
            """.trimIndent()
        )
        val base = initial.copy(
            fieldTrustJson = FieldTrustSnapshot.initializeOcrGuess(initial)
        )
        val vision = extraction(
            card = card(
                storeName = "Fresh Mart",
                description = "Flat 50 off groceries",
                redeemCode = "ACTIVE50",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.UNKNOWN,
                evidence = """
                    store: Fresh Mart
                    offer: Flat 50 off groceries
                    code: ACTIVE50
                    expiryState: UNKNOWN
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = cropInput(),
            captureTimestamp = localDate(2026, 6, 28)
        )

        assertEquals(expiryDate, merged.expiryDate)
        assertEquals(Coupon.CleanupStatus.CLEANED, merged.cleanupStatus)
        assertFalse(merged.needsAttention)
        assertEquals(
            FieldTrust.OCR_GUESS,
            FieldTrustSnapshot.trustFor(merged.fieldTrustJson, CouponFieldKey.EXPIRY_DATE)
        )
    }

    @Test
    fun `ocr targeted fallback with proven modal boundary can verify foreground code`() {
        val base = coupon(
            storeName = "MAKEMYTRIP FLIGHTS",
            description = "Flat 15% off",
            redeemCode = "FLYMART",
            rawOcrText = """
                MAKEMYTRIP FLIGHTS
                Flat 15% off*
                FLYMART
                Book Now!
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "MAKEMYTRIP FLIGHTS",
                description = "Flat 15% off",
                redeemCode = "FLYMART",
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: MAKEMYTRIP FLIGHTS
                    offer: Flat 15% off
                    code: FLYMART
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = ocrFallbackWithBoundaryProofInput(),
            captureTimestamp = localDate(2026, 6, 30)
        )

        assertEquals("FLYMART", merged.redeemCode)
        assertEquals(Coupon.CodeState.PRESENT, merged.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, merged.expiryState)
        assertEquals(Coupon.CleanupStatus.CLEANED, merged.cleanupStatus)
        assertFalse(merged.needsAttention)
        assertEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"singleCardBoundaryProven\":true"))
        val runPath = JSONObject(merged.extractionRunPath.orEmpty())
        assertEquals("vision_ocr_crop_field_label", runPath.getString("stage"))
        assertEquals("VISION", runPath.getString("storeName"))
        assertEquals("VISION", runPath.getString("description"))
        assertEquals("OCR_RULE", runPath.getString("redeemCode"))
        assertEquals("VISION", runPath.getString("expiryDate"))
        assertEquals(
            FieldTrust.VISION_VALUE_VERIFIED,
            FieldTrustSnapshot.trustFor(merged.fieldTrustJson, CouponFieldKey.STORE_NAME)
        )
        assertEquals(
            FieldTrust.OCR_VERIFIED,
            FieldTrustSnapshot.trustFor(merged.fieldTrustJson, CouponFieldKey.REDEEM_CODE)
        )
        assertEquals(
            FieldTrust.VISION_STATE_VERIFIED,
            FieldTrustSnapshot.trustFor(merged.fieldTrustJson, CouponFieldKey.EXPIRY_DATE)
        )
    }

    @Test
    fun `ocr targeted fallback with proven no-code modal boundary verifies foreground state`() {
        val base = coupon(
            storeName = "MAKEMYTRIP",
            description = "MAKEMYTRIP FLIGHTS Flat 15% off",
            redeemCode = null,
            rawOcrText = """
                BE 10X
                Free AI Webinar
                NO CODE NEEDED
                Claim Now
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "BE 10X",
                description = "Free AI Webinar",
                codeState = Coupon.CodeState.NO_CODE_NEEDED,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: BE 10X
                    offer: Free AI Webinar
                    codeState: NO_CODE_NEEDED
                    expiryState: NOT_VISIBLE
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = ocrFallbackWithBoundaryProofInput(),
            captureTimestamp = localDate(2026, 6, 30)
        )

        assertEquals("BE 10X", merged.storeName)
        assertEquals("Free AI Webinar", merged.description)
        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, merged.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, merged.expiryState)
        assertEquals(Coupon.CleanupStatus.CLEANED, merged.cleanupStatus)
        assertFalse(merged.needsAttention)
        assertEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
        assertFalse(merged.description.contains("MAKEMYTRIP", ignoreCase = true))
    }

    @Test
    fun `proven ocr targeted no-code fallback verifies Lenskart when vision code state is unknown`() {
        val base = coupon(
            storeName = "Unknown Store",
            description = "Offer details unavailable",
            redeemCode = null,
            rawOcrText = """
                LENSKART
                Free Home Eye
                NO CODE NEEDED
                Book Now
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "LENSKART",
                description = "Free Home Eye",
                codeState = Coupon.CodeState.UNKNOWN,
                expiryState = Coupon.ExpiryState.NOT_VISIBLE,
                evidence = """
                    store: LENSKART
                    offer: Free Home Eye
                    codeState: UNKNOWN
                    expiryState: NOT_VISIBLE
                """.trimIndent()
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = ocrFallbackWithNoCodeBoundaryProofInput(),
            captureTimestamp = localDate(2026, 7, 1)
        )

        assertEquals("LENSKART", merged.storeName)
        assertEquals("Free Home Eye", merged.description)
        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, merged.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, merged.expiryState)
        assertEquals(Coupon.CleanupStatus.CLEANED, merged.cleanupStatus)
        assertFalse(merged.needsAttention)
        assertEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"singleCardBoundaryProven\":true"))
    }

    @Test
    fun `low confidence compact no-code state verifies when owned layout crop OCR proves it`() {
        val base = coupon(
            storeName = "UNI GOLDX CARD",
            description = "Zero Forex Card",
            redeemCode = null,
            rawOcrText = """
                me
                Fve
                Test
                DD
                K
                UNI
                GOLDX
                CARD
                7ero
                Forex
                Zero
                Forex
                Card
                NO
                CODE
                NEEDED
                CLAIM
                NOW
            """.trimIndent()
        )
        val parsed = VisionFieldJsonParser().parse(
            """
            {"ls":"MODAL_FOREGROUND","cs":"NO_CODE_NEEDED","cv":true,"sv":true,"dv":true,"es":true,"ev":true,"conf":"LOW_CONFIDENCE"}
            """.trimIndent()
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = parsed,
            rawOcr = base.rawOcrText,
            visionInput = cropInput(),
            captureTimestamp = localDate(2026, 7, 2)
        )
        val decision = VisionMergeDecision.build(
            current = base,
            vision = parsed,
            rawOcr = base.rawOcrText,
            visionInput = cropInput(),
            captureTimestamp = localDate(2026, 7, 2)
        )

        assertEquals("UNI GOLDX CARD", merged.storeName)
        assertEquals("Zero Forex Card", merged.description)
        assertNull(merged.redeemCode)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, merged.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, merged.expiryState)
        assertFalse(
            "decision=$decision mergedEvidence=${merged.debugVisionEvidence} runPath=${merged.extractionRunPath}",
            decision.reviewRequired
        )
        assertEquals(Coupon.CleanupStatus.CLEANED, merged.cleanupStatus)
        assertFalse(merged.needsAttention)
        assertEquals(Coupon.ExtractionSource.VISION_VERIFIED, merged.extractionSource)
    }

    @Test
    fun `visibility false prevents OCR crop values from becoming verified`() {
        val base = coupon(
            storeName = "UNI GOLDX CARD",
            description = "Zero Forex Card",
            redeemCode = "MAKEMYTRIP",
            rawOcrText = """
                UNI GOLDX CARD
                Zero Forex Card
                NO CODE NEEDED
                MAKEMYTRIP
                FLYMART
                EXPIRES IN 4 DAYS
            """.trimIndent()
        )
        val vision = extraction(
            card = card(
                storeName = "UNI GOLDX CARD",
                description = "Zero Forex Card",
                redeemCode = null,
                codeState = Coupon.CodeState.PRESENT,
                expiryState = Coupon.ExpiryState.PRESENT,
                evidence = """
                    store: UNI GOLDX CARD
                    offer: Zero Forex Card
                """.trimIndent(),
                fieldVisibility = mapOf(
                    "store" to true,
                    "description" to true,
                    "code" to false,
                    "expiry" to false
                )
            )
        )

        val merged = policy.mergeFieldLabels(
            current = base,
            vision = vision,
            rawOcr = base.rawOcrText,
            visionInput = cropInput(),
            captureTimestamp = localDate(2026, 7, 2)
        )

        assertNull(merged.redeemCode)
        assertNull(merged.expiryDate)
        assertEquals(Coupon.CodeState.NOT_VISIBLE, merged.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, merged.expiryState)
        assertEquals(Coupon.CleanupStatus.FAILED, merged.cleanupStatus)
        assertTrue(merged.needsAttention)
        assertNotEquals(
            FieldTrust.OCR_VERIFIED,
            FieldTrustSnapshot.trustFor(merged.fieldTrustJson, CouponFieldKey.REDEEM_CODE)
        )
        assertTrue(merged.debugVisionEvidence.orEmpty().contains("\"code\":false"))
    }

    private fun coupon(
        storeName: String,
        description: String,
        redeemCode: String?,
        expiryDate: Date? = null,
        extractionTimestamp: Date? = null,
        rawOcrText: String? = null
    ): Coupon {
        return Coupon(
            storeName = storeName,
            description = description,
            expiryDate = expiryDate,
            redeemCode = redeemCode,
            imageUri = null,
            rawOcrText = rawOcrText,
            extractionTimestamp = extractionTimestamp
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
        storeName: String,
        description: String,
        redeemCode: String? = null,
        expiryText: String? = null,
        codeState: String = Coupon.CodeState.PRESENT,
        expiryState: String = Coupon.ExpiryState.PRESENT,
        layoutState: String = Coupon.LayoutState.MODAL_FOREGROUND,
        evidence: String,
        fieldVisibility: Map<String, Boolean> = emptyMap()
    ): VisionCouponCard {
        return VisionCouponCard(
            storeName = storeName,
            description = description,
            redeemCode = redeemCode,
            expiryText = expiryText,
            codeState = codeState,
            expiryState = expiryState,
            layoutState = layoutState,
            confidence = 0.95f,
            evidence = evidence,
            bounds = null,
            active = true,
            fieldVisibility = fieldVisibility
        )
    }

    private fun cropInput(): VisionFieldMergeInput {
        return VisionFieldMergeInput(
            usedTargetedCrop = true,
            source = "layout",
            normalizedBoundsJson = null,
            pixelCrop = Rect(0, 0, 200, 120),
            layoutState = Coupon.LayoutState.MODAL_FOREGROUND,
            debugEvidence = null
        )
    }

    private fun fullImageInput(): VisionFieldMergeInput {
        return VisionFieldMergeInput(
            usedTargetedCrop = false,
            source = "full_image",
            normalizedBoundsJson = null,
            pixelCrop = null,
            layoutState = Coupon.LayoutState.MULTI_CARD,
            debugEvidence = null
        )
    }

    private fun ambiguousOcrFallbackInput(): VisionFieldMergeInput {
        return VisionFieldMergeInput(
            usedTargetedCrop = true,
            source = "ocr_targeted_fallback",
            normalizedBoundsJson = null,
            pixelCrop = Rect(20, 120, 480, 900),
            layoutState = Coupon.LayoutState.MULTI_CARD,
            debugEvidence = """
                {
                  "layoutAttempt": {
                    "stage": "layout_parse_failed",
                    "errorType": "TimeoutCancellationException"
                  },
                  "ocrTargetedFallback": {
                    "ambiguous": true,
                    "reasons": ["multiple_code_like_tokens"],
                    "distinctCodeLikeTokens": 2,
                    "couponMarkerRows": 3,
                    "anchorRows": 3
                  }
                }
            """.trimIndent()
        )
    }

    private fun ocrFallbackWithoutBoundaryProofInput(): VisionFieldMergeInput {
        return VisionFieldMergeInput(
            usedTargetedCrop = true,
            source = "ocr_targeted_fallback",
            normalizedBoundsJson = null,
            pixelCrop = Rect(20, 120, 480, 420),
            layoutState = null,
            debugEvidence = """
                {
                  "layoutAttempt": {
                    "stage": "layout_parse_failed",
                    "errorType": "TimeoutCancellationException"
                  },
                  "ocrTargetedFallback": {
                    "ambiguous": false,
                    "singleCardBoundaryProven": false,
                    "reasons": [],
                    "distinctCodeLikeTokens": 1,
                    "couponMarkerRows": 1,
                    "anchorRows": 1
                  }
                }
            """.trimIndent()
        )
    }

    private fun ocrFallbackWithBoundaryProofInput(): VisionFieldMergeInput {
        return VisionFieldMergeInput(
            usedTargetedCrop = true,
            source = "ocr_targeted_fallback",
            normalizedBoundsJson = null,
            pixelCrop = Rect(250, 800, 830, 1520),
            layoutState = Coupon.LayoutState.MODAL_FOREGROUND,
            debugEvidence = """
                {
                  "layoutAttempt": {
                    "stage": "layout_timeout",
                    "errorType": "TimeoutException"
                  },
                  "ocrTargetedFallback": {
                    "ambiguous": false,
                    "singleCardBoundaryProven": true,
                    "boundaryProofSource": "ocr_modal_cluster",
                    "reasons": [],
                    "distinctCodeLikeTokens": 0,
                    "couponMarkerRows": 1,
                    "anchorRows": 1
                  }
                }
            """.trimIndent()
        )
    }

    private fun ocrFallbackWithNoCodeBoundaryProofInput(): VisionFieldMergeInput {
        return VisionFieldMergeInput(
            usedTargetedCrop = true,
            source = "ocr_targeted_fallback",
            normalizedBoundsJson = null,
            pixelCrop = Rect(229, 784, 856, 1385),
            layoutState = Coupon.LayoutState.MODAL_FOREGROUND,
            debugEvidence = """
                {
                  "layoutAttempt": {
                    "stage": "layout_parse_failed",
                    "errorType": "IllegalArgumentException"
                  },
                  "ocrTargetedFallback": {
                    "ambiguous": false,
                    "singleCardBoundaryProven": true,
                    "boundaryProofSource": "ocr_no_code_ownership_group",
                    "boundaryProofReason": "store_offer_no_code_action_cluster",
                    "reasons": [],
                    "distinctCodeLikeTokens": 0,
                    "couponMarkerRows": 1,
                    "anchorRows": 4
                  }
                }
            """.trimIndent()
        )
    }

    private fun localDate(year: Int, month: Int, day: Int): Date {
        return Date.from(LocalDate.of(year, month, day).atStartOfDay(ZoneId.systemDefault()).toInstant())
    }

    private fun Date.toLocalDate(): LocalDate {
        return toInstant().atZone(ZoneId.systemDefault()).toLocalDate()
    }
}
