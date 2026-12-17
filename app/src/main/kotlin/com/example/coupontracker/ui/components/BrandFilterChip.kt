package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.LocalBrandPalette
import com.example.coupontracker.ui.theme.brandFocus
import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.heightIn
import com.example.coupontracker.ui.theme.BrandOpacity
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandStroke

@Composable
fun BrandFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val disabledContainer = colors.onSurface.copy(alpha = BrandOpacity.DisabledContainer)
    val disabledContent = LocalBrandPalette.current.Disabled
    val source = remember { MutableInteractionSource() }
    FilterChip(
        interactionSource = source,
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier.heightIn(min = BrandDimensions.TouchTarget)
            .brandFocus(BrandShapes.PillShape, source, enabled),
        enabled = enabled,
        leadingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(BrandDimensions.IconAction),
                )
            }
        } else null,
        shape = BrandShapes.PillShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surface,
            labelColor = colors.onSurface,
            disabledLabelColor = disabledContent,
            disabledLeadingIconColor = disabledContent,
            disabledSelectedContainerColor = disabledContainer,
            selectedContainerColor = colors.primary,
            selectedLabelColor = colors.onPrimary,
            selectedLeadingIconColor = colors.onPrimary,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = colors.outline,
            selectedBorderColor = Color.Transparent,
            disabledBorderColor = disabledContainer,
            disabledSelectedBorderColor = Color.Transparent,
            borderWidth = BrandStroke.Hairline,
        ),
    )
}
