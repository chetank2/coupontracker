package com.example.coupontracker.ui.details

import android.content.Context
import android.util.Log
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.LiveData
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.processing.CandidateSourceArtifactStore
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.debug.ExtractionDebugRepository
import com.example.coupontracker.debug.ExtractionDebugSnapshot
import com.example.coupontracker.extraction.merge.ModelCleanupMergePolicy
import com.example.coupontracker.llm.LlmRuntimeManager
import com.example.coupontracker.util.CleanupStatusFreshness
import com.example.coupontracker.util.CouponNotificationManager
import com.example.coupontracker.worker.CouponVerificationScheduler
import com.example.coupontracker.worker.CouponVerificationQueueState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltViewModel
class DetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: CouponRepository,
    private val notificationManager: CouponNotificationManager,
    private val debugRepository: ExtractionDebugRepository,
    private val securePreferencesManager: SecurePreferencesManager,
    private val verificationScheduler: CouponVerificationScheduler,
    private val processingSessionDao: CouponProcessingSessionDao,
    private val sourceArtifactStore: CandidateSourceArtifactStore
) : ViewModel() {

    companion object {
        private const val TAG = "DetailViewModel"
    }

    private val _coupon = MutableStateFlow<Coupon?>(null)
    val coupon: StateFlow<Coupon?> = _coupon.asStateFlow()

    internal data class OriginalScreenshot(val couponId: Long, val savedImageUri: String, val uri: String?)

    internal val originalScreenshot: StateFlow<OriginalScreenshot?> = coupon
        .map { saved -> saved?.imageUri?.takeIf(String::isNotBlank)?.let { saved.id to it } }
        .distinctUntilChanged()
        .flatMapLatest { key ->
            if (key == null) {
                flowOf(null)
            } else {
                val (id, imageUri) = key
                processingSessionDao.observeSavedCouponSources(id, imageUri).mapLatest { sources ->
                    val uri = sources.singleOrNull()?.let { source ->
                        sourceArtifactStore.readableSourceUri(source.sessionId, source.originalSourceUri)
                            ?: sourceArtifactStore.readableSourceUri(source.sessionId, source.normalizedSourceUri)
                    }
                    OriginalScreenshot(id, imageUri, uri)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _verificationQueueState = MutableStateFlow(CouponVerificationQueueState.IDLE)
    val verificationQueueState: StateFlow<CouponVerificationQueueState> = _verificationQueueState.asStateFlow()

    private val currentCouponId = MutableStateFlow<Long?>(null)

    val debugSnapshot: StateFlow<ExtractionDebugSnapshot?> = currentCouponId
        .flatMapLatest { id ->
            if (id == null) {
                flowOf(null)
            } else {
                debugRepository.snapshots.map { it[id] }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null
        )

    private var couponId: Long = 0
    private var couponObserverJob: Job? = null
    private var verificationQueueLiveData: LiveData<CouponVerificationQueueState>? = null
    private var verificationQueueObserver: Observer<CouponVerificationQueueState>? = null

    fun loadCoupon(id: Long) {
        couponId = id
        currentCouponId.value = id
        clearVerificationQueueObserver()
        _verificationQueueState.value = CouponVerificationQueueState.IDLE
        val queueLiveData = verificationScheduler.observeCouponVerificationState(id)
        val queueObserver = Observer<CouponVerificationQueueState> { state ->
            _verificationQueueState.value = state
        }
        verificationQueueLiveData = queueLiveData
        verificationQueueObserver = queueObserver
        queueLiveData.observeForever(queueObserver)
        couponObserverJob?.cancel()
        couponObserverJob = viewModelScope.launch {
            repository.observeCouponById(id).collect { couponData ->
                _coupon.value = couponData
            }
        }
    }

    fun verifyCoupon() {
        viewModelScope.launch {
            _coupon.value?.let { coupon ->
                if (CleanupStatusFreshness.isFreshInProgress(coupon)) {
                    return@let
                }
                if (_verificationQueueState.value.isLiveVerificationState()) {
                    return@let
                }
                repository.updateCoupon(
                    coupon.copy(
                        cleanupStatus = Coupon.CleanupStatus.PENDING,
                        cleanupError = null,
                        cleanupStartedAt = null,
                        cleanupFinishedAt = null,
                        updatedAt = Date()
                    )
                )
                verificationScheduler.enqueueUserRequested(coupon.id)
            }
        }
    }

    fun cleanOfferText() {
        viewModelScope.launch {
            val coupon = _coupon.value ?: return@launch
            val offerText = coupon.description.trim()
            val cleanupInput = coupon.rawOcrText?.trim()?.takeIf { it.isNotBlank() } ?: offerText
            if (offerText.isBlank()) {
                markOfferCleanFailed(coupon, "Offer text is empty.")
                return@launch
            }
            if (!securePreferencesManager.isQwenTextCleanerEnabled()) {
                markOfferCleanFailed(coupon, "Qwen text cleaner is turned off in Settings.")
                return@launch
            }

            val runtime = LlmRuntimeManager.getInstance(context)
            if (!runtime.isModelAvailable()) {
                markOfferCleanFailed(coupon, "Qwen model is not installed. Set it up in Settings.")
                return@launch
            }

            repository.updateCoupon(
                coupon.copy(
                    cleanupStatus = Coupon.CleanupStatus.RUNNING,
                    cleanupError = null,
                    cleanupStartedAt = Date(),
                    cleanupFinishedAt = null,
                    updatedAt = Date()
                )
            )

            try {
                val rawResponse = runtime.runTextInference(
                    ocrText = cleanupInput,
                    prompt = buildOfferCleanerPrompt(coupon),
                    keepLoaded = false,
                    maxTokensOverride = 140
                )
                val modelJson = extractOfferJsonObject(rawResponse)

                if (modelJson == null) {
                    markOfferCleanFailed(coupon, "Qwen did not return a valid cleaned offer.")
                    return@launch
                }

                val latest = repository.getCouponById(coupon.id) ?: coupon
                val mergeResult = ModelCleanupMergePolicy.mergeQwenTextCleanup(
                    current = latest,
                    modelJson = modelJson,
                    cleanupInputText = cleanupInput,
                    cleanedBy = "Qwen offer cleaner"
                )
                Log.i(TAG, "Qwen cleanup merge decisions: ${mergeResult.runPath}")
                val updated = mergeResult.coupon
                repository.updateCoupon(updated)
            } catch (error: Throwable) {
                Log.e(TAG, "Offer clean failed", error)
                markOfferCleanFailed(coupon, error.message ?: "Qwen offer clean failed.")
            }
        }
    }

    override fun onCleared() {
        clearVerificationQueueObserver()
        super.onCleared()
    }

    private fun clearVerificationQueueObserver() {
        verificationQueueObserver?.let { observer ->
            verificationQueueLiveData?.removeObserver(observer)
        }
        verificationQueueLiveData = null
        verificationQueueObserver = null
    }

    private fun CouponVerificationQueueState.isLiveVerificationState(): Boolean {
        return this == CouponVerificationQueueState.QUEUED ||
            this == CouponVerificationQueueState.RUNNING ||
            this == CouponVerificationQueueState.BLOCKED
    }

    private suspend fun markOfferCleanFailed(coupon: Coupon, message: String) {
        val latest = repository.getCouponById(coupon.id) ?: coupon
        repository.updateCoupon(
            latest.copy(
                cleanupStatus = Coupon.CleanupStatus.FAILED,
                cleanupError = message,
                cleanupFinishedAt = Date(),
                lastCleanedBy = null,
                extractionSource = latest.extractionSource.withoutTrustedModelSource(),
                updatedAt = Date()
            )
        )
    }

    private fun String?.withoutTrustedModelSource(): String? {
        return when (this) {
            Coupon.ExtractionSource.VISION_VERIFIED,
            Coupon.ExtractionSource.QWEN_CLEANED -> null
            else -> this
        }
    }

    private fun buildOfferCleanerPrompt(coupon: Coupon): String {
        val offerText = coupon.description.trim()
        return """
            You clean coupon offer text only.
            Return one JSON object with keys: storeName, description, redeemCode, expiryDate, storeNameSource, storeNameEvidence, needsAttention.

            Rules:
            - Put the cleaned offer sentence only in description.
            - Use the full OCR context below to avoid inventing weak fields.
            - Keep storeName and redeemCode exactly as the current app values when visible in OCR.
            - expiryDate must be ISO yyyy-MM-dd when certain from OCR; otherwise "unknown".
            - storeNameEvidence must contain exact OCR snippets for storeName, or [] when unsupported.
            - Set needsAttention to true if any returned field lacks exact OCR support.
            - Rewrite only the offer sentence below for readability.
            - Do not invent data.
            - Do not change or output the app name: ${coupon.storeName}
            - Do not change or output the coupon code: ${coupon.redeemCode ?: "null"}
            - Do not change or output the expiry date.
            - Do not add cashback, discount, terms, dates, or codes unless already present in the offer text.
            - Never use footer/context text like About, Scratch card received, timestamps, AM/PM, or website labels as the offer.
            - Keep the cleaned offer concise.

            Offer text:
            $offerText

            Full OCR context:
            ${coupon.rawOcrText?.trim()?.takeIf { it.isNotBlank() } ?: offerText}
        """.trimIndent()
    }

    private fun extractOfferJsonObject(rawResponse: String?): JSONObject? {
        if (rawResponse.isNullOrBlank()) return null
        val trimmed = rawResponse.trim()
        val jsonText = if (trimmed.startsWith("{")) {
            trimmed
        } else {
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            if (start >= 0 && end > start) trimmed.substring(start, end + 1) else return null
        }
        return runCatching { JSONObject(jsonText) }.getOrNull()
    }

    fun deleteCoupon() {
        viewModelScope.launch {
            _coupon.value?.let { coupon ->
                // Cancel any notifications for this coupon
                notificationManager.cancelNotification(coupon.id)

                // Delete the coupon
                repository.deleteCoupon(coupon)
            }
        }
    }

    /**
     * Toggle the priority status of the coupon
     */
    fun togglePriority() {
        viewModelScope.launch {
            _coupon.value?.let { coupon ->
                repository.updateCouponPriority(coupon.id, !coupon.isPriority)
                // Refresh coupon data
                loadCoupon(coupon.id)
            }
        }
    }

    /**
     * Track usage of the coupon
     */
    fun trackUsage(amountSaved: Double = 0.0) {
        viewModelScope.launch {
            _coupon.value?.let { coupon ->
                try {
                    val usageLimitReached = coupon.usageLimit
                        ?.takeIf { it > 0 }
                        ?.let { coupon.usageCount >= it } == true
                    if (usageLimitReached) {
                        Log.d(TAG, "Usage limit already reached for coupon ${coupon.id}")
                        return@let
                    }

                    // Update usage count
                    repository.updateCouponUsageCount(coupon.id)
                    repository.updateCouponStatus(coupon.id, Coupon.Status.USED)

                    // If this was the last use and the coupon has a usage limit, mark as used
                    if (coupon.usageLimit != null && coupon.usageCount + 1 >= coupon.usageLimit) {
                        repository.updateCouponStatus(coupon.id, Coupon.Status.USED)
                    }

                    // Track savings if applicable
                    if (amountSaved > 0) {
                        // In a real app, you would update a savings tracker here
                        Log.d(TAG, "Saved $amountSaved with coupon ${coupon.id}")
                    }

                    // Refresh coupon data
                    loadCoupon(coupon.id)
                } catch (e: Exception) {
                    Log.e(TAG, "Error tracking usage", e)
                }
            }
        }
    }

    /**
     * Set a reminder for the coupon
     */
    fun setReminderLeadTime(leadTimeMinutes: Int) {
        viewModelScope.launch {
            _coupon.value?.let { coupon ->
                val expiry = coupon.expiryDate ?: return@launch
                val reminderAt = Date(expiry.time - TimeUnit.MINUTES.toMillis(leadTimeMinutes.toLong()))
                if (!reminderAt.after(Date())) {
                    Log.d(TAG, "Skipping past reminder for coupon ${coupon.id}: $reminderAt")
                    return@let
                }
                try {
                    repository.updateCouponReminder(coupon.id, reminderAt, leadTimeMinutes)
                    loadCoupon(coupon.id)
                } catch (e: Exception) {
                    Log.e(TAG, "Error setting reminder lead time", e)
                }
            }
        }
    }

    /**
     * Set a reminder for the coupon
     */
    fun setReminder(date: Date) {
        viewModelScope.launch {
            _coupon.value?.let { coupon ->
                try {
                    if (!date.after(Date())) {
                        Log.d(TAG, "Skipping past reminder for coupon ${coupon.id}: $date")
                        return@let
                    }

                    // Update the reminder date
                    val leadMinutes = coupon.expiryDate?.let { expiry ->
                        val diffMillis = expiry.time - date.time
                        if (diffMillis > 0) {
                            TimeUnit.MILLISECONDS.toMinutes(diffMillis).toInt()
                        } else {
                            0
                        }
                    } ?: 0

                    repository.updateCouponReminder(coupon.id, date, leadMinutes)

                    // Schedule notification
                    notificationManager.showReminderNotification(
                        coupon.id,
                        coupon.storeName,
                        coupon.description,
                        "Reminder to use your coupon"
                    )

                    // Refresh coupon data
                    loadCoupon(coupon.id)
                } catch (e: Exception) {
                    Log.e(TAG, "Error setting reminder", e)
                }
            }
        }
    }

    /**
     * Cancel the reminder for the coupon
     */
    fun cancelReminder() {
        viewModelScope.launch {
            _coupon.value?.let { coupon ->
                try {
                    // Update the reminder date to null
                    repository.updateCouponReminder(coupon.id, null, null)

                    // Cancel notification
                    notificationManager.cancelNotification(coupon.id)

                    // Refresh coupon data
                    loadCoupon(coupon.id)
                } catch (e: Exception) {
                    Log.e(TAG, "Error canceling reminder", e)
                }
            }
        }
    }
}
