package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.compose.material3.IconButtonDefaults
import com.example.coupontracker.ui.components.*
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import com.example.coupontracker.R
import com.example.coupontracker.ui.components.ExtractionFeedbackDialog
import com.example.coupontracker.ui.components.RepairNeededDialog
import com.example.coupontracker.data.util.DescriptionUtils
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.viewmodel.ScannerUiState
import com.example.coupontracker.ui.viewmodel.ScannerViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.coupontracker.ui.components.BrandTopBar
import kotlinx.coroutines.launch
import com.example.coupontracker.ui.theme.BrandShapes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    navController: NavController,
    sharedInputId: String? = null,
    previewSavedStateHandle: androidx.lifecycle.SavedStateHandle,
    viewModel: ScannerViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    // Lifecycle owner is used in camera view

    val uiState by viewModel.uiState.collectAsState()
    val shared by viewModel.shared.collectAsState()

    LaunchedEffect(uiState) {
        val accepted = uiState as? ScannerUiState.ProcessingAccepted
        if (accepted != null) {
            navController.navigate(Screen.CandidateSession.createRoute(accepted.sessionId))
            viewModel.resetState()
        }
    }
    var showCamera by remember { mutableStateOf(false) }
    var capturedImageUri by remember { mutableStateOf<Uri?>(null) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var extractedCoupon by remember { mutableStateOf<com.example.coupontracker.data.model.Coupon?>(null) }
    var showRepairDialog by remember { mutableStateOf(false) }

    // Form fields
    var code by remember { mutableStateOf("") }
    var storeName by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var expiryDateString by remember { mutableStateOf("") }

    val choice = remember { FileChoice() }
    // Image picker launcher
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        choice.receive(uri) {
            capturedImageUri = it
            viewModel.scanImage(it, persistImmediately = false)
        }
    }

    // The view model observes each delivery once across recomposition and rotation.
    LaunchedEffect(sharedInputId) {
        sharedInputId?.let(viewModel::consumeSharedIntake)
    }

    // Handle scan result - show feedback dialog if universal extraction was used
    LaunchedEffect(uiState) {
        val currentState = uiState
        if (currentState is ScannerUiState.Success) {
            extractedCoupon = currentState.coupon

            if (currentState.coupon.needsAttention) {
                showRepairDialog = true
            }

            // Show feedback dialog if we can collect feedback (universal extraction was used)
            if (viewModel.canCollectFeedback()) {
                showFeedbackDialog = true
            } else {
                // Navigate directly to form if no feedback needed
                capturedImageUri?.let { uri ->
                    navController.navigateToCouponForm(
                        imageUri = uri,
                        coupon = currentState.coupon,
                        previewSavedStateHandle = previewSavedStateHandle
                    )
                    viewModel.resetState()
                }
            }
        } else {
            showRepairDialog = false
        }
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = "Scan coupon",
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            val state = uiState
            when {
                shared == SharedRead.Reading -> SharedFeedback(shared)
                showCamera -> {
                    CameraView(
                        onImageCaptured = { uri ->
                            capturedImageUri = uri
                            showCamera = false
                            viewModel.scanImage(uri, persistImmediately = false)
                        },
                        onCancel = { showCamera = false },
                    )
                }

                state is ScannerUiState.Scanning -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        val progress = state.progress
                        val message = progress?.message ?: stringResource(id = R.string.scanner_progress_default)
                        val percent = progress?.percent
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (percent != null) {
                                CircularProgressIndicator(progress = percent.coerceIn(0, 100) / 100f)
                            } else {
                                CircularProgressIndicator()
                            }
                            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(BrandSpacing.SurfaceInset)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        FileFeedback(choice)
                        if (capturedImageUri == null) SharedFeedback(shared)
                        if (state is ScannerUiState.Error) {
                            ScreenMessage("Couldn’t finish scanning", "Check the Vault before scanning again or choose another image.")
                        }
                        // Image capture options
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = BrandSpacing.SurfaceInset)
                        ) {
                            Column(
                                modifier = Modifier.padding(BrandSpacing.SurfaceInset),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Capture Coupon Image",
                                    style = MaterialTheme.typography.titleMedium
                                )

                                Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    Button(
                                        onClick = { showCamera = true }
                                    ) {
                                        Icon(Icons.Default.CameraAlt, contentDescription = "Camera")
                                        Spacer(modifier = Modifier.size(BrandSpacing.Inline))
                                        Text("Camera")
                                    }

                                    Button(
                                        onClick = { choice.open { imagePickerLauncher.launch("image/*") } }
                                    ) {
                                        Icon(Icons.Default.Image, contentDescription = "Gallery")
                                        Spacer(modifier = Modifier.size(BrandSpacing.Inline))
                                        Text("Gallery")
                                    }
                                }

                                // Show captured image
                                capturedImageUri?.let { uri ->
                                    Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(BrandDimensions.Preview)
                                            .clip(BrandShapes.CouponCard)
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(uri)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = "Captured image",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }
                        }

                        // Form for coupon details
                        Card(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(BrandSpacing.SurfaceInset)
                            ) {
                                Text(
                                    text = "Coupon Details",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(bottom = BrandSpacing.SurfaceInset)
                                )

                                OutlinedTextField(
                                    value = code,
                                    onValueChange = { code = it },
                                    label = { Text("Coupon Code") },
                                    modifier = Modifier.fillMaxWidth(),
                                    leadingIcon = {
                                        Icon(Icons.Default.Edit, contentDescription = null)
                                    }
                                )

                                Spacer(modifier = Modifier.height(BrandSpacing.Inline))

                                OutlinedTextField(
                                    value = storeName,
                                    onValueChange = { storeName = it },
                                    label = { Text("Store Name") },
                                    modifier = Modifier.fillMaxWidth(),
                                    leadingIcon = {
                                        Icon(Icons.Default.Edit, contentDescription = null)
                                    }
                                )

                                Spacer(modifier = Modifier.height(BrandSpacing.Inline))

                                OutlinedTextField(
                                    value = description,
                                    onValueChange = { description = it },
                                    label = { Text("Description") },
                                    modifier = Modifier.fillMaxWidth(),
                                    leadingIcon = {
                                        Icon(Icons.Default.Edit, contentDescription = null)
                                    }
                                )

                                Spacer(modifier = Modifier.height(BrandSpacing.Inline))

                                OutlinedTextField(
                                    value = expiryDateString,
                                    onValueChange = { expiryDateString = it },
                                    label = { Text("Expiry Date (MM/DD/YYYY)") },
                                    modifier = Modifier.fillMaxWidth(),
                                    leadingIcon = {
                                        Icon(Icons.Default.DateRange, contentDescription = null)
                                    }
                                )

                                Spacer(modifier = Modifier.height(BrandSpacing.Section))

                                Button(
                                    onClick = {
                                        val parsedDate = try {
                                            expiryDateString.takeIf { it.isNotBlank() }?.let {
                                                SimpleDateFormat("MM/dd/yyyy", Locale.getDefault()).parse(it)
                                            }
                                        } catch (e: Exception) {
                                            null
                                        }

                                        val coupon = Coupon(
                                            storeName = storeName,
                                            description = description,
                                            expiryDate = parsedDate,
                                            redeemCode = code,
                                            imageUri = capturedImageUri?.toString(),
                                            category = "Other",
                                            rating = null,
                                            status = "ACTIVE",
                                            createdAt = Date(),
                                            updatedAt = Date()
                                        )

                                        viewModel.saveCoupon(coupon)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = code.isNotBlank() && storeName.isNotBlank()
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = null)
                                    Spacer(modifier = Modifier.size(BrandSpacing.Inline))
                                    Text("Save Coupon")
                                }

                                // Show success message
                                if (state is ScannerUiState.Saved) {
                                    Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                                    Text(
                                        text = "Coupon saved successfully!",
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.bodyMedium
                                    )

                                    LaunchedEffect(Unit) {
                                        // Navigate back after a short delay
                                        kotlinx.coroutines.delay(1500)
                                        navController.popBackStack()
                                    }
                                }

                                // Show already saved message
                                if (state is ScannerUiState.AlreadySaved) {
                                    val alreadySavedState = state as ScannerUiState.AlreadySaved
                                    Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                                    Text(
                                        text = "Coupon already saved: ${alreadySavedState.existingCoupon.redeemCode ?: alreadySavedState.existingCoupon.storeName}",
                                        color = MaterialTheme.colorScheme.secondary,
                                        style = MaterialTheme.typography.bodyMedium
                                    )

                                    LaunchedEffect(Unit) {
                                        // Navigate back after a short delay
                                        kotlinx.coroutines.delay(2000)
                                        navController.popBackStack()
                                    }
                                }

                            }
                        }
                    }
                }
            }
        }
        
        // Show feedback dialog if needed
        if (showFeedbackDialog && extractedCoupon != null) {
            ExtractionFeedbackDialog(
                coupon = extractedCoupon!!,
                onConfirmCorrect = {
                    viewModel.confirmExtractionCorrect()
                    showFeedbackDialog = false
                    
                    // Navigate to form after feedback
                    capturedImageUri?.let { uri ->
                        navController.navigateToCouponForm(
                            imageUri = uri,
                            coupon = viewModel.getPendingPreviewCoupon() ?: extractedCoupon!!,
                            previewSavedStateHandle = previewSavedStateHandle
                        )
                        viewModel.resetState()
                    }
                },
                onSubmitCorrection = { correction ->
                    correction.cashbackDetail?.let { detail ->
                        description = DescriptionUtils.appendDetails(description, detail)
                    }
                    viewModel.submitExtractionCorrection(
                        correctedStoreName = correction.storeName,
                        correctedCode = correction.redeemCode,
                        correctedDetail = correction.cashbackDetail,
                        correctedExpiry = correction.expiryDate
                    )
                    showFeedbackDialog = false
                    
                    // Navigate to form after feedback
                    capturedImageUri?.let { uri ->
                        navController.navigateToCouponForm(
                            imageUri = uri,
                            coupon = viewModel.getPendingPreviewCoupon() ?: extractedCoupon!!,
                            previewSavedStateHandle = previewSavedStateHandle
                        )
                        viewModel.resetState()
                    }
                },
                onDismiss = {
                    showFeedbackDialog = false
                    
                    // Navigate to form without feedback
                    capturedImageUri?.let { uri ->
                        navController.navigateToCouponForm(
                            imageUri = uri,
                            coupon = viewModel.getPendingPreviewCoupon() ?: extractedCoupon!!,
                            previewSavedStateHandle = previewSavedStateHandle
                        )
                        viewModel.resetState()
                    }
                }
            )
        }

        if (showRepairDialog && extractedCoupon?.needsAttention == true) {
            RepairNeededDialog(
                coupon = extractedCoupon!!,
                onDismiss = { showRepairDialog = false },
                onAcknowledge = { showRepairDialog = false }
            )
        }
    }
}

