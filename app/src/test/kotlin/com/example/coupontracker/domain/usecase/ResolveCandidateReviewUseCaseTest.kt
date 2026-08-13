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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
        coEvery { repository.getCouponById(any()) } answers { coupon().copy(id = firstArg()) }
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
    fun `repeated user confirmation commits exactly once`() = runBlocking {
        insertReviewState()
        coEvery { repository.saveOrMergeCoupon(any(), any(), null, null) } returns 42L

        assertEquals(42L, acceptedId(useCase().accept(SESSION, CANDIDATE, coupon())))
        assertEquals(42L, acceptedId(useCase().accept(SESSION, CANDIDATE, coupon())))

        coVerify(exactly = 1) { repository.saveOrMergeCoupon(any(), any(), null, null) }
        assertEquals(42L, database.couponProcessingCandidateDao().get(SESSION, CANDIDATE)?.selectedCouponId)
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
    fun `legacy and superseded candidates cannot enter review commit`() = runBlocking {
        insertReviewState()
        val sessionDao = database.couponProcessingSessionDao()
        val candidateDao = database.couponProcessingCandidateDao()
        val session = requireNotNull(sessionDao.getById(SESSION))
        sessionDao.update(session.copy(pipelineVersion = "legacy-v1"))

        assertEquals(
            CandidateReviewResult.LegacyUnsupported,
            useCase().accept(SESSION, CANDIDATE, coupon())
        )
        assertEquals(
            CandidateReviewResult.LegacyUnsupported,
            useCase().reject(SESSION, CANDIDATE)
        )
        assertEquals("REVIEW_REQUIRED", candidateDao.get(SESSION, CANDIDATE)?.status)
        assertEquals(null, candidateDao.get(SESSION, CANDIDATE)?.selectedCouponId)
        sessionDao.update(session)
        val candidate = requireNotNull(candidateDao.get(SESSION, CANDIDATE))
        candidateDao.update(candidate.copy(supersededByCandidateId = "replacement"))
        assertTrue(useCase().accept(SESSION, CANDIDATE, coupon()) is CandidateReviewResult.Invalid)

        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `superseded review rows do not keep active graph unsettled`() = runBlocking {
        insertReviewState()
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                CouponProcessingCandidate(
                    sessionId = SESSION,
                    candidateId = "old-review",
                    status = "REVIEW_REQUIRED",
                    supersededByCandidateId = CANDIDATE
                )
            )
        )

        useCase().reject(SESSION, CANDIDATE)

        assertEquals("COMPLETED", database.couponProcessingSessionDao().getById(SESSION)?.status)
        assertEquals(0, database.couponProcessingSessionDao().getById(SESSION)?.reviewCandidateCount)
    }

    @Test
    fun `concurrent accept and reject have one accept winner and one coupon`() = runBlocking {
        insertReviewState()
        val repositoryEntered = CompletableDeferred<Unit>()
        coEvery { repository.saveOrMergeCoupon(any(), any(), null, null) } coAnswers {
            repositoryEntered.complete(Unit)
            delay(25)
            42L
        }
        val useCase = useCase()

        val results = coroutineScope {
            val accept = async { useCase.accept(SESSION, CANDIDATE, coupon()) }
            repositoryEntered.await()
            val reject = async { useCase.reject(SESSION, CANDIDATE) }
            listOf(accept, reject).awaitAll()
        }

        assertEquals(1, results.count { it is CandidateReviewResult.Accepted })
        assertEquals(1, results.count { it is CandidateReviewResult.AlreadyResolved })
        coVerify(exactly = 1) { repository.saveOrMergeCoupon(any(), any(), null, null) }
        val session = requireNotNull(database.couponProcessingSessionDao().getById(SESSION))
        assertEquals("COMPLETED", session.status)
        assertEquals(1, session.persistedCouponCount)
        assertEquals(0, session.reviewCandidateCount)
        assertEquals(0, session.rejectedCandidateCount)
    }

    @Test
    fun `multi candidate accept and reject settle current revision counts`() = runBlocking {
        insertReviewState()
        val sessionDao = database.couponProcessingSessionDao()
        val session = requireNotNull(sessionDao.getById(SESSION))
        sessionDao.update(session.copy(totalItems = 2, reviewCandidateCount = 2))
        insertReviewCandidate("candidate-two")
        coEvery { repository.saveOrMergeCoupon(any(), any(), null, null) } returns 42L

        val accepted = useCase().accept(SESSION, CANDIDATE, coupon())
        val rejected = useCase().reject(SESSION, "candidate-two")

        assertTrue(accepted is CandidateReviewResult.Accepted)
        assertEquals(CandidateReviewResult.Rejected, rejected)
        val settled = requireNotNull(sessionDao.getById(SESSION))
        assertEquals("COMPLETED", settled.status)
        assertEquals(1, settled.persistedCouponCount)
        assertEquals(0, settled.reviewCandidateCount)
        assertEquals(1, settled.rejectedCandidateCount)
        assertEquals(1, database.couponProcessingCandidateDao().getForRevision(SESSION, 0)
            .count { it.selectedCouponId != null })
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
        database.couponCandidateBoundaryEvidenceDao(),
        CommitProcessingCandidateUseCase(
            database,
            database.couponProcessingSessionDao(),
            database.couponProcessingCandidateDao(),
            database.couponCandidateFieldEvidenceDao(),
            database.couponCandidateBoundaryEvidenceDao(),
            repository
        )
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
                    cropArtifactUri = "file://crop",
                    boundaryValidated = true,
                    ownershipAmbiguous = false
                )
            )
        )
        database.couponCandidateBoundaryEvidenceDao().insert(
            com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence(
                evidenceId = "$SESSION:$CANDIDATE:USER_CROP",
                sessionId = SESSION,
                candidateId = CANDIDATE,
                layoutRevision = 0,
                source = "USER_CROP",
                normalizedLeft = 0.1,
                normalizedTop = 0.1,
                normalizedRight = 0.9,
                normalizedBottom = 0.9,
                pixelLeft = 10,
                pixelTop = 10,
                pixelRight = 90,
                pixelBottom = 90,
                confidence = 1.0,
                status = "ACCEPTED"
            )
        )
        database.couponCandidateFieldEvidenceDao().insertAll(
            listOf(
                com.example.coupontracker.data.local.CouponCandidateFieldEvidence(
                    evidenceId = "$SESSION:$CANDIDATE:RAW_CROP_OCR",
                    sessionId = SESSION,
                    candidateId = CANDIDATE,
                    fieldType = "RAW_CROP_OCR",
                    proposedValue = "Store Offer ExactCode1",
                    source = "OCR",
                    confidence = 1.0,
                    extractionStrategy = "test",
                    status = "ACCEPTED"
                )
            )
        )
    }

    private suspend fun insertReviewCandidate(candidateId: String) {
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                CouponProcessingCandidate(
                    sessionId = SESSION,
                    candidateId = candidateId,
                    status = "REVIEW_REQUIRED",
                    regionType = "CARD",
                    completeness = "COMPLETE",
                    cropArtifactUri = "file://crop-two",
                    boundaryValidated = true,
                    ownershipAmbiguous = false
                )
            )
        )
        database.couponCandidateBoundaryEvidenceDao().insert(
            com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence(
                evidenceId = "$SESSION:$candidateId:USER_CROP",
                sessionId = SESSION,
                candidateId = candidateId,
                layoutRevision = 0,
                source = "USER_CROP",
                normalizedLeft = 0.1,
                normalizedTop = 0.1,
                normalizedRight = 0.9,
                normalizedBottom = 0.9,
                pixelLeft = 10,
                pixelTop = 10,
                pixelRight = 90,
                pixelBottom = 90,
                confidence = 1.0,
                status = "ACCEPTED"
            )
        )
        database.couponCandidateFieldEvidenceDao().insertAll(
            listOf(
                com.example.coupontracker.data.local.CouponCandidateFieldEvidence(
                    evidenceId = "$SESSION:$candidateId:RAW_CROP_OCR",
                    sessionId = SESSION,
                    candidateId = candidateId,
                    fieldType = "RAW_CROP_OCR",
                    proposedValue = "Store Offer ExactCode2",
                    source = "OCR",
                    confidence = 1.0,
                    extractionStrategy = "test",
                    status = "ACCEPTED"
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
        extractionSource = Coupon.ExtractionSource.USER_EDITED,
        codeState = Coupon.CodeState.PRESENT,
        expiryState = Coupon.ExpiryState.PRESENT
    )

    private fun acceptedId(result: CandidateReviewResult): Long =
        (result as CandidateReviewResult.Accepted).couponId

    private companion object {
        const val SESSION = "session-review"
        const val CANDIDATE = "candidate-review"
    }
}
