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
    fun `deadline settles all and only authoritative candidate modes`() = runTest {
        val sessions = database.couponProcessingSessionDao()
        val authoritative = listOf(
            "AUTHORITATIVE_REVIEW_ONLY",
            "AUTHORITATIVE_SINGLE",
            "AUTHORITATIVE_MULTI"
        )
        authoritative.forEach { mode ->
            sessions.insert(
                session(mode, "candidate-v2", "EXTRACTING", updatedAt = 100L).copy(
                    effectiveMode = mode
                )
            )
        }
        sessions.insert(
            session("shadow", "candidate-v2", "EXTRACTING", updatedAt = 100L).copy(
                effectiveMode = "SHADOW"
            )
        )
        sessions.insert(
            session("legacy", "legacy-v1", "RUNNING", updatedAt = 100L).copy(
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY"
            )
        )

        authoritative.forEach { mode ->
            assertEquals(
                1,
                sessions.settleTerminalIfNoLiveLease(
                    mode, 0, "FAILED", "DEADLINE", "deadline", "SESSION_DEADLINE", 1_000L
                )
            )
            assertEquals("FAILED", sessions.getById(mode)?.status)
        }
        assertEquals(
            0,
            sessions.settleTerminalIfNoLiveLease(
                "shadow", 0, "FAILED", "DEADLINE", "deadline", "SESSION_DEADLINE", 1_000L
            )
        )
        assertEquals(
            0,
            sessions.settleTerminalIfNoLiveLease(
                "legacy", 0, "FAILED", "DEADLINE", "deadline", "SESSION_DEADLINE", 1_000L
            )
        )
        assertEquals("EXTRACTING", sessions.getById("shadow")?.status)
        assertEquals("RUNNING", sessions.getById("legacy")?.status)
    }

    @Test
    fun `deadline cannot replace review outcome or cross a revision`() = runTest {
        val sessions = database.couponProcessingSessionDao()
        sessions.insert(
            session("review", "candidate-v3", "REVIEW_REQUIRED", updatedAt = 100L).copy(
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
                layoutRevision = 2
            )
        )
        assertEquals(0, sessions.settleTerminalIfNoLiveLease(
            "review", 2, "FAILED", "DEADLINE", "deadline", "SESSION_DEADLINE", 1_000L
        ))
        assertEquals(0, sessions.settleTerminalIfNoLiveLease(
            "review", 1, "FAILED", "DEADLINE", "deadline", "SESSION_DEADLINE", 1_000L
        ))
        assertEquals("REVIEW_REQUIRED", sessions.getById("review")?.status)
    }

    @Test
    fun `candidate retry and dismiss actions are typed no ops for legacy rows`() = runTest {
        val sessions = database.couponProcessingSessionDao()
        sessions.insert(
            session("legacy-review", "legacy-v1", "FAILED", updatedAt = 100L).copy(
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY"
            )
        )

        assertEquals(0, sessions.retryLayoutCas("legacy-review", 0, 200L))
        assertEquals(0, sessions.dismissFromHome("legacy-review", 200L))
        val unchanged = requireNotNull(sessions.getById("legacy-review"))
        assertEquals("FAILED", unchanged.status)
        assertEquals(0, unchanged.layoutRevision)
        assertNull(unchanged.homeDismissedAt)
        assertEquals(100L, unchanged.updatedAt)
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
