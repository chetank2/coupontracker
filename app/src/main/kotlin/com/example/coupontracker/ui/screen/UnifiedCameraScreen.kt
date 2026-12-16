package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.components.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.viewmodel.UnifiedCameraViewModel

/**
 * Screen for unified camera functionality (single photo and batch scanning)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedCameraScreen(
    navController: NavController,
    viewModel: UnifiedCameraViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(uiState.intakeBatchId) {
        viewModel.takePreparedBatch()?.let { navController.navigate(Screen.BatchScanner.createRoute(it)) }
    }

    // Handle captured image
    LaunchedEffect(uiState.capturedImageUri) {
        uiState.capturedImageUri?.let { uri ->
            // Navigate to coupon details with the captured image
            navController.navigate(
                Screen.CouponForm.createRoute(
                    imageUri = uri.toString(),
                    isBatchMode = uiState.isBatchMode,
                    sourceType = if (uiState.isBatchMode) {
                        com.example.coupontracker.domain.processing.SourceType.BATCH
                    } else {
                        com.example.coupontracker.domain.processing.SourceType.SCANNER
                    }
                )
            )
            viewModel.resetState()
        }
    }
    
    Scaffold(
        topBar = {
            BrandTopBar(
                title = if (uiState.isBatchMode) "Batch capture" else "Camera capture",
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    // Toggle between single and batch mode
                    IconButton(
                        enabled = !uiState.busy,
                        onClick = { viewModel.toggleBatchMode() }
                    ) {
                        Icon(
                            imageVector = if (uiState.isBatchMode) 
                                Icons.Default.PhotoCamera 
                            else 
                                Icons.Default.PhotoLibrary,
                            contentDescription = if (uiState.isBatchMode) 
                                "Switch to Single Mode" 
                            else 
                                "Switch to Batch Mode"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            if (uiState.isBatchMode && uiState.capturedBatchImages.isNotEmpty() && !uiState.busy &&
                !uiState.preparationFailed && !uiState.captureFailed
            ) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::processBatchImages,
                    icon = { Icon(Icons.Default.Done, contentDescription = null) },
                    text = { Text("Process ${uiState.capturedBatchImages.size} Images") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (uiState.preparing || uiState.intakeBatchId != null) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else if (uiState.preparationFailed && uiState.isBatchMode) {
                ScreenMessage("Couldn’t prepare your photos", "Your selection is still here. Check storage and try again.",
                    onAction = viewModel::processBatchImages)
            } else CameraSurface("Go back", { navController.popBackStack() }, onRetry = viewModel::retryCamera) { attempt, capture ->
                LaunchedEffect(uiState.captureFailed) {
                    if (uiState.captureFailed) attempt.fail(CameraIssue.PHOTO)
                }
                // Capture button
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (uiState.capturedBatchImages.isEmpty()) BrandSpacing.Major else BrandSpacing.CameraTrayClearance)
                ) {
                    IconButton(
                        enabled = !uiState.busy && !attempt.taking,
                        onClick = {
                            attempt.take {
                                viewModel.captureImage(
                                    requireNotNull(capture), ContextCompat.getMainExecutor(context),
                                    current = { attempt.current }, finished = { attempt.complete {} },
                                )
                            }
                        },
                        modifier = Modifier
                            .size(BrandDimensions.Shutter)
                            .background(
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape
                            )
                            .padding(BrandSpacing.SurfaceInset)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Camera,
                            contentDescription = "Capture",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(BrandDimensions.IconLarge)
                        )
                    }
                }
                
                // Batch image counter
                if (uiState.isBatchMode && uiState.capturedBatchImages.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(BrandSpacing.SurfaceInset)
                            .size(BrandDimensions.TouchTarget)
                            .background(
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${uiState.capturedBatchImages.size}",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }
}
