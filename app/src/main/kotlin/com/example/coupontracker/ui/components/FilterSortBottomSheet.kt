package com.example.coupontracker.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.coupontracker.R
import com.example.coupontracker.data.SortOrder
import com.example.coupontracker.ui.model.CouponStatusFilter
import com.example.coupontracker.ui.model.ExpiryRange
import com.example.coupontracker.ui.model.FilterState
import com.example.coupontracker.ui.model.hasActiveFilters
import com.example.coupontracker.ui.theme.BrandElevation
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSortBottomSheet(
    onDismiss: () -> Unit,
    currentSortOrder: SortOrder,
    currentFilterState: FilterState,
    availableStores: List<String>,
    availableCategories: List<String>,
    allowedStatusFilters: List<CouponStatusFilter> = CouponStatusFilter.values().toList(),
    allowFutureExpiryFilters: Boolean = true,
    onApply: (SortOrder, FilterState) -> Unit,
    onReset: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var selectedSortOrder by remember { mutableStateOf(currentSortOrder) }
    var selectedFilterState by remember {
        mutableStateOf(
            if (allowFutureExpiryFilters) currentFilterState
            else currentFilterState.copy(expiryRange = ExpiryRange.ALL)
        )
    }
    var minValueText by remember { mutableStateOf(currentFilterState.minValue?.let(::valueToString).orEmpty()) }
    var maxValueText by remember { mutableStateOf(currentFilterState.maxValue?.let(::valueToString).orEmpty()) }

    val canReset = selectedSortOrder != SortOrder.EXPIRY_DATE || currentSortOrder != SortOrder.EXPIRY_DATE ||
        selectedFilterState.hasActiveFilters() || currentFilterState.hasActiveFilters()
    val sheetMaxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.82f

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = BrandElevation.None,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = sheetMaxHeight).imePadding()
                .padding(horizontal = BrandSpacing.CardPadding),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.ticket_wallet_filter_title),
                    style = BrandTypography.HeadlineSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                BrandIconButton(
                    painterResource(R.drawable.ticket_wallet_add_close),
                    stringResource(R.string.ticket_wallet_filter_close),
                    onClick = {
                        scope.launch { sheetState.hide() }.invokeOnCompletion {
                            if (!sheetState.isVisible) onDismiss()
                        }
                    },
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(top = BrandSpacing.ExtraSmall, bottom = BrandSpacing.Medium),
                verticalArrangement = Arrangement.spacedBy(BrandSpacing.Small),
            ) {
                FilterChoices(stringResource(R.string.ticket_wallet_filter_sort_by)) {
                    SortOrder.values().forEach { sortOrder ->
                        BrandFilterChip(
                            label = stringResource(when (sortOrder) {
                                SortOrder.EXPIRY_DATE -> R.string.ticket_wallet_form_expiry
                                SortOrder.NAME -> R.string.ticket_wallet_filter_sort_store
                                SortOrder.CREATED_DATE -> R.string.ticket_wallet_filter_sort_added
                            }),
                            selected = sortOrder == selectedSortOrder,
                            onClick = { selectedSortOrder = sortOrder },
                        )
                    }
                }

                if (allowFutureExpiryFilters) {
                    FilterChoices(stringResource(R.string.ticket_wallet_filter_expiry)) {
                        val primaryRanges = listOf(ExpiryRange.ALL, ExpiryRange.SEVEN_DAYS, ExpiryRange.THIRTY_DAYS)
                        (primaryRanges + ExpiryRange.entries.filterNot { it in primaryRanges }).forEach { range ->
                            BrandFilterChip(
                                label = range.displayName,
                                selected = range == selectedFilterState.expiryRange,
                                onClick = { selectedFilterState = selectedFilterState.copy(expiryRange = range) },
                            )
                        }
                    }
                }

                if (availableStores.isNotEmpty()) {
                    FilterChoices(stringResource(R.string.ticket_wallet_form_store)) {
                        BrandFilterChip(
                            label = stringResource(R.string.ticket_wallet_filter_all_stores),
                            selected = selectedFilterState.selectedStores.isEmpty(),
                            onClick = { selectedFilterState = selectedFilterState.copy(selectedStores = emptySet()) },
                        )
                        availableStores.forEach { store ->
                            BrandFilterChip(
                                label = store,
                                selected = store in selectedFilterState.selectedStores,
                                onClick = { selectedFilterState = selectedFilterState.toggleStore(store) },
                            )
                        }
                    }
                }

                if (availableCategories.isNotEmpty()) {
                    FilterChoices(stringResource(R.string.category)) {
                        BrandFilterChip(
                            label = stringResource(R.string.ticket_wallet_filter_all_categories),
                            selected = selectedFilterState.selectedCategories.isEmpty(),
                            onClick = { selectedFilterState = selectedFilterState.copy(selectedCategories = emptySet()) },
                        )
                        availableCategories.forEach { category ->
                            BrandFilterChip(
                                label = category,
                                selected = category in selectedFilterState.selectedCategories,
                                onClick = { selectedFilterState = selectedFilterState.toggleCategory(category) },
                            )
                        }
                    }
                }

                if (allowedStatusFilters.size > 1) {
                    FilterChoices(stringResource(R.string.ticket_wallet_filter_status)) {
                        allowedStatusFilters.forEach { status ->
                            BrandFilterChip(
                                label = status.displayName,
                                selected = status == selectedFilterState.status,
                                onClick = { selectedFilterState = selectedFilterState.copy(status = status) },
                            )
                        }
                    }
                }

                ValueRangeSection(
                    minValueText = minValueText,
                    maxValueText = maxValueText,
                    onMinChange = { input ->
                        val normalized = input.filter { it.isDigit() || it == '.' }
                        minValueText = normalized
                        selectedFilterState = selectedFilterState.copy(minValue = normalized.toDoubleOrNull())
                    },
                    onMaxChange = { input ->
                        val normalized = input.filter { it.isDigit() || it == '.' }
                        maxValueText = normalized
                        selectedFilterState = selectedFilterState.copy(maxValue = normalized.toDoubleOrNull())
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = BrandSpacing.ExtraSmall),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall),
            ) {
                BrandButton(
                    text = stringResource(R.string.ticket_wallet_filter_reset),
                    onClick = onReset,
                    tier = BrandButtonTier.Secondary,
                    enabled = canReset,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                BrandButton(
                    text = stringResource(R.string.ticket_wallet_filter_apply),
                    onClick = { onApply(selectedSortOrder, selectedFilterState.normalizeRange()) },
                    modifier = Modifier.weight(1.65f).heightIn(min = 48.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChoices(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Tiny)) {
        Text(title, style = BrandTypography.TitleSmall, modifier = Modifier.semantics { heading() })
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Tiny),
        ) { content() }
    }
}

