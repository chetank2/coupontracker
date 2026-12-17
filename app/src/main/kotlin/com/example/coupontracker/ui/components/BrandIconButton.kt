package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.LocalBrandPalette
import com.example.coupontracker.ui.theme.brandFocus
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.sizeIn
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandOpacity
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.coupontracker.ui.theme.BrandShapes

@Composable
fun BrandIconButton(
    imageVector: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    BrandIconButtonFrame(onClick, modifier, enabled) {
        Icon(imageVector = imageVector, contentDescription = contentDescription, modifier = Modifier.size(BrandDimensions.IconNavigation))
    }
}

@Composable
fun BrandIconButton(
    painter: Painter,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSurface: Boolean = false,
) {
    BrandIconButtonFrame(onClick, modifier, enabled, onSurface) {
        Icon(painter, contentDescription, Modifier.size(BrandDimensions.IconNavigation))
    }
}

@Composable
private fun BrandIconButtonFrame(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    onSurface: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    FilledTonalIconButton(
        interactionSource = source,
        onClick = onClick,
        modifier = modifier.sizeIn(minWidth = BrandDimensions.TouchTarget, minHeight = BrandDimensions.TouchTarget)
            .brandFocus(BrandShapes.PillShape, source, enabled),
        enabled = enabled,
        shape = BrandShapes.PillShape,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (onSurface) colors.surface else colors.secondaryContainer,
            contentColor = if (onSurface) colors.onSurface else colors.onSecondaryContainer,
            disabledContainerColor = colors.onSurface.copy(alpha = BrandOpacity.DisabledContainer),
            disabledContentColor = LocalBrandPalette.current.Disabled,
        ),
        content = content,
    )
}
