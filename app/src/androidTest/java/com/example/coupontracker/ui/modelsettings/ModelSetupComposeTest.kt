package com.example.coupontracker.ui.modelsettings

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.llm.gemma.GemmaVisionControlState
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import com.example.coupontracker.model.CouponTextModel
import com.example.coupontracker.ui.settings.VisionModelPanel
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import io.mockk.mockk
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 28)
class ModelSetupComposeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun textModelShowsSafeRecoveryAndOnlyOffersActionsWhenIdle() {
        var choice by mutableStateOf(ModelChoiceState(null))
        var notice by mutableStateOf<SetupNotice?>(null)
        var busy by mutableStateOf(false)
        var checksum by mutableStateOf("")
        var night by mutableStateOf(false)
        var fileCalls = 0
        var downloads = 0
        compose.setContent {
            CouponTrackerTheme(darkTheme = night) {
                val density = Density(LocalDensity.current.density, if (night) 1.6f else 1f)
                CompositionLocalProvider(LocalDensity provides density) {
                    Surface(Modifier.testTag("sample").fillMaxWidth()) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            TextModelPanel(choice, busy, notice, checksum, { checksum = it },
                                onDownload = { downloads++ },
                                onFiles = { fileCalls++; notice = SetupNotice.DISMISSED },
                                onCancel = { choice = ModelChoiceState(null, cancelled = true) },
                                onSelect = {}, onRemove = {})
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("No text model installed").assertIsDisplayed()
        compose.onNodeWithText("Download and test").assertIsNotEnabled()
        capture("models-text-empty")
        compose.onNodeWithText("Import from Files").performScrollTo().performClick()
        compose.onNodeWithText(SetupNotice.DISMISSED.message).assertExists()
        compose.runOnIdle { notice = SetupNotice.FILES }
        compose.onNodeWithText(SetupNotice.FILES.message).assertExists()
        compose.runOnIdle { notice = null; choice = ModelChoiceState(null, error = "Check the SHA-256 checksum.") }
        compose.onNodeWithText(SetupNotice.CHECKSUM.message).performScrollTo().assertIsDisplayed()
        capture("models-text-error")
        compose.onNodeWithText("Import from Files").performScrollTo().performClick()
        compose.onAllNodes(hasSetTextAction())[1].performScrollTo().performTextInput("https://github.com/example/m.task")
        compose.onNodeWithText("Download and test").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(2, fileCalls)
            assertEquals(1, downloads)
            notice = null
            choice = ModelChoiceState(null, progress = "Copied 64 MiB")
        }
        compose.onNodeWithText("Copied 64 MiB").assertIsDisplayed()
        compose.onNodeWithText("Import from Files").assertDoesNotExist()
        capture("models-text-progress")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText(SetupNotice.CANCELLED.message).assertExists()
        val model = CouponTextModel("local", "Atlas reader", 1_048_576L, true)
        compose.runOnIdle { choice = ModelChoiceState(model); night = true }
        compose.onNodeWithText("Installed · selected").assertIsDisplayed()
        capture("models-text-selected-large")
        compose.runOnIdle { choice = ModelChoiceState(model.copy(selected = false)); busy = true }
        compose.onNodeWithText("Use this model").assertIsNotEnabled()
        compose.onNodeWithText("Remove model").assertIsNotEnabled()
    }

    @Test fun visionSeparatesSetupCheckAndVerification() {
        var vision by mutableStateOf(ModelImportUiState())
        var notice by mutableStateOf<SetupNotice?>(null)
        var calls = 0
        var switches = 0
        compose.setContent {
            CouponTrackerTheme(darkTheme = true) {
                Surface(Modifier.testTag("sample").fillMaxWidth()) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        VisionModelPanel(vision, false, notice,
                            onPage = { notice = SetupNotice.BROWSER },
                            onDownload = { calls++ }, onFiles = { notice = SetupNotice.DISMISSED },
                            onEnabled = { switches++ }, onCheck = { calls++ }, onRemove = {})
                    }
                }
            }
        }
        compose.onNodeWithText("Gemma Vision not installed").assertIsDisplayed()
        capture("models-vision-empty")
        compose.onNodeWithText("Open Gemma model page").performClick()
        compose.onNodeWithText(SetupNotice.BROWSER.message).assertIsDisplayed()
        compose.onNodeWithText("Import .task or setup zip").performClick()
        compose.onNodeWithText(SetupNotice.DISMISSED.message).assertIsDisplayed()
        compose.runOnIdle { notice = null; vision = ModelImportUiState(importError = "content://private/SECRET") }
        compose.onNodeWithText("SECRET", substring = true).assertDoesNotExist()
        compose.onNodeWithText(SetupNotice.VISION_FAILED.message).assertIsDisplayed()
        capture("models-vision-error")
        compose.onNodeWithText("Download Gemma Vision").performClick()
        compose.runOnIdle { vision = ModelImportUiState(isImporting = true, importProgress = 33) }
        compose.onNodeWithText("33% complete").assertIsDisplayed()
        compose.onNodeWithText("Download Gemma Vision").assertIsNotEnabled()
        val installed = ModelImportUiState(isGemmaVisionInstalled = true, gemmaRuntimeState = GemmaVisionRuntimeState.NOT_TESTED)
        compose.runOnIdle { vision = installed }
        compose.onNodeWithText(VisionStatus.UNCHECKED.title).assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsNotEnabled()
        compose.onNodeWithText("Check").performClick()
        compose.runOnIdle { vision = installed.copy(gemmaRuntimeCheckRunning = true) }
        compose.onNodeWithText(VisionStatus.CHECKING.title).assertIsDisplayed()
        compose.onNodeWithText("Remove").assertIsNotEnabled()
        compose.runOnIdle { vision = installed.copy(gemmaRuntimeState = GemmaVisionRuntimeState.FAILED) }
        compose.onNodeWithText(VisionStatus.FAILED.title).assertIsDisplayed()
        compose.onNode(isToggleable()).assertIsNotEnabled()
        capture("models-vision-unready")
        compose.runOnIdle { vision = installed.copy(gemmaRuntimeState = GemmaVisionRuntimeState.READY,
            gemmaControlState = GemmaVisionControlState.DISABLED) }
        compose.onNode(isToggleable()).assertIsOff().performClick()
        compose.runOnIdle {
            assertEquals(1, switches)
            assertEquals(2, calls)
            vision = vision.copy(gemmaControlState = GemmaVisionControlState.ENABLED)
        }
        compose.onNode(isToggleable()).assertIsOn()
        capture("models-vision-ready")
    }

    @Test fun licensePageRetriesUnavailableBrowserWithoutAcceptingTerms() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        var launches = 0
        val context = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) {
                when (++launches) {
                    1 -> throw ActivityNotFoundException()
                    2 -> throw SecurityException()
                }
            }
        }
        val gate = ModelLicenseGateConfig.GemmaVision.copy(
            alreadyAccepted = { false }, markAccepted = { error("No acceptance") },
        )
        val prefs = mockk<com.example.coupontracker.data.preferences.SecurePreferencesManager>()
        compose.setContent {
            CouponTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalContext provides context) {
                    Surface(Modifier.testTag("sample")) {
                        LicenseGateScreen({ error("No download") }, prefs, gate)
                    }
                }
            }
        }
        repeat(2) {
            compose.onNodeWithText("View model page").performScrollTo().performClick()
            compose.onNodeWithText(SetupNotice.BROWSER.message).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Accept and continue").assertIsNotEnabled()
        }
        capture("models-license-recovery")
        compose.onNodeWithText("View model page").performScrollTo().performClick()
        compose.onNodeWithText(SetupNotice.BROWSER.message).assertDoesNotExist()
        compose.onNodeWithText("Accept and continue").assertIsNotEnabled()
        assertEquals(3, launches)
    }

    private fun capture(name: String) {
        val bitmap = compose.onNodeWithTag("sample").captureToImage().asAndroidBitmap()
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        File(cache, "$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
