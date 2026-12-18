package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.theme.BrandMotion
import com.example.coupontracker.ui.components.BrandAction
import com.example.coupontracker.ui.components.BrandIconAction
import com.example.coupontracker.ui.components.BrandButtonTier
import com.example.coupontracker.ui.components.brandGutter
import com.example.coupontracker.ui.theme.BrandDimensions
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.components.CouponSourcePreview
import com.example.coupontracker.ui.components.CouponTaskFormSaveBar
import com.example.coupontracker.ui.components.CouponTaskFormTopBar
import com.example.coupontracker.ui.components.ReviewSourceImage
import com.example.coupontracker.ui.components.UnifiedCouponForm
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.viewmodel.CouponFormViewModel
import com.example.coupontracker.ui.viewmodel.CouponSaveResult
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.viewmodel.CandidateFormStage
import com.example.coupontracker.ui.review.CouponSelector
import com.example.coupontracker.ui.viewmodel.CouponFormUiState
import java.text.SimpleDateFormat
import java.util.Locale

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
    previewCoupon: Coupon? = null,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val isEditing = editCouponId != null

    val persistedImageUri = uiState.persistedImageUri
    val previewImageUriString = persistedImageUri ?: imageUri
    val previewImageUri = previewImageUriString
        ?.takeIf { it.isNotBlank() }
        ?.let { Uri.parse(it) }

    val info = uiState.couponInfo
    val currentId = uiState.candidateId
    val initialExpiry = remember(info) {
        info?.expiryDate?.let { SimpleDateFormat("MM/dd/yyyy", Locale.getDefault()).format(it) }.orEmpty()
    }
    var storeName by remember(currentId, info) { mutableStateOf(info?.storeName.orEmpty()) }
    var description by remember(currentId, info) { mutableStateOf(info?.description.orEmpty()) }
    val session = uiState.candidateSessionId
    val reviewFields = uiState.reviewFields?.takeIf {
        !isEditing && currentId != null && uiState.candidateStage == CandidateFormStage.REVIEW
    }
    val draft = remember(session, currentId, info, reviewFields) {
        ReviewCodeDraft(info?.redeemCode.orEmpty(), reviewFields)
    }
    val code = draft.accepted
    val codeFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var askAbsence by remember(draft) { mutableStateOf(false) }
    fun stillCurrent(): Boolean {
        val live = viewModel.uiState.value
        return currentId == live.candidateId && session == live.candidateSessionId &&
            (reviewFields == null || reviewFields == live.reviewFields)
    }
    fun canUseReading(): Boolean {
        val live = viewModel.uiState.value
        return reviewFields != null && stillCurrent() && !live.isSaving && live.candidateStage == CandidateFormStage.REVIEW
    }
    var expiryDateString by remember(session, currentId, info, reviewFields) { mutableStateOf(initialExpiry) }
    var selectedInstant by remember(session, currentId, info, reviewFields) { mutableStateOf<Long?>(null) }
    var pickerConfirmed by remember(session, currentId, info, reviewFields) { mutableStateOf(false) }
    var category by remember(currentId, info) { mutableStateOf(info?.category.orEmpty()) }

    LaunchedEffect(editCouponId) {
        val id = editCouponId ?: return@LaunchedEffect
        if (id > 0L) {
            viewModel.loadCouponForEdit(id)
        }
    }

    LaunchedEffect(previewCoupon, editCouponId) {
        if (isEditing) return@LaunchedEffect
        previewCoupon?.let(viewModel::loadPreviewCoupon)
    }

    // Initialize with image URI
    LaunchedEffect(imageUri, editCouponId, previewCoupon) {
        if (isEditing) return@LaunchedEffect
        if (previewCoupon != null) return@LaunchedEffect
        if (processingSessionId != null) return@LaunchedEffect
        val uriString = imageUri?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect

        viewModel.processImageUri(Uri.parse(uriString), sourceType)
    }

    LaunchedEffect(processingSessionId, processingCandidateId, editCouponId) {
        if (isEditing) return@LaunchedEffect
        processingSessionId?.let { viewModel.observeCandidateSession(it, processingCandidateId) }
    }

    // Handle save result
    LaunchedEffect(uiState.saveResult) {
        val result = uiState.saveResult ?: return@LaunchedEffect
        val message = when (result) {
            CouponSaveResult.SAVED -> "Coupon saved successfully"
            CouponSaveResult.UPDATED -> "Coupon updated"
            CouponSaveResult.ALREADY_SAVED -> if (uiState.savedCoupon == null && uiState.candidateSessionId != null) {
                "These coupons are already saved"
            } else "Coupon already saved"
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

    fun hasLoadedEditCoupon(state: CouponFormUiState): Boolean =
        editCouponId != null && editCouponId > 0 && state.editingCoupon?.id == editCouponId

    fun canSaveEdit(state: CouponFormUiState): Boolean =
        hasLoadedEditCoupon(state) && !state.isProcessing && !state.isSaving && storeName.isNotBlank()

    val ticketWalletReview = !isEditing &&
        uiState.candidateStage == CandidateFormStage.REVIEW && uiState.candidateId != null
    val savedUpload = !isEditing && uiState.editingCoupon != null
    val uploadChanged = uiState.editingCoupon?.let { saved ->
        saved.storeName != storeName || saved.description != description ||
            saved.redeemCode.orEmpty() != code || saved.category.orEmpty() != category ||
            initialExpiry != expiryDateString
    } == true
    val recovery = !isEditing && uiState.couponInfo == null &&
        uiState.candidateStage in setOf(CandidateFormStage.REVIEW_REQUIRED, CandidateFormStage.FAILED)
    val saveCoupon: () -> Unit = save@{
        if (recovery || !stillCurrent() || draft.pending != null || viewModel.uiState.value.isSaving) return@save
        if (ticketWalletReview && draft.needsAbsenceChoice(viewModel.uiState.value.reviewCodeAbsence)) {
            askAbsence = true
            return@save
        }
        if (isEditing && !canSaveEdit(viewModel.uiState.value)) return@save

        val expiryDate = selectedInstant?.let { java.util.Date(it) } ?: try {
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
            code = draft.accepted,
            expiryDate = expiryDate,
            category = category,
            imageUri = previewImageUriString?.takeIf { it.isNotBlank() },
            expiryPicked = pickerConfirmed
        )
    }

    val reading = !isEditing && (uiState.isProcessing ||
        uiState.candidateStage == CandidateFormStage.PROCESSING_CONTINUES)
    if (reading) {
        CouponReadingScreen(
            canLeave = uiState.candidateSessionId != null,
            active = uiState.isProcessing && uiState.candidateStage == CandidateFormStage.PROCESSING &&
                uiState.error == null,
            screenshot = sourceType == SourceType.GALLERY,
            onBack = { navController.popBackStack() },
            onVault = {
                navController.navigate(Screen.Home.route) {
                    popUpTo(Screen.Home.route) { inclusive = true }
                }
            },
        )
    } else {
        if (askAbsence && ticketWalletReview) {
            CodeAbsenceDialog(
                onDismiss = { askAbsence = false },
                onChoose = { absence ->
                    askAbsence = false
                    if (stillCurrent() && draft.needsAbsenceChoice(viewModel.uiState.value.reviewCodeAbsence)) {
                        viewModel.setReviewCodeAbsence(absence)
                        saveCoupon()
                    }
                },
            )
        }
        Scaffold(
            topBar = {
                if (isEditing) {
                    CouponTaskFormTopBar(stringResource(R.string.ticket_wallet_form_edit)) { navController.popBackStack() }
                } else if (ticketWalletReview) {
                    UploadTaskHeader(stringResource(R.string.ticket_wallet_review_title)) { navController.popBackStack() }
                } else {
                    BrandTopBar(
                        title = "Check coupon",
                        navigationIcon = {
                            BrandIconAction(onClick = { navController.popBackStack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (isEditing) {
                    CouponTaskFormSaveBar(
                        text = stringResource(R.string.ticket_wallet_form_save_changes),
                        isSaving = uiState.isSaving,
                        enabled = canSaveEdit(uiState),
                        onSave = saveCoupon,
                    )
                } else if (savedUpload) {
                    CouponTaskFormSaveBar(
                        text = stringResource(R.string.ticket_wallet_form_save_changes),
                        isSaving = uiState.isSaving,
                        enabled = uploadChanged && storeName.isNotBlank() && description.isNotBlank() && !uiState.isSaving,
                        onSave = saveCoupon,
                    )
                } else if (ticketWalletReview) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        BrandButton(
                            text = if (uiState.isSaving) stringResource(R.string.ticket_wallet_saving) else stringResource(R.string.ticket_wallet_save_coupon),
                            onClick = saveCoupon,
                            enabled = draft.pending == null && storeName.isNotBlank() && description.isNotBlank() && !uiState.isSaving,
                            leadingPainter = painterResource(R.drawable.ticket_wallet_check),
                            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                                .padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.ExtraSmall)
                                .heightIn(min = BrandDimensions.PrimaryAction),
                        )
                    }
                }
            },
        ) { paddingValues ->
            val awaitingEditLoad = (editCouponId ?: 0L) > 0 &&
                !hasLoadedEditCoupon(uiState) && uiState.error == null
            if (uiState.isProcessing || awaitingEditLoad) {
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
                        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                        Text(stringResource(R.string.ticket_wallet_form_loading_coupon), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            } else if (isEditing && !hasLoadedEditCoupon(uiState)) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(paddingValues).padding(BrandSpacing.ContentEdge),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = uiState.error ?: stringResource(R.string.ticket_wallet_form_missing_coupon),
                        style = BrandTypography.BodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            } else if (recovery) {
                CandidateStatusPanel(
                    title = stringResource(R.string.gallery_no_draft),
                    message = stringResource(R.string.gallery_queue_retry_hint),
                    imageUri = previewImageUriString,
                    onBack = { navController.popBackStack() },
                    onAction = { navController.navigate(Screen.ManualEntry.route) },
                    modifier = Modifier.fillMaxSize().padding(paddingValues)
                )
            } else {
                UnifiedCouponForm(
                    storeName = storeName,
                    onStoreNameChange = { storeName = it },
                    description = description,
                    onDescriptionChange = { description = it },
                    code = code,
                    onCodeChange = {
                        draft.edit(it)
                        if (it.isNotBlank()) viewModel.setReviewCodeAbsence(null)
                        if (uiState.selectedCodeAlternative != null &&
                            it != uiState.selectedCodeAlternative
                        ) {
                            viewModel.selectReviewCodeAlternative(null)
                        }
                    },
                    expiryDateString = expiryDateString,
                    onUseExpiryReading = { instant ->
                        if (canUseReading() && expiryDateString.isBlank() &&
                            reviewFields?.expiry?.suggestion == instant.toString()
                        ) {
                            selectedInstant = instant
                            expiryDateString = SimpleDateFormat("MM/dd/yyyy", Locale.getDefault()).format(java.util.Date(instant))
                            pickerConfirmed = true
                        }
                    },
                    onExpiryDateStringChange = {
                        selectedInstant = null
                        expiryDateString = it
                        pickerConfirmed = true
                    },
                    category = category,
                    onCategoryChange = { category = it },
                    imageUri = previewImageUri,
                    onSave = saveCoupon,
                    isSaving = uiState.isSaving,
                    error = uiState.error,
                    introText = when {
                        savedUpload -> stringResource(R.string.gallery_coupon_saved)
                        else -> null
                    },
                    beforeFields = if (isEditing) null else {
                        {
                            CouponSelector(
                                uiState.editableCandidateIds, uiState.candidateId, !uiState.isSaving, viewModel::reviewCandidate
                            )
                        }
                    },
                    extraContentBeforeActions = if (
                        uiState.candidateStage == CandidateFormStage.REVIEW
                    ) {
                        {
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
                    reviewFields = reviewFields,
                    onUseStoreReading = { if (canUseReading() && storeName.isEmpty()) storeName = it },
                    onUseOfferReading = { if (canUseReading() && description.isEmpty()) description = it },
                    suggestedCode = draft.pending,
                    codeInputModifier = Modifier.focusRequester(codeFocus),
                    codeActions = draft.pending?.let {
                        {
                            CodeSuggestionActions(
                                draft = draft,
                                onConfirm = {
                                    if (stillCurrent()) {
                                        viewModel.setReviewCodeAbsence(null)
                                        draft.confirm(viewModel::selectReviewCodeAlternative)
                                    }
                                },
                                onDismiss = {
                                    if (stillCurrent()) {
                                        draft.edit("")
                                        viewModel.selectReviewCodeAlternative(null)
                                        codeFocus.requestFocus()
                                        keyboard?.show()
                                    }
                                },
                            )
                        }
                    },
                    reviewContent = if (ticketWalletReview) {
                        {
                            ReviewSourcePanel(
                                source = uiState.reviewSourceImage,
                                savedCrop = persistedImageUri,
                                candidateId = uiState.candidateId,
                                resolveSource = viewModel::resolveReviewSource,
                            )
                        }
                    } else null,
                    stackedFields = isEditing || savedUpload || ticketWalletReview,
                    modifier = Modifier.fillMaxSize().padding(paddingValues)
                        .then(if (ticketWalletReview || isEditing) Modifier.consumeWindowInsets(paddingValues) else Modifier)
                        .brandGutter()
                        .then(
                            when {
                                ticketWalletReview -> Modifier.padding(top = BrandSpacing.Small)
                                isEditing -> Modifier.padding(top = BrandSpacing.ExtraSmall, bottom = BrandSpacing.Small)
                                else -> Modifier.padding(vertical = BrandSpacing.Section)
                            }
                        )
                )
            }
        }
    }
}

@Composable
private fun ReviewSourcePanel(
    source: ReviewSourceImage?,
    savedCrop: String?,
    candidateId: String?,
    resolveSource: suspend (ReviewSourceImage) -> ReviewSourceImage?,
) {
    val colors = MaterialTheme.colorScheme
    key(candidateId, source, savedCrop) {
        val resolution by produceState<Pair<Boolean, ReviewSourceImage?>>((source == null) to null) {
            value = true to source?.let { resolveSource(it) }
        }
        if (!resolution.first) {
            CircularProgressIndicator()
        } else {
            val available = resolution.second
            val uri = available?.uri ?: savedCrop
            if (uri != null) {
                CouponSourcePreview(
                    imageUri = uri,
                    label = stringResource(if (available != null) R.string.coupon_original_screenshot else R.string.coupon_crop_image),
                    selection = available?.selection,
                    review = true,
                )
            }
            if (available?.selection == null) {
                Text(
                    stringResource(if (available == null) R.string.coupon_original_unavailable else R.string.coupon_selection_unavailable),
                    style = BrandTypography.BodySmall,
                    color = colors.onSurfaceVariant,
                )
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
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(
        modifier = modifier.padding(BrandSpacing.ContentEdge),
        verticalArrangement = Arrangement.Top
    ) {
        Text(text = title, style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        imageUri?.takeIf { it.isNotBlank() }?.let { uri ->
            Spacer(modifier = Modifier.height(BrandSpacing.Section))
            AsyncImage(
                model = ImageRequest.Builder(context).data(uri).crossfade(BrandMotion.ImageCrossfade).build(),
                contentDescription = "Coupon image",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(BrandDimensions.ExpandedPreview)
            )
        }
        Spacer(modifier = Modifier.height(BrandSpacing.Section))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)
        ) {
            BrandButton("Back", onClick = onBack, modifier = Modifier.weight(1f), tier = BrandButtonTier.Secondary)
            BrandButton(stringResource(R.string.gallery_enter_manually), onClick = onAction, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CodeSuggestionActions(draft: ReviewCodeDraft, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        if (draft.count > 1) {
            val next = stringResource(R.string.review_next_code, draft.index + 1, draft.count)
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = draft::next, modifier = Modifier.semantics { contentDescription = next }) {
                Text("${draft.index + 1}/${draft.count}")
            }
        }
        BrandIconAction(onClick = onConfirm) {
            Icon(painterResource(R.drawable.ticket_wallet_check), stringResource(R.string.review_confirm_code))
        }
        BrandIconAction(onClick = onDismiss) {
            Icon(Icons.Default.Close, stringResource(R.string.review_dismiss_code))
        }
    }
}

@Composable
private fun CodeAbsenceDialog(onDismiss: () -> Unit, onChoose: (CandidateReviewCodeAbsence) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.review_missing_code)) },
        text = {
            Column {
                BrandAction(tier = BrandButtonTier.Tertiary, onClick = { onChoose(CandidateReviewCodeAbsence.NOT_VISIBLE) }) {
                    Text(stringResource(R.string.review_not_visible))
                }
                BrandAction(tier = BrandButtonTier.Tertiary, onClick = { onChoose(CandidateReviewCodeAbsence.NO_CODE_NEEDED) }) {
                    Text(stringResource(R.string.review_no_code))
                }
            }
        },
        confirmButton = { BrandAction(tier = BrandButtonTier.Tertiary, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
