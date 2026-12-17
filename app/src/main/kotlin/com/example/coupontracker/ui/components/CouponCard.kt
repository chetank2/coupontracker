package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandLayout
import com.example.coupontracker.ui.theme.SkeletonGeometry
import com.example.coupontracker.ui.theme.brandFocus
import com.example.coupontracker.ui.theme.BrandInteraction
import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandOpacity
import com.example.coupontracker.ui.theme.MediaOverlay
import com.example.coupontracker.ui.theme.PreviewSwatches
import android.content.res.Configuration
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.example.coupontracker.R
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandSpring
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import com.example.coupontracker.ui.theme.tabularNumerals

@Composable
fun CouponCard(
    model: CouponCardModel,
    state: CouponCardState,
    variant: CouponCardVariant,
    isHero: Boolean = false,
    showBorder: Boolean = true,
    onTap: () -> Unit,
    onRedeem: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    headerAction: (@Composable () -> Unit)? = null,
    ticketWallet: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) BrandInteraction.PressScale else 1f,
        animationSpec = BrandSpring.Press,
        label = "coupon-card-press",
    )

    if (ticketWallet) {
        VaultCouponCard(
            model, state, onTap, headerAction,
            interactionSource, modifier.scale(scale),
        )
        return
    }

    Box(
        modifier = modifier.fillMaxWidth().heightIn(min = BrandDimensions.CardMinimum).scale(scale),
        propagateMinConstraints = true,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .brandFocus(BrandShapes.CouponCard, interactionSource, enabled = state != CouponCardState.Loading)
                .clip(BrandShapes.CouponCard)
                .background(if (isHero) colors.surfaceContainerHighest else colors.surface)
                .then(
                    if (!showBorder) {
                        Modifier
                    } else if (variant == CouponCardVariant.Preview) {
                        Modifier.dashedCouponBorder(colors.outline)
                    } else {
                        Modifier.border(
                            BorderStroke(
                                if (state is CouponCardState.Selected) BrandStroke.Selected else BrandStroke.Hairline,
                                if (state is CouponCardState.Selected) colors.primary else colors.outlineVariant,
                            ),
                            BrandShapes.CouponCard,
                        )
                    },
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onTap,
                )
                .padding(BrandSpacing.SurfaceInset),
        ) {
            if (state is CouponCardState.Loading) {
                CouponCardSkeleton(headerAction)
            } else {
                CouponCardContent(
                    model = model,
                    onRedeem = onRedeem,
                    headerAction = headerAction,
                )
            }

            when (state) {
                CouponCardState.Expired -> CouponWatermark(stringResource(R.string.coupon_status_expired), colors.error)
                CouponCardState.Redeemed -> CouponWatermark(stringResource(R.string.coupon_status_redeemed), colors.primary)
                else -> Unit
            }
        }

        if (isHero && showBorder) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val strokeWidth = BrandStroke.Focused.toPx()
                drawRoundRect(
                    brush = BrandColors.SunsetGradient,
                    size = size,
                    cornerRadius = CornerRadius(BrandDimensions.CardRadius.toPx(), BrandDimensions.CardRadius.toPx()),
                    style = Stroke(width = strokeWidth),
                )
            }
        }
    }
}

