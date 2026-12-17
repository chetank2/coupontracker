package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.viewmodel.QRScannerUiState
import com.example.coupontracker.ui.components.*
import androidx.compose.runtime.saveable.rememberSaveable
import android.widget.Toast
import androidx.camera.core.ImageAnalysis
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.viewmodel.QRScannerViewModel
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandColors

/**
 * Screen for scanning QR codes
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QRScannerScreen(
    navController: NavController,
    viewModel: QRScannerViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    var processingStarted by rememberSaveable { mutableStateOf(false) }
    var saveStarted by rememberSaveable { mutableStateOf(false) }

    // Barcode scanner options
    val options = remember {
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_QR_CODE,
                Barcode.FORMAT_AZTEC,
                Barcode.FORMAT_DATA_MATRIX,
                Barcode.FORMAT_PDF417
            )
            .build()
    }

    // Handle scan result
    LaunchedEffect(uiState.scannedBarcode) {
        if (!uiState.isProcessing || processingStarted) return@LaunchedEffect
        uiState.scannedBarcode?.let { barcode ->
            processingStarted = true
            when (barcode.valueType) {
                Barcode.TYPE_URL -> {
                    barcode.url?.let { url ->
                        viewModel.processUrl(url.url ?: "")
                    }
                }
                Barcode.TYPE_TEXT -> {
                    barcode.rawValue?.let { text ->
                        viewModel.processText(text)
                    }
                }
                else -> {
                    barcode.rawValue?.let { value ->
                        viewModel.processText(value)
                    }
                }
            }
        }
    }

    // Handle processing result
    LaunchedEffect(uiState.coupon) {
        uiState.coupon?.let {
            if (!uiState.canStartSave(saveStarted)) return@LaunchedEffect
            saveStarted = true
            viewModel.saveCoupon()
        }
    }

    // Handle save result
    LaunchedEffect(uiState.isSaved) {
        if (uiState.isSaved) {
            Toast.makeText(context, "Coupon saved successfully", Toast.LENGTH_SHORT).show()
            navController.popBackStack()
        }
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = "QR scanner",
                navigationIcon = {
                    BrandIconAction(onClick = { navController.popBackStack() }) {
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
            if (uiState.stopScan(processingStarted, saveStarted)) {
                ScreenMessage(
                    "Couldn’t finish the scan",
                    "Check the Vault before adding this coupon again.",
                    "Go back", { navController.popBackStack() },
                )
            } else if (uiState.isProcessing || uiState.coupon != null || uiState.isSaving) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else CameraSurface(
                alternative = "Go back",
                onAlternative = { navController.popBackStack() },
                captureMode = null,
                analyzer = { attempt ->
                    val scanner = BarcodeScanning.getClient(options)
                    attempt.release = scanner::close
                    qrAnalyzer(scanner, attempt) { barcode ->
                        if (viewModel.uiState.value.scannedBarcode == null) viewModel.onBarcodeDetected(barcode)
                    }
                },
            ) { _, _ ->
                // Scanning overlay
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(BrandSpacing.Major),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(BrandDimensions.ScanFrame)
                            .border(
                                width = BrandStroke.Selected,
                                color = MaterialTheme.colorScheme.primary,
                                shape = BrandShapes.CardShape
                            )
                            .border(BrandDimensions.GuideStroke, BrandColors.Surface, BrandShapes.CardShape)
                    )
                }

                // Instructions
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(BrandSpacing.SurfaceInset)
                ) {
                    BrandCard(
                        shape = BrandShapes.CardShape,
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Text(
                            text = "Point camera at a QR code or barcode",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(BrandSpacing.SurfaceInset),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}

@android.annotation.SuppressLint("UnsafeOptInUsageError")
private fun qrAnalyzer(
    scanner: BarcodeScanner,
    attempt: CameraAttempt,
    onCode: (Barcode) -> Unit,
) = ImageAnalysis.Analyzer { proxy ->
    val lease = FrameLease(proxy::close)
    try {
        val media = proxy.image
        if (!attempt.current || media == null) {
            lease.close()
        } else {
            scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                .addOnCompleteListener { task ->
                    lease.finish(attempt) {
                        if (!task.isSuccessful) attempt.fail(CameraIssue.DECODE)
                        else task.result.firstOrNull()?.let { code ->
                            val value = if (code.valueType == Barcode.TYPE_URL) code.url?.url else code.rawValue
                            if (value.isNullOrBlank()) attempt.fail(CameraIssue.DECODE) else onCode(code)
                        }
                    }
                }
        }
    } catch (_: Exception) {
        lease.close()
        attempt.fail(CameraIssue.DECODE)
    }
}

// A restored save marker without the original scan is ambiguous. Do not restart scanning or saving.
internal fun QRScannerUiState.stopScan(processingStarted: Boolean, saveStarted: Boolean) =
    error != null || (scannedBarcode == null && (processingStarted || saveStarted)) ||
        (scannedBarcode != null && !isProcessing && coupon == null)

internal fun QRScannerUiState.canStartSave(saveStarted: Boolean) =
    coupon != null && !saveStarted && !isSaved && !isSaving && error == null
