package com.example.coupontracker.data.repository

import com.example.coupontracker.data.local.CouponDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.CouponFieldKey
import com.example.coupontracker.data.model.FieldTrust
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.data.util.CouponDedupUtils
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.slot
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertEquals
import java.util.Date

class CouponRepositoryTest {

    private lateinit var couponDao: CouponDao
    private lateinit var repository: CouponRepository
    private lateinit var repositoryImpl: CouponRepositoryImpl
    private lateinit var reminderScheduler: CouponReminderScheduler

    @Before
    fun setup() {
        couponDao = mockk(relaxed = true)
        reminderScheduler = mockk(relaxed = true)
        repositoryImpl = CouponRepositoryImpl(couponDao, reminderScheduler)
        repository = repositoryImpl
    }

    @Test
    fun `getAllCoupons returns flow from dao`() = runBlocking {
        // Given
        val coupons = listOf(
            Coupon(
                id = 1,
                storeName = "Test Store",
                description = "Test Description",
                expiryDate = Date(),
                redeemCode = "TEST123",
                imageUri = null,
                category = "Test"
            )
        )
        coEvery { couponDao.getAllCoupons() } returns flowOf(coupons)

        // When
        val result = repository.getAllCoupons().first()

        // Then
        assert(result.single().id == 1L)
    }

    @Test
    fun `collection snapshot atomically reports visible and hidden unsafe rows`() = runBlocking {
        val visible = Coupon(
            id = 1,
            storeName = "Visible",
            description = "Offer",
            redeemCode = null,
            imageUri = null
        )
        val unsafe = visible.copy(
            id = 2,
            storeName = "Internal",
            extractionSource = "UNOWNED_CANDIDATE"
        )
        coEvery { couponDao.getAllCoupons() } returns flowOf(listOf(visible, unsafe))

        val snapshot = repository.getCouponCollectionSnapshot().first()

        assertEquals(listOf(1L), snapshot.visible.map { it.id })
        assertEquals(listOf(2L), snapshot.hiddenUnsafe.map { it.id })
    }

    @Test
    fun `insertCoupon calls dao insertCoupon`() = runBlocking {
        // Given
        val coupon = Coupon(
            id = 0,
            storeName = "Test Store",
            description = "Test Description",
            expiryDate = Date(),
            redeemCode = "TEST123",
            imageUri = null,
            category = "Test"
        )
        coEvery { couponDao.insertCoupon(any()) } returns 1L

        // When
        val result = repository.insertCoupon(coupon)

        // Then
        coVerify { couponDao.insertCoupon(coupon) }
        assert(result == 1L)
        verify(exactly = 0) { reminderScheduler.schedule(any(), any()) }
    }

    @Test
    fun `insertCoupon preserves exact redeem code characters`() = runBlocking {
        val coupon = Coupon(
            storeName = "Kapiva",
            description = "Upto 40% Off",
            redeemCode = "KAPW1M3LAfAhSe",
            imageUri = null,
            rawOcrText = "Code: KAPW1M3LAfAhSe",
            codeState = Coupon.CodeState.PRESENT
        )
        coEvery { couponDao.insertCoupon(any()) } returns 2L

        repository.insertCoupon(coupon)

        coVerify {
            couponDao.insertCoupon(match { it.redeemCode == "KAPW1M3LAfAhSe" })
        }
    }

    @Test
    fun `deleteCoupon calls dao deleteCoupon`() = runBlocking {
        // Given
        val coupon = Coupon(
            id = 1,
            storeName = "Test Store",
            description = "Test Description",
            expiryDate = Date(),
            redeemCode = "TEST123",
            imageUri = null,
            category = "Test"
        )

        // When
        repository.deleteCoupon(coupon)

        // Then
        coVerify { couponDao.deleteCoupon(coupon) }
        verify { reminderScheduler.cancel(coupon.id) }
    }

    @Test
    fun `replaceAllCoupons backfills missing legacy field trust before dao insert`() = runBlocking {
        val legacyCoupon = Coupon(
            id = 99,
            storeName = "Legacy Store",
            description = "Legacy offer",
            redeemCode = "LEGACY99",
            imageUri = null
        )
        Coupon::class.java.getDeclaredField("fieldTrustJson").apply {
            isAccessible = true
            set(legacyCoupon, null)
        }
        val capturedCoupons = slot<List<Coupon>>()
        coEvery { couponDao.replaceAllCoupons(capture(capturedCoupons)) } returns listOf(1L)

        val restoredCount = repository.replaceAllCoupons(listOf(legacyCoupon))

        assert(restoredCount == 1)
        val inserted = capturedCoupons.captured.single()
        assert(inserted.id == 0L)
        assert(inserted.fieldTrustJson == FieldTrustSnapshot.emptyJson())
    }

