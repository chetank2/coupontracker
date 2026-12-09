package com.example.coupontracker.ui.home

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import coil.compose.AsyncImage
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.BrandButtonTier
import com.example.coupontracker.ui.components.BrandTopBar
import com.example.coupontracker.ui.components.EmptyState
import com.example.coupontracker.ui.components.FilterSortBottomSheet
import com.example.coupontracker.ui.components.SectionHeader
import com.example.coupontracker.ui.components.SimplifiedCaptureBottomSheet
import com.example.coupontracker.ui.components.WalletStack
import com.example.coupontracker.ui.model.CouponStatusFilter
import com.example.coupontracker.ui.model.ExpiryRange
import com.example.coupontracker.ui.model.FilterState
import com.example.coupontracker.ui.model.hasActiveFilters
import com.example.coupontracker.ui.model.toCouponCardModel
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.worker.CouponVerificationQueueState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val homeUiState by viewModel.uiState.collectAsState()
    val coupons = homeUiState.coupons
    val showModelCard = homeUiState.showModelCard
    val context = LocalContext.current
    val sharedPreferences = remember {
        context.getSharedPreferences("coupon_tracker_prefs", Context.MODE_PRIVATE)
    }

    // Image picker launcher
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            // Navigate to CouponForm with the selected image
            navController.navigate(
                Screen.CouponForm.createRoute(
                    imageUri = it.toString(),
                    isBatchMode = false
                )
            )
        }
    }

    val filters = homeUiState.filters

    // Search state mirrors ViewModel so filters survive recomposition
    var searchQuery by remember { mutableStateOf(filters.searchQuery) }
    var isSearchActive by remember { mutableStateOf(filters.searchQuery.isNotBlank()) }

    LaunchedEffect(filters.searchQuery) {
        if (filters.searchQuery != searchQuery) {
            searchQuery = filters.searchQuery
        }
    }

    // Bottom sheet states
    var showCaptureBottomSheet by remember { mutableStateOf(false) }
    var showFilterSortBottomSheet by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<HomeCouponAction?>(null) }

    LaunchedEffect(key1 = true) {
        val isFirstLaunchPref = sharedPreferences.getBoolean("is_first_launch", true)
        if (isFirstLaunchPref) {
            // Mark first launch as completed
            sharedPreferences.edit().putBoolean("is_first_launch", false).apply()
        }
    }

    Scaffold(
        topBar = {
            if (!isSearchActive) {
                BrandTopBar(
                    title = "Vault",
                    actions = {
                        IconButton(onClick = { isSearchActive = true }) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search"
                            )
                        }

                        IconButton(
                            onClick = { navController.navigate(Screen.Settings.route) }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Settings"
                            )
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = {
                        TextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                viewModel.updateSearchQuery(it)
                            },
                            placeholder = { Text("Search coupons") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = TextFieldDefaults.colors(
                                focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                                unfocusedIndicatorColor = MaterialTheme.colorScheme.outline,
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface
                            )
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                isSearchActive = false
                                searchQuery = ""
                                viewModel.updateSearchQuery("")
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close search"
                            )
                        }

                        IconButton(
                            onClick = { navController.navigate(Screen.Settings.route) }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Settings"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCaptureBottomSheet = true },
                icon = {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null
                    )
                },
                text = {
                    Text(
                        text = "Add Coupon",
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                expanded = true,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 6.dp,
                    pressedElevation = 8.dp
                ),
                modifier = Modifier.padding(vertical = BrandSpacing.Small)
            )

            // Show the simplified capture bottom sheet when the FAB is clicked
            if (showCaptureBottomSheet) {
                SimplifiedCaptureBottomSheet(
                    onDismiss = { showCaptureBottomSheet = false },
                    onCameraCapture = {
                        navController.navigate(Screen.SmartCamera.route)
                    },
                    onUpload = {
                        // Launch image picker directly instead of navigating to another screen
                        imagePickerLauncher.launch("image/*")
                    },
                    onManualEntry = {
                        navController.navigate(Screen.ManualEntry.route)
                    },
                    onScreenshotUpload = {
                        // Phase 3: Multi-coupon screenshot upload
                        // Navigate to batch scanner for multi-coupon extraction
                        navController.navigate(Screen.BatchScanner.route)
                    }
                )
            }

            // Show the filter and sort bottom sheet
            if (showFilterSortBottomSheet) {
                FilterSortBottomSheet(
                    onDismiss = { showFilterSortBottomSheet = false },
                    currentSortOrder = filters.sortOrder,
                    currentFilterState = filters.filterState,
                    availableStores = viewModel.availableStores.collectAsState().value,
                    availableCategories = viewModel.availableCategories.collectAsState().value,
                    allowedStatusFilters = if (homeUiState.selectedTab == HomeLifecycleTab.ACTIVE) {
                        listOf(CouponStatusFilter.ALL, CouponStatusFilter.EXPIRING_SOON)
                    } else {
                        listOf(CouponStatusFilter.ALL)
                    },
                    allowFutureExpiryFilters = homeUiState.selectedTab == HomeLifecycleTab.ACTIVE,
                    onApply = { sortOrder, filterState ->
                        viewModel.updateSortOrder(sortOrder)
                        viewModel.setFilterState(filterState)
                        showFilterSortBottomSheet = false
                    },
                    onReset = {
                        viewModel.resetFilters()
                        showFilterSortBottomSheet = false
                    }
                )
            }
        }
    ) { paddingValues ->
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
    ) {
        homeUiState.banner?.let { banner ->
            HomeBannerCard(
                banner = banner,
                onViewUploads = viewModel::viewUploadsNeedingAttention,
                onDismiss = viewModel::dismissHomeBanner
            )
        }
        if (showModelCard) {
            ModelDownloadCard(
                status = homeUiState.modelStatus,
                progress = homeUiState.modelProgress,
                message = homeUiState.modelMessage,
                onDownloadClick = { navController.navigate(Screen.Settings.route) },
                onOpenSettings = { navController.navigate(Screen.Settings.route) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = BrandSpacing.Medium,
                        end = BrandSpacing.Medium,
                        top = BrandSpacing.Small,
                        bottom = BrandSpacing.Small
                    )
            )
        }

        HomeLifecycleTabs(
            selected = homeUiState.selectedTab,
            counts = homeUiState.tabCounts,
            onSelected = viewModel::selectTab
        )

        if (homeUiState.hiddenUnsafeCouponCount > 0) {
            Text(
                text = "${homeUiState.hiddenUnsafeCouponCount} unsafe extraction result${if (homeUiState.hiddenUnsafeCouponCount == 1) " is" else "s are"} hidden from your coupons.",
                modifier = Modifier.padding(horizontal = BrandSpacing.Medium, vertical = BrandSpacing.Small),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (homeUiState.selectedTab == HomeLifecycleTab.IN_QUEUE) {
            if (homeUiState.processingListMode == HomeProcessingListMode.ACTION_REQUIRED) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = BrandSpacing.Medium),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Needs attention (${homeUiState.actionRequiredCount})",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(onClick = viewModel::viewLiveQueue) { Text("View queue") }
                }
            }
            if (homeUiState.candidateSessions.isEmpty()) {
                if (homeUiState.processingListMode == HomeProcessingListMode.ACTION_REQUIRED) {
                    ProcessingAttentionEmptyState()
                } else {
                    LifecycleEmptyState(HomeLifecycleTab.IN_QUEUE)
                }
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    items(homeUiState.candidateSessions, key = { it.sessionId }) { session ->
                        CandidateSessionCard(
                            session = session,
                            onOpen = {
                                navController.navigate(Screen.CandidateSession.createRoute(session.sessionId))
                            },
                            onRetry = {
                                viewModel.retryCandidateSession(session.sessionId, session.layoutRevision)
                            },
                            onCrop = {
                                navController.navigate(
                                    Screen.UserCrop.createRoute(
                                        session.sessionId,
                                        session.layoutRevision
                                    )
                                )
                            },
                        )
                    }
                }
            }
        } else {
            SearchAndFilterBar(
                onFiltersClick = { showFilterSortBottomSheet = true },
                sortOrderLabel = filters.sortOrder.displayName,
                hasActiveFilters = filters.filterState.hasActiveFilters(includeSearchQuery = true, searchQuery = searchQuery)
            )

        FilterHighlightsBanner(
                filterState = filters.filterState,
                searchQuery = searchQuery,
                onClearStore = { store ->
                    viewModel.updateFilterState { it.copy(selectedStores = it.selectedStores - store) }
                },
                onClearCategory = { category ->
                    viewModel.updateFilterState { it.copy(selectedCategories = it.selectedCategories - category) }
                },
                onClearStatus = {
                    viewModel.updateFilterState { it.copy(status = CouponStatusFilter.ALL) }
                },
                onClearValueRange = {
                    viewModel.updateFilterState { it.copy(minValue = null, maxValue = null) }
                },
                onClearExpiry = {
                    viewModel.updateFilterState { it.copy(expiryRange = ExpiryRange.ALL) }
                },
                onClearSearch = {
                    searchQuery = ""
                    viewModel.updateSearchQuery("")
                },
                onClearAll = {
                    viewModel.resetFilters()
                    searchQuery = ""
                    viewModel.updateSearchQuery("")
                }
            )

        if (coupons.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                if (filters.filterState.hasActiveFilters(includeSearchQuery = true, searchQuery = searchQuery)) {
                        FilteredEmptyState(
                            onClearFilters = {
                                viewModel.resetFilters()
                                searchQuery = ""
                                viewModel.updateSearchQuery("")
                            }
                        )
                    } else {
                        LifecycleEmptyState(
                            tab = homeUiState.selectedTab,
                            onAddCoupon = { showCaptureBottomSheet = true }
                        )
                    }
                }
            } else {
                SectionHeader(
                    title = stringResource(R.string.coupon_wallet_title),
                    modifier = Modifier.padding(
                        start = BrandSpacing.Medium,
                        end = BrandSpacing.Medium,
                        top = BrandSpacing.Medium,
                        bottom = BrandSpacing.Small
                    ),
                    action = {
                        Text(
                            text = stringResource(R.string.coupon_total_count, coupons.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )

                WalletStack(
                    coupons = coupons.map { coupon ->
                        val eligibility = HomeCouponLifecyclePolicy.actionEligibility(
                            coupon,
                            System.currentTimeMillis()
                        )
                        coupon.toCouponCardModel(
                            verificationQueueState = homeUiState.verificationQueueStates[coupon.id]
                                ?: CouponVerificationQueueState.IDLE
                        ).copy(
                            canMarkUsed = eligibility.canMarkUsed,
                            canRestore = eligibility.canRestore,
                            canDelete = eligibility.canDelete
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = BrandSpacing.ContentEdge),
                    onCouponTap = { index ->
                        coupons.getOrNull(index)?.let { coupon ->
                            navController.navigate(Screen.CouponDetail.createRoute(coupon.id))
                        }
                    },
                    onMarkUsed = if (homeUiState.selectedTab == HomeLifecycleTab.ACTIVE) {
                        { index -> coupons.getOrNull(index)?.let { pendingAction = HomeCouponAction.MarkUsed(it) } }
                    } else null,
                    onRestore = if (homeUiState.selectedTab == HomeLifecycleTab.EXPIRED) {
                        { index ->
                            coupons.getOrNull(index)
                                ?.takeIf { it.status.equals(Coupon.Status.USED, ignoreCase = true) }
                                ?.let { viewModel.restoreCoupon(it.id) }
                        }
                    } else null,
                    onDelete = { index ->
                        coupons.getOrNull(index)?.let { pendingAction = HomeCouponAction.Delete(it) }
                    }
                )
            }
        }
        }
    }

    pendingAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text(if (action is HomeCouponAction.Delete) "Delete coupon?" else "Mark coupon used?") },
            text = { Text(if (action is HomeCouponAction.Delete) "This removes the coupon permanently." else "The coupon will move to Expired history.") },
            confirmButton = {
                TextButton(onClick = {
                    when (action) {
                        is HomeCouponAction.Delete -> viewModel.deleteCoupon(action.coupon)
                        is HomeCouponAction.MarkUsed -> viewModel.markCouponUsed(action.coupon.id)
                    }
                    pendingAction = null
                }) { Text(if (action is HomeCouponAction.Delete) "Delete" else "Mark used") }
            },
            dismissButton = { TextButton(onClick = { pendingAction = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ProcessingAttentionEmptyState() {
    Box(
        modifier = Modifier.fillMaxWidth().fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        EmptyState(
            title = "No uploads need attention",
            message = "Uploads that need review or retry will appear here.",
            icon = Icons.Outlined.Info,
            modifier = Modifier.fillMaxWidth(0.9f)
        )
    }
}

@Composable
internal fun HomeBannerCard(
    banner: HomeBanner,
    onViewUploads: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BrandSpacing.Medium, vertical = BrandSpacing.Small),
        colors = CardDefaults.cardColors(
            containerColor = if (banner.kind == HomeBannerKind.FATAL_STARTUP) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            }
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(BrandSpacing.Small),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = banner.message,
                modifier = Modifier.weight(1f).padding(BrandSpacing.Small),
                color = if (banner.kind == HomeBannerKind.FATAL_STARTUP) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                style = MaterialTheme.typography.bodyMedium
            )
            if (banner.kind == HomeBannerKind.PROCESSING_ACTION_REQUIRED) {
                TextButton(onClick = onViewUploads) { Text("View uploads") }
            }
            if (banner.dismissible) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss message")
                }
            }
        }
    }
}

