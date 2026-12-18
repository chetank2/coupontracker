package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.brandFocus
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.example.coupontracker.R
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.util.ThemeMode

@Composable
fun ThemeSelector(
    selectedThemeMode: ThemeMode,
    onThemeModeSelected: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    BrandChipGroup(modifier.selectableGroup()) {
        val options = listOf(
            ThemeMode.SYSTEM to R.string.settings_theme_system,
            ThemeMode.LIGHT to R.string.settings_theme_light,
            ThemeMode.DARK to R.string.settings_theme_dark,
        )
        for ((mode, label) in options) {
            val selected = mode == selectedThemeMode
            val source = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier.heightIn(min = BrandDimensions.TouchTarget).widthIn(min = BrandDimensions.TouchTarget)
                    .selectable(selected, source, indication = null, role = Role.RadioButton, onClick = { onThemeModeSelected(mode) }),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.widthIn(min = BrandDimensions.TouchTarget).heightIn(min = BrandDimensions.FilterHeight)
                        .brandFocus(BrandShapes.PillShape, source, stateInk = if (selected) colors.onSecondaryContainer else colors.onSurface)
                        .background(
                            color = if (selected) colors.secondaryContainer else colors.surface,
                            shape = BrandShapes.PillShape,
                        )
                        .padding(horizontal = BrandSpacing.Small, vertical = BrandSpacing.Tiny),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(label),
                        style = BrandTypography.LabelSmall,
                        color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