    @Test
    fun `getCouponById downgrades stale user-confirmed trust on OCR sourced coupon`() = runBlocking {
        val stale = Coupon(
            id = 7,
            storeName = "IKEA",
            description = "Mixed OCR offer",
            redeemCode = "HOME15",
            imageUri = null,
            rawOcrText = "IKEA\nMixed OCR offer\nCode HOME15",
            extractionSource = Coupon.ExtractionSource.OCR_FAST,
            cleanupStatus = Coupon.CleanupStatus.CLEANED,
            fieldTrustJson = FieldTrustSnapshot.markUserConfirmed(FieldTrustSnapshot.emptyJson())
        )
        coEvery { couponDao.getCouponById(7L) } returns stale

        val repaired = repository.getCouponById(7L)!!

        assert(repaired.needsAttention)
        assert(repaired.cleanupStatus == Coupon.CleanupStatus.FAILED)
        assert(repaired.cleanupError == "Some saved fields need checking")
        assert(
            FieldTrustSnapshot.trustFor(repaired.fieldTrustJson, CouponFieldKey.STORE_NAME) ==
                FieldTrust.OCR_GUESS
        )
        assert(
            FieldTrustSnapshot.trustFor(repaired.fieldTrustJson, CouponFieldKey.REDEEM_CODE) ==
                FieldTrust.OCR_GUESS
        )
    }

    @Test
    fun `getAllCoupons keeps explicit user edited trust confirmed`() = runBlocking {
        val userEdited = Coupon(
            id = 8,
            storeName = "Manual Store",
            description = "Manual offer",
            redeemCode = "MANUAL8",
            imageUri = null,
            extractionSource = Coupon.ExtractionSource.USER_EDITED,
            fieldTrustJson = FieldTrustSnapshot.markUserConfirmed(FieldTrustSnapshot.emptyJson())
        )
        coEvery { couponDao.getAllCoupons() } returns flowOf(listOf(userEdited))

        val loaded = repository.getAllCoupons().first().single()

        assert(!loaded.needsAttention)
        assert(
            FieldTrustSnapshot.trustFor(loaded.fieldTrustJson, CouponFieldKey.STORE_NAME) ==
                FieldTrust.USER_CONFIRMED
        )
    }

    @Test
    fun `saveOrMergeCoupon reuses coupon with existing code`() = runBlocking {
        val description = "Limited Time Offer!!!"
        val normalized = CouponDedupUtils.normalizeDescription(description)

        val existing = Coupon(
            id = 42,
            storeName = "Store",
            description = description,
            normalizedDescription = normalized,
            expiryDate = Date(),
            redeemCode = "CODE123",
            imageUri = null,
            category = "Test",
            usageCount = 1,
            reminderLeadTimeMinutes = 120,
            reminderDate = Date(System.currentTimeMillis() + 120 * 60 * 1000),
            createdAt = Date(0),
            updatedAt = Date(0)
        )

        val incoming = existing.copy(
            id = 0,
            normalizedDescription = null,
            redeemCode = null,
            usageCount = 5,
            expiryDate = null,
            createdAt = Date(),
            updatedAt = Date()
        )

        coEvery {
            couponDao.findByStoreAndDescription(
                storeName = existing.storeName,
                normalizedDescription = normalized,
                imagePhash = null,
                imageSignature = null
            )
        } returns existing
        coEvery { couponDao.updateCoupon(any()) } returns Unit

        val result = repositoryImpl.saveOrMergeCoupon(incoming, normalized, null, null)

        assert(result == existing.id)
        coVerify(exactly = 0) { couponDao.insertCoupon(any()) }
        coVerify {
            couponDao.updateCoupon(
                match {
                    it.id == existing.id &&
                        it.normalizedDescription == normalized &&
                        it.redeemCode == existing.redeemCode &&
                        it.expiryDate == existing.expiryDate &&
                        it.usageCount == kotlin.math.max(existing.usageCount, incoming.usageCount) &&
                        it.createdAt == existing.createdAt
                }
            )
        }
        verify { reminderScheduler.schedule(any(), any()) }
    }

