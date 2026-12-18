package com.example.coupontracker.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.coupontracker.ui.theme.BrandSpacing

internal fun Modifier.brandGutter() = padding(horizontal = BrandSpacing.ContentEdge)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrandChipGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        verticalArrangement = Arrangement.spacedBy(BrandSpacing.Related),
    ) { content() }
}
