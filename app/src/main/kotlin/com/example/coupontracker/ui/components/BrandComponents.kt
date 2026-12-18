package com.example.coupontracker.ui.components

import androidx.compose.ui.platform.LocalDensity
import com.example.coupontracker.ui.theme.BrandType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import com.example.coupontracker.ui.theme.BrandMotion
import com.example.coupontracker.ui.theme.LocalBrandPalette
import com.example.coupontracker.ui.theme.brandClickable
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandElevation
import com.example.coupontracker.ui.theme.BrandOpacity
import com.example.coupontracker.ui.theme.BrandStroke
import android.content.pm.ApplicationInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.coupontracker.debug.ExtractionDebugSnapshot
import com.example.coupontracker.ui.model.calendarDaysUntil
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.*

/**
 * Outlined button with the brand style
 */
@Composable
fun OutlinedBrandButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null
) {
    BrandAction(tier = BrandButtonTier.Secondary,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled && !loading,
        shape = BrandShapes.ButtonShape,
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.primary,
            disabledContentColor = LocalBrandPalette.current.Disabled
        ),
        border = BorderStroke(
            width = BrandStroke.Hairline,
            color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = BrandOpacity.DisabledContainer)
        )
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(BrandDimensions.Icon),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = BrandStroke.Selected
            )
        } else {
            leadingIcon?.let {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    modifier = Modifier.size(BrandDimensions.IconAction)
                )
                Spacer(modifier = Modifier.width(BrandSpacing.Inline))
            }
            Text(text = text)
        }
    }
}

/**
 * Text button with the brand style
 */
@Composable
fun TextBrandButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    contentColor: Color = MaterialTheme.colorScheme.primary
) {
    BrandAction(tier = BrandButtonTier.Tertiary,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled && !loading,
        shape = BrandShapes.ButtonShape,
        colors = ButtonDefaults.textButtonColors(
            contentColor = contentColor,
            disabledContentColor = LocalBrandPalette.current.Disabled
        )
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(BrandDimensions.Icon),
                color = contentColor,
                strokeWidth = BrandStroke.Selected
            )
        } else {
            leadingIcon?.let {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    modifier = Modifier.size(BrandDimensions.IconAction)
                )
                Spacer(modifier = Modifier.width(BrandSpacing.Inline))
            }
            Text(text = text)
        }
    }
}

/**
 * Brand card with consistent styling
 */
@Composable
fun BrandCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    elevation: CardElevation = CardDefaults.cardElevation(defaultElevation = BrandElevation.RaisedCard),
    shape: Shape = BrandShapes.CardShape,
    border: BorderStroke? = null,
    colors: CardColors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ),
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.then(
            if (onClick != null) {
                Modifier.brandClickable(shape = shape, onClick = onClick)
            } else {
                Modifier
            }
        ),
        shape = shape,
        border = border,
        elevation = elevation,
        colors = colors,
        content = content
    )
}

/**
 * Section header with consistent styling
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    // The list or page provides the gutter once, including when there is a trailing action.
    val label: @Composable (Modifier) -> Unit = { slot ->
        Text(
            text = title,
            modifier = slot.semantics { heading() },
            style = BrandType.Heading,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (action != null && maxWidth < BrandDimensions.StackedActions * LocalDensity.current.fontScale) {
            Column {
                label(Modifier)
                action()
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
            ) {
                label(Modifier.weight(1f))
                action?.invoke()
            }
        }
    }
}

/**
 * Empty state component with consistent styling
 */
@Composable
fun EmptyState(
    title: String,
    message: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(BrandSpacing.Major),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier
                .size(BrandDimensions.EmptyIllustration)
                .padding(bottom = BrandSpacing.SurfaceInset),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = BrandOpacity.Illustration)
        )

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(BrandSpacing.Inline))

        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (action != null) {
            Spacer(modifier = Modifier.height(BrandSpacing.Section))
            action()
        }
    }
}

/**
 * Loading indicator with consistent styling
 */
