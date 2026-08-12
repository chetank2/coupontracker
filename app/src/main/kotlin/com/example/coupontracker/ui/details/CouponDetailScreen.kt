package com.example.coupontracker.ui.details

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.coupontracker.ui.components.ImagePreviewDialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.CouponFieldKey
import com.example.coupontracker.data.model.FieldTrust
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.BrandButtonTier
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.components.DateFormatter
import com.example.coupontracker.ui.components.GlassSurface
import com.example.coupontracker.ui.components.StatusType
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.data.util.DescriptionUtils
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CouponDetailScreen(
    navController: NavController,
    couponId: Long,
    viewModel: DetailViewModel = hiltViewModel()
) {
    // State for image preview
    var showImagePreview by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val coupon by viewModel.coupon.collectAsState()

    // Load the coupon when the screen is first displayed
    LaunchedEffect(couponId) {
        viewModel.loadCoupon(couponId)
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = stringResource(R.string.coupon_details_title),
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.content_back))
                    }
                },
                actions = {
                    val shareEnabled = coupon != null
                    IconButton(
                        onClick = { coupon?.let { navController.navigate(Screen.CouponEdit.createRoute(it.id)) } },
                        enabled = shareEnabled
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit coupon")
                    }
                    IconButton(onClick = {
                        coupon?.let { shareCoupon(context, it) }
                    }, enabled = shareEnabled) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.content_share_coupon))
                    }
                    IconButton(onClick = {
                        viewModel.deleteCoupon()
                        navController.popBackStack()
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.content_delete))
                    }
                }
            )
        }
    ) { paddingValues ->
        GlassSurface(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            shape = RectangleShape,
            tint = MaterialTheme.colorScheme.background,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                coupon?.let { coupon ->
                    CouponDetailContent(
                        coupon = coupon,
                        showImagePreview = showImagePreview,
                        onToggleImagePreview = { showImagePreview = it },
                        onTrackUsage = { viewModel.trackUsage() },
                        onSetReminderLeadTime = { minutes -> viewModel.setReminderLeadTime(minutes) },
                        onCancelReminder = { viewModel.cancelReminder() },
                        context = context
                    )
                } ?: run {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

@Composable
private fun CouponDetailContent(
    coupon: Coupon,
    showImagePreview: Boolean,
    onToggleImagePreview: (Boolean) -> Unit,
    onTrackUsage: () -> Unit,
    onSetReminderLeadTime: (Int) -> Unit,
    onCancelReminder: () -> Unit,
    context: Context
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
            .padding(BrandSpacing.Medium)
    ) {
        // Coupon image (if available)
        coupon.imageUri?.let { imageUri ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .padding(bottom = BrandSpacing.Medium)
                    .clickable { onToggleImagePreview(true) },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(imageUri)
                        .crossfade(true)
                        .build(),
                    contentDescription = "Coupon Image",
                    // Candidate crops are evidence. Show the whole owned crop here so the
                    // product preview never hides the code, offer, or expiry at its edges.
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                )
            }

            // Image preview dialog
            if (showImagePreview) {
                ImagePreviewDialog(
                    imageUri = imageUri,
                    onDismiss = { onToggleImagePreview(false) },
                    onShare = {
                        // Share the image
                        val shareIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_STREAM, Uri.parse(imageUri))
                            type = "image/*"
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Coupon Image"))
                    }
                )
            }
        }

        // Store name and icon
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Store icon placeholder
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = coupon.storeName.take(1).uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.width(BrandSpacing.Medium))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = coupon.storeName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                if (storeIsOcrGuess) {
                    Text(
                        text = "Scanned from image",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Medium))

        Text(
            text = "Offer",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(BrandSpacing.Tiny))
        Text(
            text = displayDescription,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth()
        )

        val discountText = remember(coupon.description) {
            coupon.getCashbackDisplayText().takeIf { it.isNotBlank() }
        }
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

        Spacer(modifier = Modifier.height(BrandSpacing.Large))

        val codeStateText = when {
            coupon.codeState == Coupon.CodeState.NO_CODE_NEEDED -> stringResource(R.string.coupon_no_code_needed)
            coupon.codeState == Coupon.CodeState.NOT_VISIBLE -> stringResource(R.string.coupon_field_not_visible)
            else -> null
        }

        // Coupon code
        if (!coupon.redeemCode.isNullOrEmpty() || codeStateText != null) {
            Text(
                text = "Code",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(BrandSpacing.Tiny))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(BrandSpacing.Medium),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = coupon.redeemCode ?: codeStateText.orEmpty(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )

                    if (codeIsActionable) {
                        IconButton(onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("Coupon code", coupon.redeemCode)
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "Code copied to clipboard", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy code")
                        }
                    }
                }
            }
            if (codeIsOcrGuess) {
                Spacer(modifier = Modifier.height(BrandSpacing.Tiny))
                Text(
                    text = "Scanned from image. Check code first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Medium))
        }

        // Expiry date
        val expiryStatus = DateFormatter.getExpiryStatus(coupon.expiryDate)
        val expiryText = DateFormatter.getExpiryText(coupon.expiryDate)
        val expiryColor = when (expiryStatus) {
            StatusType.ERROR -> Color(0xFFE53935)
            StatusType.WARNING -> Color(0xFFFFA000)
            StatusType.SUCCESS -> Color(0xFF43A047)
            StatusType.INFO, StatusType.NEUTRAL -> Color(0xFF2196F3)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Event,
                contentDescription = null,
                tint = expiryColor
            )

            Spacer(modifier = Modifier.width(BrandSpacing.Small))

            Text(
                text = coupon.expiryDate?.let { DateFormatter.formatShort(it) }
                    ?: if (coupon.expiryState == Coupon.ExpiryState.NOT_VISIBLE) {
                        stringResource(R.string.coupon_field_not_visible)
                    } else {
                        stringResource(id = R.string.no_expiry_provided)
                    },
                style = MaterialTheme.typography.bodyLarge
            )

            Spacer(modifier = Modifier.width(BrandSpacing.Medium))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = expiryColor.copy(alpha = 0.1f)
            ) {
                Text(
                    text = expiryText,
                    style = MaterialTheme.typography.labelMedium,
                    color = expiryColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        if (isDerivedRelativeExpiry(coupon.rawOcrText)) {
            Spacer(modifier = Modifier.height(BrandSpacing.Small))
            Text(
                text = "Expiry derived from relative OCR text like \"expires in N days\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Medium))

        CouponActionButtons(
            coupon = coupon,
            onTrackUsageClick = {
                onTrackUsage()
                Toast.makeText(context, "Usage tracked", Toast.LENGTH_SHORT).show()
            },
            onSetReminderLeadTime = { minutes ->
                onSetReminderLeadTime(minutes)
                Toast.makeText(context, "Reminder saved", Toast.LENGTH_SHORT).show()
            },
            onCancelReminderClick = {
                onCancelReminder()
                Toast.makeText(context, "Reminder removed", Toast.LENGTH_SHORT).show()
            },
        )

        Spacer(modifier = Modifier.height(BrandSpacing.Medium))

        // Cashback amount - HIDDEN per user request
        // User: "Don't show the amount" - description field has full offer text
        /*
        val cashbackDisplayText = coupon.getCashbackDisplayText()
        if (cashbackDisplayText.isNotBlank() && coupon.getCashbackNumericValue() > 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (coupon.getCashbackInfo().type == CashbackType.PERCENT)
                        Icons.Default.Percent else Icons.Default.CurrencyRupee,
                    contentDescription = null
                )

                Spacer(modifier = Modifier.width(BrandSpacing.Small))

                Text(
                    text = cashbackDisplayText, // Shows "75%" or "₹500" correctly
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Medium))
        }
        */

        // Category
        if (!coupon.category.isNullOrEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Category,
                    contentDescription = null
                )

                Spacer(modifier = Modifier.width(BrandSpacing.Small))

                Text(
                    text = coupon.category,
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Medium))
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Large))
    }
}

