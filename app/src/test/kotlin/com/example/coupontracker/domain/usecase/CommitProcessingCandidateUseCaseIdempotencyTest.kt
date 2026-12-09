package com.example.coupontracker.domain.usecase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponCandidateOcrSpan
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.domain.processing.BundleValidationDecision
import com.example.coupontracker.domain.processing.CANDIDATE_BUNDLE_VALIDATION_VERSION
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.extraction.candidate.CandidateBundleValidationInput
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.util.Date
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CommitProcessingCandidateUseCaseIdempotencyTest {
    private lateinit var database: CouponDatabase
    private val repository = mockk<CouponRepository>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `duplicate commit execution creates one coupon and reconstructs the committed result`() =
        runBlocking {
            val coupon = trustedCoupon()
            insertCommitReadyState()
            coEvery { repository.saveOrMergeCoupon(any(), any(), any(), any()) } coAnswers {
                delay(25)
                COUPON_ID
            }
            coEvery { repository.getCouponById(COUPON_ID) } returns coupon.copy(id = COUPON_ID)
            val useCase = CommitProcessingCandidateUseCase(
                database = database,
                sessionDao = database.couponProcessingSessionDao(),
                candidateDao = database.couponProcessingCandidateDao(),
                evidenceDao = database.couponCandidateFieldEvidenceDao(),
                candidateOcrSpanDao = database.couponCandidateOcrSpanDao(),
                boundaryEvidenceDao = database.couponCandidateBoundaryEvidenceDao(),
                repository = repository
            )

            val results = coroutineScope {
                listOf(
                    async { useCase(SESSION_ID, CANDIDATE_ID, coupon, trustedValidation()) },
                    async { useCase(SESSION_ID, CANDIDATE_ID, coupon, trustedValidation()) }
                ).awaitAll()
            }

            assertEquals(listOf(COUPON_ID, COUPON_ID), results.map { it.couponId })
            assertEquals(1, results.count { it.alreadyCommitted })
            assertEquals(1, results.count { !it.alreadyCommitted })
            coVerify(exactly = 1) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
            assertEquals(
                COUPON_ID,
                database.couponProcessingCandidateDao().get(SESSION_ID, CANDIDATE_ID)
                    ?.selectedCouponId
            )
            val session = database.couponProcessingSessionDao().getById(SESSION_ID)
            assertEquals("COMPLETED", session?.status)
            assertEquals("COMMIT", session?.lastCompletedStage)
        }

    @Test
    fun `duplicate source in a later session links the existing coupon and completes the session`() =
        runBlocking {
            val coupon = trustedCoupon()
            insertCommitReadyState()
            coEvery { repository.saveOrMergeCoupon(any(), any(), any(), any()) } returns COUPON_ID
            coEvery { repository.getCouponById(COUPON_ID) } returns coupon.copy(id = COUPON_ID)
            val useCase = CommitProcessingCandidateUseCase(
                database = database,
                sessionDao = database.couponProcessingSessionDao(),
                candidateDao = database.couponProcessingCandidateDao(),
                evidenceDao = database.couponCandidateFieldEvidenceDao(),
                candidateOcrSpanDao = database.couponCandidateOcrSpanDao(),
                boundaryEvidenceDao = database.couponCandidateBoundaryEvidenceDao(),
                repository = repository
            )

            useCase(SESSION_ID, CANDIDATE_ID, coupon, trustedValidation())
            insertCommitReadyState(
                sessionId = DUPLICATE_SESSION_ID,
                candidateId = DUPLICATE_CANDIDATE_ID,
                idempotencyKey = "source:$CANDIDATE_ID:candidate-v2"
            )
            val duplicate = useCase(
                DUPLICATE_SESSION_ID,
                DUPLICATE_CANDIDATE_ID,
                coupon,
                trustedValidation()
            )

            assertEquals(COUPON_ID, duplicate.couponId)
            assertEquals(true, duplicate.alreadyCommitted)
            coVerify(exactly = 1) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
            val linkedCandidate = database.couponProcessingCandidateDao().get(
                DUPLICATE_SESSION_ID,
                DUPLICATE_CANDIDATE_ID
            )
            assertEquals("COMMITTED", linkedCandidate?.status)
            assertEquals(COUPON_ID, linkedCandidate?.selectedCouponId)
            assertEquals(
                "COMPLETED",
                database.couponProcessingSessionDao().getById(DUPLICATE_SESSION_ID)?.status
            )
        }

    @Test
    fun `dangling committed link is repaired by committing the candidate again`() = runBlocking {
        val coupon = trustedCoupon()
        insertCommitReadyState()
        val candidateDao = database.couponProcessingCandidateDao()
        val candidate = requireNotNull(candidateDao.get(SESSION_ID, CANDIDATE_ID))
        candidateDao.update(candidate.copy(selectedCouponId = 404L))
        coEvery { repository.getCouponById(404L) } returns null
        coEvery { repository.saveOrMergeCoupon(any(), any(), any(), any()) } returns COUPON_ID
        coEvery { repository.getCouponById(COUPON_ID) } returns coupon.copy(id = COUPON_ID)
        val useCase = CommitProcessingCandidateUseCase(
            database = database,
            sessionDao = database.couponProcessingSessionDao(),
            candidateDao = candidateDao,
            evidenceDao = database.couponCandidateFieldEvidenceDao(),
            candidateOcrSpanDao = database.couponCandidateOcrSpanDao(),
            boundaryEvidenceDao = database.couponCandidateBoundaryEvidenceDao(),
            repository = repository
        )

        val result = useCase(SESSION_ID, CANDIDATE_ID, coupon, trustedValidation())

        assertEquals(COUPON_ID, result.couponId)
        assertEquals(false, result.alreadyCommitted)
        coVerify(exactly = 1) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
        assertEquals(COUPON_ID, candidateDao.get(SESSION_ID, CANDIDATE_ID)?.selectedCouponId)
    }

    @Test
    fun `commit rejects a coupon value that differs from current accepted crop evidence`() =
        runBlocking {
            insertCommitReadyState()

            val failure = runCatching {
                newUseCase()(
                    SESSION_ID,
                    CANDIDATE_ID,
                    trustedCoupon().copy(storeName = "Different Store"),
                    trustedValidation()
                )
            }.exceptionOrNull()

            assertEquals(
                "Coupon store does not match current accepted crop OCR evidence",
                failure?.message
            )
            coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
        }

    @Test
    fun `grounded not visible expiry is authorized without an invented date`() = runBlocking {
        insertCommitReadyState(expiryNotVisible = true)
        val coupon = trustedCoupon().copy(
            expiryDate = null,
            expiryState = Coupon.ExpiryState.NOT_VISIBLE
        )
        coEvery { repository.saveOrMergeCoupon(any(), any(), any(), any()) } returns COUPON_ID
        coEvery { repository.getCouponById(COUPON_ID) } returns coupon.copy(id = COUPON_ID)

        val result = newUseCase()(SESSION_ID, CANDIDATE_ID, coupon, trustedValidation().copy(
            expiryState = Coupon.ExpiryState.NOT_VISIBLE,
            expiryGroundedInCrop = true
        ))

        assertEquals(COUPON_ID, result.couponId)
    }

    private fun newUseCase() = CommitProcessingCandidateUseCase(
        database = database,
        sessionDao = database.couponProcessingSessionDao(),
        candidateDao = database.couponProcessingCandidateDao(),
        evidenceDao = database.couponCandidateFieldEvidenceDao(),
        candidateOcrSpanDao = database.couponCandidateOcrSpanDao(),
        boundaryEvidenceDao = database.couponCandidateBoundaryEvidenceDao(),
        repository = repository
    )

    private suspend fun insertCommitReadyState(
        sessionId: String = SESSION_ID,
        candidateId: String = CANDIDATE_ID,
        idempotencyKey: String = "source:$CANDIDATE_ID:candidate-v2",
        expiryNotVisible: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                sessionId = sessionId,
                sourceUri = "file://source",
                sourceType = "GALLERY",
                status = "EXTRACTING",
                pipelineVersion = "candidate-v2",
                configuredMode = CandidatePipelineMode.AUTHORITATIVE_SINGLE.name,
                effectiveMode = CandidatePipelineMode.AUTHORITATIVE_SINGLE.name,
                rolloutMode = CandidatePipelineMode.AUTHORITATIVE_SINGLE.name,
                totalItems = 1,
                createdAt = now,
                updatedAt = now
            )
        )
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                CouponProcessingCandidate(
                    sessionId = sessionId,
                    candidateId = candidateId,
                    status = "VALIDATED",
                    regionType = CandidateRegionType.CARD.name,
                    completeness = CandidateCompleteness.COMPLETE.name,
                    ownershipConfidence = 1.0,
                    ownershipAmbiguous = false,
                    boundaryValidated = true,
                    cropArtifactUri = "file://crop",
                    bundleValidationDecision = BundleValidationDecision.ACCEPT.name,
                    bundleValidationVersion = CANDIDATE_BUNDLE_VALIDATION_VERSION,
                    idempotencyKey = idempotencyKey,
                    createdAt = now,
                    updatedAt = now
                ),
                CouponProcessingCandidate(
                    sessionId = sessionId,
                    candidateId = "untrusted-ocr-fragment-$candidateId",
                    status = "FAILED",
                    regionType = CandidateRegionType.CARD.name,
                    completeness = CandidateCompleteness.COMPLETE.name,
                    ownershipConfidence = 0.0,
                    ownershipAmbiguous = true,
                    boundaryValidated = false,
                    idempotencyKey = "source:untrusted-ocr-fragment-$candidateId:candidate-v2",
                    createdAt = now,
                    updatedAt = now
                ),
                CouponProcessingCandidate(
                    sessionId = sessionId,
                    candidateId = "partial-neighbor-$candidateId",
                    status = "PARTIAL_ONLY",
                    regionType = CandidateRegionType.CARD.name,
                    completeness = CandidateCompleteness.PARTIAL_BOTTOM.name,
                    ownershipConfidence = 0.0,
                    ownershipAmbiguous = true,
                    boundaryValidated = false,
                    idempotencyKey = "source:partial-neighbor-$candidateId:candidate-v2",
                    createdAt = now,
                    updatedAt = now
                )
            )
        )
        val values = mapOf(
            "STORE" to "Example Store",
            "OFFER" to "Twenty percent off",
            "CODE" to "SAVE20"
        ) + if (expiryNotVisible) emptyMap() else mapOf("EXPIRY" to "1800000000000")
        database.couponCandidateOcrSpanDao().insertAll(
            values.keys.mapIndexed { index, field ->
                CouponCandidateOcrSpan(
                    spanId = "$candidateId-span-$field",
                    sessionId = sessionId,
                    candidateId = candidateId,
                    text = values.getValue(field),
                    cropLeft = index,
                    cropTop = index,
                    cropRight = index + 1,
                    cropBottom = index + 1,
                    sourceLeft = index,
                    sourceTop = index,
                    sourceRight = index + 1,
                    sourceBottom = index + 1,
                    confidence = 1.0
                )
            }
        )
        database.couponCandidateFieldEvidenceDao().insertAll(
            values.map { (field, value) ->
                CouponCandidateFieldEvidence(
                    evidenceId = "evidence-$candidateId-$field",
                    sessionId = sessionId,
                    candidateId = candidateId,
                    fieldType = field,
                    proposedValue = value,
                    source = "OCR",
                    ocrSpanIdsJson = "[\"$candidateId-span-$field\"]",
                    confidence = 1.0,
                    extractionStrategy = "test_crop",
                    status = "ACCEPTED",
                    createdAt = now,
                    updatedAt = now
                )
            } + if (expiryNotVisible) listOf(
                CouponCandidateFieldEvidence(
                    evidenceId = "evidence-$candidateId-EXPIRY-NOT-VISIBLE",
                    sessionId = sessionId,
                    candidateId = candidateId,
                    fieldType = "EXPIRY",
                    absenceState = Coupon.ExpiryState.NOT_VISIBLE,
                    source = "VLM_VISUAL_STATE",
                    confidence = 1.0,
                    extractionStrategy = "test_visual_state",
                    status = "ACCEPTED",
                    createdAt = now,
                    updatedAt = now
                )
            ) else emptyList()
        )
        database.couponCandidateBoundaryEvidenceDao().insert(
            com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence(
                evidenceId = "$sessionId:$candidateId:VISUAL_SURFACE",
                sessionId = sessionId,
                candidateId = candidateId,
                layoutRevision = 0,
                source = "VISUAL_SURFACE",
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
    }

    private fun trustedCoupon() = Coupon(
        storeName = "Example Store",
        description = "Twenty percent off",
        expiryDate = Date(1_800_000_000_000L),
        redeemCode = "SAVE20",
        imageUri = "file://crop",
        codeState = Coupon.CodeState.PRESENT,
        expiryState = Coupon.ExpiryState.PRESENT
    )

    private fun trustedValidation() = CandidateBundleValidationInput(
        mode = CandidatePipelineMode.AUTHORITATIVE_SINGLE,
        regionType = CandidateRegionType.CARD,
        completeness = CandidateCompleteness.COMPLETE,
        boundaryValidated = true,
        ownershipAmbiguous = false,
        ownershipConfidence = 1.0,
        configuredOwnershipThreshold = 0.8,
        repeatedSectionCount = 1,
        spatiallyConsistent = true,
        storeSupportedByCrop = true,
        offerSupportedByCrop = true,
        codeState = Coupon.CodeState.PRESENT,
        codeHasSingleCropOwnedOcrEvidence = true,
        noCodeStateGroundedInCrop = false,
        expiryState = Coupon.ExpiryState.PRESENT,
        expiryGroundedInCrop = true,
        relativeExpiry = false,
        timestampConfidence = 1.0,
        repositoryWouldDowngradeAcceptedField = false,
        visualStateRequired = false,
        visualStateVerified = false,
        visualStateContradiction = false
    )

    private companion object {
        const val SESSION_ID = "session"
        const val CANDIDATE_ID = "candidate"
        const val DUPLICATE_SESSION_ID = "duplicate-session"
        const val DUPLICATE_CANDIDATE_ID = "duplicate-candidate"
        const val COUPON_ID = 77L
    }
}
