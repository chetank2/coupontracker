package com.example.coupontracker.ui.home

import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.domain.usecase.FailedUploadKey
import com.example.coupontracker.domain.usecase.FailedUploadPreview
import com.example.coupontracker.domain.usecase.RemoveFailedUploadUseCase
import com.example.coupontracker.domain.usecase.RemainingArea
import kotlinx.coroutines.CancellationException
import com.example.coupontracker.domain.usecase.UnresolvedGalleryArea
import com.example.coupontracker.ui.components.*
import kotlinx.coroutines.flow.flatMapLatest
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
import com.example.coupontracker.data.repository.CouponCollectionSnapshot
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.debug.ExtractionDebugRepository
import com.example.coupontracker.debug.ExtractionDebugSnapshot
import com.example.coupontracker.ui.model.CouponStatusFilter
import com.example.coupontracker.ui.model.ExpiryRange
import com.example.coupontracker.ui.model.FilterState
import com.example.coupontracker.worker.CouponVerificationQueueState
import com.example.coupontracker.worker.CouponVerificationScheduler
import com.example.coupontracker.runtime.StartupEventStore
import dagger.hilt.android.lifecycle.HiltViewModel
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import kotlinx.coroutines.flow.distinctUntilChanged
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

/**
 * Data class for coupon filters
 */
data class CouponFilters(
    val filterState: FilterState = FilterState(),
    val sortOrder: SortOrder = SortOrder.EXPIRY_DATE,
    val searchQuery: String = ""
)

data class HomeUiState(
    val coupons: List<Coupon> = emptyList(),
    val selectedTab: HomeLifecycleTab = HomeLifecycleTab.ACTIVE,
    val tabCounts: HomeTabCounts = HomeTabCounts(),
    val filters: CouponFilters = CouponFilters(),
    val extractionDebug: Map<Long, ExtractionDebugSnapshot> = emptyMap(),
    val verificationQueueStates: Map<Long, CouponVerificationQueueState> = emptyMap(),
    val candidateSessions: List<CandidateSessionUiModel> = emptyList(),
    val hiddenUnsafeCouponCount: Int = 0,
    val loading: Boolean = true,
    val readFailed: Boolean = false,
    val banner: HomeBanner? = null
)

internal data class QueueReview(val editable: Int = 0, val area: RemainingArea? = null, val removable: Boolean = false)

internal sealed interface UploadRemoval {
    data object Pending : UploadRemoval
    sealed interface Action : UploadRemoval { val preview: FailedUploadPreview }
    data class Confirm(override val preview: FailedUploadPreview) : Action
    data class Cleanup(override val preview: FailedUploadPreview) : Action
    data object Changed : UploadRemoval
    data object Unavailable : UploadRemoval
}

data class CandidateSessionUiModel(
    val sessionId: String,
    val sourceUri: String?,
    val status: String,
    val layoutRevision: Int,
    val readyCandidateCount: Int,
    val updatedAt: Long = 0L,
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
        readyCandidateCount = readyCandidateCount,
        updatedAt = updatedAt,
    )
}