    @Test
    fun `saveOrMergeCoupon keeps distinct stores separate despite a shared reliable code`() = runBlocking {
        val existing = Coupon(
            id = 7,
            storeName = "Trubebasics Flat",
            description = "Flat 150 off TRUEBASICS CLEAN YEAST PROTEIN",
            normalizedDescription = CouponDedupUtils.normalizeDescription("Flat 150 off TRUEBASICS CLEAN YEAST PROTEIN"),
            expiryDate = Date(),
            redeemCode = "PHTB2ATAQQ2DCY",
            imageUri = null,
            category = "Test",
            createdAt = Date(0),
            updatedAt = Date(0)
        )
        val incomingDescription = "GY071%\nCashback: ₹150 off"
        val incoming = existing.copy(
            id = 0,
            storeName = "TRUE BASICS",
            description = incomingDescription,
            normalizedDescription = null,
            createdAt = Date(),
            updatedAt = Date()
        )
        val normalized = CouponDedupUtils.normalizeDescription(incomingDescription)

        coEvery {
            couponDao.findByStoreAndDescription(
                storeName = incoming.storeName,
                normalizedDescription = normalized,
                imagePhash = null,
                imageSignature = null
            )
        } returns null
        coEvery { couponDao.findByRedeemCode("PHTB2ATAQQ2DCY") } returns existing
        coEvery { couponDao.findByStoreAndRedeemCode(incoming.storeName, "PHTB2ATAQQ2DCY") } returns null
        coEvery { couponDao.insertCoupon(any()) } returns 8L

        assertEquals(8L, repositoryImpl.saveOrMergeCoupon(incoming, normalized, null, null))
        coVerify(exactly = 0) { couponDao.findByRedeemCode(any()) }
        coVerify(exactly = 0) { couponDao.updateCoupon(any()) }
        verify(exactly = 0) { reminderScheduler.cancel(existing.id) }
        verify(exactly = 0) { reminderScheduler.schedule(any(), any()) }
    }

    @Test
    fun `saveOrMergeCoupon reuses a reliable code at the same store only`() = runBlocking {
        val existing = Coupon(id = 7, storeName = "Store", description = "Old", redeemCode = "SAVE20", imageUri = null)
        val incoming = existing.copy(id = 0, description = "New", redeemCode = "save20")
        coEvery { couponDao.findByStoreAndDescription(any(), any(), null, null) } returns null
        coEvery { couponDao.findByStoreAndRedeemCode("Store", "save20") } returns existing

        assertEquals(7L, repositoryImpl.saveOrMergeCoupon(incoming, "new", null, null))
        coVerify { couponDao.updateCoupon(match { it.id == 7L && it.description == "New" }) }
        coVerify(exactly = 0) { couponDao.insertCoupon(any()) }
        verify { reminderScheduler.cancel(7L) }
    }

    @Test
    fun `blank store or unreliable code skips the code fallback`() = runBlocking {
        val incoming = Coupon(storeName = "  ", description = "Offer", redeemCode = "SAVE20", imageUri = null)
        coEvery { couponDao.findByStoreAndDescription(any(), any(), null, null) } returns null
        coEvery { couponDao.insertCoupon(any()) } returns 8L

        assertEquals(8L, repositoryImpl.saveOrMergeCoupon(incoming, "offer", null, null))
        val shortCode = incoming.copy(storeName = "Store", redeemCode = "A1")
        assertEquals(8L, repositoryImpl.saveOrMergeCoupon(shortCode, "offer", null, null))
        coVerify(exactly = 0) { couponDao.findByStoreAndRedeemCode(any(), any()) }
        coVerify(exactly = 0) { couponDao.findByRedeemCode(any()) }
    }

