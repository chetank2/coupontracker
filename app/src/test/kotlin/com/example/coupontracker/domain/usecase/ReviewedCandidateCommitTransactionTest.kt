package com.example.coupontracker.domain.usecase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponReminderScheduler
import com.example.coupontracker.data.repository.CouponRepositoryImpl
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
class ReviewedCandidateCommitTransactionTest {
    private lateinit var database: CouponDatabase
    private lateinit var commit: CommitProcessingCandidateUseCase

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries().build()
        val repository = CouponRepositoryImpl(
            database.couponDao(),
            mockk<CouponReminderScheduler>(relaxed = true)
        )
        commit = CommitProcessingCandidateUseCase(
            database,
            database.couponProcessingSessionDao(),
            database.couponProcessingCandidateDao(),
            database.couponCandidateFieldEvidenceDao(),
            database.couponCandidateOcrSpanDao(),
            database.couponCandidateBoundaryEvidenceDao(),
            repository
        )
    }

    @After fun tearDown() = database.close()

    @Test fun `review commit failures roll back and replay reconstructs exactly one coupon`() =
        runBlocking {
            ReviewCommitFailurePoint.entries.forEachIndexed { index, point ->
                val sessionId = "review-failure-$index"
                val candidateId = "candidate-$index"
                val coupon = coupon(index)
                insertReviewState(sessionId, candidateId, index)
                val beforeCount = database.couponDao().getAllCoupons().first().size

                val failure = runCatching {
                    commit.commitReviewedForTest(
                        sessionId,
                        candidateId,
                        coupon,
                        userEvidence(sessionId, candidateId, index),
                        point
                    )
                }.exceptionOrNull()

                assertTrue("$point produced $failure", failure is ReviewCommitInjectedFailure)
                assertEquals(beforeCount, database.couponDao().getAllCoupons().first().size)
                assertEquals(
                    "REVIEW_REQUIRED",
                    database.couponProcessingCandidateDao().get(sessionId, candidateId)?.status
                )
                assertTrue(
                    database.couponCandidateFieldEvidenceDao()
                        .getForCandidate(sessionId, candidateId)
                        .none { it.source == "USER" }
                )

                val committed = commit.commitReviewed(
                    sessionId,
                    candidateId,
                    coupon,
                    userEvidence(sessionId, candidateId, index)
                )
                val replay = commit.commitReviewed(
                    sessionId,
                    candidateId,
                    coupon,
                    userEvidence(sessionId, candidateId, index)
                )

                assertEquals(beforeCount + 1, database.couponDao().getAllCoupons().first().size)
                assertEquals(false, committed.alreadyCommitted)
                assertEquals(true, replay.alreadyCommitted)
                assertEquals(committed.couponId, replay.couponId)
                assertEquals(
                    "COMMITTED",
                    database.couponProcessingCandidateDao().get(sessionId, candidateId)?.status
                )
                val committedEvidence = database.couponCandidateFieldEvidenceDao()
                    .getForCandidate(sessionId, candidateId)
                assertTrue(committedEvidence.any { it.source == "USER" && it.status == "ACCEPTED" })
                assertTrue(
                    committedEvidence.filter { it.source in setOf("OCR", "VLM_VISUAL_STATE") }
                        .none { it.status == "ACCEPTED" }
                )
            }
        }

    @Test fun hybridCommitSettlesOnlyAfterSuccessfulSaveAndReplayKeepsResult() = runBlocking {
        val id = "review"
        database.seedHybridReview(id, pendingSave = true)
        val command = coupon(1).copy(expiryDate = null, expiryState = Coupon.ExpiryState.UNKNOWN)
        val sessions = database.couponProcessingSessionDao()
        val before = sessions.getById(id)
        val evidence = userEvidence(id, "saved", 1)
        val failure = runCatching {
            commit.commitReviewedForTest(id, "saved", command, evidence, ReviewCommitFailurePoint.AFTER_REPOSITORY_SAVE)
        }.exceptionOrNull()
        assertTrue(failure is ReviewCommitInjectedFailure)
        assertEquals(before, sessions.getById(id))
        assertTrue(database.couponDao().getAllCoupons().first().isEmpty())
        commit.commitReviewed(id, "saved", command, evidence)
        val settled = requireNotNull(sessions.getById(id))
        assertEquals("COMPLETED", settled.status)
        assertEquals(0, settled.reviewCandidateCount)
        assertEquals(1, settled.persistedCouponCount)
        assertTrue(commit.commitReviewed(id, "saved", command, evidence).alreadyCommitted)
        assertEquals(settled, sessions.getById(id))
        assertEquals(1, database.couponDao().getAllCoupons().first().size)
    }

    @Test fun correctedExpiryNeedsMatchingUserEvidenceAndRollsBackWithCommit() = runBlocking {
        insertReviewState("s", "c", 2)
        val corrected = coupon(2).copy(expiryDate = Date(1_910_000_000_000L))
        val picked = PickedExpiryCorrection("s", "c", 0, requireNotNull(corrected.expiryDate).time)
        val evidence = userEvidence("s", "c", 2)
        val userDate = evidence.single().copy(
            evidenceId = "picked", fieldType = "EXPIRY", proposedValue = picked.submittedMillis.toString()
        )
        for (row in listOf(userDate.copy(source = "OCR"), userDate.copy(proposedValue = "1"),
            userDate.copy(absenceState = "UNKNOWN"), userDate.copy(candidateId = "another"))) {
            assertTrue(runCatching { commit.commitReviewed("s", "c", corrected, evidence + row, picked) }.isFailure)
        }
        val failure = runCatching {
            commit.commitReviewedForTest("s", "c", corrected, evidence + userDate,
                ReviewCommitFailurePoint.AFTER_REPOSITORY_SAVE, picked)
        }.exceptionOrNull()
        assertTrue(failure is ReviewCommitInjectedFailure)
        assertTrue(database.couponDao().getAllCoupons().first().isEmpty())
        assertTrue(database.couponCandidateFieldEvidenceDao().getForCandidate("s", "c").none { it.source == "USER" })
    }

    private suspend fun insertReviewState(sessionId: String, candidateId: String, index: Int, sibling: Boolean = false) {
        if (!sibling) database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                sessionId = sessionId,
                sourceUri = "file://source",
                sourceType = "GALLERY",
                status = "REVIEW_REQUIRED",
                pipelineVersion = "candidate-v2",
                configuredMode = "AUTHORITATIVE_SINGLE",
                effectiveMode = "AUTHORITATIVE_SINGLE",
                rolloutMode = "AUTHORITATIVE_SINGLE",
                totalItems = 1,
                reviewCandidateCount = 1,
                sourceWidth = 100,
                sourceHeight = 100
            )
        )
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                CouponProcessingCandidate(
                    sessionId,
                    candidateId,
                    "REVIEW_REQUIRED",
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
            CouponCandidateBoundaryEvidence(
                evidenceId = "$sessionId:$candidateId:boundary",
                sessionId = sessionId,
                candidateId = candidateId,
                layoutRevision = 0,
                source = "USER_CROP",
                normalizedLeft = 0.1,
                normalizedTop = 0.1,
                normalizedRight = 0.9,
                normalizedBottom = 0.9,
                pixelLeft = 1,
                pixelTop = 1,
                pixelRight = 9,
                pixelBottom = 9,
                confidence = 1.0,
                status = "ACCEPTED"
            )
        )
        database.couponCandidateFieldEvidenceDao().insertAll(
            listOf(
                CouponCandidateFieldEvidence(
                    evidenceId = "$sessionId:$candidateId:raw",
                    sessionId = sessionId,
                    candidateId = candidateId,
                    fieldType = "RAW_CROP_OCR",
                    proposedValue = "Store Offer CODE$sessionId",
                    source = "OCR",
                    confidence = 1.0,
                    extractionStrategy = "test",
                    status = "ACCEPTED"
                ),
                CouponCandidateFieldEvidence(
                    evidenceId = "$sessionId:$candidateId:expiry",
                    sessionId = sessionId,
                    candidateId = candidateId,
                    fieldType = "EXPIRY",
                    proposedValue = (1_900_000_000_000L + index).toString(),
                    source = "OCR",
                    confidence = 1.0,
                    extractionStrategy = "test",
                    status = "ACCEPTED"
                )
            )
        )
    }

    private fun coupon(index: Int) = Coupon(
        storeName = "Store $index",
        description = "Offer $index",
        redeemCode = "CODE$index",
        expiryDate = Date(1_900_000_000_000L + index),
        imageUri = "file://crop",
        extractionSource = Coupon.ExtractionSource.USER_EDITED,
        codeState = Coupon.CodeState.PRESENT,
        expiryState = Coupon.ExpiryState.PRESENT
    )

    private fun userEvidence(sessionId: String, candidateId: String, index: Int) = listOf(
        CouponCandidateFieldEvidence(
            evidenceId = "$sessionId:$candidateId:user:$index",
            sessionId = sessionId,
            candidateId = candidateId,
            fieldType = "STORE",
            proposedValue = "Store $index",
            source = "USER",
            confidence = 1.0,
            extractionStrategy = "USER_REVIEW",
            status = "ACCEPTED"
        )
    )

    @Test fun missingExpiryAfterDatedSiblingPreservesTheRecordAndConflictsRollBack() = runBlocking {
        insertReviewState("grid", "a", 1)
        insertReviewState("grid", "b", 1, sibling = true)
        insertReviewState("grid", "c", 2, sibling = true)
        val sessions = database.couponProcessingSessionDao()
        sessions.update(requireNotNull(sessions.getById("grid")).copy(
            rolloutMode = "AUTHORITATIVE_REVIEW_ONLY", totalItems = 3, reviewCandidateCount = 3))
        val rich = coupon(1).copy(redeemCode = null, codeState = Coupon.CodeState.NOT_VISIBLE)
        val empty = rich.copy(expiryDate = null, expiryState = Coupon.ExpiryState.UNKNOWN)
        val id = commit.commitReviewed("grid", "a", rich, userEvidence("grid", "a", 1)).couponId
        assertEquals(id, commit.commitReviewed("grid", "b", empty, userEvidence("grid", "b", 1)).couponId)
        assertTrue(commit.commitReviewed("grid", "b", empty, userEvidence("grid", "b", 1)).alreadyCommitted)
        assertTrue(runCatching {
            commit.commitReviewed("grid", "c", rich.copy(expiryDate = coupon(2).expiryDate), userEvidence("grid", "c", 2))
        }.isFailure)
        assertEquals("REVIEW_REQUIRED", database.couponProcessingCandidateDao().get("grid", "c")?.status)
        assertEquals(rich.expiryDate, database.couponDao().getAllCoupons().first().single().expiryDate)
    }

    @Test fun datedSiblingEnrichesOneUndatedRecordAndReplayKeepsItsInstant() = runBlocking {
        insertReviewState("grid", "first", 1)
        insertReviewState("grid", "second", 1, sibling = true)
        val sessions = database.couponProcessingSessionDao()
        sessions.update(requireNotNull(sessions.getById("grid")).copy(
            rolloutMode = "AUTHORITATIVE_REVIEW_ONLY", totalItems = 2, reviewCandidateCount = 2))
        val dated = coupon(1).copy(redeemCode = null, codeState = Coupon.CodeState.NOT_VISIBLE)
        val undated = dated.copy(expiryDate = null, expiryState = Coupon.ExpiryState.UNKNOWN)
        suspend fun save(candidate: String, value: Coupon) =
            commit.commitReviewed("grid", candidate, value, userEvidence("grid", candidate, 1))
        val id = save("first", undated).couponId
        assertEquals(null, database.couponDao().getAllCoupons().first().single().expiryDate)
        assertEquals(id, save("second", dated).couponId)
        for ((candidate, value) in listOf("first" to undated, "second" to dated)) {
            val replay = save(candidate, value)
            assertTrue(replay.alreadyCommitted)
            assertEquals(id, replay.couponId)
        }
        val stored = database.couponDao().getAllCoupons().first().single()
        assertEquals(id, stored.id)
        assertEquals(dated.expiryDate, stored.expiryDate)
        assertEquals(Coupon.ExpiryState.PRESENT, stored.expiryState)
        assertEquals(1, sessions.getById("grid")?.persistedCouponCount)
    }
}
