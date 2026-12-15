package com.example.coupontracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.coupontracker.R
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.util.ThemeMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeSelector(
    selectedThemeMode: ThemeMode,
    onThemeModeSelected: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall),
    ) {
        val options = listOf(
            ThemeMode.SYSTEM to R.string.settings_theme_system,
            ThemeMode.LIGHT to R.string.settings_theme_light,
            ThemeMode.DARK to R.string.settings_theme_dark,
        )
        for ((mode, label) in options) {
            val selected = mode == selectedThemeMode
            Box(
                modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
                    .clip(BrandShapes.PillShape)
                    .selectable(selected, role = Role.RadioButton, onClick = { onThemeModeSelected(mode) }),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 32.dp)
                        .background(
                            color = if (selected) colors.secondaryContainer else colors.surface,
                            shape = BrandShapes.PillShape,
                        )
                        .padding(horizontal = BrandSpacing.Small, vertical = BrandSpacing.Tiny),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(label),
                        style = BrandTypography.LabelSmall.copy(letterSpacing = 0.sp),
                        color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
