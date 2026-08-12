package com.example.coupontracker.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CandidateStageLeaseDaoTest {
    private lateinit var database: CouponDatabase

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
    fun `only one delivery claims a live session stage and stale stage is recoverable`() = runTest {
        val dao = database.couponProcessingSessionDao()
        dao.insert(
            CouponProcessingSession(
                sessionId = "session",
                sourceType = "GALLERY",
                status = "AWAITING_LAYOUT",
                lastCompletedStage = "SOURCE_NORMALIZED",
                updatedAt = 100L
            )
        )

        assertEquals(1, claimLayout(dao, now = 1_000L, staleBefore = 0L))
        assertEquals(0, claimLayout(dao, now = 1_001L, staleBefore = 999L))
        assertEquals(1, claimLayout(dao, now = 2_000L, staleBefore = 1_000L))
    }

    @Test
    fun `only one delivery claims candidate extraction and stale claim is recoverable`() = runTest {
        val dao = database.couponProcessingCandidateDao()
        dao.insertAll(
            listOf(
                CouponProcessingCandidate(
                    sessionId = "session",
                    candidateId = "candidate",
                    status = "SELECTED",
                    updatedAt = 100L
                )
            )
        )

        assertEquals(1, dao.claimExtraction("session", "candidate", 1_000L, 0L))
        assertEquals(0, dao.claimExtraction("session", "candidate", 1_001L, 999L))
        assertEquals(1, dao.claimExtraction("session", "candidate", 2_000L, 1_000L))
    }

    private suspend fun claimLayout(
        dao: CouponProcessingSessionDao,
        now: Long,
        staleBefore: Long
    ): Int = dao.claimStage(
        sessionId = "session",
        readyStatus = "AWAITING_LAYOUT",
        readyStages = listOf("SOURCE_NORMALIZED", "LAYOUT_RETRY_PENDING"),
        runningStatus = "AWAITING_LAYOUT",
        runningStage = "LAYOUT_RUNNING",
        now = now,
        staleBefore = staleBefore
    )
}
