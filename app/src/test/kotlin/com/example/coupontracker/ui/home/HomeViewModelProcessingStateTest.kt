package com.example.coupontracker.ui.home

import com.example.coupontracker.data.local.CouponProcessingSession
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeViewModelProcessingStateTest {
    @Test
    fun `queue count contains only unique live sessions`() {
        val duplicate = session("duplicate", "EXTRACTING").copy(sourceContentHash = "live-hash")
        val display = processingHomeDisplay(
            live = listOf(duplicate, duplicate.copy(sessionId = "duplicate-retry")),
            actionRequired = listOf(session("review", "REVIEW_REQUIRED"))
        )

        assertEquals(listOf("duplicate"), display.live.map { it.sessionId })
        assertEquals(1, display.liveCount)
        assertEquals(1, display.actionRequiredCount)
    }

    @Test
    fun `review and failed history count only as deduplicated attention`() {
        val actions = (0 until 27).map { index ->
            session("review-$index", "REVIEW_REQUIRED").copy(sourceContentHash = "review-$index")
        } + listOf(
            session("failed", "FAILED").copy(sourceContentHash = "failed"),
            session("failed-duplicate", "FAILED").copy(sourceContentHash = "failed")
        )

        val display = processingHomeDisplay(
            live = emptyList(),
            actionRequired = actions
        )

        assertEquals(0, display.liveCount)
        assertEquals(28, display.actionRequiredCount)
        assertEquals(0, HomeCouponLifecyclePolicy.counts(
            CouponLifecyclePartition(emptyList(), emptyList()),
            display.liveCount
        ).inQueue)
    }

    @Test
    fun `switching attention presentation does not alter queue tab count`() {
        val display = processingHomeDisplay(
            live = listOf(session("live", "EXTRACTING")),
            actionRequired = listOf(session("review", "REVIEW_REQUIRED"))
        )
        val before = HomeCouponLifecyclePolicy.counts(
            CouponLifecyclePartition(emptyList(), emptyList()), display.liveCount
        )

        assertEquals(listOf("review"), display.sessions(HomeProcessingListMode.ACTION_REQUIRED).map { it.sessionId })
        assertEquals(listOf("live"), display.sessions(HomeProcessingListMode.LIVE_QUEUE).map { it.sessionId })
        assertEquals(before, HomeCouponLifecyclePolicy.counts(
            CouponLifecyclePartition(emptyList(), emptyList()), display.liveCount
        ))
    }

    private fun session(id: String, status: String) = CouponProcessingSession(
        sessionId = id,
        sourceType = "GALLERY",
        status = status,
        pipelineVersion = "candidate-v2",
        effectiveMode = "AUTHORITATIVE_REVIEW_ONLY"
    )
}