private sealed interface HomeCouponAction {
    val coupon: Coupon
    data class MarkUsed(override val coupon: Coupon) : HomeCouponAction
    data class Delete(override val coupon: Coupon) : HomeCouponAction
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeLifecycleTabs(
    selected: HomeLifecycleTab,
    counts: HomeTabCounts,
    onSelected: (HomeLifecycleTab) -> Unit
) {
    PrimaryTabRow(selectedTabIndex = HomeLifecycleTab.entries.indexOf(selected)) {
        HomeLifecycleTab.entries.forEach { tab ->
            val count = when (tab) {
                HomeLifecycleTab.IN_QUEUE -> counts.inQueue
                HomeLifecycleTab.ACTIVE -> counts.active
                HomeLifecycleTab.EXPIRED -> counts.expired
            }
            val label = when (tab) {
                HomeLifecycleTab.IN_QUEUE -> "In queue"
                HomeLifecycleTab.ACTIVE -> "Active"
                HomeLifecycleTab.EXPIRED -> "Expired"
            }
            Tab(
                selected = selected == tab,
                onClick = { onSelected(tab) },
                text = { Text("$label ($count)") }
            )
        }
    }
}

@Composable
private fun LifecycleEmptyState(
    tab: HomeLifecycleTab,
    onAddCoupon: (() -> Unit)? = null
) {
    val (title, message) = when (tab) {
        HomeLifecycleTab.IN_QUEUE -> "Queue is clear" to "Coupon extraction sessions will appear here."
        HomeLifecycleTab.ACTIVE -> "No active coupons" to "Add a coupon to start your vault."
        HomeLifecycleTab.EXPIRED -> "No coupon history" to "Used and expired coupons will appear here."
    }
    Box(
        modifier = Modifier.fillMaxWidth().fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        EmptyState(
            title = title,
            message = message,
            icon = Icons.Outlined.Info,
            modifier = Modifier.fillMaxWidth(0.9f),
            action = onAddCoupon?.let { add ->
                {
                    BrandButton(
                        text = "Add coupon",
                        onClick = add,
                        leadingIcon = Icons.Default.Add,
                        tier = BrandButtonTier.Primary
                    )
                }
            }
        )
    }
}

@Composable
internal fun CandidateSessionCard(
    session: CandidateSessionUiModel,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    onCrop: () -> Unit
) {
    val label = when (session.status) {
        "ACCEPTED", "PROPOSING", "EXTRACTING" -> "Extracting coupon"
        "AWAITING_LAYOUT" -> "Finding coupon region"
        "REVIEW_REQUIRED" -> if (session.readyCandidateCount == 0) {
            "Needs crop selection"
        } else {
            "Needs review"
        }
        else -> "Extraction failed"
    }
    val actions = ProcessingHomePolicy.actions(
        status = session.status,
        readyCandidateCount = session.readyCandidateCount,
        hasSource = !session.sourceUri.isNullOrBlank()
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BrandSpacing.Medium, vertical = BrandSpacing.Small)
    ) {
        Row(
            modifier = Modifier.padding(BrandSpacing.Small),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = session.sourceUri,
                contentDescription = null,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.width(BrandSpacing.Small))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ProcessingHomeAction.REVIEW in actions) {
                        TextButton(onClick = onOpen) { Text("Review") }
                    }
                    if (ProcessingHomeAction.RETRY in actions) {
                        TextButton(onClick = onRetry) { Text("Retry") }
                    }
                    if (ProcessingHomeAction.CROP in actions) {
                        TextButton(onClick = onCrop) { Text("Crop") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchAndFilterBar(
    onFiltersClick: () -> Unit,
    sortOrderLabel: String,
    hasActiveFilters: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BrandSpacing.Medium, vertical = BrandSpacing.Small)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Small)
        ) {
            AssistChip(
                onClick = onFiltersClick,
                label = { Text(if (hasActiveFilters) "Filters active" else "Filters") },
                leadingIcon = { Icon(Icons.Default.FilterList, contentDescription = null) },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = if (hasActiveFilters) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant
                )
            )

