package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.components.BrandFloatingAction
import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.components.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.Manifest
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.rememberAsyncImagePainter
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.viewmodel.BatchScannerViewModel
import com.example.coupontracker.ui.viewmodel.ImageProcessingStatus
import com.example.coupontracker.ui.viewmodel.SelectedImage
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.example.coupontracker.ui.theme.BrandShapes

/**
 * Screen for batch scanning of multiple coupons
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun BatchScannerScreen(
    navController: NavController,
    intakeBatchId: String? = null,
    viewModel: BatchScannerViewModel = hiltViewModel()
) {
    val context = LocalContext.current

    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(intakeBatchId) { intakeBatchId?.let(viewModel::consumeIntakeBatch) }

    // Camera permission state
    var denied by remember { mutableStateOf(false) }
    val cameraPermissionState = rememberPermissionState(Manifest.permission.CAMERA) { granted ->
        denied = !granted
        if (granted) navController.navigate(Screen.UnifiedCamera.route)
    }
    val choice = remember { FileChoice() }
    var chosePdf by remember { mutableStateOf(false) }
    val shared by viewModel.shared.collectAsState()
    val busy = uiState.isProcessing || uiState.isSaving || uiState.saveFailed || uiState.saved
    val canScan = !busy && shared != SharedRead.Reading && uiState.selectedImages.isNotEmpty() && uiState.processedCoupons.isEmpty() &&
        uiState.processingSessionIds.isEmpty()

    // Image picker launcher for multiple images
    val multipleImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        chosePdf = false
        choice.receiveBatch(uris) {
            uris.forEach { uri ->
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: SecurityException) {
                    Log.w("BatchScannerScreen", "Using temporary file access")
                }
            }
            viewModel.addImages(uris)
        }
    }

    // PDF picker launcher
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        chosePdf = true
        choice.receiveBatch(uri, viewModel::addPdf)
    }

    // Navigation and rotation can dispose this composition while the batch is still active.
    LaunchedEffect(uiState.saved) {
        if (uiState.saved) {
            Toast.makeText(context, "All coupons saved", Toast.LENGTH_SHORT).show()
            navController.popBackStack()
        }
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = "Batch scanner",
                navigationIcon = {
                    BrandIconAction(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (canScan) {
                        BrandIconAction(
                            onClick = { viewModel.clearImages() }
                        ) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear All")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (canScan) {
                BrandFloatingAction(
                    onClick = { viewModel.processImages() },
                    icon = { Icon(Icons.Default.Scanner, contentDescription = null) },
                    text = { Text("Scan All") },
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (uiState.isSaving || uiState.saveFailed || uiState.saved) {
                BatchSaveFeedback(uiState.isSaving, uiState.saveFailed) { navController.popBackStack() }
            } else {
                Column(Modifier.fillMaxWidth().heightIn(max = BrandDimensions.ListLimit).verticalScroll(rememberScrollState())) {
                    SharedFeedback(shared)
                    FileFeedback(choice) {
                        choice.open {
                            if (chosePdf) pdfPickerLauncher.launch("application/pdf")
                            else multipleImagePickerLauncher.launch(arrayOf("image/*"))
                        }
                    }
                    if (denied && !cameraPermissionState.status.isGranted) {
                        PermissionHelp("Allow camera access or choose a file") { cameraPermissionState.launchPermissionRequest() }
                    }
                }
                if (shared != SharedRead.Reading) {
                    if (uiState.error != null) {
                        ScreenMessage("Couldn’t finish scanning", "Check the selected files and scan again, or choose another image.")
                    }
                    val usingFallback = viewModel.isOcrFallbackActive() && uiState.error == null && !busy
                    if (!usingFallback && uiState.notice != null && uiState.error == null) {
                        ScreenMessage("Scanning options changed", "Check the reader settings if results are incomplete.")
                    }

                    if (usingFallback) {
                        BatchScanningFallbackBanner(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = BrandSpacing.SurfaceInset, vertical = BrandSpacing.Inline)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f, fill = true)
                    ) {
                        val batchScanningSupported = viewModel.isBatchScanningSupported()

                        if (!batchScanningSupported && uiState.selectedImages.isNotEmpty() && !uiState.isProcessing) {
                            // Show warning about batch scanning unavailability
                            BatchScanningUnavailableWarning(
                                onUseSingleScan = {
                                    Toast.makeText(context, "Please use single scan mode", Toast.LENGTH_SHORT).show()
                                    navController.popBackStack()
                                },
                                onClearImages = {
                                    viewModel.clearImages()
                                }
                            )
                        } else when {
                            uiState.isProcessing -> {
                                // Show loading indicator
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        CircularProgressIndicator()
                                        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                                        val currentLabel = uiState.currentlyProcessingImage?.displayName
                                        Text(
                                            text = buildString {
                                                append("Processing ${uiState.processedCount}/${uiState.selectedImages.size} images")
                                                if (!currentLabel.isNullOrBlank()) {
                                                    append("\n")
                                                    append(currentLabel)
                                                }
                                            },
                                            style = MaterialTheme.typography.bodyLarge,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                            uiState.processingSessionIds.isNotEmpty() -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(BrandSpacing.Section),
                                    verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)
                                ) {
                                    Text(
                                        text = "Batch accepted",
                                        style = MaterialTheme.typography.headlineSmall
                                    )
                                    Text(
                                        text = "Open an image to edit the coupon details.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    uiState.processingSessionIds.forEachIndexed { index, sessionId ->
                                        BrandAction(tier = BrandButtonTier.Secondary,
                                            onClick = {
                                                navController.navigate(Screen.CandidateSession.createRoute(sessionId))
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Open image ${index + 1}")
                                        }
                                    }
                                }
                            }
                            uiState.processedCoupons.isNotEmpty() -> {
                                // Show processed coupons
                                ProcessedCouponsView(
                                    coupons = uiState.processedCoupons,
                                    imageStatuses = uiState.imageProcessingStatuses,
                                    onSaveAll = viewModel::saveAllCoupons,
                                    onEditCoupon = { index ->
                                        // Navigate to CouponFormScreen with the coupon image
                                        val coupon = uiState.processedCoupons[index]
                                        coupon.imageUri?.let { imageUri ->
                                            navController.navigate(
                                                Screen.CouponForm.createRoute(
                                                    imageUri = imageUri,
                                                    isBatchMode = true,
                                                    sourceType = com.example.coupontracker.domain.processing.SourceType.BATCH
                                                )
                                            )
                                        }
                                    },
                                    onRemoveCoupon = { index ->
                                        viewModel.removeCoupon(index)
                                    },
                                    onScanMore = {
                                        viewModel.resetProcessedCoupons()
                                    }
                                )
                            }
                            uiState.selectedImages.isEmpty() -> {
                                // Show empty state with options to add images
                                EmptyBatchScannerView(
                                    onAddFromGallery = {
                                        choice.open { multipleImagePickerLauncher.launch(arrayOf("image/*")) }
                                    },
                                    onAddFromCamera = {
                                        if (cameraPermissionState.status.isGranted) {
                                            navController.navigate(Screen.UnifiedCamera.route)
                                        } else {
                                            denied = !launchAvailable { cameraPermissionState.launchPermissionRequest() }
                                        }
                                    },
                                    onAddFromPdf = {
                                        choice.open { pdfPickerLauncher.launch("application/pdf") }
                                    }
                                )
                            }
                            else -> {
                                // Show selected images
                                SelectedImagesView(
                                    images = uiState.selectedImages,
                                    onRemoveImage = { index ->
                                        viewModel.removeImage(index)
                                    },
                                    onAddMore = {
                                        choice.open { multipleImagePickerLauncher.launch(arrayOf("image/*")) }
                                    }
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
fun BatchScanningFallbackBanner(modifier: Modifier = Modifier) {
    BrandCard(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(BrandSpacing.SurfaceInset),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary
            )

            Spacer(modifier = Modifier.width(BrandSpacing.Sibling))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Batch reader limited",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = BrandType.Emphasis
                )
                Spacer(modifier = Modifier.height(BrandSpacing.Related))
                Text(
                    text = "Multi-coupon scanning is using the basic reader in this build. For best results, scan one coupon at a time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(modifier = Modifier.height(BrandSpacing.Related))
                Text(
                    text = "You can edit missing details before saving.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

@Composable
fun BatchScanningUnavailableWarning(
    onUseSingleScan: () -> Unit,
    onClearImages: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(BrandSpacing.Section),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Warning,
            contentDescription = null,
            modifier = Modifier.size(BrandDimensions.EmptyIllustration),
            tint = MaterialTheme.colorScheme.error
        )
        
        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
        
        Text(
            text = "Batch Scanning Unavailable",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.error
        )
        
        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
        
        BrandCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer
            )
        ) {
            Column(
                modifier = Modifier.padding(BrandSpacing.SurfaceInset)
            ) {
                Text(
                    text = "Multi-coupon scanning is limited",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(BrandSpacing.Inline))
                Text(
                    text = "This build checks one coupon most reliably. Use a clear single-coupon screenshot for best results.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                Text(
                    text = "Please use:",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = BrandType.Emphasis
                )
                Text(
                    text = "• Scan individual coupons\n• Upload clear screenshots\n• Use manual entry for bulk additions",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        
        Spacer(modifier = Modifier.height(BrandSpacing.Section))
        
        BrandAction(
            onClick = onUseSingleScan,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.CameraAlt, contentDescription = null)
            Spacer(modifier = Modifier.width(BrandSpacing.Inline))
            Text("Use Single Scan Mode")
        }
        
        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
        
        BrandAction(tier = BrandButtonTier.Secondary,
            onClick = onClearImages,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Clear Images")
        }
        
        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
        
        Text(
            text = "See CRITICAL_PRODUCTION_BLOCKERS.md for details",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun EmptyBatchScannerView(
    onAddFromGallery: () -> Unit,
    onAddFromCamera: () -> Unit,
    onAddFromPdf: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize().verticalScroll(rememberScrollState())
            .padding(BrandSpacing.SurfaceInset),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Collections,
            contentDescription = null,
            modifier = Modifier.size(BrandDimensions.LargeIllustration),
            tint = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

        Text(
            text = "No Images Selected",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(BrandSpacing.Inline))

        Text(
            text = "Add images to scan multiple coupons at once",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(BrandSpacing.Major))

        // Option buttons
        BrandAction(
            onClick = onAddFromGallery,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.PhotoLibrary, contentDescription = null)
            Spacer(modifier = Modifier.width(BrandSpacing.Inline))
            Text("Select from Gallery")
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

        BrandAction(
            onClick = onAddFromCamera,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Camera, contentDescription = null)
            Spacer(modifier = Modifier.width(BrandSpacing.Inline))
            Text("Take Photo")
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

        BrandAction(
            onClick = onAddFromPdf,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.PictureAsPdf, contentDescription = null)
            Spacer(modifier = Modifier.width(BrandSpacing.Inline))
            Text("Import from PDF")
        }
    }
}

@Composable
fun SelectedImagesView(
    images: List<SelectedImage>,
    onRemoveImage: (Int) -> Unit,
    onAddMore: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(BrandSpacing.SurfaceInset)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${images.size} Files Selected",
                style = MaterialTheme.typography.titleMedium
            )

            BrandAction(
                onClick = onAddMore,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(BrandSpacing.Related))
                Text("Add More")
            }
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)
        ) {
            itemsIndexed(
                items = images,
                key = { _, image -> image.uri.toString() }
            ) { index, image ->
                ImageItem(
                    image = image,
                    onRemove = { onRemoveImage(index) }
                )
            }
        }
    }
}

@Composable
fun ImageItem(
    image: SelectedImage,
    onRemove: () -> Unit
) {
    BrandCard(
        modifier = Modifier
            .fillMaxWidth()
            .height(BrandDimensions.ThumbnailHeight),
        shape = BrandShapes.CardShape
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            if (image.isImage()) {
                Image(
                    painter = rememberAsyncImagePainter(image.uri),
                    contentDescription = "Selected Image",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.PictureAsPdf,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(BrandSpacing.Inline))
                    Text(
                        text = image.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Remove button
            BrandIconAction(
                onClick = onRemove,
                insetInk = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(BrandSpacing.Related)
                    .size(BrandDimensions.TouchTarget)
                    .background(
                        color = MaterialTheme.colorScheme.surface,
                        shape = BrandShapes.PillShape
                    )
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(BrandDimensions.IconSmall)
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(
                        color = MaterialTheme.colorScheme.surface,
                        shape = BrandShapes.Sharp.copy(topEnd = BrandShapes.Small.topEnd)
                    )
                    .padding(horizontal = BrandSpacing.Inline, vertical = BrandSpacing.Related)
            ) {
                Text(
                    text = image.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun ProcessedCouponsView(
    coupons: List<Coupon>,
    imageStatuses: List<ImageProcessingStatus>,
    onSaveAll: () -> Unit,
    onEditCoupon: (Int) -> Unit,
    onRemoveCoupon: (Int) -> Unit,
    onScanMore: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(BrandSpacing.SurfaceInset)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${coupons.size} Coupons Found",
                style = MaterialTheme.typography.titleMedium
            )

            BrandAction(
                onClick = onScanMore,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(BrandSpacing.Related))
                Text("Scan More")
            }
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

        if (imageStatuses.isNotEmpty()) {
            ProcessingSummary(statuses = imageStatuses)
            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)
        ) {
            items(coupons.size) { index ->
                CouponItem(
                    coupon = coupons[index],
                    onEdit = { onEditCoupon(index) },
                    onRemove = { onRemoveCoupon(index) }
                )
            }
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

        BrandAction(
            onClick = onSaveAll,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Save, contentDescription = null)
            Spacer(modifier = Modifier.width(BrandSpacing.Inline))
            Text("Save All Coupons")
        }
    }
}

@Composable
fun CouponItem(
    coupon: Coupon,
    onEdit: () -> Unit,
    onRemove: () -> Unit
) {
    BrandCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = BrandSpacing.Related),
        shape = BrandShapes.CouponCard
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(BrandSpacing.SurfaceInset)
        ) {
            Box(
                modifier = Modifier
                    .size(BrandDimensions.Shutter)
                    .clip(BrandShapes.Small)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                coupon.imageUri?.let { imageUri ->
                    Image(
                        painter = rememberAsyncImagePainter(imageUri),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } ?: run {
                    Icon(
                        imageVector = Icons.Default.LocalOffer,
                        contentDescription = null,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(BrandDimensions.IconTile),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.width(BrandSpacing.Sibling))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = coupon.storeName,
                        style = MaterialTheme.typography.titleMedium
                    )

                    Row {
                        BrandIconAction(
                            onClick = onEdit,
                            modifier = Modifier.size(BrandDimensions.TouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(BrandDimensions.IconToolbar)
                            )
                        }

                        BrandIconAction(
                            onClick = onRemove,
                            modifier = Modifier.size(BrandDimensions.TouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Remove",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(BrandDimensions.IconToolbar)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(BrandSpacing.Related))

                Text(
                    text = coupon.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(BrandSpacing.Inline))

                val expiryText = remember(coupon.expiryDate) {
                    coupon.expiryDate?.let {
                        java.text.DateFormat.getDateInstance().format(it)
                    }
                }

                Column {
                    DescriptionUtils.extractCashbackLine(coupon.description)?.let { detail ->
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    coupon.redeemCode?.let {
                        Spacer(modifier = Modifier.height(BrandSpacing.Related))
                        Text(
                            text = "Code: $it",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    expiryText?.let { formattedDate ->
                        Spacer(modifier = Modifier.height(BrandSpacing.Related))
                        Text(
                            text = "Expiry: $formattedDate",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ProcessingSummary(statuses: List<ImageProcessingStatus>) {
    BrandCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(BrandSpacing.SurfaceInset),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)
        ) {
            Text(
                text = "Processing Summary",
                style = MaterialTheme.typography.titleSmall
            )

            statuses.forEach { status ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)
                ) {
                    val icon = if (status.success) Icons.Default.Check else Icons.Default.Error
                    val iconTint = if (status.success) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }

                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = status.image.displayName,
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Text(
                            text = if (status.success) {
                                "${status.couponsFound} coupon(s) extracted"
                            } else {
                                "Couldn’t read this image. Try a clearer copy."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BatchSaveFeedback(saving: Boolean, failed: Boolean, back: () -> Unit) {
    when {
        saving -> ScreenMessage("Saving coupons…")
        failed -> ScreenMessage(
            "Couldn’t save every coupon",
            "Some coupons may already be saved. Check the Vault before adding any again.",
            "Go back", back,
        )
        else -> ScreenMessage("Coupons saved")
    }
}
