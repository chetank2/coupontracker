package com.example.coupontracker.domain.usecase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.util.Date
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ResolveCandidateReviewUseCaseTest {
    private lateinit var database: CouponDatabase
    private val repository = mockk<CouponRepository>()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            CouponDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `user confirmation links coupon and records typed provenance`() = runBlocking {
        insertReviewState()
        coEvery { repository.saveOrMergeCoupon(any(), any(), null, null) } returns 42L

        useCase().accept(SESSION, CANDIDATE, coupon())

        val candidate = database.couponProcessingCandidateDao().get(SESSION, CANDIDATE)
        assertEquals("COMMITTED", candidate?.status)
        assertEquals(42L, candidate?.selectedCouponId)
        assertEquals(
            setOf("STORE", "OFFER", "CODE", "EXPIRY"),
            database.couponCandidateFieldEvidenceDao()
                .getForCandidate(SESSION, CANDIDATE)
                .filter { it.source == "USER" && it.status == "ACCEPTED" }
                .mapTo(linkedSetOf()) { it.fieldType }
        )
        assertEquals("COMPLETED", database.couponProcessingSessionDao().getById(SESSION)?.status)
    }

    @Test
    fun `user rejection closes recovery without a coupon write`() = runBlocking {
        insertReviewState()

        useCase().reject(SESSION, CANDIDATE)

        assertEquals(
            "REJECTED",
            database.couponProcessingCandidateDao().get(SESSION, CANDIDATE)?.status
        )
        assertEquals("COMPLETED", database.couponProcessingSessionDao().getById(SESSION)?.status)
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `double dismissal is an idempotent no-op`() = runBlocking {
        insertReviewState()

        useCase().reject(SESSION, CANDIDATE)
        useCase().reject(SESSION, CANDIDATE)

        assertEquals(
            "REJECTED",
            database.couponProcessingCandidateDao().get(SESSION, CANDIDATE)?.status
        )
        assertEquals("COMPLETED", database.couponProcessingSessionDao().getById(SESSION)?.status)
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `validated candidate remains user recoverable`() = runBlocking {
        insertReviewState()
        val candidateDao = database.couponProcessingCandidateDao()
        val candidate = requireNotNull(candidateDao.get(SESSION, CANDIDATE))
        candidateDao.update(candidate.copy(status = "VALIDATED"))

        useCase().reject(SESSION, CANDIDATE)
        useCase().reject(SESSION, "missing-candidate")

        assertEquals("REJECTED", candidateDao.get(SESSION, CANDIDATE)?.status)
        assertEquals("COMPLETED", database.couponProcessingSessionDao().getById(SESSION)?.status)
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `recovery feed excludes shadow and completed diagnostics`() = runBlocking {
        insertReviewState(mode = "SHADOW")
        assertTrue(database.couponProcessingCandidateDao().observeRecoverableCandidates().first().isEmpty())

        val session = requireNotNull(database.couponProcessingSessionDao().getById(SESSION))
        database.couponProcessingSessionDao().update(
            session.copy(status = "COMPLETED", effectiveMode = "AUTHORITATIVE_SINGLE")
        )
        assertTrue(database.couponProcessingCandidateDao().observeRecoverableCandidates().first().isEmpty())
    }

    private fun useCase() = ResolveCandidateReviewUseCase(
        database,
        database.couponProcessingSessionDao(),
        database.couponProcessingCandidateDao(),
        database.couponCandidateFieldEvidenceDao(),
        repository
    )

    private suspend fun insertReviewState(mode: String = "AUTHORITATIVE_SINGLE") {
        database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                sessionId = SESSION,
                sourceUri = "file://source",
                sourceType = "GALLERY",
                status = "REVIEW_REQUIRED",
                configuredMode = mode,
                effectiveMode = mode,
                rolloutMode = mode,
                totalItems = 1
            )
        )
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                CouponProcessingCandidate(
                    sessionId = SESSION,
                    candidateId = CANDIDATE,
                    status = "REVIEW_REQUIRED",
                    regionType = "CARD",
                    completeness = "COMPLETE",
                    cropArtifactUri = "file://crop"
                )
            )
        )
    }

    private fun coupon() = Coupon(
        storeName = "Store",
        description = "Offer",
        redeemCode = "ExactCode1",
        expiryDate = Date(1_800_000_000_000L),
        imageUri = "file://crop",
        extractionSource = Coupon.ExtractionSource.USER_EDITED
    )

    private companion object {
        const val SESSION = "session-review"
        const val CANDIDATE = "candidate-review"
    }
}
