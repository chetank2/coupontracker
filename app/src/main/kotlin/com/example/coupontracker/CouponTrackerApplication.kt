package com.example.coupontracker

import android.app.Application
import android.app.ActivityManager
import android.os.Build
import android.os.Process
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.example.coupontracker.runtime.AppStartupCoordinator
import com.example.coupontracker.runtime.AppProcessPolicy
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Provider

@HiltAndroidApp
class CouponTrackerApplication : Application(), Configuration.Provider {
    @Inject
    lateinit var workerFactoryProvider: Provider<HiltWorkerFactory>

    @Inject
    lateinit var startupCoordinatorProvider: Provider<AppStartupCoordinator>

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactoryProvider.get())
            .build()

    override fun onCreate() {
        super.onCreate()
        if (AppProcessPolicy.isGemmaProcess(currentProcessName())) return
        val startupCoordinator = startupCoordinatorProvider.get()
        runBlocking { startupCoordinator.startFoundational() }
        startupScope.launch { startupCoordinator.startOptional() }
    }

    private fun currentProcessName(): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        getProcessName()
    } else {
        val pid = Process.myPid()
        (getSystemService(ACTIVITY_SERVICE) as? ActivityManager)
            ?.runningAppProcesses
            ?.firstOrNull { it.pid == pid }
            ?.processName
    }

    companion object {
        const val REMINDER_CHANNEL_ID = "coupon_reminders"
    }
}