    @Test
    fun `saveOrMergeCoupon rejects multi coupon processing artifact`() = runBlocking {
        val normalized = CouponDedupUtils.normalizeDescription("you won flat 50 off on your next")
        val existing = Coupon(
            id = 29,
            storeName = "Zepto",
            description = "you won flat 50 off on your next",
            normalizedDescription = normalized,
            redeemCode = "CREDBASS",
            primaryRedeemCode = "CREDBASS",
            redeemCodes = """["CREDBASS"]""",
            imageUri = null,
            createdAt = Date(0),
            updatedAt = Date(0)
        )
        val incoming = existing.copy(
            id = 0,
            redeemCode = null,
            primaryRedeemCode = null,
            redeemCodes = null,
            needsAttention = true,
            cleanupStatus = Coupon.CleanupStatus.FAILED,
            cleanupError = "Multi-coupon image needs crop selection before full-image OCR. reason=ownership_not_proven",
            extractionStage = "MULTI_COUPON_IMPORT_REVIEW",
            extractionSource = "MULTI_COUPON_IMPORT_REVIEW",
            debugVisionEvidence = "multi_coupon_import_review; reason=ownership_not_proven",
            rawOcrText = "code: CREDBASS\nZepto Cafe\ncode: CAFE50",
            createdAt = Date(),
            updatedAt = Date()
        )

        coEvery {
            couponDao.findByStoreAndDescription(
                storeName = incoming.storeName,
                normalizedDescription = normalized,
                imagePhash = null,
                imageSignature = null
            )
        } returns existing
        coEvery { couponDao.updateCoupon(any()) } returns Unit

        val result = repositoryImpl.saveOrMergeCoupon(incoming, normalized, null, null)

        assertEquals(0L, result)
        coVerify(exactly = 0) { couponDao.updateCoupon(any()) }
        coVerify(exactly = 0) { couponDao.insertCoupon(any()) }
    }

