package com.example.coupontracker.ui.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.components.UnifiedCouponForm
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.util.ExtractionLogBuffer
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.viewmodel.CouponFormViewModel
import com.example.coupontracker.ui.viewmodel.CouponSaveResult
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.ui.viewmodel.CandidateFormStage
import com.example.coupontracker.ui.viewmodel.CandidateReviewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.text.SimpleDateFormat
import java.util.Locale

private const val TAG = "CouponFormScreen"

/**
 * Screen for editing coupon details with a consistent form
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CouponFormScreen(
    navController: NavController,
    imageUri: String?,
    editCouponId: Long? = null,
    isBatchMode: Boolean = false,
    sourceType: SourceType = SourceType.GALLERY,
    processingSessionId: String? = null,
    processingCandidateId: String? = null,
    viewModel: CouponFormViewModel = hiltViewModel(),
    previewCoupon: Coupon? = null
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val clipboard = remember { context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }

    val persistedImageUri = uiState.persistedImageUri
    val previewImageUriString = persistedImageUri ?: imageUri
    val previewImageUri = previewImageUriString
        ?.takeIf { it.isNotBlank() }
        ?.let { Uri.parse(it) }

    // Form fields
    var storeName by remember { mutableStateOf(uiState.couponInfo?.storeName ?: "") }

    var description by remember { mutableStateOf(uiState.couponInfo?.description ?: "") }
    var code by remember { mutableStateOf(uiState.couponInfo?.redeemCode ?: "") }
    var expiryDateString by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(uiState.couponInfo?.category ?: "") }

    LaunchedEffect(editCouponId) {
        val id = editCouponId ?: return@LaunchedEffect
        if (id > 0L) {
            viewModel.loadCouponForEdit(id)
        }
    }

    LaunchedEffect(previewCoupon, editCouponId) {
        if ((editCouponId ?: 0L) > 0L) return@LaunchedEffect
        previewCoupon?.let(viewModel::loadPreviewCoupon)
    }

    // Initialize with image URI
    LaunchedEffect(imageUri, editCouponId, previewCoupon) {
        if ((editCouponId ?: 0L) > 0L) return@LaunchedEffect
        if (previewCoupon != null) return@LaunchedEffect
        if (processingSessionId != null) return@LaunchedEffect
        val uriString = imageUri?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect

        viewModel.processImageUri(Uri.parse(uriString), sourceType)
    }

    LaunchedEffect(processingSessionId, processingCandidateId, editCouponId) {
        if ((editCouponId ?: 0L) > 0L) return@LaunchedEffect
        processingSessionId?.let { viewModel.observeCandidateSession(it, processingCandidateId) }
    }

    LaunchedEffect(uiState.multiPreviewSessionId) {
        uiState.multiPreviewSessionId?.let { sessionId ->
            navController.navigate(Screen.MultiCandidatePreview.createRoute(sessionId)) {
                launchSingleTop = true
            }
            viewModel.consumeMultiPreviewNavigation()
        }
    }

    // Update form fields when coupon info changes
    LaunchedEffect(uiState.couponInfo) {
        uiState.couponInfo?.let { info ->
            storeName = info.storeName
            description = info.description
            code = info.redeemCode ?: ""
            category = info.category ?: ""

            // Format expiry date if available
            val expiryDate = info.expiryDate
            if (expiryDate != null) {
                val format = SimpleDateFormat("MM/dd/yyyy", Locale.getDefault())
                expiryDateString = format.format(expiryDate)
            } else {
                expiryDateString = ""
            }
        }
    }

    // Handle save result
    LaunchedEffect(uiState.saveResult) {
        val result = uiState.saveResult ?: return@LaunchedEffect
        val message = when (result) {
            CouponSaveResult.SAVED -> "Coupon saved successfully"
            CouponSaveResult.UPDATED -> "Coupon updated"
            CouponSaveResult.ALREADY_SAVED -> "Coupon already saved"
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        if ((editCouponId ?: 0L) > 0L) {
            navController.popBackStack()
        } else if (isBatchMode) {
            navController.navigate(Screen.BatchScanner.route) {
                popUpTo(Screen.BatchScanner.route) { inclusive = true }
            }
        } else {
            navController.navigate(Screen.Home.route) {
                popUpTo(Screen.Home.route) { inclusive = true }
            }
        }
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = if ((editCouponId ?: 0L) > 0L) "Edit coupon" else "Check coupon",
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { paddingValues ->
        // Show loading indicator while processing
        if (uiState.isProcessing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Extracting coupon data...",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "This may take up to 1 minute",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (uiState.candidateStage == CandidateFormStage.PROCESSING_CONTINUES) {
            CandidateStatusPanel(
                title = "Processing continues in the background",
                message = "You can leave this screen. This upload keeps the same processing session and will not start again.",
                imageUri = previewImageUriString,
                onBack = { navController.popBackStack() },
                onHome = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Home.route) { inclusive = true }
                    }
                },
                singleBackgroundAction = true,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        } else if (uiState.candidateStage == CandidateFormStage.REVIEW_REQUIRED) {
            CandidateReviewPanel(
                title = "Coupon needs review",
                message = uiState.error
                    ?: "The coupon could not be isolated with enough evidence to show editable extracted fields.",
                candidates = uiState.candidateReviewModels,
                onReviewCandidate = viewModel::reviewCandidate,
                onSelectCrop = uiState.userCropTarget?.let { target ->
                    {
                        navController.navigate(
                            Screen.UserCrop.createRoute(target.sessionId, target.layoutRevision)
                        )
                    }
                },
                onBack = { navController.popBackStack() },
                onHome = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Home.route) { inclusive = true }
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        } else if (uiState.candidateStage == CandidateFormStage.FAILED &&
            uiState.couponInfo == null
        ) {
            CandidateStatusPanel(
                title = "Coupon extraction failed",
                message = uiState.error ?: "No reviewable coupon was found.",
                imageUri = previewImageUriString,
                onBack = { navController.popBackStack() },
                onHome = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Home.route) { inclusive = true }
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        } else {
            val reviewFields = uiState.reviewFields
                ?.takeIf { uiState.candidateStage == CandidateFormStage.REVIEW }
            val reviewCropUri = uiState.persistedImageUri
            UnifiedCouponForm(
                storeName = storeName,
                onStoreNameChange = { storeName = it },
                description = description,
                onDescriptionChange = { description = it },
                code = code,
                onCodeChange = {
                    code = it
                    if (it.isNotBlank()) viewModel.setReviewCodeAbsence(null)
                    if (uiState.selectedCodeAlternative != null &&
                        it != uiState.selectedCodeAlternative
                    ) {
                        viewModel.selectReviewCodeAlternative(null)
                    }
                },
                expiryDateString = expiryDateString,
                onExpiryDateStringChange = {
                    expiryDateString = it
                },
                category = category,
                onCategoryChange = { category = it },
                imageUri = previewImageUri,
                onSave = {
                val expiryDate = try {
                    if (expiryDateString.isNotBlank()) {
                        val format = SimpleDateFormat("MM/dd/yyyy", Locale.getDefault())
                        format.parse(expiryDateString)
                    } else {
                        null
                    }
                } catch (e: Exception) {
                    null
                }

                    viewModel.saveCoupon(
                        storeName = storeName,
                        description = description,
                        code = code,
                        expiryDate = expiryDate,
                        category = category,
                        imageUri = previewImageUriString?.takeIf { it.isNotBlank() }
                    )
                },
                onCopyLogs = {
                    val logText = ExtractionLogBuffer.getLogText().ifBlank { "No log data recorded yet." }
                    val clip = ClipData.newPlainText("Coupon diagnostics", logText)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(context, "Diagnostic data copied", Toast.LENGTH_SHORT).show()
                    ExtractionLogBuffer.appendInfo(TAG, "Log data copied to clipboard from compose UI (${logText.length} chars)")
                },
                isSaving = uiState.isSaving,
                error = uiState.error,
                extraContentBeforeActions = if (
                    uiState.candidateStage == CandidateFormStage.REVIEW
                ) {
                    {
                        Text(
                            text = "Confirm missing coupon details",
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (code.isBlank()) {
                            Text(
                                text = "Redeem code",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = uiState.reviewCodeAbsence ==
                                        CandidateReviewCodeAbsence.NO_CODE_NEEDED,
                                    onClick = {
                                        viewModel.setReviewCodeAbsence(
                                            CandidateReviewCodeAbsence.NO_CODE_NEEDED
                                        )
                                    }
                                )
                                Text("No code needed")
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = uiState.reviewCodeAbsence ==
                                        CandidateReviewCodeAbsence.NOT_VISIBLE,
                                    onClick = {
                                        viewModel.setReviewCodeAbsence(
                                            CandidateReviewCodeAbsence.NOT_VISIBLE
                                        )
                                    }
                                )
                                Text("Code is not visible")
                            }
                        }
                        uiState.reviewSaveError?.let { message ->
                            Text(
                                text = message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                } else {
                    null
                },
                storeSupport = reviewFields?.let { fields ->
                    { CandidateFieldReviewRow(fields.store, reviewCropUri) }
                },
                descriptionSupport = reviewFields?.let { fields ->
                    { CandidateFieldReviewRow(fields.offer, reviewCropUri) }
                },
                codeSupport = reviewFields?.let { fields ->
                    {
                        CandidateFieldReviewRow(
                            review = fields.code,
                            cropUri = reviewCropUri,
                            codeClass = fields.codeClass,
                            extra = (fields.codeClass as? CandidateCodeReviewClass.Disputed)?.let { disputed ->
                                {
                                    Text(
                                        text = "Pick the code that matches the coupon, or type it",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    disputed.alternatives.forEach { alternative ->
                                        FilterChip(
                                            selected = code == alternative.value,
                                            onClick = {
                                                code = alternative.value
                                                viewModel.selectReviewCodeAlternative(alternative.value)
                                            },
                                            label = {
                                                Text(
                                                    text = alternative.value,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        )
                    }
                },
                expirySupport = reviewFields?.let { fields ->
                    { CandidateFieldReviewRow(fields.expiry, reviewCropUri) }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(BrandSpacing.ContentEdge)
            )
        }
    }
}

@Composable
private fun CandidateReviewPanel(
    title: String,
    message: String,
    candidates: List<CandidateReviewModel>,
    onReviewCandidate: (String) -> Unit,
    onSelectCrop: (() -> Unit)?,
    onBack: () -> Unit,
    onHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LazyColumn(
        modifier = modifier.padding(BrandSpacing.ContentEdge),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(text = title, style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(candidates, key = { it.candidateId }) { candidate ->
            HorizontalDivider()
            Text(
                text = "${candidate.completeness.replace('_', ' ')} · ${candidate.status.replace('_', ' ')}",
                style = MaterialTheme.typography.titleSmall
            )
            candidate.imageUri?.takeIf(String::isNotBlank)?.let { uri ->
                AsyncImage(
                    model = ImageRequest.Builder(context).data(uri).crossfade(true).build(),
                    contentDescription = "Detected coupon crop",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(200.dp)
                )
            }
            candidate.acceptedFields.forEach { (field, value) ->
                Text("${field.lowercase().replaceFirstChar(Char::uppercase)}: $value")
            }
            candidate.reason?.takeIf(String::isNotBlank)?.let { reason ->
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (candidate.canReview) {
                OutlinedButton(onClick = { onReviewCandidate(candidate.candidateId) }) {
                    Text("Review this coupon")
                }
            }
        }
        onSelectCrop?.let { selectCrop ->
            item {
                Button(onClick = selectCrop, modifier = Modifier.fillMaxWidth()) {
                    Text("Select coupon area")
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                    Text("Back")
                }
                Button(onClick = onHome, modifier = Modifier.weight(1f)) {
                    Text("Home")
                }
            }
        }
    }
}

@Composable
private fun CandidateStatusPanel(
    title: String,
    message: String,
    imageUri: String?,
    onBack: () -> Unit,
    onHome: () -> Unit,
    singleBackgroundAction: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(
        modifier = modifier.padding(BrandSpacing.ContentEdge),
        verticalArrangement = Arrangement.Top
    ) {
        Text(text = title, style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        imageUri?.takeIf { it.isNotBlank() }?.let { uri ->
            Spacer(modifier = Modifier.height(20.dp))
            AsyncImage(
                model = ImageRequest.Builder(context).data(uri).crossfade(true).build(),
                contentDescription = "Coupon source or owned crop",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
            if (singleBackgroundAction) {
                Button(onClick = onHome, modifier = Modifier.fillMaxWidth()) {
                    Text("Continue in background")
                }
            } else Row(
                modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                Text("Back")
            }
                Button(onClick = onHome, modifier = Modifier.weight(1f)) {
                    Text("Home")
                }
            }
    }
}
