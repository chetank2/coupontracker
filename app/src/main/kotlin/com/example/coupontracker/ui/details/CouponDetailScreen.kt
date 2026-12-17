package com.example.coupontracker.ui.details

import com.example.coupontracker.ui.theme.BrandMotion
import com.example.coupontracker.ui.components.BrandMenuItem
import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.theme.brandClickable
import com.example.coupontracker.ui.components.brandGutter
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandOpacity
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.components.*
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import com.example.coupontracker.ui.components.CouponSourcePreview
import com.example.coupontracker.ui.components.ImagePreviewDialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.CouponFieldKey
import com.example.coupontracker.data.model.FieldTrust
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.debug.ExtractionDebugSnapshot
import com.example.coupontracker.model.ModelCatalog
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.BrandButtonTier
import com.example.coupontracker.ui.components.BrandIconButton
import com.example.coupontracker.ui.components.CouponExpiryReminderSheet
import com.example.coupontracker.ui.components.DateFormatter
import com.example.coupontracker.ui.components.ExtractionDebugPanel
import com.example.coupontracker.ui.components.MarkCouponUsedSheet
import com.example.coupontracker.ui.components.StatusType
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.util.CleanupStatusFreshness
import com.example.coupontracker.util.GenericFieldHeuristics
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.worker.CouponVerificationQueueState
import java.io.File
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CouponDetailScreen(
    navController: NavController,
    couponId: Long,
    viewModel: DetailViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val isDebugBuild = remember {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    val lookup by viewModel.lookup.collectAsState()
    val coupon = (lookup as? ScreenRead.Loaded)?.value?.takeIf { it.id == couponId }
    fun leave() {
        if (!navController.popBackStack()) {
            navController.navigate(Screen.Home.route) { launchSingleTop = true }
        }
    }
    val originalScreenshot by viewModel.originalScreenshot.collectAsState()
    val verificationQueueState by viewModel.verificationQueueState.collectAsState()
    val debugSnapshot by viewModel.debugSnapshot.collectAsState()
    var showMarkUsed by rememberSaveable(couponId) { mutableStateOf(false) }
    val canTrackUsage = coupon?.let { current ->
        current.usageLimit?.takeIf { it > 0 }?.let { current.usageCount < it } ?: true
    } ?: false

    // Load the coupon when the screen is first displayed
    LaunchedEffect(couponId) {
        viewModel.loadCoupon(couponId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.coupon_details_title),
                        style = BrandType.Title,
                    )
                },
                navigationIcon = {
                    BrandIconButton(
                        painterResource(R.drawable.ticket_wallet_back),
                        stringResource(R.string.content_back),
                        onClick = ::leave,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                actions = actions@{
                    if (coupon == null) return@actions
                    var menuExpanded by remember { mutableStateOf(false) }
                    val verificationRunning = CleanupStatusFreshness.isFreshInProgress(coupon) ||
                        verificationQueueState.isLiveVerificationState()
                    BrandIconButton(
                        painterResource(R.drawable.ticket_wallet_details_edit),
                        stringResource(R.string.edit_coupon),
                        onClick = { navController.navigate(Screen.CouponEdit.createRoute(coupon.id)) },
                    )
                    Box {
                        BrandIconButton(
                            Icons.Default.MoreVert,
                            stringResource(R.string.ticket_wallet_more_coupon_actions),
                            onClick = { menuExpanded = true },
                        )
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            BrandMenuItem(
                                text = { Text(stringResource(R.string.content_clean_coupon)) },
                                enabled = !verificationRunning,
                                onClick = { menuExpanded = false; viewModel.verifyCoupon() },
                            )
                            BrandMenuItem(
                                text = { Text(stringResource(R.string.content_share_coupon)) },
                                onClick = { menuExpanded = false; shareCoupon(context, coupon) },
                            )
                            BrandMenuItem(
                                text = { Text(stringResource(R.string.content_delete)) },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.deleteCoupon()
                                    navController.popBackStack()
                                },
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            coupon?.let { current ->
                Surface(color = MaterialTheme.colorScheme.background) {
                    BrandButton(
                        text = stringResource(
                            if (current.status.equals(Coupon.Status.USED, ignoreCase = true)) R.string.coupon_used_again
                            else R.string.coupon_mark_used
                        ),
                        onClick = { showMarkUsed = true },
                        enabled = canTrackUsage,
                        leadingPainter = painterResource(R.drawable.ticket_wallet_check),
                        modifier = Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.Inline)
                            .heightIn(min = BrandDimensions.PrimaryAction),
                    )
                }
            }
        },
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            coupon?.let { current ->
                CouponDetailContent(
                    coupon = current,
                    originalScreenshot = originalScreenshot?.takeIf {
                        it.couponId == current.id && it.savedImageUri == current.imageUri
                    },
                    onSetReminderLeadTime = { minutes -> viewModel.setReminderLeadTime(minutes) },
                    onCancelReminder = { viewModel.cancelReminder() },
                    onCleanCoupon = { viewModel.verifyCoupon() },
                    context = context,
                    debugSnapshot = debugSnapshot,
                    isDebugBuild = isDebugBuild,
                    verificationQueueState = verificationQueueState,
                )
            } ?: DetailRecovery(lookup, { viewModel.loadCoupon(couponId) }, ::leave)
        }
    }

    if (showMarkUsed) {
        coupon?.takeIf { it.id == couponId }?.let { current ->
            MarkCouponUsedSheet(
                coupon = current,
                recordingAnotherUse = current.status.equals(Coupon.Status.USED, ignoreCase = true),
                enabled = canTrackUsage,
                onDismiss = { showMarkUsed = false },
                onConfirm = {
                    if (showMarkUsed && canTrackUsage) {
                        showMarkUsed = false
                        viewModel.trackUsage()
                    }
                },
            )
        }
    }
}

