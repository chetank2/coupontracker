package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandOpacity
import com.example.coupontracker.ui.theme.BrandStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.CouponFieldKey
import com.example.coupontracker.data.model.FieldTrust
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.components.DateFormatter
import com.example.coupontracker.ui.components.StatusType

@Composable
fun CouponItem(
    coupon: Coupon,
    onClick: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val descriptionExpanded = remember { mutableStateOf(false) }
    val codeTrust = remember(coupon.fieldTrustJson) {
        FieldTrustSnapshot.trustFor(coupon.fieldTrustJson, CouponFieldKey.REDEEM_CODE)
    }
    val codeIsActionable = !coupon.redeemCode.isNullOrBlank() &&
        codeTrust != FieldTrust.OCR_GUESS &&
        coupon.cleanupStatus != Coupon.CleanupStatus.FAILED
    val displayDescription = remember(coupon.description, coupon.storeName, coupon.redeemCode) {
        DescriptionUtils.formatDisplayDescription(
            description = coupon.description,
            storeName = coupon.storeName,
            redeemCode = coupon.redeemCode
        )
    }

    val status = DateFormatter.getExpiryStatus(coupon.expiryDate)
    val statusColor = when (status) {
        StatusType.ERROR -> BrandColors.Error
        StatusType.WARNING -> BrandColors.Warning
        StatusType.SUCCESS -> BrandColors.Success
        StatusType.INFO, StatusType.NEUTRAL -> MaterialTheme.colorScheme.outline
    }
    val statusText = DateFormatter.getExpiryText(coupon.expiryDate)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = BrandSpacing.Medium, vertical = BrandSpacing.ExtraSmall),
        shape = BrandShapes.CardShape,
        elevation = CardDefaults.cardElevation(defaultElevation = BrandSpacing.Tiny),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(BrandSpacing.SurfaceInset)
        ) {
            // Store name and status
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Store icon placeholder
                    Box(
                        modifier = Modifier
                            .size(BrandDimensions.IconTile)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = BrandOpacity.Tint)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = coupon.storeName.take(1).uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.width(BrandSpacing.Sibling))

                    Text(
                        text = coupon.storeName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Status chip
                Surface(
                    shape = BrandShapes.PillShape,
                    color = statusColor.copy(alpha = BrandOpacity.Tint)
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = BrandSpacing.Inline, vertical = BrandSpacing.Related)
                    )
                }
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

            // Description
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = displayDescription,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (descriptionExpanded.value) Int.MAX_VALUE else 2,
                    overflow = if (descriptionExpanded.value) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { descriptionExpanded.value = !descriptionExpanded.value }
                )

                IconButton(
                    onClick = { descriptionExpanded.value = !descriptionExpanded.value },
                    modifier = Modifier.size(BrandDimensions.IconTile)
                ) {
                    Icon(
                        imageVector = if (descriptionExpanded.value) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (descriptionExpanded.value) "Collapse description" else "Expand description",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(BrandSpacing.Medium))

            // Bottom row with code, amount and expiry
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Code with copy button
                val codeDisplay = coupon.redeemCode
                    ?: when (coupon.codeState) {
                        Coupon.CodeState.NO_CODE_NEEDED -> stringResource(R.string.coupon_no_code_needed)
                        Coupon.CodeState.NOT_VISIBLE -> stringResource(R.string.coupon_field_not_visible)
                        else -> null
                }
                codeDisplay?.let { code ->
                    val actionableCode = coupon.redeemCode?.takeIf { codeIsActionable }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(BrandShapes.PillShape)
                            .border(
                                width = BrandStroke.Hairline,
                                color = MaterialTheme.colorScheme.outline,
                                shape = BrandShapes.PillShape
                            )
                            .padding(start = BrandSpacing.Inline, end = BrandSpacing.Related, top = BrandSpacing.Related, bottom = BrandSpacing.Related)
                    ) {
                        Text(
                            text = code,
                            style = MaterialTheme.typography.labelMedium
                        )

                        if (actionableCode != null) {
                            IconButton(
                                onClick = { clipboardManager.setText(AnnotatedString(actionableCode)) },
                                modifier = Modifier.size(BrandDimensions.Icon)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy code",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(BrandDimensions.IconTiny)
                                )
                            }
                        }
                    }
                }

                // Amount if > 0 (use typed display)
                val cashbackDisplayText = coupon.getCashbackDisplayText()
                if (cashbackDisplayText.isNotBlank()) {
                    Surface(
                        shape = BrandShapes.MediumCornerShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = BrandOpacity.Tint)
                    ) {
                        Text(
                            text = cashbackDisplayText, // Shows "75%" or "₹500" correctly
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = BrandSpacing.Inline, vertical = BrandSpacing.Related)
                        )
                    }
                }

                Text(
                    text = coupon.expiryDate?.let(DateFormatter::formatShort)
                        ?: if (coupon.expiryState == Coupon.ExpiryState.NOT_VISIBLE) {
                            stringResource(R.string.coupon_field_not_visible)
                        } else {
                            DateFormatter.formatShort(coupon.expiryDate)
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
