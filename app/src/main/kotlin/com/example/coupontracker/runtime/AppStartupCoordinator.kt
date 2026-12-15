package com.example.coupontracker.runtime

import com.example.coupontracker.data.preferences.SecurePreferencesManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class StartupEventStore @Inject constructor() {
    private val mutableEvents = MutableStateFlow<List<StartupEvent>>(emptyList())
    private val mutex = Mutex()
    val events: StateFlow<List<StartupEvent>> = mutableEvents.asStateFlow()

    suspend fun record(event: StartupEvent) {
        mutex.withLock { mutableEvents.update { it + event } }
    }

    fun recoverableNotice(): String? = mutableEvents.value.firstOrNull {
        it.outcome == StartupEventOutcome.RECOVERED ||
            it.outcome == StartupEventOutcome.FAILED_OPTIONAL
    }?.let {
        when {
            it.code?.startsWith(SECURE_STORE_RECOVERED) == true ->
                "Secure settings were reset safely. Review app settings."
            it.code?.startsWith(SECURE_STORE_UNAVAILABLE) == true ->
                "Secure settings are temporarily unavailable. Protected features are disabled."
            else -> "Some optional startup features are unavailable. You can continue using coupons."
        }
    }

    fun fatalNotice(): String? = mutableEvents.value.firstOrNull {
        it.outcome == StartupEventOutcome.FAILED_FOUNDATIONAL ||
            it.outcome == StartupEventOutcome.FAILED_FATAL
    }?.let { "App startup could not complete safely (${it.subsystem})." }

    companion object {
        const val SECURE_STORE_RECOVERED = "SECURE_STORE_RECOVERED_EMPTY"
        const val SECURE_STORE_UNAVAILABLE = "SECURE_STORE_UNAVAILABLE"
    }
}

@Singleton
class AppStartupCoordinator @Inject constructor(
    private val securePreferences: SecurePreferencesManager,
    private val subsystems: Set<@JvmSuppressWildcards StartupSubsystem>,
    private val events: StartupEventStore
) {
    private val foundationalMutex = Mutex()
    private val optionalMutex = Mutex()
    @Volatile private var foundationalCompleted = false
    @Volatile private var optionalCompleted = false

    suspend fun start() {
        startFoundational()
        startOptional()
    }

    suspend fun startFoundational() {
        if (foundationalCompleted) return
        foundationalMutex.withLock {
            if (foundationalCompleted) return
            initializeSecureStore()
            subsystems.filter { it.scope == StartupSubsystemScope.FOUNDATIONAL }
                .sortedBy { it.id }
                .forEach { runFoundational(it) }
            foundationalCompleted = true
        }
    }

    suspend fun startOptional() {
        startFoundational()
        if (optionalCompleted) return
        optionalMutex.withLock {
            if (optionalCompleted) return
            supervisorScope {
                subsystems.filter { it.scope == StartupSubsystemScope.OPTIONAL }
                    .map { subsystem -> async { runOptional(subsystem) } }
                    .awaitAll()
            }
            optionalCompleted = true
        }
    }

    private suspend fun initializeSecureStore() {
        when (val result = securePreferences.initialize()) {
            SecurePreferencesManager.SecureStoreResult.AVAILABLE ->
                events.record(StartupEvent("secure_preferences", StartupEventOutcome.SUCCEEDED))
            is SecurePreferencesManager.SecureStoreResult.RECOVERED_EMPTY ->
                events.record(StartupEvent(
                    "secure_preferences",
                    StartupEventOutcome.RECOVERED,
                    "${StartupEventStore.SECURE_STORE_RECOVERED}:${result.reason}"
                ))
            is SecurePreferencesManager.SecureStoreResult.UNAVAILABLE ->
                events.record(StartupEvent(
                    "secure_preferences",
                    StartupEventOutcome.RECOVERED,
                    "${StartupEventStore.SECURE_STORE_UNAVAILABLE}:${result.reason}"
                ))
        }
    }

    private suspend fun runFoundational(subsystem: StartupSubsystem) {
        try {
            val result = subsystem.initialize()
            events.record(StartupEvent(subsystem.id, result.outcome, result.code))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            events.record(StartupEvent(subsystem.id, StartupEventOutcome.FAILED_FOUNDATIONAL,
                error::class.java.simpleName))
            throw error
        }
    }

    private suspend fun runOptional(subsystem: StartupSubsystem) {
        try {
            val result = subsystem.initialize()
            events.record(StartupEvent(subsystem.id, result.outcome, result.code))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (subsystem.isExpectedOptionalFailure(error)) {
                events.record(optionalFailure(subsystem, error))
            } else {
                events.record(StartupEvent(
                    subsystem.id,
                    StartupEventOutcome.FAILED_FATAL,
                    error::class.java.simpleName
                ))
                throw error
            }
        }
    }

    private fun optionalFailure(subsystem: StartupSubsystem, error: Exception) = StartupEvent(
        subsystem.id,
        StartupEventOutcome.FAILED_OPTIONAL,
        error::class.java.simpleName
    )
}
