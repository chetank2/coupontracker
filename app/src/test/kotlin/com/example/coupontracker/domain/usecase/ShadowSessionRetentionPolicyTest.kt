package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.ShadowSessionRetentionRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ShadowSessionRetentionPolicyTest {
    private val now = 1_000_000_000L

    @Test
    fun `retains newest one hundred and selects only safely aged rows`() {
        val newest = (0 until 100).map { index ->
            row("new-$index", "COMPLETED", now - 4 * DAY_MS, updatedAt = now - index)
        }
        val oldTerminal = row("old-terminal", "COMPLETED", now - 4 * DAY_MS)
        val staleNonterminal = row("stale", "EXTRACTING", null, now - 31 * MINUTE_MS)
        val liveNonterminal = row(
            "live",
            "EXTRACTING",
            null,
            now - 31 * MINUTE_MS,
            liveLeases = 1
        )

        val selected = ShadowSessionRetentionPolicy.select(
            newest + oldTerminal + staleNonterminal + liveNonterminal,
            now
        )

        assertEquals(setOf("old-terminal", "stale"), selected.toSet())
        assertFalse("live" in selected)
    }

    @Test
    fun `linked candidates are never retention targets`() {
        val rows = (0 until 100).map { row("new-$it", "COMPLETED", now - 4 * DAY_MS) } +
            row("linked", "COMPLETED", now - 4 * DAY_MS, selectedLinks = 1)

        assertFalse("linked" in ShadowSessionRetentionPolicy.select(rows, now))
    }

    @Test
    fun `target identity is canonical and length delimited`() {
        val first = ShadowTargetIdentity.sorted(listOf("b", "a", "a"))
        val second = ShadowTargetIdentity.sorted(listOf("ab", ""))

        assertEquals(listOf("a", "b"), first)
        assertFalse(ShadowTargetIdentity.digest(first) == ShadowTargetIdentity.digest(second))
    }

    private fun row(
        id: String,
        status: String,
        completedAt: Long?,
        updatedAt: Long = completedAt ?: now,
        liveLeases: Int = 0,
        selectedLinks: Int = 0
    ) = ShadowSessionRetentionRow(
        session = CouponProcessingSession(
            sessionId = id,
            sourceType = "GALLERY",
            status = status,
            effectiveMode = "SHADOW",
            completedAt = completedAt,
            createdAt = updatedAt,
            updatedAt = updatedAt
        ),
        candidateCount = 1,
        selectedCouponLinkCount = selectedLinks,
        liveLeaseCount = liveLeases
    )

    private companion object {
        const val MINUTE_MS = 60_000L
        const val DAY_MS = 24 * 60 * MINUTE_MS
    }
}
