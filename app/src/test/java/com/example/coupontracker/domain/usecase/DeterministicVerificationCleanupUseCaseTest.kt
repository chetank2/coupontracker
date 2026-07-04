package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.model.Coupon
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeterministicVerificationCleanupUseCaseTest {

    private val useCase = DeterministicVerificationCleanupUseCase()

    @Test
    fun `clean marks explicit no-code OCR as cleaned no-code coupon`() {
        val cleaned = useCase.clean(
            current = coupon(),
            rawOcr = """
                LENSKART
                Free Home Eye
                NO CODE NEEDED
                Book Now
            """.trimIndent()
        )

        assertNotNull(cleaned)
        assertEquals("LENSKART", cleaned?.storeName)
        assertTrue(cleaned?.description.orEmpty().startsWith("Free Home Eye"))
        assertEquals(Coupon.CodeState.PRESENT, cleaned?.codeState)
        assertEquals("NO CODE NEEDED", cleaned?.redeemCode)
        assertEquals(Coupon.CleanupStatus.CLEANED, cleaned?.cleanupStatus)
        assertEquals(Coupon.ExtractionSource.OCR_VERIFIED, cleaned?.extractionSource)
        assertEquals("deterministic_cleanup", JSONObject(cleaned?.extractionRunPath).getString("stage"))
    }

    @Test
    fun `clean preserves OCR-supported current code when extractor omits code`() {
        val cleaned = useCase.clean(
            current = coupon(
                storeName = "Fresh Mart",
                description = "Flat 50 off",
                redeemCode = "ACTIVE50"
            ),
            rawOcr = """
                Fresh Mart
                Flat 50 off
                Code ACTIVE50
            """.trimIndent()
        )

        assertNotNull(cleaned)
        assertEquals("ACTIVE50", cleaned?.redeemCode)
        assertEquals(Coupon.CodeState.PRESENT, cleaned?.codeState)
        assertEquals(Coupon.ExtractionSource.OCR_VERIFIED, cleaned?.extractionSource)
    }

    @Test
    fun `clean rejects OCR without code expiry or no-code evidence`() {
        val cleaned = useCase.clean(
            current = coupon(),
            rawOcr = """
                LENSKART
                Free Home Eye
                Book Now
            """.trimIndent()
        )

        assertNull(cleaned)
    }

    @Test
    fun `clean keeps user edited source when relying on user edited fallback`() {
        val cleaned = useCase.clean(
            current = coupon(
                extractionSource = Coupon.ExtractionSource.USER_EDITED,
                redeemCode = "USER50"
            ),
            rawOcr = """
                LENSKART
                Free Home Eye
                Book Now
            """.trimIndent()
        )

        assertNotNull(cleaned)
        assertEquals("USER50", cleaned?.redeemCode)
        assertEquals(Coupon.ExtractionSource.USER_EDITED, cleaned?.extractionSource)
        assertFalse(cleaned?.extractionRunPath.isNullOrBlank())
    }

    private fun coupon(
        storeName: String = "LENSKART",
        description: String = "Free Home Eye",
        redeemCode: String? = null,
        extractionSource: String? = Coupon.ExtractionSource.OCR_FAST
    ): Coupon {
        return Coupon(
            storeName = storeName,
            description = description,
            redeemCode = redeemCode,
            imageUri = null,
            extractionSource = extractionSource
        )
    }
}
