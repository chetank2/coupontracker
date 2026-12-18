package com.example.coupontracker.ui.home

import com.example.coupontracker.data.local.CouponProcessingSession
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeViewModelProcessingStateTest {
    @Test
    fun separatePendingAreaKeepsItsSourceAndRevisionUntilSettlement() {
        val upload = session("saved", "REVIEW_REQUIRED").copy(
            layoutRevision = 2, sourceUri = "source", persistedCouponCount = 1, reviewCandidateCount = 1
        )
        val card = processingHomeDisplay(emptyList(), listOf(upload)).single()
        assertEquals(2, card.layoutRevision)
        assertEquals("source", card.sourceUri)
        val completed = upload.copy(status = "COMPLETED", reviewCandidateCount = 0)
        assertEquals(emptyList<CandidateSessionUiModel>(), processingHomeDisplay(emptyList(), listOf(completed)))
    }

    @Test
    fun threeActionableUploadsCountWithoutLiveWork() {
        val queue = processingHomeDisplay(emptyList(), listOf(
            session("review", "REVIEW_REQUIRED"), session("failed", "FAILED"), session("other", "REVIEW_REQUIRED")
        ))
        assertEquals(listOf("review", "failed", "other"), queue.map { it.sessionId })
        assertEquals(3, HomeCouponLifecyclePolicy.counts(
            CouponLifecyclePartition(emptyList(), emptyList()), queue.size
        ).inQueue)
    }

    @Test
    fun newestHashWinsAcrossBothFlowsAndNullHashesUseSessionId() {
        val live = session("live", "EXTRACTING").copy(sourceContentHash = "same")
        val latest = session("review", "REVIEW_REQUIRED").copy(sourceContentHash = "same", updatedAt = 2)
        val retry = session("retry", "FAILED")
        val other = session("other", "ACCEPTED")
        assertEquals(listOf("review", "other", "retry"), processingHomeDisplay(
            listOf(live, other), listOf(latest, retry, retry)
        ).map { it.sessionId })
        assertEquals(listOf("live"), processingHomeDisplay(
            listOf(live.copy(updatedAt = 3)), listOf(latest)
        ).map { it.sessionId })
    }

    @Test
    fun liveOnlyQueueStillDeduplicates() {
        val live = session("one", "EXTRACTING").copy(sourceContentHash = "upload")
        val duplicate = live.copy(sessionId = "two", createdAt = 2)
        assertEquals(listOf("two"), processingHomeDisplay(listOf(live, duplicate), emptyList()).map { it.sessionId })
    }

    @Test
    fun savedDismissedAndNonAuthoritativeUploadsDisappear() {
        val review = session("review", "REVIEW_REQUIRED")
        assertEquals(1, processingHomeDisplay(emptyList(), listOf(review)).size)
        val hidden = listOf(
            review.copy(status = "SAVED"), review.copy(homeDismissedAt = 2),
            review.copy(effectiveMode = "SHADOW"), review.copy(pipelineVersion = "legacy")
        )
        assertEquals(0, processingHomeDisplay(emptyList(), hidden).size)
        assertEquals(0, processingHomeDisplay(emptyList(), emptyList()).size)
    }

    private fun session(id: String, status: String) = CouponProcessingSession(
        sessionId = id,
        sourceType = "GALLERY",
        status = status,
        pipelineVersion = "candidate-v2",
        effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
        createdAt = 1,
        updatedAt = 1,
    )
}
