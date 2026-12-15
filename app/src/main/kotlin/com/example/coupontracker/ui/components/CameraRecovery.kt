package com.example.coupontracker.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal enum class CameraIssue(val title: String, val help: String) {
    BIND("Camera unavailable", "Close other camera apps and try again."),
    PHOTO("Couldn’t capture the photo", "Check free space and try the camera again."),
    DECODE("Couldn’t read the code", "Try scanning again in better light."),
}

internal class FrameLease(private val release: () -> Unit) {
    private val released = AtomicBoolean()
    fun finish(attempt: CameraAttempt, publish: () -> Unit) {
        if (!released.compareAndSet(false, true)) return
        try {
            if (attempt.current) publish()
        } finally {
            release()
        }
    }

    fun close() {
        if (released.compareAndSet(false, true)) release()
    }
}

/** One generation owns the callbacks and resources of one preview. */
internal class CameraAttempt {
    @Volatile private var disposed = false
    var issue by mutableStateOf<CameraIssue?>(null)
        private set
    var taking by mutableStateOf(false)
        private set
    var release: () -> Unit = {}
    val current get() = !disposed && issue == null

    fun fail(reason: CameraIssue) {
        if (current) issue = reason
    }

    fun take(action: () -> Unit) {
        if (!current || taking) return
        taking = true
        if (!launchAvailable(action)) fail(CameraIssue.PHOTO)
    }

    fun complete(action: () -> Unit) {
        if (current && taking) {
            taking = false
            action()
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        release()
    }
}

/** Invalidate pending binds and camera work immediately, including during a navigation transition. */
internal class CameraDestination {
    private var active: CameraAttempt? = null
    private var leaving = false

    fun attach(attempt: CameraAttempt) {
        if (leaving) {
            attempt.dispose()
            return
        }
        if (active !== attempt) active?.dispose()
        active = attempt
    }

    fun leave(expected: CameraAttempt? = null, navigate: () -> Unit) {
        if (leaving || (expected != null && (active !== expected || !expected.current))) return
        leaving = true
        active?.dispose()
        active = null
        navigate()
    }
}

@Composable
internal fun CameraRecovery(
    granted: Boolean,
    issue: CameraIssue?,
    request: () -> Unit,
    retry: () -> Unit,
    alternative: String,
    onAlternative: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (granted && issue == null) {
        content()
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!granted) PermissionHelp("Camera permission required", request)
        else if (issue != null) ScreenMessage(issue.title, issue.help, "Retry camera", retry)
        TextButton(onClick = onAlternative) { Text(alternative) }
    }
}

@Composable
internal fun CameraSurface(
    alternative: String,
    onAlternative: () -> Unit,
    captureMode: Int? = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
    onRetry: () -> Unit = {},
    destination: CameraDestination? = null,
    analyzer: ((CameraAttempt) -> ImageAnalysis.Analyzer)? = null,
    controls: @Composable BoxScope.(CameraAttempt, ImageCapture?) -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    fun request() = permission.launch(Manifest.permission.CAMERA)
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!granted && !asked) {
            asked = true
            launchAvailable(::request)
        }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = allowed()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    var generation by remember { mutableStateOf(0) }
    val attempt = remember(owner, granted, generation) { CameraAttempt() }
    CameraRecovery(granted, attempt.issue, ::request, {
        attempt.dispose()
        onRetry()
        generation++
    }, alternative, onAlternative) {
        val view = remember(attempt) {
            PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        }
        var bound by remember(attempt) { mutableStateOf(false) }
        var capture by remember(attempt) { mutableStateOf<ImageCapture?>(null) }
        Box(Modifier.fillMaxSize()) {
            key(attempt) { AndroidView(factory = { view }, modifier = Modifier.fillMaxSize()) }
            if (bound) controls(attempt, capture)
            else CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        DisposableEffect(attempt) {
            destination?.attach(attempt)
            val main = ContextCompat.getMainExecutor(context)
            val executor = analyzer?.let { Executors.newSingleThreadExecutor() }
            var provider: ProcessCameraProvider? = null
            val owned = mutableListOf<UseCase>()
            try {
                val future = ProcessCameraProvider.getInstance(context)
                future.addListener({
                    if (!attempt.current) return@addListener
                    try {
                        val camera = future.get()
                        provider = camera
                        owned += Preview.Builder().build().apply { setSurfaceProvider(view.surfaceProvider) }
                        val photo = captureMode?.let { ImageCapture.Builder().setCaptureMode(it).build() }
                        if (photo != null) owned += photo
                        if (analyzer != null && executor != null) {
                            val frames = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                            owned += frames
                            val processor = analyzer(attempt)
                            frames.setAnalyzer(executor) { frame ->
                                if (!attempt.current) {
                                    frame.close()
                                } else try {
                                    processor.analyze(frame)
                                } catch (_: Exception) {
                                    frame.close()
                                    main.execute { attempt.fail(CameraIssue.DECODE) }
                                }
                            }
                        }
                        camera.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, *owned.toTypedArray())
                        if (attempt.current) {
                            capture = photo
                            bound = true
                        }
                    } catch (_: Exception) {
                        attempt.fail(CameraIssue.BIND)
                    }
                }, main)
            } catch (_: Exception) {
                attempt.fail(CameraIssue.BIND)
            }
            onDispose {
                attempt.dispose()
                owned.filterIsInstance<ImageAnalysis>().forEach { it.clearAnalyzer() }
                runCatching { provider?.unbind(*owned.toTypedArray()) }
                executor?.shutdown()
            }
        }
    }
}