@Composable
fun LoadingIndicator(
    modifier: Modifier = Modifier,
    message: String? = null
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = BrandDimensions.ProgressStroke
        )

        message?.let {
            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Status chip with consistent styling
 */
@Composable
fun StatusChip(
    text: String,
    type: StatusType,
    modifier: Modifier = Modifier
) {
    val (backgroundColor, textColor) = when (type) {
        StatusType.SUCCESS -> Pair(BrandColors.SurfaceVariant, BrandColors.Success)
        StatusType.ERROR -> Pair(BrandColors.SurfaceVariant, BrandColors.Error)
        StatusType.WARNING -> Pair(BrandColors.SurfaceVariant, BrandColors.Warning)
        StatusType.INFO -> Pair(BrandColors.SurfaceVariant, BrandColors.Info)
        StatusType.NEUTRAL -> Pair(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    Surface(
        modifier = modifier,
        shape = BrandShapes.PillShape,
        color = backgroundColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            modifier = Modifier.padding(horizontal = BrandSpacing.Sibling, vertical = BrandSpacing.Inline)
        )
    }
}

enum class StatusType {
    SUCCESS, ERROR, WARNING, INFO, NEUTRAL
}

/**
 * Date formatter for consistent date display
 */
object DateFormatter {
    private val fullDateFormat = SimpleDateFormat("MMMM dd, yyyy", Locale.getDefault())
    private val shortDateFormat = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
    private val monthDayFormat = SimpleDateFormat("MMM dd", Locale.getDefault())

    private const val UNKNOWN_EXPIRY_TEXT = "Unknown"

    fun formatFull(date: Date?): String = date?.let(fullDateFormat::format) ?: UNKNOWN_EXPIRY_TEXT
    fun formatShort(date: Date?): String = date?.let(shortDateFormat::format) ?: UNKNOWN_EXPIRY_TEXT
    fun formatMonthDay(date: Date?): String = date?.let(monthDayFormat::format) ?: UNKNOWN_EXPIRY_TEXT

    @JvmOverloads
    fun getExpiryStatus(expiryDate: Date?, now: Date = Date(), zone: ZoneId = ZoneId.systemDefault()): StatusType {
        val date = expiryDate ?: return StatusType.INFO
        val daysUntilExpiry = calendarDaysUntil(now, date, zone)

        return when {
            !date.after(now) -> StatusType.ERROR
            daysUntilExpiry <= 7 -> StatusType.WARNING
            else -> StatusType.SUCCESS
        }
    }

    @JvmOverloads
    fun getExpiryText(expiryDate: Date?, now: Date = Date(), zone: ZoneId = ZoneId.systemDefault()): String {
        val date = expiryDate ?: return UNKNOWN_EXPIRY_TEXT
        val daysUntilExpiry = calendarDaysUntil(now, date, zone)

        return when {
            !date.after(now) -> "Expired"
            daysUntilExpiry == 0L -> "Expires today"
            daysUntilExpiry == 1L -> "Expires tomorrow"
            daysUntilExpiry <= 7 -> "Expires in $daysUntilExpiry days"
            else -> "Expires ${formatShort(date)}"
        }
    }
}

/**
 * Enhanced coupon card with consistent styling and image thumbnail
 */
@Composable
fun EnhancedCouponCard(
    storeName: String,
    description: String,
    expiryDate: Date?,
    amount: Double? = null,
    code: String? = null,
    imageUri: String? = null,
    onClick: () -> Unit,
    onCopyCode: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    cashbackDisplayText: String? = null,
    debugSnapshot: ExtractionDebugSnapshot? = null
) {
    val expiryStatus = DateFormatter.getExpiryStatus(expiryDate)
    val expiryText = DateFormatter.getExpiryText(expiryDate)
    val context = LocalContext.current
    val isDebugBuild = remember {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    BrandCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        shape = BrandShapes.CouponCard,
        elevation = CardDefaults.cardElevation(defaultElevation = BrandElevation.None),
        border = BorderStroke(BrandStroke.Hairline, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
        ) {
            // Image thumbnail (if available)
            if (!imageUri.isNullOrEmpty()) {
                Box(
                    modifier = Modifier
                        .width(BrandDimensions.EmptyIllustration)
                        .height(BrandDimensions.ThumbnailHeight)
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(imageUri)
                            .crossfade(BrandMotion.ImageCrossfade)
                            .build(),
                        contentDescription = "Coupon Image",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(
                                BrandShapes.CouponCard.copy(
                                    topEnd = BrandShapes.Sharp.topEnd,
                                    bottomEnd = BrandShapes.Sharp.bottomEnd,
                                )
                            )
                    )
                }
            }

            // Content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(BrandSpacing.SurfaceInset)
            ) {
                // Store name and expiry status
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = storeName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    StatusChip(
                        text = expiryText,
                        type = expiryStatus
                    )
                }

                Spacer(modifier = Modifier.height(BrandSpacing.Inline))

                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

                // Coupon code badge with copy action
                if (!code.isNullOrBlank() && onCopyCode != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(BrandShapes.PillShape)
                                .border(
                                    width = BrandStroke.Hairline,
                                    color = MaterialTheme.colorScheme.outline,
                                    shape = BrandShapes.PillShape
                                )
                                .padding(start = BrandSpacing.Sibling, end = BrandSpacing.Related, top = BrandSpacing.Related, bottom = BrandSpacing.Related)
                        ) {
                            Text(
                                text = code,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            BrandIconAction(
                                onClick = { onCopyCode(code) },
                                modifier = Modifier.size(BrandDimensions.TouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy code",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(BrandDimensions.IconSmall)
                                )
                            }
                        }
                    }
                }

                if (isDebugBuild && debugSnapshot != null) {
                    Spacer(modifier = Modifier.height(BrandSpacing.Sibling))
                    ExtractionDebugPanel(snapshot = debugSnapshot)
                }
            }
        }
    }
}

/**
 * Legacy version of EnhancedCouponCard for backward compatibility
 */
@Composable
fun EnhancedCouponCard(
        storeName: String,
        description: String,
        expiryDate: Date?,
        amount: Double? = null,
        code: String? = null,
        onClick: () -> Unit,
        onCopyCode: ((String) -> Unit)? = null,
        modifier: Modifier = Modifier
) {
    // Call the new version with imageUri = null and cashbackDisplayText = null (legacy fallback)
    EnhancedCouponCard(
        storeName = storeName,
        description = description,
        expiryDate = expiryDate,
        amount = amount,
        code = code,
        imageUri = null,
        onClick = onClick,
        onCopyCode = onCopyCode,
        modifier = modifier,
        cashbackDisplayText = null,
        debugSnapshot = null
    )
}
