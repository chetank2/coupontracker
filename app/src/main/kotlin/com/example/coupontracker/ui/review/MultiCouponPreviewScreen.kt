package com.example.coupontracker.ui.review

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun CouponSelector(ids: List<String>, selected: String?, enabled: Boolean, onSelect: (String) -> Unit) {
    if (ids.size < 2) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ids.forEachIndexed { index, id ->
            FilterChip(
                selected = id == selected,
                enabled = enabled,
                onClick = { if (id != selected) onSelect(id) },
                label = { Text("Coupon ${index + 1}") }
            )
        }
    }
}