@Composable
private fun CouponCardContent(
    model: CouponCardModel,
    onRedeem: (() -> Unit)?,
    headerAction: (@Composable () -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(BrandDimensions.IconTile)
                    .clip(BrandShapes.Small)
                    .background(model.brandColor ?: colors.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = model.brandInitial.uppercaseChar().toString(),
                    style = BrandTypography.LabelLarge,
                    color = if (model.brandColor == null) colors.onSecondaryContainer else MediaOverlay.OnScrim,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.brandName.ifBlank { "Coupon" },
                    style = BrandTypography.TitleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                model.statusLabel?.let { status ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Related),
                    ) {
                        if (model.statusInProgress) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(BrandDimensions.Indicator),
                                strokeWidth = BrandStroke.Focused,
                                color = colors.primary,
                            )
                        }
                        Text(
                            text = status,
                            style = BrandTypography.LabelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            onRedeem?.let {
                BrandButton(text = "REDEEM", onClick = it, tier = BrandButtonTier.Tertiary, compact = true)
            }
            headerAction?.invoke()
        }

        Text(
            text = model.valueLabel.ifBlank { "Saved" },
            style = BrandType.Offer,
            color = colors.onSurface,
        )
        HorizontalDivider(color = colors.outlineVariant)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(BrandShapes.Small)
                    .background(colors.secondaryContainer)
                    .padding(horizontal = BrandSpacing.Small, vertical = BrandSpacing.ExtraSmall),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "CODE",
                    style = BrandTypography.LabelSmall,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    text = model.code.ifBlank { stringResource(R.string.coupon_no_code) },
                    style = BrandTypography.BodyMedium.tabularNumerals(),
                    color = colors.onSecondaryContainer,
                    textAlign = TextAlign.Center,
                )
            }

            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(
                    text = "EXPIRES",
                    style = BrandTypography.LabelSmall,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    text = model.expiresAt.ifBlank { stringResource(R.string.coupon_no_expiry) },
                    style = BrandTypography.BodyMedium.tabularNumerals(),
                    color = colors.onSurface,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

@Composable
private fun CouponCardSkeleton(headerAction: (@Composable () -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "coupon-skeleton")
    val alpha by transition.animateFloat(
        initialValue = SkeletonGeometry.PulseFloor,
        targetValue = SkeletonGeometry.PulseCeiling,
        animationSpec = infiniteRepeatable(
            animation = tween(SkeletonGeometry.PulseMillis),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "coupon-skeleton-alpha",
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            Box(
                Modifier
                    .size(width = BrandDimensions.PlaceholderChipWidth, height = BrandDimensions.PlaceholderChipHeight)
                    .clip(BrandShapes.ExtraSmall)
                    .background(colors.surfaceVariant.copy(alpha = alpha)),
            )
            Box(
                Modifier
                    .height(BrandDimensions.LabelHeight)
                    .weight(1f)
                    .clip(BrandShapes.Small)
                    .background(colors.surfaceVariant.copy(alpha = alpha)),
            )
            headerAction?.invoke()
        }
        Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)) {
            Box(
                Modifier
                    .height(BrandDimensions.PlaceholderOfferHeight)
                    .fillMaxWidth(SkeletonGeometry.ValueWidth)
                    .clip(BrandShapes.Small)
                    .background(colors.surfaceVariant.copy(alpha = alpha)),
            )
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .height(BrandDimensions.PlaceholderRow)
                        .fillMaxWidth(SkeletonGeometry.CodeWidth)
                        .clip(BrandShapes.Small)
                        .background(colors.surfaceVariant.copy(alpha = alpha)),
                )
                Box(
                    Modifier
                        .height(BrandDimensions.PlaceholderRow)
                        .width(BrandDimensions.PlaceholderLabel)
                        .clip(BrandShapes.Small)
                        .background(colors.surfaceVariant.copy(alpha = alpha)),
                )
            }
        }
    }
}

@Composable
private fun BoxScope.CouponWatermark(text: String, color: Color) {
    Text(
        text = text,
        style = BrandTypography.HeadlineLarge,
        color = color.copy(alpha = BrandOpacity.CardOutline),
        modifier = Modifier
            .align(Alignment.Center)
            .rotate(BrandLayout.StampAngle)
            .alpha(BrandOpacity.InactiveCard),
    )
}

private fun Modifier.dashedCouponBorder(color: Color): Modifier = this.then(
    Modifier.drawDashedBorder(color),
)

private fun Modifier.drawDashedBorder(color: Color): Modifier = this.then(
    Modifier
        .background(Color.Transparent)
        .then(
            Modifier,
        )
        .drawWithCacheCompat(color),
)

private fun Modifier.drawWithCacheCompat(color: Color): Modifier =
    drawWithCache {
        val stroke = Stroke(
            width = BrandStroke.Hairline.toPx(),
            pathEffect = PathEffect.dashPathEffect(FloatArray(2) { BrandLayout.DashLength.toPx() }, 0f),
        )
        onDrawWithContent {
            drawContent()
            drawRoundRect(
                color = color,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = CornerRadius(BrandDimensions.CardRadius.toPx(), BrandDimensions.CardRadius.toPx()),
                style = stroke,
            )
        }
    }

@Preview(name = "CouponCard — Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "CouponCard — Light", uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun CouponCardPreview() {
    CouponTrackerTheme {
        Box(
            Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(BrandSpacing.Section),
        ) {
            CouponCard(
                model = CouponCardModel(
                    brandName = "Domino's",
                    brandInitial = 'D',
                    brandColor = PreviewSwatches.Mint,
                    valueLabel = "50% OFF",
                    code = "PIZZA50",
                    expiresAt = "Jun 30",
                ),
                state = CouponCardState.Default,
                variant = CouponCardVariant.WalletStack,
                isHero = true,
                onTap = {},
            )
        }
    }
}
