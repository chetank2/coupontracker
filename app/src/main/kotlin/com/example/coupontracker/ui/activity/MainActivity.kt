package com.example.coupontracker.ui.activity

import androidx.compose.runtime.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import com.example.coupontracker.ui.navigation.AppNavigation
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import com.example.coupontracker.util.ThemeManager
import com.example.coupontracker.util.ThemeMode
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.example.coupontracker.extraction.capture.CouponExternalIntentOwner
import com.example.coupontracker.extraction.capture.ExternalCouponIntent

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val TAG = "MainActivity"

    private var shareFailed by mutableStateOf(false)
    private val navigationReady = CompletableDeferred<NavController>()

    @Inject
    lateinit var themeManager: ThemeManager

    @Inject
    lateinit var externalIntentOwner: CouponExternalIntentOwner

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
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

                    AppNavigation(navController = navController)
                    if (shareFailed) ShareFailureDialog { shareFailed = false }
                    LaunchedEffect(navController) {
                        navController.currentBackStackEntryFlow.first()
                        navigationReady.complete(navController)
                    }
                }
            }
        }

        // The durable intake/coordinator boundary owns replay idempotency by source hash.
        // Always deliver the current launch Intent so a restored foreground share cannot
        // be mistaken for navigation-state restoration and silently skipped.
        handleSharedContent(intent)

        Log.d(TAG, "MainActivity onCreate completed successfully")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSharedContent(intent)
    }

    private fun handleSharedContent(intent: Intent) {
        val isShare = intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE
        shareFailed = false
        val submission = try {
            externalIntentOwner.submit(intent)
        } catch (_: RuntimeException) {
            shareFailed = true
            return
        }
        lifecycleScope.launch {
            when (val accepted = submission.await()) {
                is ExternalCouponIntent.CouponDeepLink -> navigateWhenReady(
                    Screen.CouponDetail.createRoute(accepted.couponId), singleTop = true
                )
                is ExternalCouponIntent.SharedText -> navigateWhenReady(
                    Screen.ManualEntryWithCode.createRoute(accepted.text)
                )
                is ExternalCouponIntent.MediaBatch -> {
                    val route = accepted.processingSessionId?.let {
                        Screen.CandidateSession.createRoute(it)
                    } ?: if (accepted.itemCount == 1) {
                        Screen.Scanner.createRoute(accepted.batchId)
                    } else {
                        Screen.BatchScanner.createRoute(accepted.batchId)
                    }
                    navigateWhenReady(route, singleTop = true)
                }
                is ExternalCouponIntent.Failed, ExternalCouponIntent.None -> shareFailed = showShareFailure(accepted, isShare)
            }
        }
    }

    private suspend fun navigateWhenReady(route: String, singleTop: Boolean = false) {
        val controller = navigationReady.await()
        lifecycle.withStarted {
            controller.navigate(route) { launchSingleTop = singleTop }
        }
    }

    companion object {
        const val EXTRA_COUPON_ID = "couponId"
    }
}

internal fun showShareFailure(delivery: ExternalCouponIntent, isShare: Boolean) =
    delivery is ExternalCouponIntent.Failed || (isShare && delivery == ExternalCouponIntent.None)

@Composable
internal fun ShareFailureDialog(dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Couldn’t open the share") },
        text = { Text("Share it again from the original app or add the coupon manually in the Vault.") },
        confirmButton = { TextButton(onClick = dismiss) { Text("Dismiss") } },
    )
}
