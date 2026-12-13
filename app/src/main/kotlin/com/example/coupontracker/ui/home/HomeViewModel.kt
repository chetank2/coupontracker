package com.example.coupontracker.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.viewModelScope
import com.example.coupontracker.data.SortOrder
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.usecase.ReconcileCompletedHybridReviews
import com.example.coupontracker.domain.usecase.ReconcileStalePreDurabilitySessionsUseCase
import com.example.coupontracker.domain.usecase.RetryCandidateLayoutUseCase
import com.example.coupontracker.domain.usecase.CouponLifecycleActions
import com.example.coupontracker.domain.usecase.RecoverSelectedCandidateVerificationUseCase
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.data.repository.CouponCollectionSnapshot
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.debug.ExtractionDebugRepository
import com.example.coupontracker.debug.ExtractionDebugSnapshot
import com.example.coupontracker.ui.model.CouponStatusFilter
import com.example.coupontracker.ui.model.ExpiryRange
import com.example.coupontracker.ui.model.FilterState
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.modelsettings.ModelImportUiState
import com.example.coupontracker.ui.modelsettings.ModelImportViewModel
import com.example.coupontracker.worker.CouponVerificationQueueState
import com.example.coupontracker.worker.CouponVerificationScheduler
import com.example.coupontracker.runtime.StartupEventStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.runBlocking

/**
 * Data class for coupon filters
 */
data class CouponFilters(
    val filterState: FilterState = FilterState(),
    val sortOrder: SortOrder = SortOrder.EXPIRY_DATE,
    val searchQuery: String = ""
)

enum class ModelAvailabilityStatus {
    NOT_INSTALLED,
    DOWNLOADING,
    INSTALLED,
    ERROR
}

data class HomeUiState(
    val coupons: List<Coupon> = emptyList(),
    val selectedTab: HomeLifecycleTab = HomeLifecycleTab.ACTIVE,
    val tabCounts: HomeTabCounts = HomeTabCounts(),
    val filters: CouponFilters = CouponFilters(),
    val modelStatus: ModelAvailabilityStatus = ModelAvailabilityStatus.NOT_INSTALLED,
    val modelProgress: Int = 0,
    val modelMessage: String = "",
    val showModelCard: Boolean = false,
    val modelError: String? = null,
    val extractionDebug: Map<Long, ExtractionDebugSnapshot> = emptyMap(),
    val verificationQueueStates: Map<Long, CouponVerificationQueueState> = emptyMap(),
    val candidateSessions: List<CandidateSessionUiModel> = emptyList(),
    val processingListMode: HomeProcessingListMode = HomeProcessingListMode.LIVE_QUEUE,
    val actionRequiredCount: Int = 0,
    val hiddenUnsafeCouponCount: Int = 0,
    val banner: HomeBanner? = null
)

enum class HomeProcessingListMode {
    LIVE_QUEUE,
    ACTION_REQUIRED
}

data class CandidateSessionUiModel(
    val sessionId: String,
    val sourceUri: String?,
    val status: String,
    val layoutRevision: Int,
    val readyCandidateCount: Int
)

internal fun CouponProcessingSession.toHomeQueueItem(): CandidateSessionUiModel {
    require(ProcessingHomePolicy.classify(this) != ProcessingHomeClassification.HIDDEN) {
        "Only authoritative Home processing sessions can enter the queue"
    }
    return CandidateSessionUiModel(
        sessionId = sessionId,
        sourceUri = sourceUri,
        status = status,
        layoutRevision = layoutRevision,
        readyCandidateCount = readyCandidateCount
    )
}

internal data class ProcessingHomeDisplay(
    val live: List<CouponProcessingSession>,
    val actionRequired: List<CouponProcessingSession>
) {
    val liveCount: Int get() = live.size
    val actionRequiredCount: Int get() = actionRequired.size
    fun sessions(mode: HomeProcessingListMode): List<CouponProcessingSession> = when (mode) {
        HomeProcessingListMode.LIVE_QUEUE -> live
        HomeProcessingListMode.ACTION_REQUIRED -> actionRequired
    }
}