internal fun processingHomeDisplay(
    live: List<CouponProcessingSession>,
    actionRequired: List<CouponProcessingSession>
): List<CandidateSessionUiModel> = ProcessingHomePolicy.uniqueSessions(
    (live + actionRequired).filter { ProcessingHomePolicy.classify(it) != ProcessingHomeClassification.HIDDEN }
).map(CouponProcessingSession::toHomeQueueItem)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val couponRepository: CouponRepository,
    private val debugRepository: ExtractionDebugRepository,
    private val verificationScheduler: CouponVerificationScheduler,
    sessionDao: CouponProcessingSessionDao,
    private val coordinator: CouponProcessingCoordinator,
    private val presentation: IntakePresentationAdapter,
    private val removeFailedUpload: RemoveFailedUploadUseCase,
    private val candidates: CouponProcessingCandidateDao,
    private val unresolvedArea: UnresolvedGalleryArea,
    private val retryCandidateLayout: RetryCandidateLayoutUseCase,
    private val lifecycleActions: CouponLifecycleActions,
    private val recoverSelectedVerification: RecoverSelectedCandidateVerificationUseCase,
    reconcileStalePreDurabilitySessions: ReconcileStalePreDurabilitySessionsUseCase,
    reconcileCompletedHybridReviews: ReconcileCompletedHybridReviews,
    startupEvents: StartupEventStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val readAttempt = MutableStateFlow(0)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val couponCollectionFlow = readAttempt
        .flatMapLatest { screenReads(couponRepository::getCouponCollectionSnapshot) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ScreenRead.Loading)

    fun retryCollection() {
        if (couponCollectionFlow.value == ScreenRead.Failed) readAttempt.value++
        if (processingSessions.value == ScreenRead.Failed) queueAttempt.value++
    }

    private val allCouponsFlow = couponCollectionFlow.map { snapshot ->
        (snapshot as? ScreenRead.Loaded)?.value?.visible.orEmpty()
    }

    private val queueAttempt = MutableStateFlow(0)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val processingSessions = queueAttempt.flatMapLatest { attempt ->
        screenReads {
            flow {
                if (attempt == 0) {
                    reconcileStalePreDurabilitySessions()
                    reconcileCompletedHybridReviews()
                }
                emitAll(
                    combine(
                        sessionDao.observeAuthoritativeLiveSessions().onEach { live ->
                            // Display deduplication must never mask a live verification.
                            live.forEach { recoverSelectedVerification(it.sessionId) }
                        },
                        sessionDao.observeAuthoritativeActionRequiredSessions()
                    ) { live, actionRequired -> processingHomeDisplay(live, actionRequired) }
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ScreenRead.Loading)

    private val verificationQueueStatesFlow =
        MutableStateFlow<Map<Long, CouponVerificationQueueState>>(emptyMap())
    private val dismissedBanners = MutableStateFlow<Set<HomeBannerKind>>(emptySet())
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
        observeCoupons(startupEvents)
    }

    private fun observeCoupons(startupEvents: StartupEventStore) {
        combine(
            couponCollectionFlow,
            _filters,
            selectedTab,
            debugRepository.snapshots,
            verificationQueueStatesFlow,
            processingSessions,
            startupEvents.events,
            dismissedBanners
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val read = values[0] as ScreenRead<CouponCollectionSnapshot>
            @Suppress("UNCHECKED_CAST")
            val sessions = values[5] as ScreenRead<List<CandidateSessionUiModel>>
            if (read !is ScreenRead.Loaded || sessions !is ScreenRead.Loaded) {
                val failed = read == ScreenRead.Failed || sessions == ScreenRead.Failed
                syncVerificationQueueObservers(emptySet())
                return@combine HomeUiState(
                    loading = !failed,
                    readFailed = failed,
                    selectedTab = values[2] as HomeLifecycleTab,
                    filters = values[1] as CouponFilters,
                )
            }
            val collection = read.value
            val coupons = collection.visible
            val filters = values[1] as CouponFilters
            val tab = values[2] as HomeLifecycleTab
            @Suppress("UNCHECKED_CAST")
            val debugSnapshots = values[3] as Map<Long, ExtractionDebugSnapshot>
            @Suppress("UNCHECKED_CAST")
            val verificationQueueStates = values[4] as Map<Long, CouponVerificationQueueState>
            val queue = sessions.value
            @Suppress("UNCHECKED_CAST")
            val dismissed = values[7] as Set<HomeBannerKind>
            val partition = HomeCouponLifecyclePolicy.partition(coupons, System.currentTimeMillis())
            val lifecycleCoupons = HomeCouponLifecyclePolicy.couponsFor(partition, tab)
            val filteredCoupons = applyCouponFilters(lifecycleCoupons, filters, tab)
            val visibleCouponIds = filteredCoupons.map { it.id }.toSet()
            syncVerificationQueueObservers(visibleCouponIds)
            val banner = HomeBannerPolicy.select(
                fatalStartup = startupEvents.fatalNotice(),
                startupNotice = startupEvents.recoverableNotice(),
                dismissed = dismissed
            )
            _uiState.value.copy(
                loading = false,
                readFailed = false,
                coupons = filteredCoupons,
                selectedTab = tab,
                filters = filters,
                extractionDebug = debugSnapshots,
                verificationQueueStates = verificationQueueStates.filterKeys { it in visibleCouponIds },
                candidateSessions = queue,
                hiddenUnsafeCouponCount = collection.hiddenUnsafe.size,
                tabCounts = HomeCouponLifecyclePolicy.counts(partition, queue.size),
                banner = banner
            )
        }.onEach { updated ->
            _uiState.value = updated
        }.launchIn(viewModelScope)
    }

    // Observe only the queue cards currently on screen. A complete boundary can still lack usable fields.
    internal fun queueReview(sessionId: String, revision: Int) = combine(
        coordinator.observe(sessionId), candidates.observeForSession(sessionId)
    ) { snapshot, all ->
        val session = snapshot.session
        if (session.layoutRevision != revision || session.status !in ProcessingHomePolicy.actionRequiredStatuses) {
            return@combine QueueReview()
        }
        val count = presentation.editableCount(snapshot)
        val area = if (count == 0 && session.status == "REVIEW_REQUIRED" && session.persistedCouponCount > 0) {
            unresolvedArea.find(sessionId, revision)
        } else null
        QueueReview(count, area, count == 0 && session.persistedCouponCount == 0 &&
            all.none { it.selectedCouponId != null || it.status in setOf("AUTO_SAVED", "COMMITTED") })
    }.distinctUntilChanged()

    private val removal = MutableStateFlow<UploadRemoval?>(null)
    internal val uploadRemoval = removal.asStateFlow()

    internal fun requestRemoval(item: CandidateSessionUiModel) {
        if (!removal.compareAndSet(null, UploadRemoval.Pending)) return
        runRemoval {
            val key = FailedUploadKey(item.sessionId, item.status, item.layoutRevision, item.updatedAt)
            removeFailedUpload.prepare(key, presentation::editableCount)?.let(UploadRemoval::Confirm)
                ?: UploadRemoval.Changed
        }
    }

    internal fun dismissRemoval() {
        if (removal.value != UploadRemoval.Pending) removal.value = null
    }

    internal fun confirmRemoval(displayed: UploadRemoval) {
        if (displayed !is UploadRemoval.Action) return
        if (!removal.compareAndSet(displayed, UploadRemoval.Pending)) return
        runRemoval {
            val preview = displayed.preview
            val result = if (displayed is UploadRemoval.Confirm) {
                removeFailedUpload.confirm(preview, presentation::editableCount)
            } else removeFailedUpload.finishCleanup(preview)
            when (result) {
                RemoveFailedUploadUseCase.Outcome.REMOVED -> null
                RemoveFailedUploadUseCase.Outcome.CHANGED -> UploadRemoval.Changed
                RemoveFailedUploadUseCase.Outcome.CLEANUP_PENDING -> UploadRemoval.Cleanup(preview)
            }
        }
    }

    private fun runRemoval(action: suspend () -> UploadRemoval?) {
        viewModelScope.launch {
            removal.value = try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                UploadRemoval.Unavailable
            }
        }
    }

    internal fun skipArea(area: RemainingArea) {
        viewModelScope.launch { unresolvedArea.confirm(area) }
    }

    fun retryCandidateSession(sessionId: String, expectedRevision: Int) {
        if (removal.value == null) viewModelScope.launch { retryCandidateLayout(sessionId, expectedRevision) }
    }

    fun dismissHomeBanner() {
        val banner = _uiState.value.banner ?: return
        if (!banner.dismissible) return
        dismissedBanners.value = dismissedBanners.value + banner.kind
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

    override fun onCleared() {
        verificationQueueObservers.keys.toList().forEach(::removeVerificationQueueObserver)
        super.onCleared()
    }

    private companion object {
        const val SELECTED_TAB_KEY = "home_selected_lifecycle_tab"
    }
}
