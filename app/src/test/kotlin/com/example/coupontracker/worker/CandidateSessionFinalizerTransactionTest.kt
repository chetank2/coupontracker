package com.example.coupontracker.worker

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateSessionFinalizerTransactionTest {
    @Test
    fun `exhausted review candidate and committed peer settle atomically and idempotently`() = runTest {
        withDatabase { database ->
            insertSession(database, "session", CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, 2)
            database.couponProcessingCandidateDao().insertAll(
                listOf(
                    candidate("session", "active", "SELECTED", reason = TYPED_REASON),
                    candidate("session", "committed", "COMMITTED", couponId = 42L)
                )
            )
            val finalizer = finalizer(database)

            assertEquals(
                CandidateAttemptsExhaustedSettlement.REVIEW,
                finalizer.settleAttemptsExhausted("session", "active")
            )
            val reviewed = database.couponProcessingCandidateDao().get("session", "active")
            assertEquals("REVIEW_REQUIRED", reviewed?.status)
            assertEquals(TYPED_REASON, reviewed?.rejectionReason)
            assertEquals("REVIEW", reviewed?.bundleValidationDecision)
            assertNull(reviewed?.selectedCouponId)
            val committed = database.couponProcessingCandidateDao().get("session", "committed")
            assertEquals("COMMITTED", committed?.status)
            assertEquals(42L, committed?.selectedCouponId)
            val session = database.couponProcessingSessionDao().getById("session")
            assertEquals("REVIEW_REQUIRED", session?.status)
            assertEquals(1, session?.persistedCouponCount)
            assertEquals(1, session?.reviewCandidateCount)
            assertTrue(database.couponDao().getAllCoupons().first().isEmpty())

            assertEquals(
                CandidateAttemptsExhaustedSettlement.NO_OP,
                finalizer.settleAttemptsExhausted("session", "active")
            )
            assertEquals(
                reviewed,
                database.couponProcessingCandidateDao().get("session", "active")
            )
        }
    }

    @Test
    fun `exhausted settlement waits until every peer is settled`() = runTest {
        withDatabase { database ->
            insertSession(database, "session", CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, 2)
            database.couponProcessingCandidateDao().insertAll(
                listOf(
                    candidate("session", "first", "EXTRACTING"),
                    candidate("session", "peer", "SELECTED")
                )
            )
            val finalizer = finalizer(database)

            finalizer.settleAttemptsExhausted("session", "first")

            assertEquals(
                "EXTRACTING",
                database.couponProcessingSessionDao().getById("session")?.status
            )
            assertEquals(
                "REVIEW_REQUIRED",
                database.couponProcessingCandidateDao().get("session", "first")?.status
            )
        }
    }

    @Test
    fun `authoritative automatic modes review while shadow fails without Coupon writes`() = runTest {
        withDatabase { database ->
            listOf(
                CandidatePipelineMode.AUTHORITATIVE_SINGLE,
                CandidatePipelineMode.AUTHORITATIVE_MULTI
            ).forEachIndexed { index, mode ->
                val sessionId = "authoritative-$index"
                insertSession(database, sessionId, mode, 1)
                database.couponProcessingCandidateDao().insertAll(
                    listOf(candidate(sessionId, "candidate", "SELECTED"))
                )
                assertEquals(
                    CandidateAttemptsExhaustedSettlement.REVIEW,
                    finalizer(database).settleAttemptsExhausted(sessionId, "candidate")
                )
                assertEquals(
                    "REVIEW_REQUIRED",
                    database.couponProcessingSessionDao().getById(sessionId)?.status
                )
            }

            insertSession(database, "shadow", CandidatePipelineMode.SHADOW, 1)
            database.couponProcessingCandidateDao().insertAll(
                listOf(candidate("shadow", "candidate", "SELECTED"))
            )
            assertEquals(
                CandidateAttemptsExhaustedSettlement.SHADOW_FAILED,
                finalizer(database).settleAttemptsExhausted("shadow", "candidate")
            )
            assertEquals("FAILED", database.couponProcessingCandidateDao()
                .get("shadow", "candidate")?.status)
            assertEquals("COMPLETED", database.couponProcessingSessionDao()
                .getById("shadow")?.status)
            assertTrue(database.couponDao().getAllCoupons().first().isEmpty())
        }
    }

    private suspend fun insertSession(
        database: CouponDatabase,
        sessionId: String,
        mode: CandidatePipelineMode,
        totalItems: Int
    ) {
        database.couponProcessingSessionDao().insert(
            CouponProcessingSession(
                sessionId = sessionId,
                sourceType = "GALLERY",
                status = "EXTRACTING",
                rolloutMode = mode.name,
                effectiveMode = mode.name,
                totalItems = totalItems,
                lastCompletedStage = "CROPS_PERSISTED"
            )
        )
    }

    private fun candidate(
        sessionId: String,
        id: String,
        status: String,
        reason: String? = null,
        couponId: Long? = null
    ) = CouponProcessingCandidate(
        sessionId = sessionId,
        candidateId = id,
        status = status,
        rejectionReason = reason,
        selectedCouponId = couponId
    )

    private fun finalizer(database: CouponDatabase) = CandidateSessionFinalizer(
        database,
        database.couponProcessingSessionDao(),
        database.couponProcessingCandidateDao(),
        database.couponProcessingStageLeaseDao()
    )

    private suspend fun withDatabase(block: suspend (CouponDatabase) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            block(database)
        } finally {
            database.close()
        }
    }

    private companion object {
        const val TYPED_REASON = "VLM_MALFORMED_RESPONSE:JSON_OBJECT_INVALID"
    }
}