            AssistChip(
                onClick = onFiltersClick,
                label = { Text(sortOrderLabel) },
                leadingIcon = { Icon(Icons.Default.Sort, contentDescription = null) }
            )
        }
    }
}

@Composable
private fun ModelDownloadCard(
    status: ModelAvailabilityStatus,
    progress: Int,
    message: String,
    onDownloadClick: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val description = remember(status, message) {
        when (status) {
            ModelAvailabilityStatus.ERROR -> "We couldn't verify the offline model. Try downloading again to use cleaning."
            else -> if (message.isNotBlank()) {
                message
            } else {
                when (status) {
                    ModelAvailabilityStatus.NOT_INSTALLED -> "Set up the private cleaner to improve saved coupon details on this device."
                    ModelAvailabilityStatus.DOWNLOADING -> "Offline cleaning setup is in progress. Keep the app open until it finishes."
                    ModelAvailabilityStatus.INSTALLED -> "Offline cleaning is ready."
                    ModelAvailabilityStatus.ERROR -> ""
                }
            }
        }
    }

    val errorMessage = remember(status, message) {
        if (status == ModelAvailabilityStatus.ERROR && message.isNotBlank()) message else null
    }

    val primaryLabel = when (status) {
        ModelAvailabilityStatus.NOT_INSTALLED -> "Set up cleaner"
        ModelAvailabilityStatus.DOWNLOADING -> "View Progress"
        ModelAvailabilityStatus.ERROR -> "Retry setup"
        ModelAvailabilityStatus.INSTALLED -> "Manage"
    }

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(BrandSpacing.Medium),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Small)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudDownload,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.width(BrandSpacing.Small))
                Column {
                    Text(
                        text = "Set up offline cleaning",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Coupon cleanup happens privately on your phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (status == ModelAvailabilityStatus.DOWNLOADING) {
                val progressFraction = (progress / 100f).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = progressFraction,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "${progress.coerceIn(0, 100)}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            errorMessage?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            BrandButton(
                text = primaryLabel,
                onClick = onDownloadClick,
                leadingIcon = Icons.Default.CloudDownload,
                tier = BrandButtonTier.Primary,
                modifier = Modifier.fillMaxWidth()
            )

            TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text("More options")
            }
        }
    }
}