@Composable
internal fun DetailRecovery(read: ScreenRead<Coupon?>, retry: () -> Unit, back: () -> Unit) {
    if (read is ScreenRead.Loaded) {
        ScreenMessage("Coupon unavailable", "This coupon may have been removed.", "Go back", back)
    } else {
        ReadingScreen("coupon details", read == ScreenRead.Failed, retry)
    }
}

@Composable
private fun CouponDetailContent(
    coupon: Coupon,
    originalScreenshot: DetailViewModel.OriginalScreenshot?,
    onSetReminderLeadTime: (Int) -> Unit,
    onCancelReminder: () -> Unit,
    onCleanCoupon: () -> Unit,
    context: Context,
    debugSnapshot: ExtractionDebugSnapshot?,
    isDebugBuild: Boolean,
    verificationQueueState: CouponVerificationQueueState
) {
    val storeTrust = remember(coupon.fieldTrustJson) {
        FieldTrustSnapshot.trustFor(coupon.fieldTrustJson, CouponFieldKey.STORE_NAME)
    }
    val codeTrust = remember(coupon.fieldTrustJson) {
        FieldTrustSnapshot.trustFor(coupon.fieldTrustJson, CouponFieldKey.REDEEM_CODE)
    }
    val storeIsOcrGuess = storeTrust == FieldTrust.OCR_GUESS && coupon.needsAttention
    val codeIsOcrGuess = codeTrust == FieldTrust.OCR_GUESS
    val codeIsActionable = !coupon.redeemCode.isNullOrBlank() &&
        !codeIsOcrGuess &&
        coupon.cleanupStatus != Coupon.CleanupStatus.FAILED

    val displayDescription = remember(coupon.description, coupon.storeName, coupon.redeemCode) {
        DescriptionUtils.formatDisplayDescription(
            description = coupon.description,
            storeName = coupon.storeName,
            redeemCode = coupon.redeemCode
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .brandGutter()
    ) {
        val discountText = remember(coupon.description) {
            coupon.getCashbackDisplayText().takeIf { it.isNotBlank() }
        }
        CouponOfferTicket(coupon, displayDescription, discountText, storeIsOcrGuess)
        Spacer(Modifier.height(BrandSpacing.Medium))

        val codeStateText = when {
            coupon.codeState == Coupon.CodeState.NO_CODE_NEEDED -> stringResource(R.string.coupon_no_code_needed)
            coupon.codeState == Coupon.CodeState.NOT_VISIBLE -> stringResource(R.string.coupon_field_not_visible)
            else -> null
        }

        // Coupon code
        if (!coupon.redeemCode.isNullOrEmpty() || codeStateText != null) {
            BrandCard(
                modifier = Modifier.fillMaxWidth(),
                shape = BrandShapes.CardShape,
                border = decorativeCardBorder(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Column(Modifier.padding(horizontal = BrandSpacing.SurfaceInset, vertical = BrandSpacing.Inline)) {
                    Text(
                        text = stringResource(R.string.redeem_code),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                    ) {
                        Text(
                            text = coupon.redeemCode ?: codeStateText.orEmpty(),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (codeIsActionable) {
                            BrandAction(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = ClipData.newPlainText("Coupon code", coupon.redeemCode)
                                    clipboard.setPrimaryClip(clip)
                                    Toast.makeText(context, "Code copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(horizontal = BrandSpacing.Sibling, vertical = BrandSpacing.Inline),
                            ) {
                                Text(stringResource(R.string.ticket_wallet_copy_code))
                            }
                        }
                    }
                }
            }
            if (codeIsOcrGuess) {
                Spacer(modifier = Modifier.height(BrandSpacing.Related))
                Text(
                    text = "Scanned from image. Check code first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Medium))
        }

        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = BrandDimensions.CompactRow),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            Text(
                text = stringResource(R.string.expiry_date),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = coupon.expiryDate?.let { DateFormatter.formatShort(it) }
                    ?: if (coupon.expiryState == Coupon.ExpiryState.NOT_VISIBLE) {
                        stringResource(R.string.coupon_field_not_visible)
                    } else stringResource(R.string.no_expiry_provided),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (isDerivedRelativeExpiry(coupon.rawOcrText)) {
            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
            Text(
                text = "Expiry derived from relative OCR text like \"expires in N days\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Medium))

        CouponReminderControls(
            coupon = coupon,
            onSetReminderLeadTime = onSetReminderLeadTime,
            onCancelReminderClick = onCancelReminder,
        )

        coupon.imageUri?.takeIf(String::isNotBlank)?.let { savedImageUri ->
            Spacer(Modifier.height(BrandSpacing.Section))
            if (originalScreenshot == null) {
                CircularProgressIndicator(modifier = Modifier.padding(bottom = BrandSpacing.Medium))
                return@let
            }
            val originalScreenshotUri = originalScreenshot.uri
            val shareSavedImage = { shareSavedCouponImage(context, savedImageUri) }
            if (originalScreenshotUri != null) {
                CouponSourcePreview(
                    imageUri = originalScreenshotUri,
                    label = stringResource(R.string.coupon_original_screenshot)
                )
                var showCrop by remember(savedImageUri) { mutableStateOf(false) }
                BrandAction(tier = BrandButtonTier.Tertiary, onClick = { showCrop = true }) {
                    Text(stringResource(R.string.coupon_view_crop))
                }
                if (showCrop) {
                    ImagePreviewDialog(
                        imageUri = savedImageUri,
                        onDismiss = { showCrop = false },
                        onShare = shareSavedImage,
                        reviewLabel = stringResource(R.string.coupon_crop_image)
                    )
                }
            } else {
                CouponSourcePreview(
                    imageUri = savedImageUri,
                    label = stringResource(R.string.coupon_saved_image),
                    onShare = shareSavedImage
                )
                Spacer(Modifier.height(BrandSpacing.Inline))
                Text(
                    stringResource(R.string.coupon_original_unavailable),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        CleanupStatusCard(
            coupon = coupon,
            verificationQueueState = verificationQueueState,
            onCleanCoupon = onCleanCoupon,
            modifier = Modifier.padding(top = BrandSpacing.Large)
        )

        val minimumOrderText = remember(coupon.minimumPurchase) {
            coupon.minimumPurchase
                ?.takeIf { it > 0.0 }
                ?.let { amount -> "₹${amount.roundToInt()}" }
        }
        if (discountText != null || minimumOrderText != null) {
            Spacer(modifier = Modifier.height(BrandSpacing.Medium))
            CouponStructuredFieldsCard(
                discountText = discountText,
                minimumOrderText = minimumOrderText
            )
        }

        // Category
        if (!coupon.category.isNullOrEmpty()) {
            Spacer(Modifier.height(BrandSpacing.Medium))
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Category,
                    contentDescription = null
                )

                Spacer(modifier = Modifier.width(BrandSpacing.Sibling))

                Text(
                    text = coupon.category,
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Medium))
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Section))
    }
}

@Composable
internal fun CouponOfferTicket(coupon: Coupon, offer: String, discount: String?, storeIsOcrGuess: Boolean) {
    val colors = MaterialTheme.colorScheme
    val shape = BrandShapes.CouponCard
    Box(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(decorativeCardBorder(), shape),
    ) {
        Box(Modifier.matchParentSize()) {
            Image(
                painterResource(R.drawable.ticket_wallet_contour),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(colors.outlineVariant),
                contentDescription = null,
                modifier = Modifier.align(Alignment.TopEnd)
                    .wrapContentSize(Alignment.TopEnd, unbounded = true)
                    .size(BrandDimensions.ArtworkWidth, BrandDimensions.DetailArtworkHeight),
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = BrandDimensions.DetailBody).padding(horizontal = BrandSpacing.SurfaceInset, vertical = BrandSpacing.SurfaceInset),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(coupon.storeName, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                    if (storeIsOcrGuess) {
                        Text("Scanned from image", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                coupon.expiryDate?.let { expiry ->
                    val warning = DateFormatter.getExpiryStatus(expiry) == StatusType.WARNING
                    Surface(
                        shape = BrandShapes.PillShape,
                        color = colors.surfaceVariant,
                        contentColor = if (warning) BrandColors.Warning else colors.onSurface,
                    ) {
                        Text(
                            text = DateFormatter.getExpiryText(expiry),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = BrandSpacing.Inline, vertical = BrandSpacing.Related),
                        )
                    }
                }
            }
            Text(
                discount ?: offer,
                style = if (discount != null) {
                    BrandTypography.DisplayMedium
                } else {
                    BrandTypography.TitleLarge
                },
                color = colors.onSurface,
            )
            if (discount != null && !discount.equals(offer, ignoreCase = true)) {
                Text(offer, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CouponStructuredFieldsCard(
    discountText: String?,
    minimumOrderText: String?,
) {
    BrandCard(
        modifier = Modifier.fillMaxWidth(),
        shape = BrandShapes.CardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(BrandSpacing.SurfaceInset),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)
        ) {
            Text(
                text = "Extracted values",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            discountText?.let {
                ReviewInfoRow(
                    icon = Icons.Default.CurrencyRupee,
                    label = "Discount",
                    value = it
                )
            }
            minimumOrderText?.let {
                ReviewInfoRow(
                    icon = Icons.Default.ShoppingCart,
                    label = "Minimum order",
                    value = it
                )
            }
        }
    }
}

@Composable
private fun ReviewInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(BrandDimensions.IconAction),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(BrandDimensions.DetailActionWidth)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CouponReminderControls(
    coupon: Coupon,
    onSetReminderLeadTime: (Int) -> Unit,
    onCancelReminderClick: () -> Unit,
) {
    var showReminder by rememberSaveable(coupon.id) { mutableStateOf(false) }
    val canOpenReminder = coupon.expiryDate?.let { expiry ->
        expiry.after(Date()) || coupon.reminderLeadTimeMinutes != null
    } == true

    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = BrandDimensions.TouchTarget),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
    ) {
        Text(
            text = stringResource(R.string.coupon_reminder),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        BrandAction(tier = BrandButtonTier.Tertiary, onClick = { showReminder = true }, enabled = canOpenReminder) {
            Text(coupon.reminderDate?.let(DateFormatter::formatShort) ?: stringResource(R.string.ticket_wallet_set_reminder))
        }
    }
    if (showReminder && canOpenReminder) {
        CouponExpiryReminderSheet(
            coupon = coupon,
            onDismiss = { showReminder = false },
            onSetReminder = { minutes ->
                if (showReminder) {
                    showReminder = false
                    onSetReminderLeadTime(minutes)
                }
            },
            onRemoveReminder = {
                if (showReminder) {
                    showReminder = false
                    onCancelReminderClick()
                }
            },
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    val limit = coupon.usageLimit?.takeIf { it > 0 }
    if (coupon.usageCount != 0 || limit != null) {
        val usageSummary = buildList {
            add("Used ${coupon.usageCount} time${if (coupon.usageCount == 1) "" else "s"}")
            limit?.let { add("Limit $it") }
        }
        Text(
            usageSummary.joinToString(" • "),
            Modifier.padding(top = BrandSpacing.ExtraSmall),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CleanupStatusCard(
    coupon: Coupon,
    verificationQueueState: CouponVerificationQueueState,
    onCleanCoupon: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val liveQueueState = verificationQueueState.takeIf { it.isLiveVerificationState() }
    val isRunning = CleanupStatusFreshness.isFreshInProgress(coupon) || liveQueueState != null
    val staleInProgress = !isRunning &&
        (coupon.cleanupStatus == Coupon.CleanupStatus.PENDING ||
            coupon.cleanupStatus == Coupon.CleanupStatus.RUNNING)
    val needsReview = coupon.needsAttention && !isRunning
    val shouldShow = isRunning ||
        staleInProgress ||
        coupon.cleanupStatus == Coupon.CleanupStatus.FAILED ||
        coupon.cleanupStatus == Coupon.CleanupStatus.CLEANED ||
        coupon.needsAttention

    if (!shouldShow) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = BrandShapes.CardShape,
        color = MaterialTheme.colorScheme.surface,
        border = decorativeCardBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(BrandSpacing.SurfaceInset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Medium)
        ) {
            if (isRunning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(BrandDimensions.IconToolbar),
                    strokeWidth = BrandStroke.Selected
                )
            } else {
                Icon(
                    imageVector = when (coupon.cleanupStatus) {
                        Coupon.CleanupStatus.PENDING,
                        Coupon.CleanupStatus.RUNNING -> if (staleInProgress) {
                            Icons.Default.ErrorOutline
                        } else {
                            Icons.Default.AutoFixHigh
                        }
                        Coupon.CleanupStatus.CLEANED -> if (needsReview) Icons.Default.ErrorOutline else Icons.Default.CheckCircle
                        Coupon.CleanupStatus.FAILED -> Icons.Default.ErrorOutline
                        else -> Icons.Default.AutoFixHigh
                    },
                    contentDescription = null,
                    tint = when (coupon.cleanupStatus) {
                        Coupon.CleanupStatus.CLEANED -> if (needsReview) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                        Coupon.CleanupStatus.FAILED -> MaterialTheme.colorScheme.error
                        Coupon.CleanupStatus.PENDING,
                        Coupon.CleanupStatus.RUNNING -> if (staleInProgress) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = liveQueueState?.titleText() ?: when (coupon.cleanupStatus) {
                        Coupon.CleanupStatus.PENDING -> if (staleInProgress) {
                            stringResource(R.string.coupon_cleaning_failed_title)
                        } else {
                            stringResource(R.string.coupon_cleaning_queued_title)
                        }
                        Coupon.CleanupStatus.RUNNING -> if (staleInProgress) {
                            stringResource(R.string.coupon_cleaning_failed_title)
                        } else {
                            stringResource(R.string.coupon_cleaning_running_title)
                        }
                        Coupon.CleanupStatus.CLEANED -> if (needsReview) {
                            stringResource(R.string.coupon_cleaning_failed_title)
                        } else {
                            cleanupAttribution(coupon.lastCleanedBy)?.let {
                                stringResource(R.string.coupon_cleaning_done_title, it)
                            } ?: stringResource(R.string.coupon_checked_title)
                        }
                        Coupon.CleanupStatus.FAILED -> stringResource(R.string.coupon_cleaning_failed_title)
                        else -> stringResource(R.string.coupon_cleaning_default_title)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = BrandType.Emphasis
                )
                Text(
                    text = liveQueueState?.bodyText() ?: when (coupon.cleanupStatus) {
                        Coupon.CleanupStatus.PENDING -> if (staleInProgress) {
                            coupon.cleanupError?.asCustomerMessage()
                                ?: stringResource(R.string.coupon_cleaning_failed_body)
                        } else {
                            stringResource(R.string.coupon_cleaning_queued_body)
                        }
                        Coupon.CleanupStatus.RUNNING -> if (staleInProgress) {
                            coupon.cleanupError?.asCustomerMessage()
                                ?: stringResource(R.string.coupon_cleaning_failed_body)
                        } else {
                            stringResource(R.string.coupon_cleaning_running_body)
                        }
                        Coupon.CleanupStatus.CLEANED -> if (needsReview) {
                            coupon.cleanupError?.asCustomerMessage()
                                ?: stringResource(R.string.coupon_cleaning_failed_body)
                        } else {
                            stringResource(R.string.coupon_cleaning_done_body)
                        }
                        Coupon.CleanupStatus.FAILED -> coupon.cleanupError?.asCustomerMessage()
                            ?: stringResource(R.string.coupon_cleaning_failed_body)
                        else -> stringResource(R.string.coupon_cleaning_default_body)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isRunning) {
                    Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (!isRunning && (needsReview || coupon.cleanupStatus != Coupon.CleanupStatus.CLEANED)) {
                BrandButton(
                    text = stringResource(R.string.coupon_clean),
                    onClick = onCleanCoupon,
                    tier = BrandButtonTier.Secondary,
                    leadingIcon = Icons.Default.AutoFixHigh,
                    compact = true
                )
            }
        }
    }
}

private fun CouponVerificationQueueState.isLiveVerificationState(): Boolean {
    return this == CouponVerificationQueueState.QUEUED ||
        this == CouponVerificationQueueState.RUNNING ||
        this == CouponVerificationQueueState.BLOCKED
}

@Composable
private fun CouponVerificationQueueState.titleText(): String {
    return when (this) {
        CouponVerificationQueueState.RUNNING -> stringResource(R.string.coupon_cleaning_running_title)
        CouponVerificationQueueState.QUEUED,
        CouponVerificationQueueState.BLOCKED -> stringResource(R.string.coupon_cleaning_queued_title)
        else -> stringResource(R.string.coupon_cleaning_default_title)
    }
}

@Composable
private fun CouponVerificationQueueState.bodyText(): String {
    return when (this) {
        CouponVerificationQueueState.RUNNING -> stringResource(R.string.coupon_cleaning_running_body)
        CouponVerificationQueueState.QUEUED,
        CouponVerificationQueueState.BLOCKED -> stringResource(R.string.coupon_cleaning_queued_body)
        else -> stringResource(R.string.coupon_cleaning_default_body)
    }
}

internal fun cleanupAttribution(source: String?): String? = when (source) {
    ModelCatalog.GEMMA_VISION_READER_NAME, "OCR rules" -> source
    else -> null
}

internal fun String.asCustomerMessage(): String {
    val normalized = lowercase(Locale.ROOT)
    return when {
        "qwen" in normalized -> "Some fields could not be checked."
        listOf("needs", "review").all { it in normalized } -> "Some fields could not be checked."
        "ocr result" in normalized -> "Scanned text was incomplete."
        "field trust" in normalized -> "Some saved fields need checking."
        "verification" in normalized -> "Some fields could not be checked."
        else -> this
    }
}

@Composable
private fun ExtractionQualityCard(coupon: com.example.coupontracker.data.model.Coupon) {
    val insights = remember(coupon) { deriveQualityInsights(coupon) }
    val statusColor = when (insights.status) {
        QualityStatus.EXCELLENT -> MaterialTheme.colorScheme.primary
        QualityStatus.GOOD -> MaterialTheme.colorScheme.tertiary
        QualityStatus.REVIEW -> BrandColors.Warning
        QualityStatus.POOR -> MaterialTheme.colorScheme.error
    }
    val statusIcon = insights.status.icon
    val score = insights.score.coerceIn(0, 100)
    val progress = (score / 100f).coerceIn(0f, 1f)
    var expanded by rememberSaveable { mutableStateOf(false) }

    BrandCard(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(BrandMotion.ContentSize),
        shape = BrandShapes.CardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .brandClickable(inPanel = true) { expanded = !expanded }
                    .padding(horizontal = BrandSpacing.Medium, vertical = BrandSpacing.Small),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Quality score",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = BrandType.Emphasis
                    )
                    Spacer(modifier = Modifier.height(BrandSpacing.Related))
                    Text(
                        text = if (expanded) {
                            "Hide quality score details"
                        } else {
                            "Tap to view quality score details"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)
                ) {
                    Surface(
                        shape = BrandShapes.PillShape,
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = BrandSpacing.Sibling, vertical = BrandSpacing.Inline),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(BrandDimensions.IconAction)
                            )

                            Spacer(modifier = Modifier.width(BrandSpacing.Related))

                            Text(
                                text = insights.status.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = statusColor,
                                fontWeight = BrandType.Emphasis
                            )
                        }
                    }

                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = expanded, enter = BrandMotion.Expand, exit = BrandMotion.Collapse) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = BrandOpacity.Subtle))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(BrandSpacing.SurfaceInset)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Medium)
                        ) {
                            Text(
                                text = score.toString(),
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = BrandType.Emphasis,
                                color = statusColor
                            )

                            Column(modifier = Modifier.weight(1f)) {
                                LinearProgressIndicator(
                                    progress = progress,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(BrandDimensions.ProgressHeight)
                                        .clip(BrandShapes.PillShape),
                                    color = statusColor,
                                    trackColor = statusColor.copy(alpha = BrandOpacity.Track)
                                )

                                Spacer(modifier = Modifier.height(BrandSpacing.Related))

                                Text(
                                    text = insights.scoreLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                insights.secondaryLabel?.let { secondary ->
                                    Spacer(modifier = Modifier.height(BrandSpacing.Related))
                                    Text(
                                        text = secondary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

                        if (!insights.telemetryAvailable) {
                            Surface(
                                shape = BrandShapes.CardShape,
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = BrandOpacity.MetricBackground)
                            ) {
                                Text(
                                    text = "Telemetry hasn't been reported yet. Showing an estimated score based on the captured fields.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(BrandSpacing.Small)
                                )
                            }

                            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                        }

                        Text(
                            text = insights.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(BrandSpacing.Medium))

                        insights.metrics.forEach { metric ->
                            val metricColor = if (metric.isAchieved) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = BrandSpacing.Inline),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = BrandShapes.PillShape,
                                    color = if (metric.isAchieved) {
                                        metricColor.copy(alpha = BrandOpacity.Subtle)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    modifier = Modifier.size(BrandDimensions.IconLarge)
                                ) {
                                    Icon(
                                        imageVector = metric.icon,
                                        contentDescription = null,
                                        tint = metricColor,
                                        modifier = Modifier.padding(BrandSpacing.Inline)
                                    )
                                }

                                Spacer(modifier = Modifier.width(BrandSpacing.Sibling))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = metric.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (metric.isAchieved) BrandType.Emphasis else BrandType.Regular
                                    )
                                    Text(
                                        text = metric.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Text(
                                    text = "${metric.earnedPoints}/${metric.maxPoints}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = metricColor,
                                    fontWeight = if (metric.isAchieved) BrandType.Emphasis else BrandType.Regular
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class QualityInsights(
    val score: Int,
    val metrics: List<QualityMetric>,
    val status: QualityStatus,
    val scoreLabel: String,
    val secondaryLabel: String?,
    val statusMessage: String,
    val telemetryAvailable: Boolean
)

private data class QualityMetric(
    val label: String,
    val description: String,
    val icon: ImageVector,
    val earnedPoints: Int,
    val maxPoints: Int,
    val achieved: Boolean,
    val confidence: Float?
) {
    val isAchieved: Boolean get() = achieved
}

private enum class QualityStatus(val label: String, val message: String, val icon: ImageVector) {
    EXCELLENT("Excellent", "All critical fields look reliable.", Icons.Default.Verified),
    GOOD("Good", "Most key details look solid.", Icons.Default.ThumbUp),
    REVIEW("Check details", "Some important fields are missing or generic.", Icons.Default.Warning),
    POOR("Incomplete", "Critical details are missing. Consider rescanning or editing.", Icons.Default.Error)
}

private fun deriveQualityInsights(coupon: com.example.coupontracker.data.model.Coupon): QualityInsights {
    val confidences = coupon.extractionConfidenceBreakdown
    val storeValid = !GenericFieldHeuristics.isGenericOrMissing(coupon.storeName)
    val codeValid = !GenericFieldHeuristics.isGenericOrMissingCode(coupon.redeemCode)
    val cashbackDetail = DescriptionUtils.extractCashbackLine(coupon.description)
    val amountValid = GenericFieldHeuristics.hasMeaningfulCashback(cashbackDetail)
    val expiryDate = coupon.expiryDate
    val descriptionValid = GenericFieldHeuristics.isMeaningfulDescription(coupon.description)

    fun formatConfidence(confidence: Float?): Float? = confidence?.coerceIn(0f, 1f)

    fun confidencePercent(confidence: Float?): Int? = confidence?.let { (it.coerceIn(0f, 1f) * 100).roundToInt() }

    fun buildMetric(
        label: String,
        confidence: Float?,
        fallbackAchieved: Boolean,
        successDescription: String,
        failureDescription: String,
        icon: ImageVector,
        maxPoints: Int
    ): QualityMetric {
        val normalized = formatConfidence(confidence)
        return if (normalized != null) {
            val points = (normalized * maxPoints).roundToInt()
            val achieved = normalized >= 0.6f
            val description = if (achieved) {
                val percent = confidencePercent(normalized)
                if (percent != null) "$successDescription • $percent% confidence" else successDescription
            } else {
                val percent = confidencePercent(normalized) ?: 0
                "Weak signal ($percent%) – $failureDescription"
            }
            QualityMetric(
                label = label,
                description = description,
                icon = icon,
                earnedPoints = points,
                maxPoints = maxPoints,
                achieved = achieved,
                confidence = normalized
            )
        } else {
            QualityMetric(
                label = label,
                description = if (fallbackAchieved) successDescription else failureDescription,
                icon = icon,
                earnedPoints = if (fallbackAchieved) maxPoints else 0,
                maxPoints = maxPoints,
                achieved = fallbackAchieved,
                confidence = null
            )
        }
    }

    val expirySuccess = when {
        expiryDate == null -> "Expiry date missing"
        expiryDate.before(Date()) -> "Expiry date captured (already past)"
        else -> "Expiry date captured"
    }
    val expiryFailure = "Add an expiry date to get reminders"

    val metrics = listOf(
        buildMetric(
            label = "Store recognition",
            confidence = confidences["storeName"],
            fallbackAchieved = storeValid,
            successDescription = "Recognized a specific store name",
            failureDescription = "Store name looks generic",
            icon = Icons.Default.Store,
            maxPoints = 25
        ),
        buildMetric(
            label = "Code readiness",
            confidence = confidences["redeemCode"],
            fallbackAchieved = codeValid,
            successDescription = "Coupon code looks redeemable",
            failureDescription = "Code missing or placeholder",
            icon = Icons.Default.Key,
            maxPoints = 30
        ),
        buildMetric(
            label = "Savings detected",
            confidence = confidences["amount"],
            fallbackAchieved = amountValid,
            successDescription = "Cashback or discount captured",
            failureDescription = "Savings not detected",
            icon = Icons.Default.CurrencyRupee,
            maxPoints = 20
        ),
        buildMetric(
            label = "Expiry tracking",
            confidence = confidences["expiryDate"],
            fallbackAchieved = expiryDate != null,
            successDescription = expirySuccess,
            failureDescription = expiryFailure,
            icon = Icons.Default.Event,
            maxPoints = 15
        ),
        buildMetric(
            label = "Offer clarity",
            confidence = confidences["description"],
            fallbackAchieved = descriptionValid,
            successDescription = "Offer description looks specific",
            failureDescription = "Description looks incomplete",
            icon = Icons.Default.Article,
            maxPoints = 10
        )
    )

    val rawScore = coupon.extractionQualityScore ?: metrics.sumOf { it.earnedPoints }
    val score = rawScore.coerceIn(0, 100)
    val status = when {
        score >= 85 -> QualityStatus.EXCELLENT
        score >= 70 -> QualityStatus.GOOD
        score >= 50 -> QualityStatus.REVIEW
        else -> QualityStatus.POOR
    }

    val weakestMetric = metrics
        .filterNot { it.achieved }
        .minByOrNull { metric -> metric.confidence ?: (metric.earnedPoints.toFloat() / metric.maxPoints).coerceIn(0f, 1f) }

    val statusMessage = weakestMetric?.let { metric ->
        val percent = metric.confidence?.let { (it * 100).roundToInt() }
        if (percent != null) {
            "${metric.label} needs attention ($percent% confidence)"
        } else {
            "${metric.label} needs attention"
        }
    } ?: status.message

    val stageLabel = coupon.extractionStage
        ?.takeIf { it.isNotBlank() }
        ?.lowercase(Locale.getDefault())
        ?.replace('_', ' ')
        ?.replaceFirstChar { char ->
            if (char.isLowerCase()) char.titlecase(Locale.getDefault()) else char.toString()
        }

    val telemetryAvailable = coupon.extractionQualityScore != null || confidences.isNotEmpty()

    val secondaryLabel = if (telemetryAvailable) {
        listOfNotNull(
            stageLabel?.let { "Stage: $it" },
            coupon.extractionRunPath?.takeIf { it.isNotBlank() }?.let { "Path: $it" },
            coupon.extractionTimestamp?.let { "Captured ${DateFormatter.formatShort(it)}" }
        ).joinToString(" • ").ifBlank { null }
    } else {
        null
    }

    val scoreLabel = if (telemetryAvailable) {
        "$score / 100 confidence"
    } else {
        "$score / 100 confidence (heuristic)"
    }

    return QualityInsights(
        score = score,
        metrics = metrics,
        status = status,
        scoreLabel = scoreLabel,
        secondaryLabel = secondaryLabel,
        statusMessage = statusMessage,
        telemetryAvailable = telemetryAvailable
    )
}

private fun isDerivedRelativeExpiry(rawOcrText: String?): Boolean {
    if (rawOcrText.isNullOrBlank()) return false
    return Regex("(?i)\\bexpires?\\s+in\\s+\\d+\\s+(?:days?|hours?)\\b").containsMatchIn(rawOcrText)
}

private fun shareSavedCouponImage(context: Context, savedImageUri: String) {
    val saved = Uri.parse(savedImageUri)
    val shareUri = when (saved.scheme) {
        "content" -> saved
        "file" -> saved.path?.let { path ->
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(path))
            }.getOrNull()
        }
        else -> null
    }
    if (shareUri == null) {
        Toast.makeText(context, R.string.coupon_image_unavailable, Toast.LENGTH_SHORT).show()
        return
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/*"
        putExtra(Intent.EXTRA_STREAM, shareUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.coupon_share_image)))
}

private fun shareCoupon(context: Context, coupon: com.example.coupontracker.data.model.Coupon) {
    val shareBody = coupon.toShareText()

    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        putExtra(Intent.EXTRA_TEXT, shareBody)
        type = "text/plain"
    }

    context.startActivity(Intent.createChooser(shareIntent, "Share coupon"))
}

private fun com.example.coupontracker.data.model.Coupon.toShareText(): String {
    val displayDescription = DescriptionUtils.formatDisplayDescription(
        description = description,
        storeName = storeName,
        redeemCode = redeemCode
    )

    return buildString {
        append("Coupon from $storeName")
        append("\n\n")
        if (displayDescription.isNotBlank()) {
            append("Offer: $displayDescription\n")
        }
        redeemCode?.takeIf { it.isNotBlank() }?.let { append("Code: $it\n") }
        expiryDate?.let { append("Expires: ${DateFormatter.formatShort(it)}\n") }
        if (!status.isNullOrBlank()) {
            append("Status: $status\n")
        }
    }.trim()
}
