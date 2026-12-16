package com.example.coupontracker.ui.components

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
        Icon(imageVector = imageVector, contentDescription = contentDescription)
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
    FilledTonalIconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = BrandShapes.PillShape,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (onSurface) colors.surface else colors.secondaryContainer,
            contentColor = if (onSurface) colors.onSurface else colors.onSecondaryContainer,
            disabledContainerColor = colors.onSurface.copy(alpha = BrandOpacity.DisabledContainer),
            disabledContentColor = colors.onSurface.copy(alpha = BrandOpacity.DisabledContent),
        ),
        content = content,
    )
}