internal fun processingHomeDisplay(
    live: List<CouponProcessingSession>,
    actionRequired: List<CouponProcessingSession>
): ProcessingHomeDisplay = ProcessingHomeDisplay(
    live = ProcessingHomePolicy.uniqueSessions(live),
    actionRequired = ProcessingHomePolicy.uniqueSessions(actionRequired)
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val couponRepository: CouponRepository,
    private val modelImportManager: com.example.coupontracker.model.ModelImportManager,
    private val securePreferencesManager: SecurePreferencesManager,
    private val debugRepository: ExtractionDebugRepository,
    private val verificationScheduler: CouponVerificationScheduler,
    sessionDao: CouponProcessingSessionDao,
    private val retryCandidateLayout: RetryCandidateLayoutUseCase,
    private val lifecycleActions: CouponLifecycleActions,
    private val recoverSelectedVerification: RecoverSelectedCandidateVerificationUseCase,
    reconcileStalePreDurabilitySessions: ReconcileStalePreDurabilitySessionsUseCase,
    reconcileCompletedHybridReviews: ReconcileCompletedHybridReviews,
    startupEvents: StartupEventStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val couponCollectionFlow = couponRepository.getCouponCollectionSnapshot()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = CouponCollectionSnapshot(
                visible = emptyList(),
                hiddenUnsafe = emptyList()
            )
        )
    private val allCouponsFlow: StateFlow<List<Coupon>> = couponCollectionFlow
        .map { it.visible }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val processingSessions = flow {
        reconcileStalePreDurabilitySessions()
        reconcileCompletedHybridReviews()
        emitAll(
            combine(
                sessionDao.observeAuthoritativeLiveSessions(),
                sessionDao.observeAuthoritativeActionRequiredSessions()
            ) { live, actionRequired -> ProcessingHomeSessions(live, actionRequired) }
        )
    }

    private val modelStatusFlow = MutableStateFlow(ModelAvailabilityStatus.NOT_INSTALLED)
    private val modelProgressFlow = MutableStateFlow(0)
    private val modelMessageFlow = MutableStateFlow("")
    private val verificationQueueStatesFlow =
        MutableStateFlow<Map<Long, CouponVerificationQueueState>>(emptyMap())
    private val dismissedBanners = MutableStateFlow<Set<HomeBannerKind>>(emptySet())
    private val processingListMode = MutableStateFlow(HomeProcessingListMode.LIVE_QUEUE)
    private val verificationQueueLiveDataByCouponId =
        mutableMapOf<Long, LiveData<CouponVerificationQueueState>>()
    private val verificationQueueObservers =
        mutableMapOf<Long, Observer<CouponVerificationQueueState>>()

    // Filter state
    private val _filters = MutableStateFlow(CouponFilters())
    val filters: StateFlow<CouponFilters> = _filters.asStateFlow()
    private val selectedTab = savedStateHandle.getStateFlow(
        SELECTED_TAB_KEY,
        HomeLifecycleTab.ACTIVE
    )

    init {
        observeModelStatus()
        observeCoupons(startupEvents)
    }

    private fun observeModelStatus() {
        viewModelScope.launch {
            modelStatusFlow.value = determineModelStatus()
            _uiState.value = _uiState.value.copy(
                modelStatus = modelStatusFlow.value,
                modelProgress = modelProgressFlow.value,
                modelMessage = modelMessageFlow.value,
                modelError = if (modelStatusFlow.value == ModelAvailabilityStatus.ERROR) modelMessageFlow.value else null
            )
        }
    }

    private fun observeCoupons(startupEvents: StartupEventStore) {
        combine(
            couponCollectionFlow,
            modelStatusFlow,
            _filters,
            selectedTab,
            debugRepository.snapshots,
            verificationQueueStatesFlow,
            processingSessions,
            startupEvents.events,
            dismissedBanners,
            processingListMode
        ) { values ->
            val collection = values[0] as CouponCollectionSnapshot
            val coupons = collection.visible
            val modelStatus = values[1] as ModelAvailabilityStatus
            val filters = values[2] as CouponFilters
            val tab = values[3] as HomeLifecycleTab
            @Suppress("UNCHECKED_CAST")
            val debugSnapshots = values[4] as Map<Long, ExtractionDebugSnapshot>
            @Suppress("UNCHECKED_CAST")
            val verificationQueueStates = values[5] as Map<Long, CouponVerificationQueueState>
            val sessions = values[6] as ProcessingHomeSessions
            @Suppress("UNCHECKED_CAST")
            val dismissed = values[8] as Set<HomeBannerKind>
            val listMode = values[9] as HomeProcessingListMode
            val partition = HomeCouponLifecyclePolicy.partition(coupons, System.currentTimeMillis())
            val lifecycleCoupons = HomeCouponLifecyclePolicy.couponsFor(partition, tab)
            val filteredCoupons = applyCouponFilters(lifecycleCoupons, filters, tab)
            val visibleCouponIds = filteredCoupons.map { it.id }.toSet()
            syncVerificationQueueObservers(visibleCouponIds)
            val processingDisplay = processingHomeDisplay(
                sessions.live,
                sessions.actionRequired
            )
            val advisory = HomeBannerPolicy.decide(
                fatalStartup = startupEvents.fatalNotice(),
                actionRequiredCount = processingDisplay.actionRequiredCount,
                startupNotice = startupEvents.recoverableNotice(),
                dismissed = dismissed,
                modelSetupRequired = shouldShowModelCard(modelStatus)
            )
            _uiState.value.copy(
                coupons = filteredCoupons,
                selectedTab = tab,
                filters = filters,
                modelStatus = modelStatus,
                modelProgress = modelProgressFlow.value,
                modelMessage = modelMessageFlow.value,
                modelError = if (modelStatus == ModelAvailabilityStatus.ERROR) modelMessageFlow.value else null,
                showModelCard = advisory.showModelSetup,
                extractionDebug = debugSnapshots,
                verificationQueueStates = verificationQueueStates.filterKeys { it in visibleCouponIds },
                candidateSessions = processingDisplay.sessions(listMode)
                    .map(CouponProcessingSession::toHomeQueueItem),
                processingListMode = listMode,
                actionRequiredCount = processingDisplay.actionRequiredCount,
                hiddenUnsafeCouponCount = collection.hiddenUnsafe.size,
                tabCounts = HomeCouponLifecyclePolicy.counts(partition, processingDisplay.liveCount),
                banner = advisory.banner
            )
        }.onEach { updated ->
            updated.candidateSessions.forEach { recoverSelectedVerification(it.sessionId) }
            _uiState.value = updated
        }.launchIn(viewModelScope)
    }

    fun retryCandidateSession(sessionId: String, expectedRevision: Int) {
        viewModelScope.launch { retryCandidateLayout(sessionId, expectedRevision) }
    }

    fun dismissHomeBanner() {
        val banner = _uiState.value.banner ?: return
        if (!banner.dismissible) return
        dismissedBanners.value = dismissedBanners.value + banner.kind
    }

    fun selectTab(tab: HomeLifecycleTab) {
        if (tab == HomeLifecycleTab.IN_QUEUE) {
            processingListMode.value = HomeProcessingListMode.LIVE_QUEUE
        }
        savedStateHandle[SELECTED_TAB_KEY] = tab
        updateFilterState { HomeCouponLifecyclePolicy.normalizeFiltersForTab(it, tab) }
    }

    fun viewUploadsNeedingAttention() {
        processingListMode.value = HomeProcessingListMode.ACTION_REQUIRED
        savedStateHandle[SELECTED_TAB_KEY] = HomeLifecycleTab.IN_QUEUE
        updateFilterState {
            HomeCouponLifecyclePolicy.normalizeFiltersForTab(it, HomeLifecycleTab.IN_QUEUE)
        }
    }

    fun viewLiveQueue() {
        processingListMode.value = HomeProcessingListMode.LIVE_QUEUE
    }

    fun markCouponUsed(couponId: Long) {
        viewModelScope.launch { lifecycleActions.markUsed(couponId) }
    }

    fun restoreCoupon(couponId: Long) {
        viewModelScope.launch { lifecycleActions.restore(couponId) }
    }

    fun deleteCoupon(coupon: Coupon) {
        viewModelScope.launch { lifecycleActions.delete(coupon) }
    }

    private fun syncVerificationQueueObservers(visibleCouponIds: Set<Long>) {
        val obsoleteCouponIds = verificationQueueObservers.keys - visibleCouponIds
        obsoleteCouponIds.forEach(::removeVerificationQueueObserver)

        visibleCouponIds.forEach { couponId ->
            if (couponId <= 0L || verificationQueueObservers.containsKey(couponId)) return@forEach
            val liveData = verificationScheduler.observeCouponVerificationState(couponId)
            val observer = Observer<CouponVerificationQueueState> { queueState ->
                verificationQueueStatesFlow.value =
                    verificationQueueStatesFlow.value + (couponId to queueState)
            }
            verificationQueueLiveDataByCouponId[couponId] = liveData
            verificationQueueObservers[couponId] = observer
            liveData.observeForever(observer)
        }

        if (obsoleteCouponIds.isNotEmpty()) {
            verificationQueueStatesFlow.value =
                verificationQueueStatesFlow.value.filterKeys { it in visibleCouponIds }
        }
    }

    private fun removeVerificationQueueObserver(couponId: Long) {
        val observer = verificationQueueObservers.remove(couponId) ?: return
        verificationQueueLiveDataByCouponId.remove(couponId)?.removeObserver(observer)
    }

    fun refreshModelStatus() {
        viewModelScope.launch {
            val status = determineModelStatus()
            modelStatusFlow.value = status
            _uiState.value = _uiState.value.copy(
                modelStatus = status,
                modelProgress = modelProgressFlow.value,
                modelMessage = modelMessageFlow.value,
                modelError = if (status == ModelAvailabilityStatus.ERROR) modelMessageFlow.value else null
            )
        }
    }

    val availableStores: StateFlow<List<String>> = allCouponsFlow
        .map { coupons ->
            coupons
                .map { it.storeName.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.getDefault()) }
                .sortedBy { it.lowercase(Locale.getDefault()) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val availableCategories: StateFlow<List<String>> = allCouponsFlow
        .map { coupons ->
            coupons
                .mapNotNull { it.category?.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.getDefault()) }
                .sortedBy { it.lowercase(Locale.getDefault()) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Get priority coupons
    val priorityCoupons: StateFlow<List<Coupon>> = couponRepository.getPriorityCoupons()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Get expiring coupons (next 7 days)
    val expiringCoupons: StateFlow<List<Coupon>> = couponRepository.getExpiringCoupons(
        getExpiryThresholdDate()
    ).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    /**
     * Update the coupon filters
     */
    fun updateFilters(newFilters: CouponFilters) {
        _filters.value = newFilters
    }

    /**
     * Apply filters to the coupon list
     */
    private fun applyCouponFilters(
        coupons: List<Coupon>,
        filters: CouponFilters,
        selectedTab: HomeLifecycleTab
    ): List<Coupon> {
        val state = filters.filterState
        val now = Date()

        // Search filter first
        var filteredCoupons = coupons.filter { coupon ->
            val query = filters.searchQuery.trim()
            if (query.isBlank()) {
                true
            } else {
                val lowerQuery = query.lowercase(Locale.getDefault())
                coupon.storeName.lowercase(Locale.getDefault()).contains(lowerQuery) ||
                    coupon.description.lowercase(Locale.getDefault()).contains(lowerQuery) ||
                    (coupon.redeemCode?.lowercase(Locale.getDefault())?.contains(lowerQuery) == true)
            }
        }

        // Store filter
        if (state.selectedStores.isNotEmpty()) {
            filteredCoupons = filteredCoupons.filter { coupon ->
                state.selectedStores.any { store ->
                    coupon.storeName.equals(store, ignoreCase = true)
                }
            }
        }

        // Category filter
        if (state.selectedCategories.isNotEmpty()) {
            filteredCoupons = filteredCoupons.filter { coupon ->
                val category = coupon.category ?: return@filter false
                state.selectedCategories.any { selected ->
                    category.contains(selected, ignoreCase = true)
                }
            }
        }

        // Status filter
        filteredCoupons = when (state.status) {
            CouponStatusFilter.ALL -> filteredCoupons
            CouponStatusFilter.EXPIRING_SOON -> if (selectedTab == HomeLifecycleTab.ACTIVE) {
                filterByExpiryWindow(filteredCoupons, now, 7)
            } else filteredCoupons
            CouponStatusFilter.ACTIVE,
            CouponStatusFilter.EXPIRED -> filteredCoupons
        }

        // Value filter (numeric cashback)
        filteredCoupons = filteredCoupons.filter { coupon ->
            val value = coupon.getCashbackNumericValue()
            val minOk = state.minValue?.let { value >= it } ?: true
            val maxOk = state.maxValue?.let { value <= it } ?: true
            minOk && maxOk
        }

        // Expiry range filter
        filteredCoupons = when (state.expiryRange) {
            ExpiryRange.ALL -> filteredCoupons
            ExpiryRange.THIRTY_DAYS -> filterByExpiryWindow(filteredCoupons, now, 30)
            ExpiryRange.SEVEN_DAYS -> filterByExpiryWindow(filteredCoupons, now, 7)
            ExpiryRange.THREE_DAYS -> filterByExpiryWindow(filteredCoupons, now, 3)
            ExpiryRange.TODAY -> filteredCoupons.filter { coupon ->
                val expiry = coupon.expiryDate ?: return@filter false
                val calendar = Calendar.getInstance()
                calendar.time = now
                calendar.set(Calendar.HOUR_OF_DAY, 0)
                calendar.set(Calendar.MINUTE, 0)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
                val startOfDay = calendar.time
                calendar.add(Calendar.DAY_OF_YEAR, 1)
                val endOfDay = calendar.time
                !expiry.before(startOfDay) && expiry.before(endOfDay)
            }
        }

        // Apply sorting
        filteredCoupons = when (filters.sortOrder) {
            SortOrder.EXPIRY_DATE -> filteredCoupons.sortedWith(
                compareBy<Coupon> { it.expiryDate == null }.thenBy { it.expiryDate }
            )
            SortOrder.NAME -> filteredCoupons.sortedBy { it.storeName.lowercase() }
            SortOrder.CREATED_DATE -> filteredCoupons.sortedByDescending { it.createdAt }
        }

        return filteredCoupons
    }

    /**
     * Update the sort order
     */
    fun updateSortOrder(sortOrder: SortOrder) {
        _filters.value = _filters.value.copy(sortOrder = sortOrder)
    }

    /**
     * Update the filter state
     */
    fun updateFilterState(transform: (FilterState) -> FilterState) {
        _filters.value = _filters.value.copy(filterState = transform(_filters.value.filterState))
    }

    fun setFilterState(filterState: FilterState) {
        _filters.value = _filters.value.copy(filterState = filterState)
    }

    /**
     * Update search query
     */
    fun updateSearchQuery(query: String) {
        _filters.value = _filters.value.copy(searchQuery = query)
    }

    fun resetFilters() {
        _filters.value = CouponFilters()
    }

    /**
     * Get the date threshold for expiring coupons (7 days from now)
     */
    private fun getExpiryThresholdDate(): Date {
        val calendar = Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_YEAR, 7)
        return calendar.time
    }

    private fun filterByExpiryWindow(coupons: List<Coupon>, now: Date, days: Int): List<Coupon> {
        val calendar = Calendar.getInstance()
        calendar.time = now
        calendar.add(Calendar.DAY_OF_YEAR, days)
        val windowEnd = calendar.time
        return coupons.filter { coupon ->
            val expiry = coupon.expiryDate ?: return@filter false
            expiry.after(now) && expiry.before(windowEnd)
        }
    }

    private fun determineModelStatus(): ModelAvailabilityStatus {
        return if (securePreferencesManager.getLlmModelDownloaded()) {
            ModelAvailabilityStatus.INSTALLED
        } else {
            ModelAvailabilityStatus.NOT_INSTALLED
        }
    }

    private fun shouldShowModelCard(status: ModelAvailabilityStatus): Boolean {
        return status != ModelAvailabilityStatus.INSTALLED
    }

    override fun onCleared() {
        verificationQueueObservers.keys.toList().forEach(::removeVerificationQueueObserver)
        super.onCleared()
    }

    private companion object {
        const val SELECTED_TAB_KEY = "home_selected_lifecycle_tab"
    }
}

private data class ProcessingHomeSessions(
    val live: List<CouponProcessingSession>,
    val actionRequired: List<CouponProcessingSession>
)
