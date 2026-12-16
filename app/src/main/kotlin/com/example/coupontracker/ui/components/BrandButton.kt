package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandOpacity
import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.theme.CouponTrackerTheme

enum class BrandButtonTier { Primary, Secondary, Tertiary }

@Composable
fun BrandButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tier: BrandButtonTier = BrandButtonTier.Primary,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    compact: Boolean = false,
    leadingPainter: Painter? = null,
) {
    val padding = if (compact) {
        PaddingValues(horizontal = BrandSpacing.Small, vertical = BrandSpacing.ExtraSmall)
    } else {
        PaddingValues(horizontal = BrandSpacing.ButtonHorizontal, vertical = BrandSpacing.ButtonPadding)
    }
    val colors = MaterialTheme.colorScheme
    when (tier) {
        BrandButtonTier.Primary -> Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = BrandShapes.ButtonShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
                disabledContainerColor = colors.onSurface.copy(alpha = BrandOpacity.DisabledContainer),
                disabledContentColor = colors.onSurface.copy(alpha = BrandOpacity.DisabledContent),
            ),
            contentPadding = padding,
        ) { BrandButtonContent(text, leadingIcon, leadingPainter) }
        BrandButtonTier.Secondary -> OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = BrandShapes.ButtonShape,
            border = BorderStroke(
                BrandStroke.Hairline,
                if (enabled) colors.outline else colors.onSurface.copy(alpha = BrandOpacity.DisabledContainer),
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = colors.onSurface,
                disabledContentColor = colors.onSurface.copy(alpha = BrandOpacity.DisabledContent),
            ),
            contentPadding = padding,
        ) { BrandButtonContent(text, leadingIcon, leadingPainter) }
        BrandButtonTier.Tertiary -> TextButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = BrandShapes.ButtonShape,
            colors = ButtonDefaults.textButtonColors(
                contentColor = colors.primary,
                disabledContentColor = colors.onSurface.copy(alpha = BrandOpacity.DisabledContent),
            ),
            contentPadding = padding,
        ) { BrandButtonContent(text, leadingIcon, leadingPainter) }
    }
}

@Composable
private fun BrandButtonContent(
    text: String,
    leadingIcon: ImageVector?,
    leadingPainter: Painter?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (leadingPainter != null) {
            Icon(leadingPainter, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(modifier = Modifier.width(BrandSpacing.Inline))
        } else if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(modifier = Modifier.width(BrandSpacing.Inline))
        }
        Text(text, style = BrandTypography.LabelLarge)
    }
}

@Preview(name = "BrandButton — Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "BrandButton — Light", uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun BrandButtonPreview() {
    CouponTrackerTheme {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .fillMaxWidth()
                .padding(BrandSpacing.Section),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
        ) {
            BrandButton(
                text = "Primary action",
                onClick = {},
                tier = BrandButtonTier.Primary,
            )
            BrandButton(
                text = "Secondary action",
                onClick = {},
                tier = BrandButtonTier.Secondary,
            )
            BrandButton(
                text = "Tertiary action",
                onClick = {},
                tier = BrandButtonTier.Tertiary,
            )
        }
    }
}
