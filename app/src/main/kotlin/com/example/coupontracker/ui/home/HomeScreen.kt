package com.example.coupontracker.ui.home

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.BrandButtonTier
import com.example.coupontracker.ui.components.BrandIconButton
import com.example.coupontracker.ui.components.EmptyState
import com.example.coupontracker.ui.components.FilterSortBottomSheet
import com.example.coupontracker.ui.components.MarkCouponUsedSheet
import com.example.coupontracker.ui.components.SectionHeader
import com.example.coupontracker.ui.components.SimplifiedCaptureBottomSheet
import com.example.coupontracker.ui.components.WalletStack
import com.example.coupontracker.ui.model.CouponStatusFilter
import com.example.coupontracker.ui.model.ExpiryRange
import com.example.coupontracker.ui.model.FilterState
import com.example.coupontracker.ui.model.hasActiveFilters
import com.example.coupontracker.ui.model.toCouponCardModel
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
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

    val filters by viewModel.filters.collectAsState()
    val selectedTab = homeUiState.selectedTab
    var searchOrigin by rememberSaveable { mutableStateOf<HomeLifecycleTab?>(null) }
    var searchFromAttention by rememberSaveable { mutableStateOf(false) }
    val searching = searchOrigin != null
    val searchScope = when (searchOrigin) {
        HomeLifecycleTab.IN_QUEUE -> HomeLifecycleTab.ACTIVE
        else -> searchOrigin ?: selectedTab
    }
    val searchQuery = filters.searchQuery
    val focusManager = LocalFocusManager.current
    val searchFocusRequester = remember { FocusRequester() }
    var requestSearchFocus by remember { mutableStateOf(false) }

    var showCaptureBottomSheet by remember { mutableStateOf(false) }
    var showFilterSortBottomSheet by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<HomeCouponAction?>(null) }

    fun openSearch() {
        val current = viewModel.uiState.value
        val origin = current.selectedTab
        searchOrigin = origin
        searchFromAttention = origin == HomeLifecycleTab.IN_QUEUE &&
            current.processingListMode == HomeProcessingListMode.ACTION_REQUIRED
        if (origin == HomeLifecycleTab.IN_QUEUE) viewModel.selectTab(HomeLifecycleTab.ACTIVE)
        requestSearchFocus = true
    }

    fun closeSearch() {
        val origin = searchOrigin ?: return
        focusManager.clearFocus()
        viewModel.updateSearchQuery("")
        if (searchFromAttention) viewModel.viewUploadsNeedingAttention() else viewModel.selectTab(origin)
        searchOrigin = null
        searchFromAttention = false
        requestSearchFocus = false
    }

    fun openFilters() {
        focusManager.clearFocus()
        showFilterSortBottomSheet = true
    }

    BackHandler(enabled = searching && !showFilterSortBottomSheet, onBack = ::closeSearch)

    LaunchedEffect(key1 = true) {
        val isFirstLaunchPref = sharedPreferences.getBoolean("is_first_launch", true)
        if (isFirstLaunchPref) {
            // Mark first launch as completed
            sharedPreferences.edit().putBoolean("is_first_launch", false).apply()
        }
    }

    Scaffold(
        topBar = {
            if (searching) {
                TopAppBar(
                    title = {
                        Text(
                            stringResource(R.string.ticket_wallet_search_title),
                            style = BrandTypography.HeadlineSmall.copy(fontWeight = FontWeight.Bold),
                        )
                    },
                    navigationIcon = {
                        BrandIconButton(
                            painterResource(R.drawable.ticket_wallet_back),
                            stringResource(R.string.content_back),
                            onClick = ::closeSearch,
                            modifier = Modifier.padding(start = BrandSpacing.Small),
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            } else {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Small),
                        ) {
                            Image(painterResource(R.drawable.ic_launcher), null, Modifier.size(34.dp).clip(CircleShape))
                            Text(stringResource(R.string.ticket_wallet_vault), style = BrandTypography.HeadlineSmall.copy(fontWeight = FontWeight.Bold))
                        }
                    },
                    actions = {
                        BrandIconButton(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.settings),
                            onClick = { navController.navigate(Screen.Settings.route) },
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
        },
        bottomBar = {
            if (!searching && selectedTab != HomeLifecycleTab.EXPIRED) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    BrandButton(
                        text = stringResource(R.string.ticket_wallet_add_coupon),
                        onClick = { showCaptureBottomSheet = true },
                        leadingPainter = painterResource(R.drawable.ticket_wallet_vault_plus),
                        modifier = Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .heightIn(min = 52.dp),
                    )
                }
            }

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
                    allowedStatusFilters = if (searchScope == HomeLifecycleTab.ACTIVE) {
                        listOf(CouponStatusFilter.ALL, CouponStatusFilter.EXPIRING_SOON)
                    } else {
                        listOf(CouponStatusFilter.ALL)
                    },
                    allowFutureExpiryFilters = searchScope == HomeLifecycleTab.ACTIVE,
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
        val showActive = !searching && selectedTab == HomeLifecycleTab.ACTIVE
        val statusCards: @Composable () -> Unit = {
            homeUiState.banner?.let { banner ->
                HomeBannerCard(
                    banner = banner,
                    onViewUploads = viewModel::viewUploadsNeedingAttention,
                    onDismiss = viewModel::dismissHomeBanner,
                )
            }
            val hidden = homeUiState.hiddenUnsafeCouponCount
            if (hidden > 0) {
                Text(
                    text = "$hidden unsafe extraction result${if (hidden == 1) " is" else "s are"} hidden from your coupons.",
                    modifier = Modifier.padding(horizontal = BrandSpacing.Medium, vertical = BrandSpacing.Small),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val modelCard: (@Composable () -> Unit)? = if (showModelCard) {
            {
                ModelDownloadCard(
                    status = homeUiState.modelStatus,
                    progress = homeUiState.modelProgress,
                    message = homeUiState.modelMessage,
                    onDownloadClick = { navController.navigate(Screen.OfflineReaderSettings.route) },
                    onOpenSettings = { navController.navigate(Screen.OfflineReaderSettings.route) },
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
        } else null
        val secondaryNotices: @Composable () -> Unit = {
            statusCards()
            modelCard?.invoke()
        }
        if (showActive) {
            statusCards()
            if (coupons.isEmpty()) modelCard?.invoke()
        }

        val hasActiveFilters = filters.filterState.hasActiveFilters()
        if (searching) {
            VaultSearchField(
                query = searchQuery,
                onQueryChange = viewModel::updateSearchQuery,
                modifier = Modifier.focusRequester(searchFocusRequester).onGloballyPositioned {
                    if (requestSearchFocus) {
                        requestSearchFocus = false
                        searchFocusRequester.requestFocus()
                    }
                },
            )
            Spacer(Modifier.height(BrandSpacing.ExtraSmall))
            VaultSearchResultsHeading(coupons.size, hasActiveFilters, onFiltersClick = ::openFilters)
        } else {
            VaultSearchEntry(
                onSearchClick = ::openSearch,
                onFiltersClick = if (selectedTab == HomeLifecycleTab.IN_QUEUE) null else ::openFilters,
                hasActiveFilters = hasActiveFilters,
            )
            Spacer(Modifier.height(BrandSpacing.ExtraSmall))
            HomeLifecycleTabs(
                selected = selectedTab,
                counts = homeUiState.tabCounts,
                onSelected = viewModel::selectTab,
            )
        }

        Spacer(Modifier.height(BrandSpacing.Small))

        if (!searching && selectedTab == HomeLifecycleTab.IN_QUEUE) {
            val needsAttention = homeUiState.processingListMode == HomeProcessingListMode.ACTION_REQUIRED
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(
                    horizontal = BrandSpacing.CardPadding,
                    vertical = BrandSpacing.ExtraSmall,
                ),
                verticalArrangement = Arrangement.spacedBy(BrandSpacing.Small),
            ) {
                item(key = "queue-heading") {
                    if (needsAttention) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Needs attention (${homeUiState.actionRequiredCount})",
                                modifier = Modifier.weight(1f).semantics { heading() },
                                style = BrandTypography.TitleLarge,
                            )
                            TextButton(onClick = viewModel::viewLiveQueue) { Text("View queue") }
                        }
                    } else {
                        VaultStateHeading(
                            pluralStringResource(
                                R.plurals.ticket_wallet_queue_heading,
                                homeUiState.tabCounts.inQueue,
                                homeUiState.tabCounts.inQueue,
                            ),
                            stringResource(R.string.ticket_wallet_queue_intro),
                        )
                    }
                }
                if (homeUiState.candidateSessions.isEmpty()) {
                    item(key = "queue-empty") {
                        if (needsAttention) ProcessingAttentionEmptyState()
                        else LifecycleEmptyState(HomeLifecycleTab.IN_QUEUE)
                    }
                }
                items(homeUiState.candidateSessions, key = { it.sessionId }) { session ->
                    CandidateSessionCard(
                        session = session,
                        onOpen = { navController.navigate(Screen.CandidateSession.createRoute(session.sessionId)) },
                        onRetry = { viewModel.retryCandidateSession(session.sessionId, session.layoutRevision) },
                        onCrop = {
                            navController.navigate(Screen.UserCrop.createRoute(session.sessionId, session.layoutRevision))
                        },
                    )
                }
                item(key = "queue-notices") { secondaryNotices() }
            }
        } else {
            if (!searching && selectedTab == HomeLifecycleTab.EXPIRED) {
                VaultStateHeading(
                    stringResource(R.string.ticket_wallet_history_heading),
                    stringResource(R.string.ticket_wallet_history_intro),
                    Modifier.padding(horizontal = BrandSpacing.CardPadding, vertical = BrandSpacing.ExtraSmall),
                )
            }
            val filterHighlights: @Composable () -> Unit = {
                FilterHighlightsBanner(
                    filterState = filters.filterState,
                    searchQuery = if (searching) "" else searchQuery,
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
                    onClearSearch = { viewModel.updateSearchQuery("") },
                    onClearAll = viewModel::resetFilters,
                )
            }
            if (showActive) filterHighlights()

            if (coupons.isEmpty()) {
                val emptyContent: @Composable () -> Unit = {
                    if (searching || filters.filterState.hasActiveFilters(includeSearchQuery = true, searchQuery = searchQuery)) {
                        FilteredEmptyState(onClearFilters = viewModel::resetFilters)
                    } else {
                        LifecycleEmptyState(selectedTab)
                    }
                }
                if (showActive) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        emptyContent()
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        if (hasActiveFilters) item(key = "saved-filters") { filterHighlights() }
                        item(key = "saved-empty") { emptyContent() }
                        item(key = "saved-notices") { secondaryNotices() }
                    }
                }
            } else {
                val readyCoupons = homeUiState.candidateSessions
                    .filter { it.status == "REVIEW_REQUIRED" }
                    .sumOf { it.readyCandidateCount }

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
                        .padding(horizontal = 20.dp),
                    activeIndex = if (showActive) 0 else -1,
                    ticketWallet = true,
                    compactVaultRows = !showActive,
                    couponKey = { coupons[it].id },
                    beforeCoupons = if (!showActive && hasActiveFilters) filterHighlights else null,
                    afterFeatured = {
                        if (readyCoupons > 0) {
                            VaultReviewCallout(readyCoupons) { viewModel.selectTab(HomeLifecycleTab.IN_QUEUE) }
                        }
                        if (coupons.size > 1) {
                            VaultCouponHeading(
                                stringResource(R.string.ticket_wallet_more_coupons), filters.sortOrder.displayName,
                                onSort = ::openFilters,
                            )
                        }
                    },
                    afterCoupons = if (showActive) modelCard else secondaryNotices,
                    onCouponTap = { index ->
                        coupons.getOrNull(index)?.let { coupon ->
                            if (searching) focusManager.clearFocus()
                            navController.navigate(Screen.CouponDetail.createRoute(coupon.id))
                        }
                    },
                    onMarkUsed = if (searchScope == HomeLifecycleTab.ACTIVE) {
                        { index -> coupons.getOrNull(index)?.let { pendingAction = HomeCouponAction.MarkUsed(it) } }
                    } else null,
                    onRestore = if (searchScope == HomeLifecycleTab.EXPIRED) {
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

    when (val action = pendingAction) {
        is HomeCouponAction.MarkUsed -> MarkCouponUsedSheet(
            coupon = action.coupon,
            onDismiss = { pendingAction = null },
            onConfirm = {
                if (pendingAction == action) {
                    pendingAction = null
                    viewModel.markCouponUsed(action.coupon.id)
                }
            },
        )
        is HomeCouponAction.Delete -> AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text("Delete coupon?") },
            text = { Text("This removes the coupon permanently.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCoupon(action.coupon)
                    pendingAction = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingAction = null }) { Text("Cancel") } }
        )
        null -> Unit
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

@Composable
private fun HomeLifecycleTabs(
    selected: HomeLifecycleTab,
    counts: HomeTabCounts,
    onSelected: (HomeLifecycleTab) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tabs = listOf(
        HomeLifecycleTab.ACTIVE to stringResource(R.string.ticket_wallet_active_count, counts.active),
        HomeLifecycleTab.IN_QUEUE to stringResource(R.string.ticket_wallet_queue_count, counts.inQueue),
        HomeLifecycleTab.EXPIRED to stringResource(R.string.ticket_wallet_history_count, counts.expired),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tabs.forEach { (tab, label) ->
            val isSelected = selected == tab
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelected(tab) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (isSelected) colors.onPrimary else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .background(if (isSelected) colors.primary else colors.surface, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun LifecycleEmptyState(tab: HomeLifecycleTab) {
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
        )
    }
}

@Composable
private fun VaultStateHeading(title: String, description: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BrandSpacing.Tiny)) {
        Text(title, style = BrandTypography.TitleLarge, modifier = Modifier.semantics { heading() })
        Text(description, style = BrandTypography.BodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun CandidateSessionCard(
    session: CandidateSessionUiModel,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    onCrop: () -> Unit,
) {
    val (title, hint) = when (session.status) {
        "ACCEPTED", "PROPOSING", "EXTRACTING" ->
            R.string.ticket_wallet_queue_extracting to R.string.ticket_wallet_queue_live_hint
        "AWAITING_LAYOUT" ->
            R.string.ticket_wallet_queue_finding to R.string.ticket_wallet_queue_live_hint
        "REVIEW_REQUIRED" -> R.string.ticket_wallet_queue_review to if (session.readyCandidateCount == 0) {
            R.string.ticket_wallet_queue_recovery_hint
        } else {
            R.string.ticket_wallet_queue_review_hint
        }
        else -> R.string.ticket_wallet_queue_failed to R.string.ticket_wallet_queue_recovery_hint
    }
    val colors = MaterialTheme.colorScheme
    val actions = ProcessingHomePolicy.actions(
        status = session.status,
        readyCandidateCount = session.readyCandidateCount,
        hasSource = !session.sourceUri.isNullOrBlank(),
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = BrandShapes.InputShape,
        color = colors.surface,
        border = BorderStroke(BrandSpacing.Hairline, colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(BrandSpacing.Small),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Tiny),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(32.dp).background(colors.secondaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ticket_wallet_vault_clock),
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                        tint = colors.onSecondaryContainer,
                    )
                }
                Text(stringResource(title), Modifier.weight(1f), style = BrandTypography.TitleSmall)
                session.sourceUri?.takeIf(String::isNotBlank)?.let { source ->
                    AsyncImage(
                        model = source,
                        contentDescription = null,
                        modifier = Modifier.size(34.dp).clip(BrandShapes.Small),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
            Text(stringResource(hint), style = BrandTypography.BodySmall, color = colors.onSurfaceVariant)
            if (actions.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Tiny)) {
                    if (ProcessingHomeAction.REVIEW in actions) {
                        TextButton(onClick = onOpen) { Text(stringResource(R.string.ticket_wallet_queue_review_action)) }
                    }
                    if (ProcessingHomeAction.RETRY in actions) {
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.ticket_wallet_queue_retry)) }
                    }
                    if (ProcessingHomeAction.CROP in actions) {
                        TextButton(onClick = onCrop) { Text(stringResource(R.string.ticket_wallet_queue_crop)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultSearchEntry(
    onSearchClick: () -> Unit,
    onFiltersClick: (() -> Unit)?,
    hasActiveFilters: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = BrandSpacing.CardPadding),
        shape = BrandShapes.InputShape,
        color = colors.surface,
        border = BorderStroke(BrandSpacing.Hairline, colors.outlineVariant),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onSearchClick)
                    .padding(horizontal = BrandSpacing.Small),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ticket_wallet_vault_search),
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = colors.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.ticket_wallet_search),
                    style = BrandTypography.BodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            if (onFiltersClick != null) {
                IconButton(onClick = onFiltersClick) {
                    Icon(
                        painterResource(R.drawable.ticket_wallet_vault_filter),
                        stringResource(R.string.ticket_wallet_filters),
                        Modifier.size(18.dp),
                        tint = if (hasActiveFilters) colors.primary else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth().padding(horizontal = BrandSpacing.CardPadding),
        singleLine = true,
        shape = BrandShapes.InputShape,
        placeholder = { Text(stringResource(R.string.ticket_wallet_search), style = BrandTypography.BodyMedium) },
        leadingIcon = { Icon(painterResource(R.drawable.ticket_wallet_vault_search), null, Modifier.size(17.dp)) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        painterResource(R.drawable.ticket_wallet_vault_search_clear),
                        stringResource(R.string.ticket_wallet_clear_search),
                        Modifier.size(17.dp),
                    )
                }
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surface,
            unfocusedContainerColor = colors.surface,
            unfocusedBorderColor = colors.outlineVariant,
        ),
    )
}

@Composable
private fun VaultSearchResultsHeading(count: Int, hasActiveFilters: Boolean, onFiltersClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val filterColor = if (hasActiveFilters) colors.primary else colors.onSurfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = BrandSpacing.CardPadding),
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.ExtraSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            pluralStringResource(R.plurals.ticket_wallet_search_results, count, count),
            style = BrandTypography.TitleSmall,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        TextButton(onClick = onFiltersClick) {
            Icon(
                painterResource(R.drawable.ticket_wallet_vault_search_filter),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = filterColor,
            )
            Spacer(Modifier.width(BrandSpacing.ExtraSmall))
            Text(stringResource(R.string.ticket_wallet_filters), color = filterColor)
        }
    }
}

@Composable
private fun VaultCouponHeading(title: String, sortLabel: String, onSort: () -> Unit) {
    SectionHeader(
        title = title,
        modifier = Modifier.padding(top = BrandSpacing.Small),
        action = {
            TextButton(onClick = onSort) {
                Text(sortLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun VaultReviewCallout(count: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(top = BrandSpacing.Medium),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(painterResource(R.drawable.ticket_wallet_vault_clock), null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
            Text(
                text = pluralStringResource(R.plurals.ticket_wallet_needs_review, count, count),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            Icon(painterResource(R.drawable.ticket_wallet_vault_right), null, Modifier.size(17.dp))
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
