package com.example.coupontracker.ui.activity

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.lifecycleScope
import com.example.coupontracker.ui.navigation.AppNavigation
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import com.example.coupontracker.util.ThemeManager
import com.example.coupontracker.util.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.example.coupontracker.extraction.capture.CouponExternalIntentOwner
import com.example.coupontracker.extraction.capture.ExternalCouponIntent

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val TAG = "MainActivity"

    // Reference to the NavController for navigation from non-composable functions
    private var navControllerRef: NavController? = null

    @Inject
    lateinit var themeManager: ThemeManager

    @Inject
    lateinit var externalIntentOwner: CouponExternalIntentOwner

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "MainActivity onCreate started")
        setContent {
            // Collect the current theme mode
            val themeMode by themeManager.themeMode.collectAsState(initial = ThemeMode.SYSTEM)

            CouponTrackerTheme(themeMode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()

                    // Store the NavController for use in handleSharedContent
                    navControllerRef = navController

                    AppNavigation(navController = navController)
                }
            }
        }

        // Android restores the existing navigation state after recreation. Replaying the
        // launch intent here would enqueue the same image a second time.
        if (savedInstanceState == null) {
            handleSharedContent(intent)
        }

        Log.d(TAG, "MainActivity onCreate completed successfully")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSharedContent(intent)
    }

    private fun handleSharedContent(intent: Intent) {
        lifecycleScope.launch {
            when (val accepted = externalIntentOwner.accept(intent)) {
                is ExternalCouponIntent.CouponDeepLink ->
                    navControllerRef?.navigate(Screen.CouponDetail.createRoute(accepted.couponId)) {
                        launchSingleTop = true
                    }
                is ExternalCouponIntent.SharedText -> {
                    navControllerRef?.navigate(
                        Screen.ManualEntryWithCode.createRoute(accepted.text)
                    )
                }
                is ExternalCouponIntent.MediaBatch -> {
                    val route = if (accepted.itemCount == 1) {
                        Screen.Scanner.createRoute(accepted.batchId)
                    } else {
                        Screen.BatchScanner.createRoute(accepted.batchId)
                    }
                    navControllerRef?.navigate(route) { launchSingleTop = true }
                }
                ExternalCouponIntent.None -> Unit
            }
        }
    }

    companion object {
        const val EXTRA_COUPON_ID = "couponId"
    }
}
