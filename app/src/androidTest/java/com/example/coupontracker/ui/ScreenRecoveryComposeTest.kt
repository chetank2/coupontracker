package com.example.coupontracker.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.activity.ShareFailureDialog
import com.example.coupontracker.ui.components.*
import com.example.coupontracker.ui.details.DetailRecovery
import com.example.coupontracker.ui.screen.BatchSaveFeedback
import com.example.coupontracker.ui.settings.BackupFeedback
import com.example.coupontracker.ui.settings.SettingsViewModel
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@Composable
internal fun RecoverySample(dark: Boolean, content: @Composable () -> Unit) {
    CouponTrackerTheme(darkTheme = dark) {
        val density = Density(LocalDensity.current.density, if (dark) 1.6f else 1f)
        CompositionLocalProvider(LocalDensity provides density) {
            Surface(Modifier.testTag("recovery").fillMaxSize()) { content() }
        }
    }
}

internal fun ComposeContentTestRule.recordState(name: String) {
    val image = onNodeWithTag("recovery").captureToImage().asAndroidBitmap()
    val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
    File(cache, "recovery-$name.png").outputStream().use {
        assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
    }
}

@SdkSuppress(minSdkVersion = 28)
class ScreenRecoveryComposeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun failedReadOffersRetryAndMissingCouponOffersOnlyBack() {
        var read by mutableStateOf<ScreenRead<Coupon?>>(ScreenRead.Loading)
        var back = 0
        var retries = 0
        compose.setContent {
            RecoverySample(dark = read is ScreenRead.Loaded) {
                DetailRecovery(read, retry = { retries++; read = ScreenRead.Loaded(null) }, back = { back++ })
            }
        }
        compose.onNodeWithText("Loading coupon details…").assertIsDisplayed()
        compose.runOnIdle { read = ScreenRead.Failed }
        compose.onNodeWithText("Couldn’t load coupon details").assertIsDisplayed()
        compose.recordState("read-error")
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText("Coupon unavailable").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.recordState("missing-large")
        compose.onNodeWithText("Go back").performClick()
        compose.runOnIdle { assertEquals(1, retries); assertEquals(1, back) }
    }

    @Test fun cancelledPickerAndBackupFeedbackNeverTriggerRestore() {
        val choice = FileChoice()
        var opens = 0
        var writes = 0
        var state by mutableStateOf<SettingsViewModel.BackupState>(SettingsViewModel.BackupState.Idle)
        choice.open {
            if (++opens == 1) throw SecurityException("content://private")
            choice.receive<String>(null) { writes++ }
        }
        compose.setContent {
            RecoverySample(dark = true) {
                Column {
                    FileFeedback(choice)
                    BackupFeedback(state)
                }
            }
        }
        compose.onNodeWithText("Files couldn’t open").assertIsDisplayed()
        compose.recordState("files-large")
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText("No file selected").assertIsDisplayed()
        compose.onNodeWithText("Dismiss").performClick()
        compose.runOnIdle { state = SettingsViewModel.BackupState.Error("content://private") }
        compose.onNodeWithText("Backup operation failed").assertIsDisplayed()
        compose.onNodeWithText("private", substring = true).assertDoesNotExist()
        compose.recordState("backup-large")
        compose.runOnIdle { state = SettingsViewModel.BackupState.Success("Imported successfully", 2) }
        compose.onNodeWithText("Backup restored").assertIsDisplayed()
        assertEquals(2, opens)
        assertEquals(0, writes)
    }

    @Test fun failedDeliveryDismissesAndPartialProcessingKeepsItsWarning() {
        var failed by mutableStateOf(true)
        var delivery by mutableStateOf<SharedRead>(SharedRead.Unavailable)
        var dismissals = 0
        var exits = 0
        compose.setContent {
            RecoverySample(dark = false) {
                Column {
                    if (failed) ShareFailureDialog { dismissals++; failed = false }
                    SharedFeedback(delivery)
                    if (delivery is SharedRead.Available) BatchSaveFeedback(false, true) { exits++ }
                }
            }
        }
        compose.onNodeWithText("Couldn’t open the share").assertIsDisplayed()
        compose.onNodeWithText("Dismiss").performClick()
        compose.onNodeWithText("Couldn’t open shared files").assertIsDisplayed()
        compose.recordState("share")
        compose.runOnIdle { delivery = SharedRead.Available(1) }
        compose.onNodeWithText("Skipped one unreadable file").assertIsDisplayed()
        compose.onNodeWithText("Couldn’t save every coupon").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.recordState("partial-save")
        compose.onNodeWithText("Go back").performClick()
        compose.runOnIdle { assertEquals(1, dismissals); assertEquals(1, exits) }
    }
}
