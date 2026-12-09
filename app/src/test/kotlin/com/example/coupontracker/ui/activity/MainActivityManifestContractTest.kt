package com.example.coupontracker.ui.activity

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MainActivityManifestContractTest {
    @Test
    fun `main activity is single top so a warm share is delivered to onNewIntent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val activity = context.packageManager.getActivityInfo(
            ComponentName(context, MainActivity::class.java),
            0
        )

        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, activity.launchMode)
    }
}
