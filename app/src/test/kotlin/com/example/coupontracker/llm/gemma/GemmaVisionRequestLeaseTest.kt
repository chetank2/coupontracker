package com.example.coupontracker.llm.gemma

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class GemmaVisionRequestLeaseTest {
    @Test
    fun `deadline settlement cleans once and rejects late callback`() = runTest {
        val cleanups = AtomicInteger()
        val lease = GemmaVisionRequestLease<String>(42L, 7L, cleanups::incrementAndGet)

        assertTrue(lease.fail(42L, 7L, IllegalStateException("deadline")))
        assertFalse(lease.complete(42L, 7L, "late"))
        assertFalse(lease.fail(42L, 7L, IllegalStateException("duplicate")))
        assertEquals(1, cleanups.get())
    }

    @Test
    fun `stale process generation cannot settle current request`() = runTest {
        val cleanups = AtomicInteger()
        val lease = GemmaVisionRequestLease<String>(42L, 8L, cleanups::incrementAndGet)

        assertFalse(lease.complete(42L, 7L, "stale"))
        assertTrue(lease.complete(42L, 8L, "current"))
        assertEquals("current", lease.await())
        assertEquals(1, cleanups.get())
    }

    @Test
    fun `service death settles once and rejects its late success`() = runTest {
        val cleanups = AtomicInteger()
        val lease = GemmaVisionRequestLease<String>(9L, 3L, cleanups::incrementAndGet)

        assertTrue(lease.fail(9L, 3L, GemmaVisionServiceDiedException()))
        assertFalse(lease.complete(9L, 3L, "late response"))
        assertEquals(1, cleanups.get())
    }

    @Test
    fun `wrong request id cannot settle lease`() = runTest {
        val lease = GemmaVisionRequestLease<String>(42L, 8L)

        assertFalse(lease.complete(41L, 8L, "wrong"))
        assertTrue(lease.complete(42L, 8L, "right"))
        assertEquals("right", lease.await())
    }
}
