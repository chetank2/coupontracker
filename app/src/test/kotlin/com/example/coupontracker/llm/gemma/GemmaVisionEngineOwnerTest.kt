package com.example.coupontracker.llm.gemma

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class GemmaVisionEngineOwnerTest {
    @Test
    fun `timeout disposes shared engine and next use creates a fresh engine`() = runTest {
        val created = AtomicInteger()
        val closed = mutableListOf<Int>()
        val incidents = mutableListOf<GemmaVisionRecoveryIncident>()
        val owner = owner(created, closed)

        runCatching {
            owner.use(64, incidents::add) { throw TimeoutException("bounded timeout") }
        }
        val nextEngine = owner.use(64, incidents::add) { it as Int }

        assertEquals(listOf(GemmaVisionRecoveryIncident.TIMEOUT), incidents)
        assertEquals(listOf(1), closed)
        assertEquals(2, nextEngine)
        assertTrue(owner.isReady)
    }

    @Test
    fun `cancellation also disposes shared engine without retrying request`() = runTest {
        val created = AtomicInteger()
        val closed = mutableListOf<Int>()
        var attempts = 0
        val owner = owner(created, closed)

        val failure = runCatching {
            owner.use(64, onRecoveryRequired = {}) {
                attempts++
                throw CancellationException("cancelled")
            }
        }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertEquals(1, attempts)
        assertEquals(listOf(1), closed)
        assertFalse(owner.isReady)
    }

    @Test
    fun `changing engine context capacity replaces the native engine once`() = runTest {
        val createdBudgets = mutableListOf<Int>()
        val closed = mutableListOf<Int>()
        val owner = GemmaVisionEngineOwner(
            create = { budget -> createdBudgets += budget; budget },
            close = { closed += it as Int }
        )

        owner.use(64, {}) { }
        owner.use(64, {}) { }
        owner.use(1280, {}) { }

        assertEquals(listOf(64, 1280), createdBudgets)
        assertEquals(listOf(64), closed)
    }

    @Test
    fun `concurrent recovery callers coalesce on one fresh health check`() = runTest {
        val created = AtomicInteger()
        val closed = mutableListOf<Int>()
        val required = AtomicBoolean(true)
        val healthChecks = AtomicInteger()
        val owner = owner(created, closed)

        coroutineScope {
            List(4) {
                async(Dispatchers.Default) {
                    owner.recoverOnce(
                        contextCapacityTokens = 64,
                        recoveryRequired = required::get,
                        onSuccess = { required.set(false) },
                        onFailure = { error("unexpected recovery failure: $it") },
                        healthCheck = {
                            healthChecks.incrementAndGet()
                            Thread.sleep(25)
                        }
                    )
                }
            }.awaitAll()
        }

        assertEquals(1, created.get())
        assertEquals(1, healthChecks.get())
        assertTrue(owner.isReady)
    }

    @Test
    fun `failed recovery disposes fresh engine and does not loop`() = runTest {
        val created = AtomicInteger()
        val closed = mutableListOf<Int>()
        val required = AtomicBoolean(true)
        val failures = AtomicInteger()
        val owner = owner(created, closed)

        owner.recoverOnce(
            contextCapacityTokens = 64,
            recoveryRequired = required::get,
            onSuccess = { error("unexpected success") },
            onFailure = {
                failures.incrementAndGet()
                required.set(false)
            },
            healthCheck = { throw IllegalStateException("incompatible") }
        )
        owner.recoverOnce(
            contextCapacityTokens = 64,
            recoveryRequired = required::get,
            onSuccess = {},
            onFailure = {},
            healthCheck = { error("must not run") }
        )

        assertEquals(1, created.get())
        assertEquals(1, failures.get())
        assertEquals(listOf(1), closed)
        assertFalse(owner.isReady)
    }

    private fun owner(
        created: AtomicInteger,
        closed: MutableList<Int>
    ) = GemmaVisionEngineOwner(
        create = { _ -> created.incrementAndGet() },
        close = { closed += it as Int }
    )
}
