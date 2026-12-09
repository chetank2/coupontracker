package com.example.coupontracker.ui.home

import com.example.coupontracker.data.local.CouponProcessingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessingHomePolicyTest {
    @Test
    fun `only authoritative active work is live`() {
        assertEquals(ProcessingHomeClassification.LIVE, classify("EXTRACTING"))
        assertEquals(ProcessingHomeClassification.HIDDEN, classify("EXTRACTING", "SHADOW"))
        assertEquals(ProcessingHomeClassification.HIDDEN, classify("COMPLETED"))
    }

    @Test
    fun `review and failure require action until dismissed`() {
        assertEquals(ProcessingHomeClassification.ACTION_REQUIRED, classify("REVIEW_REQUIRED"))
        assertEquals(ProcessingHomeClassification.ACTION_REQUIRED, classify("FAILED"))
        assertEquals(ProcessingHomeClassification.HIDDEN, classify("FAILED", dismissedAt = 9L))
    }

    @Test
    fun `session lists deduplicate without mixing lifecycle classes`() {
        val duplicate = session("duplicate", "EXTRACTING").copy(createdAt = 2L, updatedAt = 2L)
        val live = session("live", "PROPOSING").copy(createdAt = 1L, updatedAt = 1L)
        val review = session("review", "REVIEW_REQUIRED")

        assertEquals(
            listOf("duplicate", "live"),
            ProcessingHomePolicy.uniqueSessions(listOf(duplicate, live, duplicate))
                .map { it.sessionId }
        )
        assertEquals(
            listOf("review"),
            ProcessingHomePolicy.uniqueSessions(listOf(review, review)).map { it.sessionId }
        )
    }

    @Test
    fun `active sessions expose status only`() {
        ProcessingHomePolicy.liveStatuses.forEach { status ->
            assertTrue(ProcessingHomePolicy.actions(status, 0, hasSource = true).isEmpty())
        }
    }

    @Test
    fun `ready review exposes review and optional crop`() {
        val withoutSource = ProcessingHomePolicy.actions("REVIEW_REQUIRED", 1, hasSource = false)
        val withSource = ProcessingHomePolicy.actions("REVIEW_REQUIRED", 1, hasSource = true)

        assertEquals(setOf(ProcessingHomeAction.REVIEW), withoutSource)
        assertEquals(setOf(ProcessingHomeAction.REVIEW, ProcessingHomeAction.CROP), withSource)
        assertFalse(ProcessingHomeAction.RETRY in withSource)
    }

    @Test
    fun `unresolved review and failure expose retry and optional crop`() {
        listOf("REVIEW_REQUIRED", "FAILED").forEach { status ->
            assertEquals(
                setOf(ProcessingHomeAction.RETRY),
                ProcessingHomePolicy.actions(status, 0, hasSource = false)
            )
            assertEquals(
                setOf(ProcessingHomeAction.RETRY, ProcessingHomeAction.CROP),
                ProcessingHomePolicy.actions(status, 0, hasSource = true)
            )
        }
    }

    private fun session(id: String, status: String) = CouponProcessingSession(
        sessionId = id,
        sourceType = "GALLERY",
        status = status,
        pipelineVersion = "candidate-v2",
        effectiveMode = "AUTHORITATIVE_REVIEW_ONLY"
    )

    private fun classify(
        status: String,
        mode: String = "AUTHORITATIVE_REVIEW_ONLY",
        dismissedAt: Long? = null
    ) = ProcessingHomePolicy.classify(
        CouponProcessingSession(
            sessionId = status,
            sourceType = "GALLERY",
            status = status,
            pipelineVersion = "candidate-v2",
            effectiveMode = mode,
            homeDismissedAt = dismissedAt
        )
    )
}
