package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.components.*
import android.util.Log
import android.annotation.SuppressLint
import androidx.camera.core.ImageAnalysis
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.content.Context
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.components.PulsatingHighlight
import com.example.coupontracker.ui.components.TooltipOverlay
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.viewmodel.CaptureMode
import com.example.coupontracker.ui.viewmodel.SmartCaptureViewModel
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.MediaOverlay

/**
 * Smart capture screen that provides a unified capture experience
 */
@SuppressLint("UnsafeOptInUsageError")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartCaptureScreen(
    navController: NavController,
    viewModel: SmartCaptureViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    // User guidance state
    val sharedPreferences = remember {
        context.getSharedPreferences("coupon_tracker_prefs", Context.MODE_PRIVATE)
    }
    var showCaptureTooltip by remember {
        mutableStateOf(sharedPreferences.getBoolean("show_capture_tooltip", true))
    }
    var showQrHint by remember { mutableStateOf(false) }
    var showModeTooltip by remember {
        mutableStateOf(false)
    }

    // Show mode tooltip after capture tooltip is dismissed
    LaunchedEffect(showCaptureTooltip) {
        if (!showCaptureTooltip) {
            delay(1000)
            showModeTooltip = sharedPreferences.getBoolean("show_mode_tooltip", true)
        }
    }

    // Handle detected mode changes
    LaunchedEffect(uiState.detectedMode, uiState.detectedBarcode) {
        uiState.detectedMode?.let { mode ->
            when (mode) {
                CaptureMode.QR_CODE -> {
                    if (uiState.detectedBarcode != null) {
                        viewModel.resetState()
                        navController.navigate(Screen.QRScanner.route)
                    }
                }
                CaptureMode.MULTIPLE_COUPONS -> {
                    // Navigate to unified camera in batch mode
                    Log.d("SmartCaptureScreen", "Navigating to unified camera in batch mode")
                    viewModel.resetState()
                    navController.navigate(Screen.UnifiedCamera.route)
                }
                CaptureMode.MANUAL -> {
                    // Navigate to manual entry
                    Log.d("SmartCaptureScreen", "Navigating to manual entry")
                    viewModel.resetState()
                    navController.navigate(Screen.ManualEntry.route)
                }
                CaptureMode.SINGLE_COUPON -> Unit
            }
        }
    }

    LaunchedEffect(uiState.capturedImageUri) {
        uiState.capturedImageUri?.let { uri ->
            navController.navigate(
                Screen.CouponForm.createRoute(
                    imageUri = uri.toString(),
                    sourceType = com.example.coupontracker.domain.processing.SourceType.SMART_CAPTURE
                )
            )
            viewModel.resetState()
        }
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = "Capture coupon",
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            CameraSurface(
                alternative = "Enter manually",
                onAlternative = { navController.navigate(Screen.ManualEntry.route) },
                onRetry = viewModel::clearError,
                analyzer = { attempt ->
                    viewModel.attachAnalysis(attempt)
                    attempt.release = { viewModel.detachAnalysis(attempt) }
                    val main = ContextCompat.getMainExecutor(context)
                    ImageAnalysis.Analyzer { proxy ->
                        main.execute {
                            if (attempt.current && !attempt.taking) viewModel.processImage(proxy, attempt)
                            else proxy.close()
                        }
                    }
                },
            ) { attempt, imageCapture ->
                LaunchedEffect(uiState.errorMessage) {
                    if (uiState.errorMessage != null) attempt.fail(CameraIssue.DECODE)
                }
                if (showQrHint) {
                    ScreenMessage("Point the camera at a QR code", "Keep the code inside the frame.", onSecondary = { showQrHint = false })
                }
                // Show tooltips for first-time users
                if (showCaptureTooltip) {
                    TooltipOverlay(
                        visible = true,
                        message = "Point your camera at a coupon and tap the capture button to scan it. Our smart detection will automatically identify what type of coupon it is.",
                        targetAlignment = Alignment.Center,
                        onDismiss = {
                            showCaptureTooltip = false
                            sharedPreferences.edit().putBoolean("show_capture_tooltip", false).apply()
                        }
                    )
                }

                if (showModeTooltip) {
                    TooltipOverlay(
                        visible = true,
                        message = "You can also switch between different capture modes using these quick access buttons.",
                        targetAlignment = Alignment.BottomCenter,
                        offsetY = -100,
                        onDismiss = {
                            showModeTooltip = false
                            sharedPreferences.edit().putBoolean("show_mode_tooltip", false).apply()
                        }
                    )
                }

                // Quick mode selection buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .align(Alignment.BottomCenter),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    // Batch scan button
                    QuickModeButton(
                        icon = Icons.Default.Collections,
                        label = "Batch",
                        onClick = {
                            viewModel.setDetectedMode(CaptureMode.MULTIPLE_COUPONS)
                        }
                    )

                    // Camera capture button with pulsating highlight for first-time users
                    Box(contentAlignment = Alignment.Center) {
                        if (showCaptureTooltip) {
                            PulsatingHighlight(
                                modifier = Modifier.size(90.dp),
                                visible = true
                            )
                        }

                        CaptureButton(
                            onClick = {
                                if (!uiState.isProcessing) attempt.take {
                                    // Capture image
                                    viewModel.captureImage(
                                        imageCapture = requireNotNull(imageCapture),
                                        executor = ContextCompat.getMainExecutor(context),
                                        onImageSaved = {
                                            if (!attempt.current) return@captureImage
                                            // The ViewModel will handle processing

                                            // Dismiss tooltips when user captures an image
                                            if (showCaptureTooltip) {
                                                showCaptureTooltip = false
                                                sharedPreferences.edit().putBoolean("show_capture_tooltip", false).apply()
                                            }
                                            if (showModeTooltip) {
                                                showModeTooltip = false
                                                sharedPreferences.edit().putBoolean("show_mode_tooltip", false).apply()
                                            }
                                        },
                                        onError = { attempt.fail(CameraIssue.PHOTO) }
                                    )
                                }
                            },
                            isProcessing = uiState.isProcessing || attempt.taking
                        )
                    }

                    // QR code button
                    QuickModeButton(
                        icon = Icons.Default.QrCode,
                        label = "QR",
                        onClick = {
                            if (uiState.detectedBarcode != null) viewModel.setDetectedMode(CaptureMode.QR_CODE)
                            else showQrHint = true
                        }
                    )
                }

                // Manual entry button
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                ) {
                    QuickModeButton(
                        icon = Icons.Default.Edit,
                        label = "Manual",
                        onClick = {
                            viewModel.setDetectedMode(CaptureMode.MANUAL)
                        }
                    )
                }

                // Detection overlay
                if (uiState.detectedMode != null && uiState.detectedMode != CaptureMode.MANUAL) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(250.dp)
                                .border(
                                    width = 2.dp,
                                    color = when (uiState.detectedMode) {
                                        CaptureMode.QR_CODE -> BrandColors.Success
                                        CaptureMode.MULTIPLE_COUPONS -> BrandColors.Warning
                                        else -> MaterialTheme.colorScheme.primary
                                    },
                                    shape = BrandShapes.CardShape
                                )
                                .border(4.dp, BrandColors.Surface, BrandShapes.CardShape)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickModeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = label,
            modifier = Modifier
                .background(MediaOverlay.Scrim, BrandShapes.PillShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MediaOverlay.OnScrim
        )
    }
}

@Composable
private fun CaptureButton(
    onClick: () -> Unit,
    isProcessing: Boolean
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconButton(
            onClick = onClick,
            enabled = !isProcessing,
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .padding(16.dp)
        ) {
            if (isProcessing) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(36.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Camera,
                    contentDescription = "Capture",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(36.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = if (isProcessing) "Processing..." else "Capture",
            modifier = Modifier
                .background(MediaOverlay.Scrim, BrandShapes.PillShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MediaOverlay.OnScrim
        )
    }
}
