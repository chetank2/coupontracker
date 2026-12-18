package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandType
import android.content.res.Configuration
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import com.example.coupontracker.ui.theme.BrandSpacing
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
    BrandAction(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        tier = tier,
        contentPadding = padding,
    ) { BrandButtonContent(text, leadingIcon, leadingPainter) }
}

@Composable
private fun BrandButtonContent(
    text: String,
    leadingIcon: ImageVector?,
    leadingPainter: Painter?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (leadingPainter != null) {
            Icon(leadingPainter, null, Modifier.size(BrandDimensions.IconAction))
            Spacer(modifier = Modifier.width(BrandSpacing.Inline))
        } else if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(BrandDimensions.IconAction),
            )
            Spacer(modifier = Modifier.width(BrandSpacing.Inline))
        }
        Text(text, style = BrandType.Action)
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
