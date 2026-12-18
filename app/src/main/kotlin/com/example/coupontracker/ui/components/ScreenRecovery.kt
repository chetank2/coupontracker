package com.example.coupontracker.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.coupontracker.data.local.ClaimedCouponIntakeBatch
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*

internal sealed interface ScreenRead<out T> {
    data object Loading : ScreenRead<Nothing>
    data object Failed : ScreenRead<Nothing>
    data class Loaded<T>(val value: T) : ScreenRead<T>
}

internal fun <T> screenReads(read: () -> Flow<T>): Flow<ScreenRead<T>> = flow<ScreenRead<T>> {
    emit(ScreenRead.Loading)
    var emitted = false
    read().collect {
        emitted = true
        emit(ScreenRead.Loaded(it))
    }
    if (!emitted) emit(ScreenRead.Failed)
}.catch {
    if (it is CancellationException) throw it
    emit(ScreenRead.Failed)
}

@Composable
internal fun ScreenMessage(
    title: String,
    detail: String = "",
    action: String = "Try again",
    onAction: (() -> Unit)? = null,
    secondary: String = "Dismiss",
    onSecondary: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(BrandSpacing.Small),
        shape = BrandShapes.CardShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(
            Modifier.padding(BrandSpacing.SurfaceInset).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodyMedium)
            if (onAction != null) BrandButton(action, onClick = onAction)
            if (onSecondary != null) BrandAction(tier = BrandButtonTier.Tertiary, onClick = onSecondary) { Text(secondary) }
        }
    }
}

@Composable
internal fun ReadingScreen(label: String, failed: Boolean, retry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(BrandSpacing.SurfaceInset),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (failed) {
            ScreenMessage("Couldn’t load $label", "Try loading this screen again.", onAction = retry)
        } else {
            CircularProgressIndicator()
            Spacer(Modifier.height(BrandSpacing.Sibling))
            Text("Loading $label…", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

internal fun launchAvailable(action: () -> Unit): Boolean = try {
    action()
    true
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: RuntimeException) {
    false
}

internal fun openAppSettings(context: Context) = launchAvailable {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
}

@Composable
internal fun PermissionHelp(title: String, request: () -> Unit) {
    val context = LocalContext.current
    var blocked by remember { mutableStateOf(false) }
    ScreenMessage(
        title,
        if (blocked) "Open Settings, then Apps, CouponTracker and Permissions."
        else "Allow access here or change it in your phone settings.",
        "Allow access", { blocked = !launchAvailable(request) },
        "Open settings", { blocked = !openAppSettings(context) },
    )
}

/** A retry opens the same chooser. The selection and its consumer are never retained. */
internal class FileChoice {
    private var retry by mutableStateOf<(() -> Unit)?>(null)
    var dismissed by mutableStateOf(false)
        private set
    val unavailable get() = retry != null
    var readFailed by mutableStateOf(false)
        private set

    fun open(chooser: () -> Unit) {
        clear()
        if (!launchAvailable(chooser)) retry = chooser
    }

    fun <T> receive(value: T?, consume: (T) -> Unit) {
        clear()
        if (value == null || (value is Collection<*> && value.isEmpty())) dismissed = true
        else consume(value)
    }

    // Batch metadata is read before the view model replaces its selection. Never replay the returned URIs.
    fun <T> receiveBatch(value: T?, consume: (T) -> Unit) {
        try {
            receive(value, consume)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            readFailed = true
        }
    }

    fun clear() {
        readFailed = false
        retry = null
        dismissed = false
    }

    fun reopen() = retry?.let { open(it) }
}

@Composable
internal fun FileFeedback(choice: FileChoice, chooseAgain: (() -> Unit)? = null) {
    when {
        choice.readFailed -> ScreenMessage(
            "Couldn’t read the selected files",
            "Check file access or choose a different copy. Your previous selection is unchanged.",
            "Choose again", chooseAgain, onSecondary = choice::clear,
        )
        choice.dismissed -> ScreenMessage("No file selected", "You can choose one later.", onSecondary = choice::clear)
        choice.unavailable -> ScreenMessage(
            "Files couldn’t open", "Check your file picker or choose another option.",
            onAction = { choice.reopen() }, onSecondary = choice::clear,
        )
    }
}

internal sealed interface SharedRead {
    data object Reading : SharedRead
    data object Unavailable : SharedRead
    data object Handled : SharedRead
    data class Available(val skipped: Int) : SharedRead
}

internal fun sharedRead(prepared: ClaimedCouponIntakeBatch?): SharedRead {
    if (prepared == null) return SharedRead.Unavailable
    val ready = prepared.items.count { it.status == "READY" && !it.durableUri.isNullOrBlank() }
    return when {
        prepared.batch.status in setOf("CLAIMED", "COMPLETED", "STAGING") -> SharedRead.Handled
        prepared.batch.status == "FAILED" -> SharedRead.Unavailable
        ready > 0 -> SharedRead.Available(prepared.items.count {
            it.status == "FAILED" || (it.status == "READY" && it.durableUri.isNullOrBlank())
        })
        prepared.items.any { it.status == "SUBMITTED" } -> SharedRead.Handled
        else -> SharedRead.Unavailable
    }
}

@Composable
internal fun SharedFeedback(read: SharedRead?) {
    when (read) {
        SharedRead.Reading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        SharedRead.Unavailable -> ScreenMessage("Couldn’t open shared files", "Share again from the original app or choose another file.")
        SharedRead.Handled -> ScreenMessage("Upload already received", "Check the Vault or Queue for progress.")
        is SharedRead.Available -> if (read.skipped > 0) {
            ScreenMessage(if (read.skipped == 1) "Skipped one unreadable file" else "Skipped ${read.skipped} unreadable files", "Continue with the available files or share the missing ones again.")
        }
        null -> Unit
    }
}
