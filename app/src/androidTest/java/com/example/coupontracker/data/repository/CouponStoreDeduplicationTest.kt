package com.example.coupontracker.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.CouponDedupUtils
import io.mockk.mockk
import io.mockk.verify
import java.util.Date
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CouponStoreDeduplicationTest {
    @Test
    fun sharedCodeUpdatesOnlyTheMatchingStoreEvenWhenAnotherStoreIsNewer() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), CouponDatabase::class.java
        ).build()
        try {
            val dao = db.couponDao()
            val scheduler = mockk<CouponReminderScheduler>(relaxed = true)
            val repository = CouponRepositoryImpl(dao, scheduler)
            suspend fun save(coupon: Coupon) = repository.saveOrMergeCoupon(
                coupon, CouponDedupUtils.normalizeDescription(coupon.description), null, null
            )

            val first = Coupon(
                storeName = "North", description = "First offer", redeemCode = "SAVE20",
                imageUri = null, updatedAt = Date(1), createdAt = Date(1)
            )
            val second = first.copy(
                storeName = "South", description = "Second offer", updatedAt = Date(2),
                expiryDate = Date(System.currentTimeMillis() + 86_400_000L), reminderLeadTimeMinutes = 60
            )
            val north = save(first)
            val south = save(second)
            assertTrue(north > 0 && south > 0 && north != south)
            val untouched = requireNotNull(dao.getCouponById(south))
            assertEquals(south, dao.findByRedeemCode("save20")?.id)
            assertEquals("First offer", dao.getCouponById(north)?.description)

            assertEquals(north, save(first.copy(description = "Changed offer", redeemCode = "save20")))
            assertEquals("Changed offer", dao.getCouponById(north)?.description)
            assertEquals(untouched, dao.getCouponById(south))
            assertEquals(2, dao.getAllCoupons().first().size)
            verify(exactly = 1) { scheduler.schedule(match { it.id == south }, any()) }
            verify(exactly = 0) { scheduler.cancel(south) }
            verify(exactly = 1) { scheduler.cancel(north) }
        } finally {
            db.close()
        }
    }
}
