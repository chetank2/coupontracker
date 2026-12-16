package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.compose.runtime.remember
import com.example.coupontracker.ui.components.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.viewmodel.UnifiedUploadViewModel

/**
 * Screen for unified upload functionality (single image, multiple images, PDFs)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedUploadScreen(
    navController: NavController,
    viewModel: UnifiedUploadViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    
    val choice = remember { FileChoice() }
    val singleImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        choice.receive(uri, viewModel::addSingleImage)
    }
    
    // Multiple image picker launcher
    val multipleImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        choice.receive(uris) {
            uris.forEach { uri ->
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: SecurityException) {
                    // Ignore if permission cannot be persisted (e.g., legacy providers)
                }
            }
            viewModel.addMultipleImages(uris)
        }
    }
    
    // PDF picker launcher
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        choice.receive(uri, viewModel::addPdf)
    }
    
    // Handle navigation to coupon details
    LaunchedEffect(uiState.processedCoupon) {
        uiState.processedCoupon?.let { coupon ->
            // Navigate to coupon details or edit screen
            navController.navigate(
                Screen.CouponForm.createRoute(
                    imageUri = coupon.imageUri ?: "",
                    isBatchMode = false
                )
            )
        }
    }

    LaunchedEffect(uiState.selectedSingleImageUri) {
        uiState.selectedSingleImageUri?.let { uri ->
            navController.navigate(
                Screen.CouponForm.createRoute(
                    imageUri = uri.toString(),
                    sourceType = com.example.coupontracker.domain.processing.SourceType.GALLERY
                )
            )
            viewModel.resetState()
        }
    }

    LaunchedEffect(uiState.processingSessionId) {
        uiState.processingSessionId?.let { sessionId ->
            navController.navigate(Screen.CandidateSession.createRoute(sessionId))
            viewModel.resetState()
        }
    }

    // Handle navigation to batch scanner
    LaunchedEffect(uiState.navigateToBatchScanner) {
        if (uiState.navigateToBatchScanner) {
            navController.navigate(Screen.BatchScanner.createRoute(uiState.intakeBatchId))
            viewModel.resetState()
        }
    }
    
    Scaffold(
        topBar = {
            BrandTopBar(
                title = "Upload coupon",
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(BrandSpacing.SurfaceInset),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.Upload,
                contentDescription = null,
                modifier = Modifier.size(BrandDimensions.LargeIllustration),
                tint = MaterialTheme.colorScheme.primary
            )
            
            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
            
            Text(
                text = "Upload Coupon",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
            
            Spacer(modifier = Modifier.height(BrandSpacing.Inline))
            
            Text(
                text = "Choose a file to upload",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Spacer(modifier = Modifier.height(BrandSpacing.Major))
            
            FileFeedback(choice)
            if (uiState.error != null && !choice.dismissed && !choice.unavailable) {
                ScreenMessage("Couldn’t open the upload", "Check file access or choose a different file.")
            }
            // Single image upload button
            Button(
                onClick = { choice.open { singleImagePickerLauncher.launch("image/*") } },
                enabled = !uiState.isProcessing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Image, contentDescription = null)
                Spacer(modifier = Modifier.width(BrandSpacing.Inline))
                Text("Upload Single Image")
            }
            
            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
            
            // Multiple images upload button
            Button(
                onClick = { choice.open { multipleImagePickerLauncher.launch(arrayOf("image/*")) } },
                enabled = !uiState.isProcessing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                Spacer(modifier = Modifier.width(BrandSpacing.Inline))
                Text("Upload Multiple Images")
            }
            
            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
            
            // PDF upload button
            Button(
                onClick = { choice.open { pdfPickerLauncher.launch("application/pdf") } },
                enabled = !uiState.isProcessing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                Spacer(modifier = Modifier.width(BrandSpacing.Inline))
                Text("Upload PDF")
            }
            
            // Show loading indicator if processing
            if (uiState.isProcessing) {
                Spacer(modifier = Modifier.height(BrandSpacing.Major))
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                Text(
                    text = "Processing...",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            
        }
    }
}
