package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.components.BrandFilterChip
import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.activity.compose.BackHandler
import com.example.coupontracker.ui.components.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.coupontracker.camera.CaptureReadiness
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.viewmodel.CameraUiState
import com.example.coupontracker.ui.viewmodel.SmartCameraViewModel
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.MediaOverlay

/**
 * Smart camera screen with live text detection
 * 
 * Features:
 * - CameraX preview
 * - Real-time text detection overlays
 * - Capture readiness indicators
 * - Smart crop toggle
 * - Permission handling
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartCameraScreen(
    onPhotoTaken: (android.net.Uri) -> Unit,
    onBackPressed: () -> Unit,
    onGallery: (android.net.Uri) -> Unit,
    viewModel: SmartCameraViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val captureReadiness by viewModel.captureReadiness.collectAsState()
    val detectedText by viewModel.detectedText.collectAsState()
    
    val destination = remember { CameraDestination() }
    fun back() = destination.leave(navigate = onBackPressed)
    BackHandler(onBack = ::back)
    var smartCropEnabled by remember { mutableStateOf(true) }
    val choice = remember { FileChoice() }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        choice.receive(it) { uri -> destination.leave { onGallery(uri) } }
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = "Smart capture",
                navigationIcon = {
                    BrandIconAction(onClick = ::back) {
                        Icon(Icons.Default.ArrowBack, "Back")
                    }
                },
                actions = {
                    // Smart crop toggle
                    BrandFilterChip(
                        selected = smartCropEnabled,
                        onClick = { smartCropEnabled = !smartCropEnabled },
                        label = "Smart Crop",
                        modifier = Modifier.padding(end = BrandSpacing.Inline)
                    )
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(Modifier.fillMaxSize()) {
                FileFeedback(choice)
                CameraSurface(
                    alternative = "Choose from Gallery",
                    onAlternative = { choice.open { gallery.launch("image/*") } },
                    captureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
                    destination = destination,
                    analyzer = { viewModel.attach(it) },
                ) { attempt, imageCapture ->
                    LaunchedEffect(attempt, uiState) {
                        val observed = uiState
                        if (!viewModel.owns(attempt) || observed !== viewModel.uiState.value) return@LaunchedEffect
                        when (observed) {
                            is CameraUiState.Error -> attempt.fail(CameraIssue.PHOTO)
                            is CameraUiState.Success -> destination.leave(attempt) { onPhotoTaken(observed.uri) }
                            else -> Unit
                        }
                    }
                    // Text detection overlays
                    TextDetectionOverlay(
                        detectedText = detectedText,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Bottom controls
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(MediaOverlay.Scrim)
                            .padding(BrandSpacing.Section),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Readiness indicator
                        ReadinessIndicator(captureReadiness)

                        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

                        // Capture button
                        BrandAction(
                            onClick = {
                                val capture = imageCapture ?: return@BrandAction
                                attempt.take {
                                    viewModel.capturePhoto(attempt, capture, smartCropEnabled)
                                }
                            },
                            modifier = Modifier.size(BrandDimensions.Shutter),
                            shape = BrandShapes.PillShape,
                            colors = ButtonDefaults.buttonColors(
                                contentColor = if (captureReadiness == CaptureReadiness.READY) {
                                    BrandColors.Surface
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                },
                                disabledContainerColor = MaterialTheme.colorScheme.primary,
                                containerColor = when (captureReadiness) {
                                    CaptureReadiness.READY -> BrandColors.Success
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            ),
                            enabled = !attempt.taking && uiState !is CameraUiState.Capturing &&
                                     uiState !is CameraUiState.Processing
                        ) {
                            if (uiState is CameraUiState.Capturing ||
                                uiState is CameraUiState.Processing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(BrandDimensions.Icon),
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Camera,
                                    contentDescription = "Capture",
                                    modifier = Modifier.size(BrandDimensions.IconTile)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TextDetectionOverlay(
    detectedText: List<com.example.coupontracker.camera.DetectedTextBlock>,
    modifier: Modifier = Modifier
) {
    val ink = BrandColors.Success
    val backing = BrandColors.Surface
    Canvas(modifier = modifier) {
        detectedText.forEach { block ->
            val rect = block.boundingBox
            
            val topLeft = androidx.compose.ui.geometry.Offset(rect.left.toFloat(), rect.top.toFloat())
            val size = androidx.compose.ui.geometry.Size(rect.width().toFloat(), rect.height().toFloat())
            drawRect(backing, topLeft, size, style = Stroke(width = BrandDimensions.GuideStroke.toPx()))
            drawRect(ink, topLeft, size, style = Stroke(width = BrandStroke.Selected.toPx()))
        }
    }
}

@Composable
fun ReadinessIndicator(readiness: CaptureReadiness) {
    val (text, color) = when (readiness) {
        CaptureReadiness.READY -> "Ready to capture" to BrandColors.Success
        CaptureReadiness.LOW_CONFIDENCE -> "Move closer for better focus" to BrandColors.Warning
        CaptureReadiness.INSUFFICIENT_TEXT -> "Looking for text..." to BrandColors.Warning
        CaptureReadiness.NO_TEXT_DETECTED -> "No text detected" to BrandColors.Error
        CaptureReadiness.NOT_READY -> "Preparing..." to BrandColors.OnSurfaceVariant
    }
    
    Row(
        modifier = Modifier
            .background(BrandColors.Surface, BrandShapes.PillShape)
            .padding(horizontal = BrandSpacing.Sibling, vertical = BrandSpacing.Inline),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(BrandDimensions.Indicator)
                .background(color, BrandShapes.PillShape)
        )
        Spacer(modifier = Modifier.width(BrandSpacing.Inline))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = BrandType.Emphasis,
            color = BrandColors.OnSurface
        )
    }
}