@Composable
private fun CouponStructuredFieldsCard(
    discountText: String?,
    minimumOrderText: String?,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(BrandSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Small)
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
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Small)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(104.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CouponActionButtons(
    coupon: Coupon,
    onTrackUsageClick: () -> Unit,
    onSetReminderLeadTime: (Int) -> Unit,
    onCancelReminderClick: () -> Unit,
) {
    var reminderMenuExpanded by remember { mutableStateOf(false) }
    val now = remember(coupon.id, coupon.updatedAt, coupon.reminderDate) { Date() }
    val usageLimitReached = coupon.usageLimit?.takeIf { it > 0 }?.let { coupon.usageCount >= it } == true
    val canSetReminder = coupon.expiryDate?.after(now) == true

    fun reminderOptionEnabled(leadTimeMinutes: Int): Boolean {
        val expiry = coupon.expiryDate ?: return false
        return Date(expiry.time - TimeUnit.MINUTES.toMillis(leadTimeMinutes.toLong())).after(now)
    }

    Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Small)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Medium)
        ) {
            BrandButton(
                text = if (coupon.status.equals(Coupon.Status.USED, ignoreCase = true)) {
                    stringResource(R.string.coupon_used_again)
                } else {
                    stringResource(R.string.coupon_mark_used)
                },
                onClick = onTrackUsageClick,
                enabled = !usageLimitReached,
                modifier = Modifier.weight(1f),
                tier = BrandButtonTier.Primary,
                leadingIcon = Icons.Default.CheckCircle,
            )

            Box(modifier = Modifier.weight(1f)) {
                BrandButton(
                    text = if (coupon.reminderLeadTimeMinutes != null) {
                        stringResource(R.string.coupon_reminder)
                    } else {
                        stringResource(R.string.coupon_remind_me)
                    },
                    onClick = { reminderMenuExpanded = true },
                    enabled = canSetReminder,
                    modifier = Modifier.fillMaxWidth(),
                    tier = BrandButtonTier.Secondary,
                    leadingIcon = Icons.Default.Notifications,
                )

                DropdownMenu(
                    expanded = reminderMenuExpanded,
                    onDismissRequest = { reminderMenuExpanded = false }
                ) {
                    ReminderOption("At expiry", 0, reminderOptionEnabled(0), onSetReminderLeadTime) {
                        reminderMenuExpanded = false
                    }
                    ReminderOption("1 hour before", 60, reminderOptionEnabled(60), onSetReminderLeadTime) {
                        reminderMenuExpanded = false
                    }
                    ReminderOption("24 hours before", 1440, reminderOptionEnabled(1440), onSetReminderLeadTime) {
                        reminderMenuExpanded = false
                    }
                    ReminderOption("48 hours before", 2880, reminderOptionEnabled(2880), onSetReminderLeadTime) {
                        reminderMenuExpanded = false
                    }
                    if (coupon.reminderLeadTimeMinutes != null) {
                        Divider()
                        DropdownMenuItem(
                            text = { Text("Remove reminder") },
                            onClick = {
                                reminderMenuExpanded = false
                                onCancelReminderClick()
                            }
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Small),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Used ${coupon.usageCount} time${if (coupon.usageCount == 1) "" else "s"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            coupon.usageLimit?.takeIf { it > 0 }?.let { limit ->
                Text(
                    text = "• Limit $limit",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            coupon.reminderDate?.let { reminderDate ->
                Text(
                    text = "• Reminder ${DateFormatter.formatShort(reminderDate)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}


@Composable
private fun ReminderOption(
    label: String,
    minutes: Int,
    enabled: Boolean,
    onSetReminderLeadTime: (Int) -> Unit,
    onSelected: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        enabled = enabled,
        onClick = {
            onSetReminderLeadTime(minutes)
            onSelected()
        }
    )
}


private fun isDerivedRelativeExpiry(rawOcrText: String?): Boolean {
    if (rawOcrText.isNullOrBlank()) return false
    return Regex("(?i)\\bexpires?\\s+in\\s+\\d+\\s+(?:days?|hours?)\\b").containsMatchIn(rawOcrText)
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