private fun NavController.navigateToCouponForm(
    imageUri: Uri,
    coupon: Coupon,
    previewSavedStateHandle: androidx.lifecycle.SavedStateHandle
) {
    previewSavedStateHandle.set(
        Screen.CouponForm.PREVIEW_COUPON_KEY,
        coupon
    )
    navigate(
        Screen.CouponForm.createRoute(
            imageUri = imageUri.toString(),
            isBatchMode = false,
            sourceType = com.example.coupontracker.domain.processing.SourceType.SCANNER
        )
    )
}

@Composable
private fun CameraView(onImageCaptured: (Uri) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    CameraSurface("Back to image choices", onCancel) { attempt, capture ->
        IconButton(
            onClick = onCancel,
            modifier = Modifier.align(Alignment.TopEnd).padding(BrandSpacing.SurfaceInset),
            colors = IconButtonDefaults.filledIconButtonColors(),
        ) { Icon(Icons.Default.Close, "Cancel") }
        FloatingActionButton(
            onClick = {
                attempt.take {
                    val file = File(
                        context.getOutputDirectory(),
                        SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US).format(System.currentTimeMillis()) + ".jpg"
                    )
                    requireNotNull(capture).takePicture(
                        ImageCapture.OutputFileOptions.Builder(file).build(),
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                attempt.complete { onImageCaptured(Uri.fromFile(file)) }
                            }
                            override fun onError(exception: ImageCaptureException) = attempt.fail(CameraIssue.PHOTO)
                        }
                    )
                }
            },
            modifier = Modifier.align(Alignment.BottomCenter).padding(BrandSpacing.SurfaceInset).size(BrandDimensions.Shutter),
            containerColor = MaterialTheme.colorScheme.primary,
        ) {
            Icon(Icons.Default.Camera, "Take Photo", tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

private fun Context.getOutputDirectory(): File {
    // Get the app-specific media directory using modern approach
    val mediaDir = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
        File(getExternalFilesDir(null), "CouponTracker").apply { mkdirs() }
    } else {
        @Suppress("DEPRECATION")
        externalMediaDirs.firstOrNull()?.let {
            File(it, "CouponTracker").apply { mkdirs() }
        }
    }
    return if (mediaDir != null && mediaDir.exists()) mediaDir else filesDir
}
