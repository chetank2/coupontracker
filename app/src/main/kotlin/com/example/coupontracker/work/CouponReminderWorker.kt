package com.example.coupontracker.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.coupontracker.CouponTrackerApplication
import com.example.coupontracker.R
import com.example.coupontracker.data.local.CouponDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.activity.MainActivity
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.Date
import java.util.concurrent.TimeUnit

@HiltWorker
class CouponReminderWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val couponDao: CouponDao
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val now = Date()
            if (KEY_COUPON_ID in inputData.keyValueMap) {
                val id = inputData.getLong(KEY_COUPON_ID, 0L)
                if (id <= 0) return Result.success()
                val coupon = couponDao.getCouponById(id) ?: return Result.success()
                val lead = coupon.reminderLeadTimeMinutes ?: return Result.success()
                val reminder = coupon.reminderDate ?: return Result.success()
                val expiry = coupon.expiryDate ?: return Result.success()
                if (lead <= 0 || reminder > now || expiry <= now) return Result.success()
                if (KEY_COUPON_LEAD_TIME_MINUTES in inputData.keyValueMap &&
                    inputData.getInt(KEY_COUPON_LEAD_TIME_MINUTES, 0) != lead
                ) return Result.success()
                postNotification(coupon)
            } else {
                // Boot recovery has no target and retains its bounded expiry sweep.
                val endWindow = Date(now.time + TimeUnit.HOURS.toMillis(48))
                couponDao.getCouponsExpiringBetween(now, endWindow).forEach { coupon ->
                    if (shouldNotify(coupon, now)) postNotification(coupon)
                }
            }

            Result.success()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to execute coupon reminder worker", t)
            Result.retry()
        }
    }

    private fun shouldNotify(coupon: Coupon, now: Date): Boolean {
        val expiry = coupon.expiryDate ?: return false
        val leadTimeMinutes = coupon.reminderLeadTimeMinutes ?: return false
        val millisUntilExpiry = expiry.time - now.time
        if (millisUntilExpiry <= 0) {
            return false
        }

        val leadTimeMillis = TimeUnit.MINUTES.toMillis(leadTimeMinutes.toLong())
        return millisUntilExpiry <= leadTimeMillis
    }

    private fun postNotification(coupon: Coupon) {
        val context = applicationContext
        val notificationsEnabled = context
            .getSharedPreferences("coupon_settings", Context.MODE_PRIVATE)
            .getBoolean("notifications_enabled", true)
        if (!notificationsEnabled) {
            Log.d(TAG, "Notifications disabled; skipping reminder for coupon ${coupon.id}")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
        ) return

        val notificationManager = NotificationManagerCompat.from(context)
        if (!notificationManager.areNotificationsEnabled()) {
            Log.d(TAG, "System notifications disabled; skipping reminder for coupon ${coupon.id}")
            return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_COUPON_ID, coupon.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId(coupon),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = context.getString(
            R.string.notification_coupon_reminder_body,
            coupon.description
        )

        val notification = NotificationCompat.Builder(context, CouponTrackerApplication.REMINDER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                context.getString(
                    R.string.notification_coupon_reminder_title,
                    coupon.storeName
                )
            )
            .setContentText(contentText)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .build()

        try {
            notificationManager.notify(notificationId(coupon), notification)
        } catch (_: SecurityException) {
            // Permission can be revoked after the check. Retrying cannot restore it.
            Log.d(TAG, "Permission denied while posting a coupon reminder")
        }
    }

    private fun notificationId(coupon: Coupon): Int = coupon.id.hashCode()

    companion object {
        private const val TAG = "CouponReminderWorker"
        const val KEY_COUPON_ID = "coupon_id"
        const val KEY_COUPON_LEAD_TIME_MINUTES = "coupon_lead_time_minutes"

        fun inputData(couponId: Long, leadTimeMinutes: Int) = workDataOf(
            KEY_COUPON_ID to couponId,
            KEY_COUPON_LEAD_TIME_MINUTES to leadTimeMinutes
        )
    }
}
