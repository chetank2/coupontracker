package com.example.coupontracker.work

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.test.filters.SdkSuppress
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.example.coupontracker.R
import com.example.coupontracker.data.local.CouponDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.runtime.NotificationStartupSubsystem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CouponReminderWorkerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val dao = mockk<CouponDao>()
    private val now = System.currentTimeMillis()
    private val nearby = Coupon(
        id = 101, storeName = "Nearby", description = "10% off",
        expiryDate = Date(now + TimeUnit.HOURS.toMillis(12)),
        redeemCode = null, imageUri = null,
        reminderDate = Date(now - 60_000), reminderLeadTimeMinutes = 1440
    )

    @Before
    fun setup() {
        runBlocking { NotificationStartupSubsystem(context).initialize() }
        clearTestNotifications()
        coEvery { dao.getCouponsExpiringBetween(any(), any()) } returns listOf(nearby)
    }

    @After
    fun clearTestNotifications() {
        manager.cancel(101)
        manager.cancel(102)
        runBlocking {
            withTimeout(5000) {
                while (testNotifications().isNotEmpty()) delay(50)
            }
        }
    }

    private fun testNotifications() = manager.activeNotifications.filter { it.id == 101 || it.id == 102 }

    @Test
    fun noIdRetainsBootSweep() = runBlocking {
        runWorker(Data.EMPTY)
        coVerify(exactly = 0) { dao.getCouponById(any()) }
        coVerify { dao.getCouponsExpiringBetween(any(), any()) }
        assertOnlyNotification(nearby)
    }

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun deniedPermissionSkipsDeliveryWithoutRetry() = runBlocking {
        val denied = object : ContextWrapper(context) {
            override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
                if (permission == Manifest.permission.POST_NOTIFICATIONS) PackageManager.PERMISSION_DENIED
                else super.checkPermission(permission, pid, uid)
        }
        runWorker(Data.EMPTY, denied)
        delay(500)
        assertTrue(testNotifications().isEmpty())
    }

    @Test
    fun disabledPreferenceSkipsDeliveryWithoutRetry() = runBlocking {
        val settings = mockk<SharedPreferences>()
        every { settings.getBoolean("notifications_enabled", true) } returns false
        val disabled = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "coupon_settings") settings else super.getSharedPreferences(name, mode)
        }
        runWorker(Data.EMPTY, disabled)
        delay(500)
        assertTrue(testNotifications().isEmpty())
    }

    @Test
    fun threeDayReminder() = verifyScheduledReminder(3)

    @Test
    fun sevenDayReminder() = verifyScheduledReminder(7)

    private fun verifyScheduledReminder(days: Int) = runBlocking {
        val lead = days * 1440
        val target = nearby.copy(
            id = 102, storeName = "Target", reminderLeadTimeMinutes = lead,
            expiryDate = Date(now + TimeUnit.DAYS.toMillis(days.toLong()) - 60_000)
        )
        coEvery { dao.getCouponById(target.id) } returns target
        runWorker(CouponReminderWorker.inputData(target.id, lead))
        coVerify(exactly = 1) { dao.getCouponById(target.id) }
        coVerify(exactly = 0) { dao.getCouponsExpiringBetween(any(), any()) }
        assertOnlyNotification(target)
    }

    @Test
    fun invalidOrStaleTargetNeverFallsBackToNearbyCoupon() = runBlocking {
        runWorker(CouponReminderWorker.inputData(0, 1440))
        runWorker(workDataOf(CouponReminderWorker.KEY_COUPON_ID to "invalid"))
        coVerify(exactly = 0) { dao.getCouponById(any()) }
        val target = nearby.copy(id = 102, storeName = "Target")
        val input = CouponReminderWorker.inputData(target.id, 1440)
        for (row in listOf(
            null, target.copy(reminderDate = null), target.copy(reminderLeadTimeMinutes = null),
            target.copy(reminderLeadTimeMinutes = 60), target.copy(expiryDate = null),
            target.copy(expiryDate = Date(now - 1000)), target.copy(reminderDate = Date(now + 60_000))
        )) {
            coEvery { dao.getCouponById(target.id) } returns row
            runWorker(input)
        }
        coVerify(exactly = 0) { dao.getCouponsExpiringBetween(any(), any()) }
        delay(500)
        assertTrue(testNotifications().isEmpty())
    }

    private suspend fun assertOnlyNotification(coupon: Coupon) {
        withTimeout(5000) {
            while (testNotifications().isEmpty()) delay(50)
        }
        val posted = testNotifications().single()
        assertEquals(coupon.id.hashCode(), posted.id)
        assertEquals(
            context.getString(R.string.notification_coupon_reminder_title, coupon.storeName),
            posted.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        )
    }

    private suspend fun runWorker(input: Data, workerContext: Context = context) {
        val worker = TestListenableWorkerBuilder<CouponReminderWorker>(context)
            .setInputData(input)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ) = CouponReminderWorker(workerContext, workerParameters, dao)
            })
            .build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
    }
}