@Composable
private fun FilterHighlightsBanner(
    filterState: FilterState,
    searchQuery: String,
    onClearStore: (String) -> Unit,
    onClearCategory: (String) -> Unit,
    onClearStatus: () -> Unit,
    onClearValueRange: () -> Unit,
    onClearExpiry: () -> Unit,
    onClearSearch: () -> Unit,
    onClearAll: () -> Unit
) {
    if (!filterState.hasActiveFilters(includeSearchQuery = true, searchQuery = searchQuery)) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BrandSpacing.Medium)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Active filters",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton(onClick = onClearAll) {
                Text("Clear all")
            }
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Small))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (searchQuery.isNotBlank()) {
                FilterChip(label = "Search: $searchQuery", onClear = onClearSearch)
            }

            filterState.selectedStores.forEach { store ->
                FilterChip(label = store, onClear = { onClearStore(store) })
            }

            filterState.selectedCategories.forEach { category ->
                FilterChip(label = category, onClear = { onClearCategory(category) })
            }

            if (filterState.status != CouponStatusFilter.ALL) {
                FilterChip(label = "Status: ${filterState.status.displayName}", onClear = onClearStatus)
            }

            if (filterState.minValue != null || filterState.maxValue != null) {
                val label = "Value: ${filterState.minValue?.toString() ?: "0"} – ${filterState.maxValue?.toString() ?: "∞"}"
                FilterChip(label = label, onClear = onClearValueRange)
            }

            if (filterState.expiryRange != ExpiryRange.ALL) {
                FilterChip(label = "Expiry: ${filterState.expiryRange.displayName}", onClear = onClearExpiry)
            }
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Small))
    }
}

