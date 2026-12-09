package com.example.coupontracker.runtime

import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.domain.usecase.ReconcileStalePreDurabilitySessionsUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppStartupCoordinatorTest {
    @Test fun `concurrent startup is single flight and optional failures do not skip peers`() =
        runBlocking {
            val preferences = preferences(SecurePreferencesManager.SecureStoreResult.RECOVERED_EMPTY(
                SecurePreferencesManager.SecureStoreRecoveryReason.CRYPTO_CORRUPTION
            ))
            val successCalls = AtomicInteger()
            val success = subsystem("success") { successCalls.incrementAndGet(); StartupSubsystemResult() }
            val failed = subsystem("failed", expected = { it is IOException }) {
                throw IOException("offline")
            }
            val events = StartupEventStore()
            val coordinator = AppStartupCoordinator(preferences, setOf(success, failed), events)

            coroutineScope { List(8) { async { coordinator.start() } }.awaitAll() }

            assertEquals(1, successCalls.get())
            assertEquals(1, events.events.value.count { it.subsystem == "success" })
            assertEquals(1, events.events.value.count { it.subsystem == "failed" })
            assertTrue(events.recoverableNotice() != null)
        }

    @Test fun `foundational and unexpected optional failures remain observable`() = runBlocking {
        val foundational = subsystem("database", StartupSubsystemScope.FOUNDATIONAL) {
            throw IllegalArgumentException("broken schema")
        }
        val unexpected = subsystem("unexpected") { throw IllegalArgumentException("bug") }

        val foundationalFailure = runCatching {
            AppStartupCoordinator(preferences(), setOf(foundational), StartupEventStore()).start()
        }.exceptionOrNull()
        val optionalEvents = StartupEventStore()
        val optionalFailure = runCatching {
            AppStartupCoordinator(preferences(), setOf(unexpected), optionalEvents).start()
        }.exceptionOrNull()

        assertTrue(foundationalFailure is IllegalArgumentException)
        assertTrue(optionalFailure is IllegalArgumentException)
        assertEquals(
            StartupEventOutcome.FAILED_FATAL,
            optionalEvents.events.value.single { it.subsystem == "unexpected" }.outcome
        )
    }

    @Test fun `retraining accepts only its typed availability failure`() {
        val subsystem = RetrainingStartupSubsystem(mockk(), mockk())

        assertTrue(subsystem.isExpectedOptionalFailure(
            RetrainingAvailabilityException(SecurityException("scheduler unavailable"))
        ))
        assertTrue(!subsystem.isExpectedOptionalFailure(IllegalStateException("programming error")))
    }

    @Test fun `candidate pre durability recovery runs during optional startup`() = runBlocking {
        val dao = mockk<CouponProcessingSessionDao>()
        coEvery { dao.reconcileStalePreDurabilitySessions(any(), any()) } returns 2
        val subsystem = CandidatePreDurabilityStartupSubsystem(
            ReconcileStalePreDurabilitySessionsUseCase(dao)
        )

        subsystem.initialize()

        assertEquals("candidate_pre_durability_recovery", subsystem.id)
        assertEquals(StartupSubsystemScope.OPTIONAL, subsystem.scope)
        coVerify(exactly = 1) { dao.reconcileStalePreDurabilitySessions(any(), any()) }
    }

    @Test fun `application completes foundational startup before launching optional work`() {
        val source = File(
            "src/main/kotlin/com/example/coupontracker/CouponTrackerApplication.kt"
        ).readText()

        val foundational = source.indexOf("runBlocking { startupCoordinator.startFoundational() }")
        val optional = source.indexOf("startupScope.launch { startupCoordinator.startOptional() }")
        assertTrue(foundational >= 0)
        assertTrue(optional > foundational)
        assertTrue("Application must not broadly swallow foundational failure", "catch (" !in source)
    }

    @Test fun `concurrent event recording retains every event`() = runBlocking {
        val store = StartupEventStore()

        coroutineScope {
            List(100) { index ->
                async { store.record(StartupEvent("event-$index", StartupEventOutcome.SUCCEEDED)) }
            }.awaitAll()
        }

        assertEquals(100, store.events.value.size)
        assertEquals(100, store.events.value.map { it.subsystem }.toSet().size)
    }

    private fun preferences(
        result: SecurePreferencesManager.SecureStoreResult =
            SecurePreferencesManager.SecureStoreResult.AVAILABLE
    ): SecurePreferencesManager = mockk {
        every { initialize() } returns result
    }

    private fun subsystem(
        name: String,
        scope: StartupSubsystemScope = StartupSubsystemScope.OPTIONAL,
        expected: (Exception) -> Boolean = { false },
        block: suspend () -> StartupSubsystemResult
    ) = object : StartupSubsystem {
        override val id = name
        override val scope = scope
        override suspend fun initialize() = block()
        override fun isExpectedOptionalFailure(error: Exception) = expected(error)
    }
}
