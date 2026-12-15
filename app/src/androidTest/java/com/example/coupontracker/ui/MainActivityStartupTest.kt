package com.example.coupontracker.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.hilt.work.HiltWorkerFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.R
import com.example.coupontracker.extraction.CandidatePipelineInstrumentationSupport
import com.example.coupontracker.ui.activity.MainActivity
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

@HiltAndroidTest
class MainActivityStartupTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createEmptyComposeRule()
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Test
    fun vaultResolvesAfterLaunchRecreationRelaunchAndMissingCoupon() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("Isolated QA application only", target.packageName == "com.example.coupontracker.vaultqa")
        hilt.inject()
        CandidatePipelineInstrumentationSupport.ensureWorkManagerInitialized(target, workerFactory)
        val prefs = target.getSharedPreferences("coupon_tracker_prefs", Context.MODE_PRIVATE)
        val key = "onboarding_completed"
        val original = if (prefs.contains(key)) prefs.getBoolean(key, false) else null
        try {
            assertTrue(prefs.edit().putBoolean(key, true).commit())
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                awaitVault(target)
                scenario.recreate()
                awaitVault(target)
            }
            ActivityScenario.launch(MainActivity::class.java).use { awaitVault(target) }

            val missing = Intent(target, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_COUPON_ID, Long.MAX_VALUE)
            ActivityScenario.launch<MainActivity>(missing).use {
                awaitDisplayed(hasText("Coupon unavailable"))
                compose.onNodeWithContentDescription(target.getString(R.string.edit_coupon)).assertDoesNotExist()
                compose.onNodeWithContentDescription(target.getString(R.string.ticket_wallet_more_coupon_actions))
                    .assertDoesNotExist()
                compose.onNodeWithText(target.getString(R.string.coupon_mark_used)).assertDoesNotExist()
                compose.onNodeWithText(target.getString(R.string.coupon_used_again)).assertDoesNotExist()
                compose.onNodeWithText("Go back").assertIsDisplayed().performClick()
                awaitVault(target)
                compose.onNodeWithText("Coupon unavailable").assertDoesNotExist()
            }
        } finally {
            val editor = prefs.edit()
            if (original == null) editor.remove(key) else editor.putBoolean(key, original)
            assertTrue(editor.commit())
        }
    }

    private fun awaitVault(target: Context) {
        awaitDisplayed(hasText("Active ", substring = true) and isSelected())
        compose.onNodeWithText("In queue ", substring = true).assertExists()
        compose.onNodeWithText("History ", substring = true).assertExists()
        val label = target.getString(R.string.ticket_wallet_view_coupon)
        val ticket = SemanticsMatcher("View coupon action") {
            it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == label
        }
        awaitDisplayed(hasText("No active coupons") or ticket)
    }

    private fun awaitDisplayed(matcher: SemanticsMatcher) {
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodes(matcher).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        compose.onAllNodes(matcher)[0].assertIsDisplayed()
    }
}
