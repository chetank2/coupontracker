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

@RunWith(RobolectricTestRunner::class)
class CouponIntakeDaoTest {
    private lateinit var database: CouponDatabase

    @Before fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), CouponDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After fun tearDown() = database.close()

    @Test fun `durable batch is claimed exactly once and items retain order`() = runTest {
        val dao = database.couponIntakeDao()
        dao.insertBatch(CouponIntakeBatch("batch", "BATCH", "READY", 2, readyItemCount = 2, createdAt = 1L))
        dao.insertItem(CouponIntakeItem("batch", "b", 1, "source-b", "durable-b", "image/png", "IMAGE", "BATCH", "READY", createdAt = 1L))
        dao.insertItem(CouponIntakeItem("batch", "a", 0, "source-a", "durable-a", "image/jpeg", "IMAGE", "BATCH", "READY", createdAt = 1L))

        assertEquals(1, dao.claimCas("batch", "one", 2L, 20L))
        assertEquals(0, dao.claimCas("batch", "two", 3L, 21L))
        assertEquals(1, dao.claimCas("batch", "three", 20L, 40L))
        assertEquals(listOf("a", "b"), dao.getItems("batch").map { it.itemId })
        assertEquals("CLAIMED", dao.getBatch("batch")?.status)
        assertEquals(2, dao.getBatch("batch")?.attempt)
    }

    @Test fun repeatedSharesCanLinkToOneSession() = runTest {
        val dao = database.couponIntakeDao()
        for (batchId in listOf("first", "replay")) {
            dao.insertBatch(CouponIntakeBatch(batchId, "SHARE_INTENT", "READY", 1, createdAt = 1L))
            dao.insertItem(
                CouponIntakeItem(batchId, "image", 0, "uri", mediaKind = "IMAGE",
                    sourceType = "SHARE_INTENT", status = "READY", createdAt = 1L)
            )
            assertEquals(1, dao.claimCas(batchId, "owner", 2L, 10L))
            assertEquals(1, dao.linkSessionOwned(batchId, "image", "same-session", "owner", 3L))
            assertEquals("same-session", dao.getItems(batchId).single().sessionId)
        }
    }
}
