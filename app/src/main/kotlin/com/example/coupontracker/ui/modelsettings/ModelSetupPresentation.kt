package com.example.coupontracker.ui.modelsettings

import android.content.ActivityNotFoundException
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.coupontracker.llm.gemma.GemmaVisionControlReason
import com.example.coupontracker.llm.gemma.GemmaVisionControlState
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import com.example.coupontracker.model.CouponTextModel

/** Use only app-authored messages. Provider paths, links and runtime errors can contain private data. */
internal enum class SetupNotice(val message: String, val isError: Boolean = true) {
    DISMISSED("No file selected. You can choose one later.", false),
    CANCELLED("Setup cancelled.", false),
    LICENSE_CLOSED("Download not started. You can review the terms later.", false),
    FILES("Files couldn’t open. Try again or download the model."),
    BROWSER("Couldn’t open the model page. Check your browser and try again."),
    CHECKSUM("Check the SHA-256 value against the publisher’s 64-character checksum."),
    LINK("Use a direct public HTTPS file link from Hugging Face or GitHub, without a sign-in token."),
    FORMAT("Choose a MediaPipe instruction model in .task or .bin format."),
    SIZE("Choose a complete model file up to 4 GiB."),
    STORAGE("Free up space on your phone, then try again."),
    COMPATIBILITY("This model didn’t pass the phone check. Try a smaller instruction model."),
    TEXT_FAILED("Couldn’t set up the text model. Check the connection, file access and storage. Retry or choose another file."),
    VISION_FILE("Choose a complete Gemma Vision .task file or setup zip, or go back to continue without Gemma."),
    VISION_FAILED("Gemma Vision setup failed. Check your connection and storage, then retry or import the file."),
    ACCESS("Access restricted. Open the Gemma model page, sign in and review the terms. If granted access, download the .task file there and import it here."),
    DELETE("Removal was incomplete. Try removing the model again."),
    SETTINGS("Couldn’t update secure settings. Unlock your phone and try again."),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SetupMessage(notice: SetupNotice, modifier: Modifier = Modifier) {
    val destination = remember { BringIntoViewRequester() }
    LaunchedEffect(notice) { destination.bringIntoView() }
    Text(
        notice.message,
        modifier.bringIntoViewRequester(destination).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = if (notice.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun launchSetupAction(failure: SetupNotice, launch: () -> Unit): SetupNotice? = try {
    launch()
    null
} catch (_: ActivityNotFoundException) {
    failure
} catch (_: SecurityException) {
    failure
} catch (_: IllegalStateException) {
    failure
}

internal fun ModelChoiceState.title(): String = when (model?.selected) {
    null -> "No text model installed"
    true -> "Installed · selected"
    false -> "Installed · not selected"
}

private val safeName = Regex("""[\p{L}\p{N} ._()-]{1,80}""")
private val copied = Regex("""Copied \d{1,4} MiB""")

internal fun CouponTextModel.displayName() = label.takeIf { it.isNotBlank() && safeName.matches(it) } ?: "Text model"

internal fun ModelChoiceState.progressLabel(): String = when {
    progress == null -> ""
    copied.matches(progress) -> progress
    progress.startsWith("Checking model compatibility") -> "Checking compatibility on this phone…"
    else -> "Preparing text model…"
}

internal fun ModelChoiceState.notice(): SetupNotice? = when {
    cancelled -> SetupNotice.CANCELLED
    error == null -> null
    error.contains("checksum", true) -> SetupNotice.CHECKSUM
    error.contains("link", true) && !error.contains("file access") -> SetupNotice.LINK
    error.startsWith("Choose a MediaPipe") -> SetupNotice.FORMAT
    error.contains("size") || error.contains("GiB") || error.startsWith("Incomplete") -> SetupNotice.SIZE
    error.contains("storage", true) -> SetupNotice.STORAGE
    error.contains("compatibility", true) || error.contains("device support") -> SetupNotice.COMPATIBILITY
    else -> SetupNotice.TEXT_FAILED
}

internal fun ModelImportUiState.notice(): SetupNotice? = when {
    isGemmaVisionInstalled && gemmaControlReason == GemmaVisionControlReason.SECURE_SETTING_WRITE_FAILED -> SetupNotice.SETTINGS
    importError == null -> null
    importError.contains("deletion was incomplete") -> SetupNotice.DELETE
    importError.contains("secure", true) -> SetupNotice.SETTINGS
    // Access guidance may also mention the .task file that can be imported instead.
    importError.contains("401") || importError.contains("403") ||
        importError.contains("Hugging Face access", true) -> SetupNotice.ACCESS
    importError.contains("incomplete", true) || importError.contains("task file", true) ||
        importError.contains("read selected", true) -> SetupNotice.VISION_FILE
    importError.contains("storage", true) || importError.contains("space", true) -> SetupNotice.STORAGE
    else -> SetupNotice.VISION_FAILED
}

internal enum class VisionStatus(val title: String, val help: String, val ready: Boolean = false) {
    MISSING("Gemma Vision not installed", "Download the model or import a file you already have."),
    UNCHECKED("Installed · check required", "Run a check on this phone before enabling image verification."),
    CHECKING("Checking Gemma Vision…", "Testing image verification on this phone."),
    ENABLED("Ready · verification on", "Gemma can check which details belong to a coupon.", true),
    OFF("Ready · verification off", "Turn on image verification to use Gemma.", true),
    UNAVAILABLE("Installed · verification unavailable", "Check the model again before enabling verification."),
    RECOVERY("Installed · recovery required", "Retry Check or go back to continue without Gemma."),
    FAILED("Image check failed", "Try Check again or go back to keep using coupons without Gemma."),
    INCOMPATIBLE("Incompatible model", "Go back to continue without Gemma or try a compatible file."),
}

internal fun ModelImportUiState.status(): VisionStatus = when {
    !isGemmaVisionInstalled -> VisionStatus.MISSING
    gemmaRuntimeCheckRunning -> VisionStatus.CHECKING
    else -> when (gemmaRuntimeState) {
        GemmaVisionRuntimeState.NOT_INSTALLED, GemmaVisionRuntimeState.NOT_TESTED -> VisionStatus.UNCHECKED
        GemmaVisionRuntimeState.RECOVERY_REQUIRED -> VisionStatus.RECOVERY
        GemmaVisionRuntimeState.FAILED -> VisionStatus.FAILED
        GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME -> VisionStatus.INCOMPATIBLE
        GemmaVisionRuntimeState.READY -> when (gemmaControlState) {
            GemmaVisionControlState.ENABLED -> VisionStatus.ENABLED
            GemmaVisionControlState.DISABLED -> VisionStatus.OFF
            GemmaVisionControlState.UNAVAILABLE -> VisionStatus.UNAVAILABLE
        }
    }
}