    @Test
    fun `saveOrMergeCoupon initializes OCR fields as guesses`() = runBlocking {
        val description = "Flat 40% Off"
        val normalized = CouponDedupUtils.normalizeDescription(description)
        val incoming = Coupon(
            id = 0,
            storeName = "PUI",
            description = description,
            normalizedDescription = null,
            expiryDate = null,
            redeemCode = "RZ4KFBXGGFG",
            imageUri = null,
            category = "Test",
            rawOcrText = "PUI Flat 40% Off Code RZ4KFBXGGFG",
            extractionSource = Coupon.ExtractionSource.OCR_VERIFIED,
            storeNameSource = "ocr",
            codeState = Coupon.CodeState.PRESENT,
            expiryState = Coupon.ExpiryState.UNKNOWN
        )

        coEvery {
            couponDao.findByStoreAndDescription(
                storeName = incoming.storeName,
                normalizedDescription = normalized,
                imagePhash = null,
                imageSignature = null
            )
        } returns null
        coEvery { couponDao.findByStoreAndRedeemCode(incoming.storeName, "RZ4KFBXGGFG") } returns null
        coEvery { couponDao.insertCoupon(any()) } returns 16L

        repositoryImpl.saveOrMergeCoupon(incoming, normalized, null, null)

        coVerify {
            couponDao.insertCoupon(
                match {
                    FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.STORE_NAME) == FieldTrust.OCR_GUESS &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.DESCRIPTION) == FieldTrust.OCR_GUESS &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.REDEEM_CODE) == FieldTrust.OCR_GUESS &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.EXPIRY_DATE) == FieldTrust.UNKNOWN
                }
            )
        }
    }

    @Test
    fun `saveOrMergeCoupon preserves stronger existing field trust during merge`() = runBlocking {
        val description = "Flat 40% Off"
        val normalized = CouponDedupUtils.normalizeDescription(description)
        val existing = Coupon(
            id = 16,
            storeName = "PUMA",
            description = description,
            normalizedDescription = normalized,
            expiryDate = null,
            redeemCode = "R74KFBXQGF",
            imageUri = null,
            category = "Test",
            extractionSource = Coupon.ExtractionSource.USER_EDITED,
            fieldTrustJson = FieldTrustSnapshot.markUserConfirmed(null),
            createdAt = Date(0),
            updatedAt = Date(0)
        )
        val incoming = existing.copy(
            id = 0,
            storeName = "PUI",
            redeemCode = "RZ4KFBXGGFG",
            extractionSource = Coupon.ExtractionSource.OCR_VERIFIED,
            storeNameSource = "ocr",
            rawOcrText = "PUI Flat 40% Off Code RZ4KFBXGGFG",
            fieldTrustJson = FieldTrustSnapshot.emptyJson(),
            createdAt = Date(),
            updatedAt = Date()
        )

        coEvery {
            couponDao.findByStoreAndDescription(
                storeName = incoming.storeName,
                normalizedDescription = normalized,
                imagePhash = null,
                imageSignature = null
            )
        } returns existing
        coEvery { couponDao.updateCoupon(any()) } returns Unit

        repositoryImpl.saveOrMergeCoupon(incoming, normalized, null, null)

        coVerify {
            couponDao.updateCoupon(
                match {
                    it.id == existing.id &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.STORE_NAME) == FieldTrust.USER_CONFIRMED &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.REDEEM_CODE) == FieldTrust.USER_CONFIRMED
                }
            )
        }
    }

    @Test
    fun `updateCoupon marks user edited fields as user confirmed`() = runBlocking {
        val coupon = Coupon(
            id = 16,
            storeName = "PUMA",
            description = "Flat 40% Off",
            expiryDate = Date(),
            redeemCode = "R74KFBXQGF",
            imageUri = null,
            category = "Test",
            extractionSource = Coupon.ExtractionSource.USER_EDITED,
            fieldTrustJson = FieldTrustSnapshot.initializeOcrGuess(
                Coupon(
                    storeName = "PUI",
                    description = "Flat 40% Off",
                    redeemCode = "RZ4KFBXGGFG",
                    expiryDate = null,
                    imageUri = null,
                    category = "Test",
                    rawOcrText = "PUI Flat 40% Off Code RZ4KFBXGGFG",
                    extractionSource = Coupon.ExtractionSource.OCR_VERIFIED
                )
            )
        )

        repository.updateCoupon(coupon)

        coVerify {
            couponDao.updateCoupon(
                match {
                    it.extractionSource == Coupon.ExtractionSource.USER_EDITED &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.STORE_NAME) == FieldTrust.USER_CONFIRMED &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.REDEEM_CODE) == FieldTrust.USER_CONFIRMED &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.EXPIRY_DATE) == FieldTrust.USER_CONFIRMED
                }
            )
        }
    }

    @Test
    fun `updateCoupon rejects unowned processing artifact`() = runBlocking {
        val coupon = Coupon(
            id = 30,
            storeName = "Zepto",
            description = "you won flat 50 off on your next",
            redeemCode = "CREDBASS",
            imageUri = null,
            rawOcrText = """
                code: CREDBASS
                Zepto Cafe
                code: CAFE50
            """.trimIndent(),
            extractionSource = Coupon.ExtractionSource.OCR_VERIFIED,
            extractionStage = "MULTI_COUPON_IMPORT_REVIEW",
            codeState = Coupon.CodeState.PRESENT
        )

        repository.updateCoupon(coupon)

        coVerify(exactly = 0) { couponDao.updateCoupon(any()) }
    }

    @Test
    fun `insertCoupon keeps OCR capture fields as guesses`() = runBlocking {
        val coupon = Coupon(
            id = 0,
            storeName = "PUI",
            description = "Flat 40% Off",
            expiryDate = null,
            redeemCode = "RZ4KFBXGGFG",
            imageUri = null,
            category = "Test",
            rawOcrText = "PUI Flat 40% Off Code RZ4KFBXGGFG",
            extractionSource = Coupon.ExtractionSource.OCR_VERIFIED,
            storeNameSource = "ocr"
        )
        coEvery { couponDao.insertCoupon(any()) } returns 16L

        repository.insertCoupon(coupon)

        coVerify {
            couponDao.insertCoupon(
                match {
                    FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.STORE_NAME) == FieldTrust.OCR_GUESS &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.REDEEM_CODE) == FieldTrust.OCR_GUESS &&
                        FieldTrustSnapshot.trustFor(it.fieldTrustJson, CouponFieldKey.EXPIRY_DATE) == FieldTrust.UNKNOWN
                }
            )
        }
    }

    @Test
    fun `insertCoupon schedules reminder when enabled`() = runBlocking {
        val expiry = Date(System.currentTimeMillis() + 48 * 60 * 60 * 1000)
        val coupon = Coupon(
            id = 0,
            storeName = "Reminder Store",
            description = "Reminder Description",
            expiryDate = expiry,
            redeemCode = "REM123",
            imageUri = null,
            category = "Test",
            reminderLeadTimeMinutes = 1440
        )
        coEvery { couponDao.insertCoupon(any()) } returns 42L

        repository.insertCoupon(coupon)

        coVerify { couponDao.insertCoupon(any()) }
        verify { reminderScheduler.schedule(match { it.id == 42L }, any()) }
    }

    @Test
    fun `updateCouponReminder cancels when disabled`() = runBlocking {
        val coupon = Coupon(
            id = 5,
            storeName = "Store",
            description = "Desc",
            expiryDate = Date(),
            redeemCode = null,
            imageUri = null,
            category = "Cat",
            reminderLeadTimeMinutes = 60,
            reminderDate = Date()
        )
        coEvery { couponDao.getCouponById(5) } returns coupon
        coEvery { couponDao.updateCoupon(any()) } returns Unit

        repository.updateCouponReminder(5, null, null)

        verify { reminderScheduler.cancel(5) }
    }
}
