package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.repository.CouponReminderScheduler
import com.example.coupontracker.data.repository.CouponRepositoryImpl
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import com.example.coupontracker.data.local.CouponIntakeBatch
import com.example.coupontracker.data.local.CouponIntakeItem
import com.example.coupontracker.data.util.CouponDedupUtils
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import com.example.coupontracker.domain.processing.GalleryAutoSavePolicy
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import kotlinx.coroutines.flow.first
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

    @Test fun galleryClaimSubmissionCollisionAndSavedReplayAreBoundToTheSameIntake() = runBlocking {
        val sessions = database.couponProcessingSessionDao()
        val intake = database.couponIntakeDao()
        val candidates = database.couponProcessingCandidateDao()
        val batch = CouponIntakeBatch(
            "one", "GALLERY", "CLAIMED", 1, readyItemCount = 1,
            claimToken = "token", claimExpiresAt = 100, createdAt = 1
        )
        val item = CouponIntakeItem(
            "one", "image", 0, "content://original", "file://durable", "image/png",
            "IMAGE", "GALLERY", "READY", createdAt = 1
        )
        val session = CouponProcessingSession(
            SESSION_ID, intakeItemKey = item.idempotencyKey, sourceType = "GALLERY", status = "EXTRACTING",
            configuredMode = "AUTHORITATIVE_REVIEW_ONLY", effectiveMode = "AUTHORITATIVE_SINGLE",
            rolloutMode = "AUTHORITATIVE_SINGLE", pipelineVersion = CANDIDATE_PIPELINE_VERSION,
            sourceContentHash = "same-hash", captureTimestamp = 123L, timestampSource = "EXIF_HIGH",
            timestampConfidence = 1.0, totalItems = 1, createdAt = 10
        )
        val useCase = newUseCase()
        intake.insertBatch(batch)
        intake.insertItem(item)
        assertTrue(sessions.isClaimedGalleryImage(item.idempotencyKey, "file://durable", 5))
        assertFalse(sessions.isClaimedGalleryImage(item.idempotencyKey, "file://other", 5))
        assertFalse(sessions.isClaimedGalleryImage(item.idempotencyKey, "file://durable", 100))
        intake.updateBatch(batch.copy(itemCount = 2))
        assertFalse(sessions.isClaimedGalleryImage(item.idempotencyKey, "file://durable", 5))
        intake.updateBatch(batch)
        sessions.insert(session)
        val offer = trustedCoupon()
        suspend fun available(store: String, description: String, code: String?) =
            useCase.galleryCanInsert(session, store, description, code)
        assertFalse(available(offer.storeName, offer.description, offer.redeemCode))
        assertEquals(1, intake.linkSessionOwned("one", "image", SESSION_ID, "token", 5))
        assertEquals(1, intake.settleOwned("one", "token", "CLAIMED", "COMPLETED", 1, 1, 0, 6, 6))
        assertTrue(available(offer.storeName, offer.description, offer.redeemCode))
        assertFalse(sessions.hasSubmittedGalleryImage(item.idempotencyKey, "other"))
        assertFalse(available(offer.storeName, offer.description, null))
        val id = database.couponDao().insertCoupon(offer.copy(
            normalizedDescription = CouponDedupUtils.normalizeDescription(offer.description)
        ))
        assertFalse(available(offer.storeName, offer.description, "OTHER"))
        assertFalse(available("other", "unrelated", "save20"))
        assertTrue(available("other", "unrelated", "NEW20"))
        val changed = database.couponDao().getAllCoupons().first().single().copy(storeName = "Edited")
        database.couponDao().updateCoupon(changed)
        sessions.update(session.copy(status = "COMPLETED", persistedCouponCount = 1, completedAt = 12))
        candidates.insertAll(listOf(CouponProcessingCandidate(
            SESSION_ID, CANDIDATE_ID, "AUTO_SAVED", selectedCouponId = id
        )))
        val replay = session.copy(sessionId = "replay", intakeItemKey = "new:attempt")
        assertEquals(SESSION_ID, sessions.insertOrReuseUnresolved(replay).session.sessionId)
        assertFalse(available("other", "unrelated", "NEW20"))
        assertEquals(changed, database.couponDao().getAllCoupons().first().single())
        val old = session.copy(
            sessionId = "old", intakeItemKey = "old:attempt", sourceType = "GALLERY", createdAt = 1,
            effectiveMode = "AUTHORITATIVE_REVIEW_ONLY", rolloutMode = "AUTHORITATIVE_REVIEW_ONLY",
            pipelineVersion = "candidate-v33", status = "REVIEW_REQUIRED"
        )
        sessions.insert(old)
        val diagnostic = CouponProcessingCandidate(
            "old", "blank", "REVIEW_REQUIRED", rejectionReason = "NO_CROP_IDENTITY",
            ownershipSource = "HYBRID_CLOSED_SURFACE"
        )
        candidates.insertAll(listOf(diagnostic))
        assertTrue(sessions.observeAuthoritativeActionRequiredSessions().first().isEmpty())
        candidates.update(diagnostic.copy(status = "VALIDATED"))
        assertEquals("old", sessions.observeAuthoritativeActionRequiredSessions().first().single().sessionId)
        sessions.update(session.copy(
            effectiveMode = "AUTHORITATIVE_REVIEW_ONLY", rolloutMode = "AUTHORITATIVE_REVIEW_ONLY",
            pipelineVersion = "candidate-v33", status = "COMPLETED", persistedCouponCount = 1, completedAt = 12
        ))
        assertEquals(SESSION_ID, sessions.insertOrReuseUnresolved(replay).session.sessionId)
        assertEquals(changed, database.couponDao().getAllCoupons().first().single())
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test fun noDirectCommitOfForgedOrUnlinkedGalleryState() = runBlocking {
        insertCommitReadyState()
        val dao = database.couponProcessingSessionDao()
        val old = requireNotNull(dao.getById(SESSION_ID))
        val forged = old.copy(
            configuredMode = "AUTHORITATIVE_REVIEW_ONLY", pipelineVersion = CANDIDATE_PIPELINE_VERSION,
            intakeItemKey = "fake:key", sourceContentHash = "hash", captureTimestamp = 123,
            timestampSource = "EXIF_HIGH", timestampConfidence = 1.0
        )
        assertTrue(GalleryAutoSavePolicy.inScope(forged))
        dao.update(forged)
        assertTrue(runCatching {
            newUseCase()(SESSION_ID, CANDIDATE_ID, trustedCoupon(), trustedValidation())
        }.isFailure)
        assertEquals("VALIDATED", database.couponProcessingCandidateDao().get(SESSION_ID, CANDIDATE_ID)?.status)
        assertTrue(database.couponDao().getAllCoupons().first().isEmpty())
        coVerify(exactly = 0) { repository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test fun completeMeasuredGalleryCommitsOnceAndReplaysAfterEdit() = runBlocking {
        insertCommitReadyState(gallery = true, idempotencyKey = "source:$CANDIDATE_ID:$CANDIDATE_PIPELINE_VERSION")
        val sessions = database.couponProcessingSessionDao()
        val candidates = database.couponProcessingCandidateDao()
        val intake = database.couponIntakeDao()
        intake.insertBatch(CouponIntakeBatch(
            "batch", "GALLERY", "COMPLETED", 1, readyItemCount = 1, createdAt = 1, completedAt = 2
        ))
        intake.insertItem(CouponIntakeItem(
            "batch", "image", 0, "content://source", "file://durable", "image/png",
            "IMAGE", "GALLERY", "SUBMITTED", sessionId = SESSION_ID, createdAt = 1
        ))
        val repository = CouponRepositoryImpl(database.couponDao(), mockk<CouponReminderScheduler>(relaxed = true))
        val commit = newUseCase(repository)
        val coupon = trustedCoupon().copy(
            extractionSource = Coupon.ExtractionSource.OCR_FAST, layoutState = Coupon.LayoutState.COMPLETE
        )
        // Model the build flag in this test only. Keep real Room, ledger, policy and repository checks.
        mockkObject(GalleryAutoSavePolicy)
        try {
            every { GalleryAutoSavePolicy.enabled } returns false
            assertTrue(runCatching { commit(SESSION_ID, CANDIDATE_ID, coupon, trustedValidation()) }.isFailure)
            assertTrue(database.couponDao().getAllCoupons().first().isEmpty())
            every { GalleryAutoSavePolicy.enabled } returns true
            val result = commit(SESSION_ID, CANDIDATE_ID, coupon, trustedValidation())
            assertFalse(result.alreadyCommitted)
            val stored = database.couponDao().getAllCoupons().first().single()
            assertEquals(result.couponId, stored.id)
            assertEquals(coupon.storeName, stored.storeName)
            assertEquals(coupon.description, stored.description)
            assertEquals(coupon.redeemCode, stored.redeemCode)
            assertEquals(coupon.expiryDate, stored.expiryDate)
            assertEquals("AUTO_SAVED", candidates.get(SESSION_ID, CANDIDATE_ID)?.status)
            assertEquals("COMPLETED", sessions.getById(SESSION_ID)?.status)
            val edited = stored.copy(description = "My corrected offer")
            database.couponDao().updateCoupon(edited)
            val replay = commit(SESSION_ID, CANDIDATE_ID, coupon, trustedValidation())
            assertTrue(replay.alreadyCommitted)
            assertEquals(stored.id, replay.couponId)
            assertEquals(edited, database.couponDao().getAllCoupons().first().single())
        } finally {
            unmockkObject(GalleryAutoSavePolicy)
        }
    }

    private fun newUseCase(repository: CouponRepository = this.repository) = CommitProcessingCandidateUseCase(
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
        expiryNotVisible: Boolean = false,
        gallery: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                sessionId = sessionId,
                sourceUri = "file://source",
                sourceType = "GALLERY",
                status = "EXTRACTING",
                pipelineVersion = if (gallery) CANDIDATE_PIPELINE_VERSION else "candidate-v2",
                configuredMode = if (gallery) "AUTHORITATIVE_REVIEW_ONLY" else CandidatePipelineMode.AUTHORITATIVE_SINGLE.name,
                sourceContentHash = "source".takeIf { gallery },
                intakeItemKey = "batch:image".takeIf { gallery },
                sourceWidth = 100, sourceHeight = 100, captureTimestamp = 1_799_913_600_000L,
                timestampSource = "EXIF_HIGH", timestampConfidence = 1.0,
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
                    autoSaveEligible = gallery,
                    repeatedSectionCount = 1,
                    pixelLeft = 10, pixelTop = 10, pixelRight = 90, pixelBottom = 90,
                    cropPixelLeft = 10, cropPixelTop = 10, cropPixelRight = 90, cropPixelBottom = 90,
                    ownershipSource = if (gallery) "HYBRID_CLOSED_SURFACE" else "NONE",
                    ownershipProofJson = """{"measurement":{"left":[10,10,11,90],"right":[89,10,90,90],
                        "top":[10,10,90,11],"bottom":[10,89,90,90],"basis":"SURFACE_CLOSURE_VERIFIED"}}""",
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
            ).let { if (gallery) it.take(1) else it }
        )
        val values = mapOf(
            "STORE" to "Example Store",
            "OFFER" to "Twenty percent off",
            "CODE" to "SAVE20"
        ) + if (expiryNotVisible) emptyMap() else mapOf("EXPIRY" to "1800000000000")
        val fields = if (gallery) values + ("RAW_CROP_OCR" to values.values.joinToString("\n")) else values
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
                    sourceLeft = index + 10,
                    sourceTop = index + 10,
                    sourceRight = index + 11,
                    sourceBottom = index + 11,
                    confidence = 1.0
                )
            }
        )
        database.couponCandidateFieldEvidenceDao().insertAll(
            fields.map { (field, value) ->
                CouponCandidateFieldEvidence(
                    evidenceId = "evidence-$candidateId-$field",
                    sessionId = sessionId,
                    candidateId = candidateId,
                    fieldType = field,
                    proposedValue = value,
                    source = "OCR",
                    ocrSpanIdsJson = if (field == "RAW_CROP_OCR") {
                        values.keys.joinToString(prefix = "[", postfix = "]") { "\"$candidateId-span-$it\"" }
                    } else "[\"$candidateId-span-$field\"]",
                    confidence = 1.0,
                    extractionStrategy = if (gallery) "candidate_crop_deterministic" else "test_crop",
                    cropRelativeBoundsJson = """{"left":0.0,"top":0.0,"right":0.5,"bottom":0.5}""",
                    timestampSource = "EXIF_HIGH".takeIf { field == "EXPIRY" },
                    timestampConfidence = 1.0.takeIf { field == "EXPIRY" },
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