@Composable
private fun ValueRangeSection(
    minValueText: String,
    maxValueText: String,
    onMinChange: (String) -> Unit,
    onMaxChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall)) {
        Text(
            stringResource(R.string.ticket_wallet_filter_range),
            style = BrandTypography.TitleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Small),
        ) {
            OutlinedTextField(
                value = minValueText,
                onValueChange = onMinChange,
                label = { Text(stringResource(R.string.ticket_wallet_filter_min)) },
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = maxValueText,
                onValueChange = onMaxChange,
                label = { Text(stringResource(R.string.ticket_wallet_filter_max)) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun FilterState.toggleStore(store: String): FilterState {
    val updated = selectedStores.toMutableSet()
    if (!updated.add(store)) {
        updated.remove(store)
    }
    return copy(selectedStores = updated)
}

private fun FilterState.toggleCategory(category: String): FilterState {
    val updated = selectedCategories.toMutableSet()
    if (!updated.add(category)) {
        updated.remove(category)
    }
    return copy(selectedCategories = updated)
}

private fun FilterState.normalizeRange(): FilterState {
    val min = minValue
    val max = maxValue
    if (min != null && max != null && min > max) {
        return copy(minValue = max, maxValue = min)
    }
    return this
}

private fun valueToString(value: Double): String {
    val intPart = value.toInt()
    return if (value == intPart.toDouble()) intPart.toString() else String.format("%.2f", value)
}