@Composable
private fun FilterChip(
    label: String,
    onClear: () -> Unit
) {
    AssistChip(
        onClick = {},
        label = { Text(label) },
        trailingIcon = {
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Close, contentDescription = "Remove filter")
            }
        },
        colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    )
}

@Composable
private fun AppliedFiltersBar(
    filterState: FilterState,
    searchQuery: String,
    onClearStore: (String) -> Unit,
    onClearCategory: (String) -> Unit,
    onClearStatus: () -> Unit,
    onClearValueRange: () -> Unit,
    onClearExpiry: () -> Unit,
    onClearSearch: () -> Unit,
    onClearAll: () -> Unit
) {
    if (!filterState.hasActiveFilters(includeSearchQuery = true, searchQuery = searchQuery)) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = BrandSpacing.Medium)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Active filters",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton(onClick = onClearAll) {
                Text("Clear all")
            }
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Small))

        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (searchQuery.isNotBlank()) {
                AssistChip(
                    onClick = {},
                    label = { Text("Search: $searchQuery") },
                    leadingIcon = {
                        IconButton(onClick = onClearSearch) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                )
            }

            filterState.selectedStores.forEach { store ->
                AssistChip(
                    onClick = {},
                    label = { Text(store) },
                    leadingIcon = {
                        IconButton(onClick = { onClearStore(store) }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove store filter")
                        }
                    }
                )
            }

            filterState.selectedCategories.forEach { category ->
                AssistChip(
                    onClick = {},
                    label = { Text(category) },
                    leadingIcon = {
                        IconButton(onClick = { onClearCategory(category) }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove category filter")
                        }
                    }
                )
            }

            if (filterState.status != CouponStatusFilter.ALL) {
                AssistChip(
                    onClick = {},
                    label = { Text("Status: ${filterState.status.displayName}") },
                    leadingIcon = {
                        IconButton(onClick = onClearStatus) {
                            Icon(Icons.Default.Close, contentDescription = "Remove status filter")
                        }
                    }
                )
            }

            if (filterState.minValue != null || filterState.maxValue != null) {
                val text = buildString {
                    append("Value: ")
                    append(filterState.minValue?.toString() ?: "0")
                    append(" – ")
                    append(filterState.maxValue?.toString() ?: "∞")
                }
                AssistChip(
                    onClick = {},
                    label = { Text(text) },
                    leadingIcon = {
                        IconButton(onClick = onClearValueRange) {
                            Icon(Icons.Default.Close, contentDescription = "Remove value filter")
                        }
                    }
                )
            }

            if (filterState.expiryRange != ExpiryRange.ALL) {
                AssistChip(
                    onClick = {},
                    label = { Text("Expiry: ${filterState.expiryRange.displayName}") },
                    leadingIcon = {
                        IconButton(onClick = onClearExpiry) {
                            Icon(Icons.Default.Close, contentDescription = "Remove expiry filter")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun FilteredEmptyState(
    onClearFilters: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = BrandSpacing.Medium),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Medium)
        ) {
            Icon(
                imageVector = Icons.Default.FilterList,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "No coupons match",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = "No coupons match the current search or filters. Try adjusting them or clear everything to view all coupons.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(onClick = onClearFilters) {
                Text("Clear filters")
            }
        }
    }
}
