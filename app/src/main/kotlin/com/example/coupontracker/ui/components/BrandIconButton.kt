package com.example.coupontracker.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.coupontracker.ui.theme.BrandDimensions

@Composable
fun BrandIconButton(
    imageVector: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ink: Color = MaterialTheme.colorScheme.onSurface,
) {
    BrandIconAction(onClick, modifier, enabled, ink) {
        Icon(imageVector, contentDescription, Modifier.size(BrandDimensions.IconNavigation))
    }
}

@Composable
fun BrandIconButton(
    painter: Painter,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    BrandIconAction(onClick, modifier, enabled) {
        Icon(painter, contentDescription, Modifier.size(BrandDimensions.IconNavigation))
    }
}
