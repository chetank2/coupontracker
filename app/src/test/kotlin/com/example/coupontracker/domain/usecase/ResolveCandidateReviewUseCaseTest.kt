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
        assertTrue(
            database.couponCandidateFieldEvidenceDao()
                .getForCandidate(SESSION, CANDIDATE)
                .filter { it.source == "USER" }
                .all { it.ocrSpanIdsJson == "[]" }
        )
        assertEquals("COMPLETED", database.couponProcessingSessionDao().getById(SESSION)?.status)
    }

    @Test fun pickerCorrectionMustBelongToThisDraftAndSubmittedValue() = runBlocking {
        insertReviewState()
        insertAcceptedOcrExpiry(PERSISTED_EXPIRY_MS)
        val millis = PERSISTED_EXPIRY_MS + 86_400_000L
        val changed = coupon().copy(expiryDate = Date(millis))
        val picked = PickedExpiryCorrection(SESSION, CANDIDATE, 0, millis)
        for (invalid in listOf(null, picked.copy(revision = 1), picked.copy(candidateId = "other"),
            picked.copy(sessionId = "other"), picked.copy(submittedMillis = millis + 1))) {
            val result = useCase().accept(SESSION, CANDIDATE, CandidateReviewSaveCommand(changed, expiryCorrection = invalid))
            assertTrue(result is CandidateReviewResult.Invalid)
        }
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
        stubPersistingRepository()
        assertTrue(useCase().accept(SESSION, CANDIDATE, CandidateReviewSaveCommand(
            changed, expiryCorrection = picked
        )) is CandidateReviewResult.Accepted)
        val expiry = database.couponCandidateFieldEvidenceDao().getForCandidate(SESSION, CANDIDATE)
            .single { it.fieldType == "EXPIRY" && it.source == "USER" }
        assertEquals(millis.toString(), expiry.proposedValue)
        assertEquals(null, expiry.absenceState)
    }

    @Test fun pickerAddsMissingExpiryOnlyThroughExplicitSave() = runBlocking {
        insertReviewState()
        stubPersistingRepository()
        val added = coupon().copy(expiryDate = Date(PERSISTED_EXPIRY_MS))
        val picked = PickedExpiryCorrection(SESSION, CANDIDATE, 0, PERSISTED_EXPIRY_MS)
        assertTrue(useCase().accept(SESSION, CANDIDATE, CandidateReviewSaveCommand(
            added, expiryCorrection = picked
        )) is CandidateReviewResult.Accepted)
    }

    @Test
    fun `incomplete user draft cannot bypass final save eligibility`() = runBlocking {
        insertReviewState()

        val result = useCase().accept(SESSION, CANDIDATE, coupon().copy(description = ""))

        assertTrue(result is CandidateReviewResult.Invalid)
        assertEquals("REVIEW_REQUIRED", database.couponProcessingCandidateDao()
            .get(SESSION, CANDIDATE)?.status)
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `missing reviewed expiry saves with explicit user state evidence`() = runBlocking {
        insertReviewState()
        stubPersistingRepository()
        val draft = coupon().copy(
            expiryDate = null,
            expiryState = Coupon.ExpiryState.UNKNOWN
        )

        val result = useCase().accept(SESSION, CANDIDATE, CandidateReviewSaveCommand(draft))

        assertTrue(result is CandidateReviewResult.Accepted)
        assertTrue(database.couponCandidateFieldEvidenceDao()
            .getForCandidate(SESSION, CANDIDATE)
            .any {
                it.fieldType == "EXPIRY" && it.source == "USER" &&
                    it.absenceState == Coupon.ExpiryState.UNKNOWN
            })
        coVerify(exactly = 1) {
            repository.saveOrMergeCoupon(
                match { it.expiryDate == null && it.expiryState == Coupon.ExpiryState.UNKNOWN },
                any(),
                null,
                null
            )
        }
    }

    @Test
    fun `explicit reviewed no code needed commits typed absence evidence`() = runBlocking {
        insertReviewState()
        stubPersistingRepository()
        val draft = coupon().copy(
            redeemCode = null,
            codeState = Coupon.CodeState.UNKNOWN
        )

        val result = useCase().accept(
            SESSION,
            CANDIDATE,
            CandidateReviewSaveCommand(
                coupon = draft,
                codeAbsence = CandidateReviewCodeAbsence.NO_CODE_NEEDED
            )
        )

        assertTrue(result is CandidateReviewResult.Accepted)
        val evidence = database.couponCandidateFieldEvidenceDao()
            .getForCandidate(SESSION, CANDIDATE)
            .single { it.source == "USER" && it.fieldType == "CODE" }
        assertEquals(null, evidence.proposedValue)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, evidence.absenceState)
    }

    @Test
    fun `explicit reviewed code not visible commits distinct typed absence`() = runBlocking {
        insertReviewState()
        stubPersistingRepository()

        val result = useCase().accept(
            SESSION,
            CANDIDATE,
            CandidateReviewSaveCommand(
                coupon = coupon().copy(
                    redeemCode = null,
                    codeState = Coupon.CodeState.UNKNOWN
                ),
                codeAbsence = CandidateReviewCodeAbsence.NOT_VISIBLE
            )
        )

        assertTrue(result is CandidateReviewResult.Accepted)
        val evidence = database.couponCandidateFieldEvidenceDao()
            .getForCandidate(SESSION, CANDIDATE)
            .single { it.source == "USER" && it.fieldType == "CODE" }
        assertEquals(Coupon.CodeState.NOT_VISIBLE, evidence.absenceState)
    }

    @Test
    fun `blank reviewed fields without confirmation remain rejected with zero write`() = runBlocking {
        insertReviewState()
        val draft = coupon().copy(
            redeemCode = null,
            expiryDate = null,
            codeState = Coupon.CodeState.UNKNOWN,
            expiryState = Coupon.ExpiryState.UNKNOWN
        )

        val result = useCase().accept(
            SESSION,
            CANDIDATE,
            CandidateReviewSaveCommand(coupon = draft)
        )

        assertTrue(result is CandidateReviewResult.Invalid)
        assertTrue((result as CandidateReviewResult.Invalid).reason.contains("CODE_STATE_REQUIRED"))
        assertTrue(database.couponCandidateFieldEvidenceDao()
            .getForCandidate(SESSION, CANDIDATE)
            .none { it.source == "USER" })
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `exact persisted crop expiry instant saves and a re-parsed midnight is still blocked`() = runBlocking {
        insertReviewState()
        insertAcceptedOcrExpiry(PERSISTED_EXPIRY_MS)
        val midnight = useCase().accept(
            SESSION,
            CANDIDATE,
            coupon().copy(
                expiryDate = Date(MIDNIGHT_SAME_DAY_IST_MS),
                expiryState = Coupon.ExpiryState.PRESENT
            )
        )

        assertTrue(midnight is CandidateReviewResult.Invalid)
        assertTrue((midnight as CandidateReviewResult.Invalid).reason.contains("EXPIRY_NOT_CROP_SUPPORTED"))
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
        assertEquals("REVIEW_REQUIRED", database.couponProcessingCandidateDao()
            .get(SESSION, CANDIDATE)?.status)

        stubPersistingRepository()
        val exact = useCase().accept(
            SESSION,
            CANDIDATE,
            coupon().copy(
                expiryDate = Date(PERSISTED_EXPIRY_MS),
                expiryState = Coupon.ExpiryState.PRESENT
            )
        )

        assertTrue(exact is CandidateReviewResult.Accepted)
        coVerify(exactly = 1) {
            repository.saveOrMergeCoupon(
                match { it.expiryDate?.time == PERSISTED_EXPIRY_MS },
                any(),
                null,
                null
            )
        }
    }

    @Test
    fun `chosen persisted code reading commits byte for byte and keeps both readings`() = runBlocking {
        insertReviewState()
        insertRejectedCodeReading("OCR_PRIMARY", "BBNOWCRED3-GZGEZF7BAHEXFY")
        insertRejectedCodeReading("OCR_ALTERNATE", "BBNOWCRED3-GZGE7F7BAHEXFY")
        stubPersistingRepository()

        val result = useCase().accept(
            SESSION,
            CANDIDATE,
            CandidateReviewSaveCommand(
                coupon = coupon().copy(
                    redeemCode = "BBNOWCRED3-GZGE7F7BAHEXFY",
                    codeState = Coupon.CodeState.UNKNOWN
                )
            )
        )

        assertTrue(result is CandidateReviewResult.Accepted)
        assertEquals("COMMITTED", database.couponProcessingCandidateDao()
            .get(SESSION, CANDIDATE)?.status)
        coVerify(exactly = 1) {
            repository.saveOrMergeCoupon(
                match {
                    it.redeemCode == "BBNOWCRED3-GZGE7F7BAHEXFY" &&
                        it.codeState == Coupon.CodeState.PRESENT
                },
                any(),
                null,
                null
            )
        }
        val rows = database.couponCandidateFieldEvidenceDao().getForCandidate(SESSION, CANDIDATE)
        assertEquals(
            "BBNOWCRED3-GZGE7F7BAHEXFY",
            rows.single { it.source == "USER" && it.fieldType == "CODE" }.proposedValue
        )
        assertEquals(
            setOf("OCR_PRIMARY" to "BBNOWCRED3-GZGEZF7BAHEXFY", "OCR_ALTERNATE" to "BBNOWCRED3-GZGE7F7BAHEXFY"),
            rows.filter { it.fieldType == "CODE" && it.source == "OCR" && it.status == "REJECTED" }
                .mapTo(linkedSetOf()) { it.extractionStrategy to it.proposedValue }
        )
    }

    @Test
    fun `stale boundary evidence cannot authorize current revision review save`() = runBlocking {
        insertReviewState()
        val sessionDao = database.couponProcessingSessionDao()
        val candidateDao = database.couponProcessingCandidateDao()
        sessionDao.update(requireNotNull(sessionDao.getById(SESSION)).copy(layoutRevision = 1))
        candidateDao.update(requireNotNull(candidateDao.get(SESSION, CANDIDATE)).copy(layoutRevision = 1))

        val result = useCase().accept(SESSION, CANDIDATE, coupon())

        assertTrue(result is CandidateReviewResult.Invalid)
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `null zero and inverted typed bounds cannot enter review commit`() = runBlocking {
        insertReviewState()
        insertReviewCandidate("zero-bounds")
        insertReviewCandidate("inverted-bounds")
        val candidateDao = database.couponProcessingCandidateDao()
        candidateDao.update(requireNotNull(candidateDao.get(SESSION, CANDIDATE)).copy(pixelLeft = null))
        candidateDao.update(requireNotNull(candidateDao.get(SESSION, "zero-bounds")).copy(
            cropPixelRight = 5
        ))
        candidateDao.update(requireNotNull(candidateDao.get(SESSION, "inverted-bounds")).copy(
            pixelLeft = 90,
            pixelRight = 10
        ))

        val missing = useCase().accept(SESSION, CANDIDATE, coupon()) as CandidateReviewResult.Invalid
        val zero = useCase().accept(
            SESSION, "zero-bounds", coupon().copy(imageUri = "file://crop-two")
        ) as CandidateReviewResult.Invalid
        val inverted = useCase().accept(
            SESSION, "inverted-bounds", coupon().copy(imageUri = "file://crop-two")
        ) as CandidateReviewResult.Invalid

        assertTrue(missing.reason.contains("CANDIDATE_PIXEL_BOUNDS_MISSING"))
        assertTrue(zero.reason.contains("CROP_PIXEL_BOUNDS_INVALID"))
        assertTrue(inverted.reason.contains("CANDIDATE_PIXEL_BOUNDS_INVALID"))
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `null and blank raw crop OCR cannot enter review commit`() = runBlocking {
        insertReviewState(rawCropOcr = null)
        insertReviewCandidate("blank-raw", rawCropOcr = "   ")

        val missing = useCase().accept(SESSION, CANDIDATE, coupon()) as CandidateReviewResult.Invalid
        val blank = useCase().accept(
            SESSION, "blank-raw", coupon().copy(imageUri = "file://crop-two")
        ) as CandidateReviewResult.Invalid

        assertTrue(missing.reason.contains("CROP_OCR_EVIDENCE_MISSING"))
        assertTrue(blank.reason.contains("CROP_OCR_EVIDENCE_MISSING"))
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `missing or invalid source dimensions cannot enter review commit`() = runBlocking {
        insertReviewState(sourceWidth = null, sourceHeight = null)
        val sessionDao = database.couponProcessingSessionDao()

        val bothMissing = useCase().accept(SESSION, CANDIDATE, coupon()) as CandidateReviewResult.Invalid
        assertTrue(bothMissing.reason.contains("SOURCE_DIMENSIONS_INVALID"))

        val session = requireNotNull(sessionDao.getById(SESSION))
        sessionDao.update(session.copy(sourceWidth = null, sourceHeight = 100))
        val widthMissing = useCase().accept(SESSION, CANDIDATE, coupon()) as CandidateReviewResult.Invalid
        assertTrue(widthMissing.reason.contains("SOURCE_DIMENSIONS_INVALID"))

        sessionDao.update(session.copy(sourceWidth = 100, sourceHeight = 0))
        val zeroHeight = useCase().accept(SESSION, CANDIDATE, coupon()) as CandidateReviewResult.Invalid
        assertTrue(zeroHeight.reason.contains("SOURCE_DIMENSIONS_INVALID"))

        sessionDao.update(session.copy(sourceWidth = -1, sourceHeight = 100))
        val negativeWidth = useCase().accept(SESSION, CANDIDATE, coupon()) as CandidateReviewResult.Invalid
        assertTrue(negativeWidth.reason.contains("SOURCE_DIMENSIONS_INVALID"))
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test
    fun `crop outside source dimensions cannot enter review commit`() = runBlocking {
        insertReviewState(sourceWidth = 90, sourceHeight = 100)

        val result = useCase().accept(SESSION, CANDIDATE, coupon()) as CandidateReviewResult.Invalid

        assertTrue(result.reason.contains("CROP_SOURCE_BOUNDS_MISMATCH"))
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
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

    @Test
    fun rejectingLastDraftKeepsSavedPeerAndSettlesOnlyDiagnostics() = runBlocking {
        database.seedHybridReview(SESSION)
        insertReviewCandidate(CANDIDATE)
        val reviews = useCase()
        assertEquals(CandidateReviewResult.Rejected, reviews.reject(SESSION, CANDIDATE))
        val settled = requireNotNull(database.couponProcessingSessionDao().getById(SESSION))
        assertEquals("COMPLETED", settled.status)
        assertEquals(0, settled.reviewCandidateCount)
        assertEquals(1, settled.persistedCouponCount)
        assertEquals(1, settled.rejectedCandidateCount)
        assertEquals(CandidateReviewResult.AlreadyResolved, reviews.reject(SESSION, CANDIDATE))
        assertEquals(settled, database.couponProcessingSessionDao().getById(SESSION))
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
            database.couponCandidateOcrSpanDao(),
            database.couponCandidateBoundaryEvidenceDao(),
            repository
        )
    )

    private suspend fun insertReviewState(
        mode: String = "AUTHORITATIVE_SINGLE",
        rawCropOcr: String? = "Store Offer ExactCode1",
        sourceWidth: Int? = 100,
        sourceHeight: Int? = 100
    ) {
        database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                sessionId = SESSION,
                sourceUri = "file://source",
                sourceType = "GALLERY",
                status = "REVIEW_REQUIRED",
                configuredMode = mode,
                effectiveMode = mode,
                rolloutMode = mode,
                totalItems = 1,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight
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
                    ownershipAmbiguous = false,
                    pixelLeft = 10,
                    pixelTop = 10,
                    pixelRight = 90,
                    pixelBottom = 90,
                    cropPixelLeft = 5,
                    cropPixelTop = 5,
                    cropPixelRight = 95,
                    cropPixelBottom = 95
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
                    proposedValue = rawCropOcr,
                    source = "OCR",
                    confidence = 1.0,
                    extractionStrategy = "test",
                    status = "ACCEPTED"
                )
            )
        )
    }

    private suspend fun insertReviewCandidate(
        candidateId: String,
        rawCropOcr: String? = "Store Offer ExactCode2"
    ) {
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
                    ownershipAmbiguous = false,
                    pixelLeft = 10,
                    pixelTop = 10,
                    pixelRight = 90,
                    pixelBottom = 90,
                    cropPixelLeft = 5,
                    cropPixelTop = 5,
                    cropPixelRight = 95,
                    cropPixelBottom = 95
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
                    proposedValue = rawCropOcr,
                    source = "OCR",
                    confidence = 1.0,
                    extractionStrategy = "test",
                    status = "ACCEPTED"
                )
            )
        )
    }

    private suspend fun insertRejectedCodeReading(strategy: String, value: String) {
        database.couponCandidateFieldEvidenceDao().insertAll(
            listOf(
                com.example.coupontracker.data.local.CouponCandidateFieldEvidence(
                    evidenceId = "$SESSION:$CANDIDATE:CODE:$strategy",
                    sessionId = SESSION,
                    candidateId = CANDIDATE,
                    fieldType = "CODE",
                    proposedValue = value,
                    source = "OCR",
                    confidence = 0.8,
                    extractionStrategy = strategy,
                    status = "REJECTED",
                    reason = "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE"
                )
            )
        )
    }

    private suspend fun insertAcceptedOcrExpiry(epochMs: Long) {
        database.couponCandidateFieldEvidenceDao().insertAll(
            listOf(
                com.example.coupontracker.data.local.CouponCandidateFieldEvidence(
                    evidenceId = "$SESSION:$CANDIDATE:EXPIRY",
                    sessionId = SESSION,
                    candidateId = CANDIDATE,
                    fieldType = "EXPIRY",
                    proposedValue = epochMs.toString(),
                    source = "OCR",
                    confidence = 1.0,
                    extractionStrategy = "PARSER",
                    status = "ACCEPTED"
                )
            )
        )
    }

    private fun coupon() = Coupon(
        storeName = "Store",
        description = "Offer",
        redeemCode = "ExactCode1",
        expiryDate = null,
        imageUri = "file://crop",
        extractionSource = Coupon.ExtractionSource.USER_EDITED,
        codeState = Coupon.CodeState.PRESENT,
        expiryState = Coupon.ExpiryState.UNKNOWN
    )

    private fun acceptedId(result: CandidateReviewResult): Long =
        (result as CandidateReviewResult.Accepted).couponId

    private fun stubPersistingRepository() {
        var stored: Coupon? = null
        coEvery { repository.saveOrMergeCoupon(any(), any(), null, null) } answers {
            stored = firstArg()
            42L
        }
        coEvery { repository.getCouponById(42L) } answers { stored?.copy(id = 42L) }
    }

    private companion object {
        const val SESSION = "session-review"
        const val CANDIDATE = "candidate-review"
        const val PERSISTED_EXPIRY_MS = 1746714999648L // 2025-05-08T20:06:39.648+05:30
        const val MIDNIGHT_SAME_DAY_IST_MS = 1746642600000L // 05/08/2025 re-parsed in Asia/Kolkata
    }
}
