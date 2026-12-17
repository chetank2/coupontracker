package com.example.coupontracker.ui.home

import com.example.coupontracker.ui.theme.BrandLayout
import com.example.coupontracker.ui.theme.brandFocus
import com.example.coupontracker.ui.theme.BrandType
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.example.coupontracker.ui.components.brandGutter
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.domain.usecase.RemainingArea
import com.example.coupontracker.ui.components.CouponCropSelection
import com.example.coupontracker.ui.components.FittedCouponSourceImage
import com.example.coupontracker.ui.components.*
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.BrandIconButton
import com.example.coupontracker.ui.components.EmptyState
import com.example.coupontracker.ui.components.FilterSortBottomSheet
import com.example.coupontracker.ui.components.MarkCouponUsedSheet
import com.example.coupontracker.ui.components.SectionHeader
import com.example.coupontracker.ui.components.SimplifiedCaptureBottomSheet
import com.example.coupontracker.ui.components.CouponCardState
import com.example.coupontracker.ui.components.VaultTicket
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
    val context = LocalContext.current
    val sharedPreferences = remember {
        context.getSharedPreferences("coupon_tracker_prefs", Context.MODE_PRIVATE)
    }

    val fileChoice = remember { FileChoice() }
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        fileChoice.receive(uri) {
            // Navigate to CouponForm with the selected image
            navController.navigate(
                Screen.CouponForm.createRoute(
                    imageUri = it.toString(),
                    isBatchMode = false
                )
            )
        }
    }

    val removal by viewModel.uploadRemoval.collectAsState()
    UploadRemovalDialog(removal, viewModel::dismissRemoval, viewModel::confirmRemoval)
    val filters by viewModel.filters.collectAsState()
    val selectedTab = homeUiState.selectedTab
    val searchQuery = filters.searchQuery
    val focusManager = LocalFocusManager.current
    var showCaptureBottomSheet by remember { mutableStateOf(false) }
    var showFilterSortBottomSheet by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<HomeCouponAction?>(null) }
    val search = rememberVaultSearch(selectedTab, showFilterSortBottomSheet, viewModel::selectTab, viewModel::updateSearchQuery)
    val searching = search.active
    val searchScope = search.scope
    val hasActiveFilters = filters.filterState.hasActiveFilters()

    fun openFilters() {
        focusManager.clearFocus()
        showFilterSortBottomSheet = true
    }

    LaunchedEffect(key1 = true) {
        val isFirstLaunchPref = sharedPreferences.getBoolean("is_first_launch", true)
        if (isFirstLaunchPref) {
            // Mark first launch as completed
            sharedPreferences.edit().putBoolean("is_first_launch", false).apply()
        }
    }

    Scaffold(
        topBar = {
            VaultHeader(selectedTab, search, hasActiveFilters, ::openFilters) {
                navController.navigate(Screen.Settings.route)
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
                            .padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.Inline)
                            .heightIn(min = BrandDimensions.PrimaryAction),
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
                        fileChoice.open { imagePickerLauncher.launch("image/*") }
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
                        viewModel.updateFilters(CouponFilters(searchQuery = searchQuery))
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
        FileFeedback(fileChoice)
        if (homeUiState.loading || homeUiState.readFailed) {
            ReadingScreen("your Vault", homeUiState.readFailed, viewModel::retryCollection)
        } else {
            val showActive = !searching && selectedTab == HomeLifecycleTab.ACTIVE
            val statusCards: @Composable () -> Unit = {
                homeUiState.banner?.let { banner ->
                    HomeBannerCard(
                        banner = banner,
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
            if (showActive) {
                statusCards()
            }

            if (searching) {
                VaultSearchControls(search, searchQuery, viewModel::updateSearchQuery, coupons.size, hasActiveFilters, ::openFilters)
            } else {
                HomeLifecycleTabs(
                    selected = selectedTab,
                    counts = homeUiState.tabCounts,
                    onSelected = viewModel::selectTab,
                )
            }

            Spacer(Modifier.height(BrandSpacing.Sibling))

            if (!searching && selectedTab == HomeLifecycleTab.IN_QUEUE) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(
                        start = BrandSpacing.ContentEdge, end = BrandSpacing.ContentEdge,
                        bottom = BrandSpacing.Sibling,
                    ),
                    verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
                ) {
                    item(key = "queue-heading") {
                        QueueHeading(homeUiState.tabCounts.inQueue)
                    }
                    if (homeUiState.candidateSessions.isEmpty()) {
                        item(key = "queue-empty") {
                            LifecycleEmptyState(HomeLifecycleTab.IN_QUEUE)
                        }
                    }
                    items(homeUiState.candidateSessions, key = { it.sessionId }) { session ->
                        val review = if (session.status in ProcessingHomePolicy.actionRequiredStatuses) {
                            val state by remember(session.sessionId, session.layoutRevision, session.updatedAt) {
                                viewModel.queueReview(session.sessionId, session.layoutRevision)
                            }.collectAsState(initial = null)
                            state
                        } else QueueReview()
                        CandidateSessionCard(
                            session = session.copy(readyCandidateCount = review?.editable ?: 0),
                            loading = review == null,
                            area = review?.area,
                            onSkip = viewModel::skipArea,
                            pending = removal != null,
                            onRemove = if (review?.removable == true) ({ viewModel.requestRemoval(session) }) else null,
                            onOpen = { navController.navigate(Screen.CandidateSession.createRoute(session.sessionId)) },
                            onRetry = { viewModel.retryCandidateSession(session.sessionId, session.layoutRevision) },
                        )
                    }
                    item(key = "queue-notices") { statusCards() }
                }
            } else {
                if (!searching && selectedTab == HomeLifecycleTab.EXPIRED) {
                    VaultStateHeading(
                        stringResource(R.string.ticket_wallet_history_heading),
                        stringResource(R.string.ticket_wallet_history_intro),
                        Modifier.padding(
                            start = BrandSpacing.ContentEdge, end = BrandSpacing.ContentEdge,
                            bottom = BrandSpacing.Sibling,
                        ),
                    )
                }
                val filterHighlights: @Composable () -> Unit = {
                    FilterHighlightsBanner(
                        modifier = if (!showActive && coupons.isNotEmpty()) Modifier else
                            Modifier.brandGutter().padding(bottom = BrandSpacing.Sibling),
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
                        onClearAll = { viewModel.setFilterState(FilterState()) },
                    )
                }
                if (showActive) filterHighlights()

                if (coupons.isEmpty()) {
                    val emptyContent: @Composable () -> Unit = {
                        VaultEmptyState(
                            scope = searchScope,
                            available = if (searchScope == HomeLifecycleTab.EXPIRED) homeUiState.tabCounts.expired else homeUiState.tabCounts.active,
                            query = searchQuery,
                            filtered = hasActiveFilters,
                            searching = searching,
                            clearQuery = { viewModel.updateSearchQuery("") },
                            clearFilters = { viewModel.setFilterState(FilterState()) },
                            closeSearch = search.close,
                        )
                    }
                    if (showActive) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            emptyContent()
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                            if (hasActiveFilters) item(key = "saved-filters") { filterHighlights() }
                            item(key = "saved-empty") { emptyContent() }
                            item(key = "saved-notices") { statusCards() }
                        }
                    }
                } else {
                    val now = java.util.Date()
                    WalletStack(
                        coupons = coupons.map { coupon ->
                            val eligibility = HomeCouponLifecyclePolicy.actionEligibility(
                                coupon,
                                now.time
                            )
                            coupon.toCouponCardModel(
                                now = now,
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
                            .brandGutter(),
                        ticketWallet = true,
                        couponKey = { coupons[it].id },
                        beforeCoupons = when {
                            showActive && coupons.size > 1 -> ({
                                VaultCouponHeading(
                                    stringResource(R.string.ticket_wallet_saved_coupons), filters.sortOrder.displayName,
                                    onSort = ::openFilters,
                                )
                            })
                            !showActive && hasActiveFilters -> filterHighlights
                            else -> null
                        },
                        afterCoupons = if (showActive) null else statusCards,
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
    }

    val currentAction = pendingAction?.takeIf { action -> coupons.any { it.id == action.coupon.id } }
    LaunchedEffect(currentAction) { if (currentAction == null) pendingAction = null }
    when (val action = currentAction) {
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
                BrandAction(tier = BrandButtonTier.Tertiary, onClick = {
                    viewModel.deleteCoupon(action.coupon)
                    pendingAction = null
                }) { Text("Delete") }
            },
            dismissButton = { BrandAction(tier = BrandButtonTier.Tertiary, onClick = { pendingAction = null }) { Text("Cancel") } }
        )
        null -> Unit
    }
}

@Composable
internal fun QueueHeading(count: Int) {
    VaultStateHeading(
        pluralStringResource(R.plurals.ticket_wallet_queue_heading, count, count),
        stringResource(R.string.ticket_wallet_queue_intro),
    )
}

@Composable
internal fun HomeBannerCard(
    banner: HomeBanner,
    onDismiss: () -> Unit
) {
    BrandCard(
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
            if (banner.dismissible) {
                BrandIconAction(onClick = onDismiss) {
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
internal fun HomeLifecycleTabs(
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
            .brandGutter()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
    ) {
        tabs.forEach { (tab, label) ->
            val isSelected = selected == tab
            val source = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = BrandDimensions.TouchTarget)
                    .selectable(
                        selected = isSelected, interactionSource = source, indication = null,
                        role = Role.Tab, onClick = { onSelected(tab) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.heightIn(min = BrandDimensions.FilterHeight)
                        .brandFocus(BrandShapes.PillShape, source, stateInk = if (isSelected) colors.onPrimary else colors.onSurface)
                        .background(if (isSelected) colors.primary else colors.surface, BrandShapes.PillShape)
                        .padding(horizontal = BrandSpacing.Sibling, vertical = BrandSpacing.Inline),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) colors.onPrimary else colors.onSurfaceVariant,
                        style = BrandType.Label,
                    )
                }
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
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        EmptyState(
            title = title,
            message = message,
            icon = Icons.Outlined.Info,
            modifier = Modifier.fillMaxWidth(BrandLayout.EmptyWidth),
        )
    }
}

@Composable
private fun VaultStateHeading(title: String, description: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BrandSpacing.Related)) {
        Text(title, style = BrandTypography.TitleLarge, modifier = Modifier.semantics { heading() })
        Text(description, style = BrandTypography.BodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RemainingAreaDialog(area: RemainingArea, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val selection = with(area.bounds) {
        CouponCropSelection.validated(area.source.width, area.source.height, left, top, right, bottom)
    } ?: return
    var ready by remember(area) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.queue_check_area)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)) {
                Text(stringResource(R.string.queue_area_explanation))
                FittedCouponSourceImage(
                    area.source.normalizedUri, stringResource(R.string.queue_area_title), selection,
                    modifier = Modifier.fillMaxWidth().height(BrandDimensions.ExpandedPreview),
                    onHighlightReady = { ready = it }
                )
            }
        },
        confirmButton = {
            BrandAction(tier = BrandButtonTier.Tertiary, enabled = ready, onClick = onConfirm) { Text(stringResource(R.string.queue_skip_area)) }
        },
        dismissButton = {
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun UploadRemovalDialog(
    state: UploadRemoval?,
    onDismiss: () -> Unit,
    onConfirm: (UploadRemoval) -> Unit,
) {
    val message = when (state) {
        null, UploadRemoval.Pending -> return
        is UploadRemoval.Confirm -> R.string.queue_remove_body
        is UploadRemoval.Cleanup -> R.string.queue_remove_partial
        UploadRemoval.Changed -> R.string.queue_remove_changed
        UploadRemoval.Unavailable -> R.string.queue_remove_unavailable
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = if (state is UploadRemoval.Confirm) ({ Text(stringResource(R.string.queue_remove_title)) }) else null,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling)) {
                Text(stringResource(message))
                if (state is UploadRemoval.Confirm && state.preview.sameSourceRetained) {
                    Text(stringResource(R.string.queue_remove_retained))
                }
            }
        },
        confirmButton = {
            when (state) {
                is UploadRemoval.Confirm -> BrandAction(tier = BrandButtonTier.Tertiary, onClick = { onConfirm(state) }) {
                    Text(stringResource(R.string.queue_remove), color = MaterialTheme.colorScheme.error)
                }
                is UploadRemoval.Cleanup -> BrandAction(tier = BrandButtonTier.Tertiary, onClick = { onConfirm(state) }) {
                    Text(stringResource(R.string.queue_cleanup_retry))
                }
                else -> BrandAction(tier = BrandButtonTier.Tertiary, onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
            }
        },
        dismissButton = {
            if (state is UploadRemoval.Confirm || state is UploadRemoval.Cleanup) {
                BrandAction(tier = BrandButtonTier.Tertiary, onClick = onDismiss) {
                    Text(stringResource(if (state is UploadRemoval.Confirm) R.string.cancel else R.string.common_close))
                }
            }
        },
    )
}

@Composable
internal fun CandidateSessionCard(
    session: CandidateSessionUiModel,
    loading: Boolean = false,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    area: RemainingArea? = null,
    onSkip: ((RemainingArea) -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    pending: Boolean = false,
) {
    val available = area?.takeIf {
        !loading && onSkip != null && it.sessionId == session.sessionId && it.revision == session.layoutRevision &&
            it.source.normalizedUri == session.sourceUri
    }
    val actions = ProcessingHomePolicy.actions(
        session.status, session.readyCandidateCount, available != null, removable = !loading && onRemove != null,
    )
    var checking by remember(available) { mutableStateOf(false) }
    if (checking && available != null && ProcessingHomeAction.CHECK_AREA in actions) {
        RemainingAreaDialog(available, onDismiss = { checking = false }) {
            checking = false
            onSkip?.invoke(available)
        }
    }
    val (title, hint) = if (loading) {
        R.string.ticket_wallet_form_loading_coupon to null
    } else if (ProcessingHomeAction.CHECK_AREA in actions) {
        R.string.queue_area_title to R.string.queue_area_hint
    } else when (session.status) {
        "ACCEPTED", "PROPOSING", "EXTRACTING" ->
            R.string.ticket_wallet_queue_extracting to R.string.ticket_wallet_queue_live_hint
        "AWAITING_LAYOUT" ->
            R.string.ticket_wallet_queue_finding to R.string.ticket_wallet_queue_live_hint
        "REVIEW_REQUIRED" -> if (session.readyCandidateCount == 0) {
            R.string.ticket_wallet_queue_no_draft to R.string.ticket_wallet_queue_recovery_hint
        } else {
            R.string.ticket_wallet_queue_review to R.string.ticket_wallet_queue_review_hint
        }
        else -> R.string.ticket_wallet_queue_failed to R.string.ticket_wallet_queue_recovery_hint
    }
    if (session.status in ProcessingHomePolicy.liveStatuses) {
        Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)) {
            VaultTicket(state = CouponCardState.Loading, animateLoading = true)
            Text(
                stringResource(title), style = BrandTypography.TitleSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    if (!loading && ProcessingHomeAction.RETRY in actions) {
        VaultTicket(
            state = CouponCardState.Default,
            body = {
                Row(
                    Modifier.fillMaxWidth().padding(BrandSpacing.SurfaceInset),
                    horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(BrandSpacing.Related)) {
                        Text(stringResource(title), style = BrandTypography.TitleMedium, color = colors.onSurface)
                        hint?.let {
                            Text(stringResource(it), style = BrandTypography.BodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    session.sourceUri?.takeIf(String::isNotBlank)?.let { source ->
                        AsyncImage(
                            model = source, contentDescription = null,
                            modifier = Modifier.size(BrandDimensions.Thumbnail).clip(BrandShapes.Small), contentScale = ContentScale.Fit,
                        )
                    }
                }
            },
            stub = {
                Row(
                    Modifier.padding(horizontal = BrandSpacing.SurfaceInset),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrandAction(
                        tier = BrandButtonTier.Tertiary, onClick = onRetry, enabled = !pending,
                        modifier = Modifier.weight(1f), insetFocus = true,
                    ) {
                        Text(stringResource(R.string.ticket_wallet_queue_retry))
                    }
                    if (ProcessingHomeAction.REMOVE in actions && onRemove != null) {
                        BrandAction(
                            tier = BrandButtonTier.Tertiary, onClick = onRemove, enabled = !pending,
                            modifier = Modifier.weight(1f), insetFocus = true,
                        ) {
                            Text(stringResource(R.string.queue_remove), color = if (pending) colors.outline else colors.error)
                        }
                    }
                }
            },
        )
        return
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = BrandShapes.InputShape,
        color = colors.surface,
        border = decorativeCardBorder(),
    ) {
        Column(
            modifier = Modifier.padding(BrandSpacing.SurfaceInset),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Related),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = BrandDimensions.FilterHeight),
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(BrandDimensions.IconTile).background(colors.secondaryContainer, BrandShapes.PillShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ticket_wallet_vault_clock),
                        contentDescription = null,
                        modifier = Modifier.size(BrandDimensions.IconNavigation),
                        tint = colors.onSecondaryContainer,
                    )
                }
                Text(stringResource(title), Modifier.weight(1f), style = BrandTypography.TitleSmall)
                session.sourceUri?.takeIf(String::isNotBlank)?.let { source ->
                    AsyncImage(
                        model = source,
                        contentDescription = null,
                        modifier = Modifier.size(BrandDimensions.BrandMark).clip(BrandShapes.Small),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
            hint?.let { Text(stringResource(it), style = BrandTypography.BodySmall, color = colors.onSurfaceVariant) }
            if (!loading && actions.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Related)) {
                    if (ProcessingHomeAction.REVIEW in actions) {
                        BrandAction(tier = BrandButtonTier.Tertiary, onClick = onOpen) { Text(stringResource(R.string.ticket_wallet_queue_review_action)) }
                    }
                    if (ProcessingHomeAction.CHECK_AREA in actions) {
                        BrandAction(tier = BrandButtonTier.Tertiary, onClick = { checking = true }) { Text(stringResource(R.string.queue_check_area)) }
                    }
                }
            }
        }
    }
}

internal data class VaultSearch(
    val active: Boolean,
    val scope: HomeLifecycleTab,
    val focusOnEntry: Boolean,
    val focused: () -> Unit,
    val open: () -> Unit,
    val close: () -> Unit,
)

@Composable
internal fun rememberVaultSearch(
    selected: HomeLifecycleTab,
    sheetOpen: Boolean,
    onSelect: (HomeLifecycleTab) -> Unit,
    onQueryChange: (String) -> Unit,
): VaultSearch {
    var origin by rememberSaveable { mutableStateOf<HomeLifecycleTab?>(null) }
    var focusOnEntry by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val scope = when (origin) {
        HomeLifecycleTab.IN_QUEUE -> HomeLifecycleTab.ACTIVE
        else -> origin ?: selected
    }
    fun close() {
        val previous = origin ?: return
        focusManager.clearFocus()
        onQueryChange("")
        if (selected != previous) onSelect(previous)
        origin = null
        focusOnEntry = false
    }
    BackHandler(enabled = origin != null && !sheetOpen, onBack = ::close)
    return VaultSearch(
        active = origin != null,
        scope = scope,
        focusOnEntry = focusOnEntry,
        focused = { focusOnEntry = false },
        open = {
            origin = selected
            if (selected == HomeLifecycleTab.IN_QUEUE) onSelect(HomeLifecycleTab.ACTIVE)
            focusOnEntry = true
        },
        close = ::close,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VaultHeader(
    selected: HomeLifecycleTab,
    search: VaultSearch,
    filtered: Boolean,
    onFilters: () -> Unit,
    onSettings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val title = BrandType.Title
    TopAppBar(
        title = {
            if (search.active) {
                Text(
                    stringResource(if (search.scope == HomeLifecycleTab.EXPIRED) R.string.search_history else R.string.search_active),
                    style = title,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)) {
                    if (LocalDensity.current.fontScale <= BrandLayout.LogoMaxFontScale) {
                        Image(painterResource(R.drawable.ic_launcher), null, Modifier.size(BrandDimensions.BrandMark).clip(BrandShapes.PillShape))
                    }
                    Text(stringResource(R.string.ticket_wallet_vault), style = title)
                }
            }
        },
        navigationIcon = {
            if (search.active) {
                BrandIconButton(
                    painterResource(R.drawable.ticket_wallet_back), stringResource(R.string.content_back),
                    onClick = search.close, modifier = Modifier.padding(start = BrandSpacing.Small),
                )
            }
        },
        actions = {
            if (!search.active) {
                BrandIconButton(
                    imageVector = Icons.Default.Search,
                    contentDescription = stringResource(R.string.ticket_wallet_search),
                    onClick = search.open,
                    modifier = Modifier.size(BrandDimensions.TouchTarget),
                )
                if (selected != HomeLifecycleTab.IN_QUEUE) {
                    BrandIconAction(onClick = onFilters, modifier = Modifier.size(BrandDimensions.TouchTarget)) {
                        Icon(
                            painterResource(R.drawable.ticket_wallet_vault_filter),
                            stringResource(R.string.ticket_wallet_filters), Modifier.size(BrandDimensions.IconToolbar),
                            tint = if (filtered) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                }
                BrandIconButton(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.settings),
                    onClick = onSettings,
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
    )
}

@Composable
internal fun VaultSearchControls(
    search: VaultSearch,
    query: String,
    onQueryChange: (String) -> Unit,
    count: Int,
    filtered: Boolean,
    onFilters: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    VaultSearchField(query, onQueryChange, Modifier.focusRequester(focus))
    LaunchedEffect(search.focusOnEntry) {
        if (search.focusOnEntry) {
            focus.requestFocus()
            search.focused()
        }
    }
    Spacer(Modifier.height(BrandSpacing.Inline))
    VaultSearchResultsHeading(count, query.isNotBlank(), filtered) {
        focusManager.clearFocus()
        onFilters()
    }
}

@Composable
private fun VaultSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    BrandOutlinedField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth().brandGutter(),
        singleLine = true,
        shape = BrandShapes.InputShape,
        placeholder = { Text(stringResource(R.string.ticket_wallet_search), style = BrandTypography.BodyMedium) },
        leadingIcon = { Icon(painterResource(R.drawable.ticket_wallet_vault_search), null, Modifier.size(BrandDimensions.IconInline)) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                BrandIconAction(onClick = { onQueryChange("") }) {
                    Icon(
                        painterResource(R.drawable.ticket_wallet_vault_search_clear),
                        stringResource(R.string.ticket_wallet_clear_search),
                        Modifier.size(BrandDimensions.IconInline),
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
private fun VaultSearchResultsHeading(count: Int, hasQuery: Boolean, hasActiveFilters: Boolean, onFiltersClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val filterColor = if (hasActiveFilters) colors.primary else colors.onSurfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth().brandGutter(),
        horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            pluralStringResource(if (hasQuery) R.plurals.ticket_wallet_search_results else R.plurals.search_scope_count, count, count),
            style = BrandTypography.TitleSmall,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        BrandAction(tier = BrandButtonTier.Tertiary, onClick = onFiltersClick) {
            Icon(
                painterResource(R.drawable.ticket_wallet_vault_search_filter),
                contentDescription = null,
                modifier = Modifier.size(BrandDimensions.IconSmall),
                tint = filterColor,
            )
            Spacer(Modifier.width(BrandSpacing.Inline))
            Text(stringResource(R.string.ticket_wallet_filters), color = filterColor)
        }
    }
}

@Composable
private fun VaultCouponHeading(title: String, sortLabel: String, onSort: () -> Unit) {
    SectionHeader(
        title = title,
        action = {
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = onSort) {
                Text(sortLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun FilterHighlightsBanner(
    modifier: Modifier,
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

    Column(modifier.fillMaxWidth()) {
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
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = onClearAll) {
                Text("Clear all")
            }
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

        Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)) {
            if (searchQuery.isNotBlank()) {
                AppliedFilterChip(label = "Search: $searchQuery", onClear = onClearSearch)
            }

            filterState.selectedStores.forEach { store ->
                AppliedFilterChip(label = store, onClear = { onClearStore(store) })
            }

            filterState.selectedCategories.forEach { category ->
                AppliedFilterChip(label = category, onClear = { onClearCategory(category) })
            }

            if (filterState.status != CouponStatusFilter.ALL) {
                AppliedFilterChip(label = "Status: ${filterState.status.displayName}", onClear = onClearStatus)
            }

            if (filterState.minValue != null || filterState.maxValue != null) {
                val label = "Value: ${filterState.minValue?.toString() ?: "0"} – ${filterState.maxValue?.toString() ?: "∞"}"
                AppliedFilterChip(label = label, onClear = onClearValueRange)
            }

            if (filterState.expiryRange != ExpiryRange.ALL) {
                AppliedFilterChip(label = "Expiry: ${filterState.expiryRange.displayName}", onClear = onClearExpiry)
            }
        }
    }
}

@Composable
private fun AppliedFilterChip(
    label: String,
    onClear: () -> Unit
) {
    BrandAssistChip(
        onClick = {},
        label = { Text(label) },
        trailingIcon = {
            BrandIconAction(onClick = onClear) {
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
            BrandAction(tier = BrandButtonTier.Tertiary, onClick = onClearAll) {
                Text("Clear all")
            }
        }

        Spacer(modifier = Modifier.height(BrandSpacing.Sibling))

        Column(
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)
        ) {
            if (searchQuery.isNotBlank()) {
                BrandAssistChip(
                    onClick = {},
                    label = { Text("Search: $searchQuery") },
                    leadingIcon = {
                        BrandIconAction(onClick = onClearSearch) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                )
            }

            filterState.selectedStores.forEach { store ->
                BrandAssistChip(
                    onClick = {},
                    label = { Text(store) },
                    leadingIcon = {
                        BrandIconAction(onClick = { onClearStore(store) }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove store filter")
                        }
                    }
                )
            }

            filterState.selectedCategories.forEach { category ->
                BrandAssistChip(
                    onClick = {},
                    label = { Text(category) },
                    leadingIcon = {
                        BrandIconAction(onClick = { onClearCategory(category) }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove category filter")
                        }
                    }
                )
            }

            if (filterState.status != CouponStatusFilter.ALL) {
                BrandAssistChip(
                    onClick = {},
                    label = { Text("Status: ${filterState.status.displayName}") },
                    leadingIcon = {
                        BrandIconAction(onClick = onClearStatus) {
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
                BrandAssistChip(
                    onClick = {},
                    label = { Text(text) },
                    leadingIcon = {
                        BrandIconAction(onClick = onClearValueRange) {
                            Icon(Icons.Default.Close, contentDescription = "Remove value filter")
                        }
                    }
                )
            }

            if (filterState.expiryRange != ExpiryRange.ALL) {
                BrandAssistChip(
                    onClick = {},
                    label = { Text("Expiry: ${filterState.expiryRange.displayName}") },
                    leadingIcon = {
                        BrandIconAction(onClick = onClearExpiry) {
                            Icon(Icons.Default.Close, contentDescription = "Remove expiry filter")
                        }
                    }
                )
            }
        }
    }
}

@Composable
internal fun VaultEmptyState(
    scope: HomeLifecycleTab,
    available: Int,
    query: String,
    filtered: Boolean,
    searching: Boolean,
    clearQuery: () -> Unit,
    clearFilters: () -> Unit,
    closeSearch: () -> Unit,
) {
    if (available == 0) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            LifecycleEmptyState(scope)
            if (searching) BrandAction(tier = BrandButtonTier.Tertiary, onClick = closeSearch) { Text(stringResource(R.string.back_to_vault)) }
        }
        return
    }
    if (query.isBlank() && !filtered) return
    val hasQuery = query.isNotBlank()
    val title = if (hasQuery) R.string.search_no_results else R.string.filter_no_results
    val help = when {
        hasQuery && filtered -> R.string.search_filtered_help
        hasQuery -> R.string.search_empty_help
        else -> R.string.filter_empty_help
    }
    Column(
        Modifier.fillMaxWidth().padding(BrandSpacing.ContentEdge),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
    ) {
        Icon(
            imageVector = if (hasQuery) Icons.Default.Search else Icons.Default.FilterList,
            contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(title), style = BrandTypography.TitleMedium, textAlign = TextAlign.Center)
        Text(
            stringResource(help), style = BrandTypography.BodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        if (hasQuery) BrandButton(stringResource(R.string.ticket_wallet_clear_search), onClick = clearQuery)
        if (filtered) BrandAction(tier = BrandButtonTier.Tertiary, onClick = clearFilters) { Text(stringResource(R.string.filter_clear)) }
    }
}
