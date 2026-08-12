package com.example.coupontracker.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.usecase.ReconcileStaleLegacySessionsUseCase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LegacySessionReconciliationDaoTest {
    private lateinit var database: CouponDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `only stale running legacy sessions fail and coupons remain unchanged`() = runTest {
        val sessions = database.couponProcessingSessionDao()
        sessions.insert(session("stale-legacy", "legacy-v1", "RUNNING", updatedAt = 100L))
        sessions.insert(session("fresh-legacy", "legacy-v1", "RUNNING", updatedAt = 900L))
        sessions.insert(session("terminal-legacy", "legacy-v1", "COMPLETED", updatedAt = 100L, completedAt = 200L))
        sessions.insert(session("candidate-lease", "candidate-v1", "RUNNING", updatedAt = 100L))

        val couponId = database.couponDao().insertCoupon(
            Coupon(
                storeName = "Existing",
                description = "Must remain unchanged",
                redeemCode = null,
                imageUri = null
            )
        )
        val couponsBefore = database.couponDao().getAllCoupons().first()

        val firstCount = reconcile(sessions, now = 1_000L, staleBefore = 500L)
        val secondCount = reconcile(sessions, now = 1_001L, staleBefore = 500L)

        assertEquals(1, firstCount)
        assertEquals(0, secondCount)
        sessions.getById("stale-legacy")!!.let { stale ->
            assertEquals("FAILED", stale.status)
            assertEquals("LEGACY_SESSION_TIMEOUT", stale.failureCode)
            assertEquals("LEGACY_STALE_RECONCILED", stale.lastCompletedStage)
            assertEquals(1_000L, stale.completedAt)
        }
        assertEquals("RUNNING", sessions.getById("fresh-legacy")!!.status)
        assertEquals("COMPLETED", sessions.getById("terminal-legacy")!!.status)
        assertEquals("RUNNING", sessions.getById("candidate-lease")!!.status)
        assertNull(sessions.getById("candidate-lease")!!.failureCode)

        val couponsAfter = database.couponDao().getAllCoupons().first()
        assertEquals(couponsBefore, couponsAfter)
        assertEquals(couponId, couponsAfter.single().id)
    }

    @Test
    fun `review deadline fails only the matching active review session`() = runTest {
        val sessions = database.couponProcessingSessionDao()
        sessions.insert(
            session("review", "candidate-v2", "EXTRACTING", updatedAt = 100L).copy(
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY"
            )
        )
        sessions.insert(
            session("shadow", "candidate-v2", "EXTRACTING", updatedAt = 100L).copy(
                effectiveMode = "SHADOW"
            )
        )

        assertEquals(1, sessions.failReviewSessionAtDeadline("review", 1_000L))
        assertEquals(0, sessions.failReviewSessionAtDeadline("review", 1_001L))
        assertEquals("FAILED", sessions.getById("review")?.status)
        assertEquals(
            "CANDIDATE_SESSION_DEADLINE_EXCEEDED",
            sessions.getById("review")?.failureCode
        )
        assertEquals("EXTRACTING", sessions.getById("shadow")?.status)
    }

    private suspend fun reconcile(
        dao: CouponProcessingSessionDao,
        now: Long,
        staleBefore: Long
    ): Int = dao.failStaleLegacySessions(
        legacyPipelineVersion = ReconcileStaleLegacySessionsUseCase.LEGACY_PIPELINE_VERSION,
        runningStatus = ReconcileStaleLegacySessionsUseCase.RUNNING_STATUS,
        failedStatus = ReconcileStaleLegacySessionsUseCase.FAILED_STATUS,
        failureCode = ReconcileStaleLegacySessionsUseCase.FAILURE_CODE,
        failureReason = ReconcileStaleLegacySessionsUseCase.FAILURE_REASON,
        reconciledStage = ReconcileStaleLegacySessionsUseCase.RECONCILED_STAGE,
        staleBefore = staleBefore,
        now = now
    )

    private fun session(
        id: String,
        pipelineVersion: String,
        status: String,
        updatedAt: Long,
        completedAt: Long? = null
    ) = CouponProcessingSession(
        sessionId = id,
        sourceType = "GALLERY",
        status = status,
        pipelineVersion = pipelineVersion,
        lastCompletedStage = if (pipelineVersion == "legacy-v1") "LEGACY_EXTRACTION" else "LAYOUT_RUNNING",
        createdAt = updatedAt,
        updatedAt = updatedAt,
        completedAt = completedAt
    )
}
