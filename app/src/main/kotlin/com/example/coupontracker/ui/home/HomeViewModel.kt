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
import com.example.coupontracker.domain.processing.ProcessingSessionCompatibilityBoundary
import com.example.coupontracker.domain.usecase.DismissCandidateSessionUseCase
import com.example.coupontracker.domain.usecase.RetryCandidateLayoutUseCase
import com.example.coupontracker.domain.usecase.CouponLifecycleActions
import com.example.coupontracker.domain.usecase.RecoverSelectedCandidateVerificationUseCase
import com.example.coupontracker.data.preferences.SecurePreferencesManager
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
    val showModelCard: Boolean = true,
    val modelError: String? = null,
    val extractionDebug: Map<Long, ExtractionDebugSnapshot> = emptyMap(),
    val verificationQueueStates: Map<Long, CouponVerificationQueueState> = emptyMap(),
    val candidateSessions: List<CandidateSessionUiModel> = emptyList(),
    val startupNotice: String? = null,
    val startupFatal: String? = null
)

data class CandidateSessionUiModel(
    val sessionId: String,
    val sourceUri: String?,
    val status: String,
    val layoutRevision: Int,
    val readyCandidateCount: Int
)

internal fun CouponProcessingSession.toHomeQueueItem(): CandidateSessionUiModel {
    require(ProcessingSessionCompatibilityBoundary.isCandidateHomeQueueEligible(this)) {
        "Legacy or terminal sessions cannot enter the candidate Home queue"
    }
    return CandidateSessionUiModel(
        sessionId = sessionId,
        sourceUri = sourceUri,
        status = status,
        layoutRevision = layoutRevision,
        readyCandidateCount = readyCandidateCount
    )
}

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
    private val dismissCandidateSession: DismissCandidateSessionUseCase,
    private val lifecycleActions: CouponLifecycleActions,
    private val recoverSelectedVerification: RecoverSelectedCandidateVerificationUseCase,
    startupEvents: StartupEventStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val allCouponsFlow: StateFlow<List<Coupon>> = couponRepository.getAllCoupons()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    private val visibleCandidateSessions = sessionDao.observeVisibleCandidateSessions()

    private val modelStatusFlow = MutableStateFlow(ModelAvailabilityStatus.NOT_INSTALLED)
    private val modelProgressFlow = MutableStateFlow(0)
    private val modelMessageFlow = MutableStateFlow("")
    private val verificationQueueStatesFlow =
        MutableStateFlow<Map<Long, CouponVerificationQueueState>>(emptyMap())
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
        startupEvents.events.onEach {
            _uiState.value = _uiState.value.copy(
                startupNotice = startupEvents.recoverableNotice(),
                startupFatal = startupEvents.fatalNotice()
            )
        }.launchIn(viewModelScope)
        observeModelStatus()
        observeCoupons()
    }

    private fun observeModelStatus() {
        viewModelScope.launch {
            modelStatusFlow.value = determineModelStatus()
            _uiState.value = _uiState.value.copy(
                modelStatus = modelStatusFlow.value,
                modelProgress = modelProgressFlow.value,
                modelMessage = modelMessageFlow.value,
                modelError = if (modelStatusFlow.value == ModelAvailabilityStatus.ERROR) modelMessageFlow.value else null,
                showModelCard = shouldShowModelCard(modelStatusFlow.value)
            )
        }
    }

    private fun observeCoupons() {
        combine(
            allCouponsFlow,
            modelStatusFlow,
            _filters,
            selectedTab,
            debugRepository.snapshots,
            verificationQueueStatesFlow
        ) { values ->
            val coupons = values[0] as List<Coupon>
            val modelStatus = values[1] as ModelAvailabilityStatus
            val filters = values[2] as CouponFilters
            val tab = values[3] as HomeLifecycleTab
            @Suppress("UNCHECKED_CAST")
            val debugSnapshots = values[4] as Map<Long, ExtractionDebugSnapshot>
            @Suppress("UNCHECKED_CAST")
            val verificationQueueStates = values[5] as Map<Long, CouponVerificationQueueState>
            val partition = HomeCouponLifecyclePolicy.partition(coupons, System.currentTimeMillis())
            val lifecycleCoupons = HomeCouponLifecyclePolicy.couponsFor(partition, tab)
            val filteredCoupons = applyCouponFilters(lifecycleCoupons, filters, tab)
            val visibleCouponIds = filteredCoupons.map { it.id }.toSet()
            syncVerificationQueueObservers(visibleCouponIds)
            _uiState.value.copy(
                coupons = filteredCoupons,
                selectedTab = tab,
                filters = filters,
                modelStatus = modelStatus,
                modelProgress = modelProgressFlow.value,
                modelMessage = modelMessageFlow.value,
                modelError = if (modelStatus == ModelAvailabilityStatus.ERROR) modelMessageFlow.value else null,
                showModelCard = shouldShowModelCard(modelStatus),
                extractionDebug = debugSnapshots,
                verificationQueueStates = verificationQueueStates.filterKeys { it in visibleCouponIds }
            )
        }.combine(visibleCandidateSessions) { updated, sessions ->
            val partition = HomeCouponLifecyclePolicy.partition(
                allCouponsFlow.value,
                System.currentTimeMillis()
            )
            updated.copy(
                candidateSessions = sessions.map(CouponProcessingSession::toHomeQueueItem),
                tabCounts = HomeCouponLifecyclePolicy.counts(partition, sessions.size)
            )
        }.onEach { updated ->
            updated.candidateSessions.forEach { recoverSelectedVerification(it.sessionId) }
            _uiState.value = updated
        }.launchIn(viewModelScope)
    }

    fun retryCandidateSession(sessionId: String, expectedRevision: Int) {
        viewModelScope.launch { retryCandidateLayout(sessionId, expectedRevision) }
    }

    fun dismissCandidateSession(sessionId: String) {
        viewModelScope.launch { dismissCandidateSession.invoke(sessionId) }
    }

    fun selectTab(tab: HomeLifecycleTab) {
        savedStateHandle[SELECTED_TAB_KEY] = tab
        updateFilterState { HomeCouponLifecyclePolicy.normalizeFiltersForTab(it, tab) }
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
                modelError = if (status == ModelAvailabilityStatus.ERROR) modelMessageFlow.value else null,
                showModelCard = shouldShowModelCard(status)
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
