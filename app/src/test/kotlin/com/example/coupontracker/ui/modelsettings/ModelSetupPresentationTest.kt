package com.example.coupontracker.ui.modelsettings

import com.example.coupontracker.llm.gemma.GemmaVisionControlReason
import com.example.coupontracker.llm.gemma.GemmaVisionControlState
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import com.example.coupontracker.model.CouponTextModel
import com.example.coupontracker.model.VisionCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ModelSetupPresentationTest {
    @Test fun imageChoiceDescribesOnlyTheCheckedRole() {
        assertEquals("Offer suggestions only", VisionCapability.OFFER_ONLY.label())
        assertEquals("Identify measured coupons", VisionCapability.LAYOUT.label())
        assertEquals("Verify coupon fields", VisionCapability.FIELDS.label())
        assertEquals("Identify coupons and verify fields", VisionCapability.LAYOUT_AND_FIELDS.label())
    }

    @Test fun textChoiceDistinguishesMissingInactiveSelectedAndCancelled() {
        val installed = CouponTextModel("ignored.bin", "Local reader", 42L, false)
        assertEquals("No text model installed", ModelChoiceState(null).title())
        assertEquals("Installed · not selected", ModelChoiceState(installed).title())
        val selected = ModelChoiceState(installed.copy(selected = true), cancelled = true)
        assertEquals("Installed · selected", selected.title())
        assertEquals(SetupNotice.CANCELLED, selected.notice())
        assertFalse(SetupNotice.CANCELLED.isError)
        assertFalse(SetupNotice.DISMISSED.isError)
    }

    @Test fun invalidInputAndRuntimeFailuresGiveSafeRecovery() {
        fun report(reason: String) = ModelChoiceState(null, error = reason).notice()
        assertEquals(SetupNotice.CHECKSUM, report("Checksum mismatch. Check the model source."))
        assertEquals(SetupNotice.LINK, report("Enter a valid HTTPS model link."))
        assertEquals(SetupNotice.FORMAT, report("Choose a MediaPipe .task or .bin model."))
        assertEquals(SetupNotice.STORAGE, report("Free up storage before installing this model."))
        assertEquals(SetupNotice.COMPATIBILITY, report("Compatibility check failed."))
        val secret = "java.io.IOException: content://private/token"
        assertEquals(SetupNotice.TEXT_FAILED, report(secret))
        assertEquals(SetupNotice.VISION_FAILED, ModelImportUiState(importError = secret).notice())
        assertEquals(SetupNotice.VISION_FILE, ModelImportUiState(importError = "Missing Gemma Vision task file. $secret").notice())
        assertFalse(ModelChoiceState(null, progress = secret).progressLabel().contains("token"))
        assertEquals("Copied 64 MiB", ModelChoiceState(null, progress = "Copied 64 MiB").progressLabel())
        assertEquals("Text model", CouponTextModel("ignored", secret, 1, true).displayName())
    }

    @Test fun visionRequiresInstallationAndHealthBeforeEnablement() {
        val ready = ModelImportUiState(
            isGemmaVisionInstalled = true,
            gemmaRuntimeState = GemmaVisionRuntimeState.READY,
            gemmaControlState = GemmaVisionControlState.ENABLED,
        )
        assertEquals(VisionStatus.ENABLED, ready.status())
        assertEquals(VisionStatus.OFF, ready.copy(gemmaControlState = GemmaVisionControlState.DISABLED).status())
        assertEquals(VisionStatus.UNAVAILABLE, ready.copy(gemmaControlState = GemmaVisionControlState.UNAVAILABLE).status())
        assertEquals(SetupNotice.SETTINGS,
            ready.copy(gemmaControlReason = GemmaVisionControlReason.SECURE_SETTING_WRITE_FAILED).notice())
        assertEquals(VisionStatus.CHECKING, ready.copy(gemmaRuntimeCheckRunning = true).status())
        assertEquals(VisionStatus.MISSING, ready.copy(isGemmaVisionInstalled = false).status())
        for (state in GemmaVisionRuntimeState.values().filter { it != GemmaVisionRuntimeState.READY }) {
            assertFalse(ready.copy(gemmaRuntimeState = state).status().ready)
        }
        assertEquals(VisionStatus.RECOVERY, ready.copy(gemmaRuntimeState = GemmaVisionRuntimeState.RECOVERY_REQUIRED).status())
        assertEquals(VisionStatus.INCOMPATIBLE, ready.copy(gemmaRuntimeState = GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME).status())
        assertEquals(VisionStatus.FAILED, ready.copy(gemmaRuntimeState = GemmaVisionRuntimeState.FAILED).status())
    }

    @Test fun restrictedDownloadsExplainAuthorizedFileImport() {
        val restricted = "Gemma Vision download requires Hugging Face access to google/gemma-3n-E2B-it-litert-preview. " +
            "Accept the Gemma license in Hugging Face, or import the downloaded .task file manually."
        for (error in listOf("HTTP 401", "HTTP 403", restricted)) {
            assertEquals(SetupNotice.ACCESS, ModelImportUiState(importError = error).notice())
        }
        assertEquals(SetupNotice.VISION_FILE, ModelImportUiState(importError = "Cannot access selected .task file").notice())
        org.junit.Assert.assertTrue(SetupNotice.ACCESS.message.contains(".task"))
        org.junit.Assert.assertTrue(VisionStatus.FAILED.help.contains("without Gemma"))
    }

    @Test fun missingExternalAppsAreRecoverable() {
        assertNull(launchSetupAction(SetupNotice.FILES) {})
        assertEquals(SetupNotice.FILES, launchSetupAction(SetupNotice.FILES) { throw SecurityException() })
        assertEquals(SetupNotice.BROWSER, launchSetupAction(SetupNotice.BROWSER) { throw IllegalStateException() })
    }
}
