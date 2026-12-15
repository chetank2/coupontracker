package com.example.coupontracker.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.example.coupontracker.data.local.CouponProcessingSession
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeRecoveryComposeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun threeActionableUploadsOpenDirectlyInQueue() {
        val uploads = listOf("REVIEW_REQUIRED", "FAILED", "REVIEW_REQUIRED").mapIndexed { index, status ->
            CouponProcessingSession(
                sessionId = "session-$index", sourceType = "GALLERY", status = status,
                pipelineVersion = "candidate-v2", effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
                readyCandidateCount = if (index == 0) 1 else 0,
            )
        }
        val queue = processingHomeDisplay(emptyList(), uploads)
        val counts = HomeCouponLifecyclePolicy.counts(CouponLifecyclePartition(emptyList(), emptyList()), queue.size)
        val tab = mutableStateOf(HomeLifecycleTab.ACTIVE)
        var opened = false
        var retried = false
        composeRule.setContent {
            CouponTrackerTheme {
                Column {
                    HomeLifecycleTabs(tab.value, counts) { tab.value = it }
                    HomeBannerPolicy.select(null, null, emptySet())?.let { HomeBannerCard(it) {} }
                    if (tab.value == HomeLifecycleTab.IN_QUEUE) {
                        QueueHeading(counts.inQueue)
                        queue.forEach { session ->
                            CandidateSessionCard(
                                session,
                                onOpen = { opened = session.sessionId == "session-0" },
                                onRetry = { retried = true }
                            )
                        }
                    }
                }
            }
        }
        composeRule.onNodeWithText("View uploads").assertDoesNotExist()
        composeRule.onNodeWithText("In queue 3").performClick()
        composeRule.onNodeWithText("3 items in queue").assertExists()
        composeRule.onNodeWithText("Needs attention", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Extraction failed").assertExists()
        composeRule.onNodeWithText("Couldn’t read a complete coupon").assertExists()
        composeRule.onNodeWithText("Open coupon").performClick()
        composeRule.onAllNodesWithText("Retry")[0].performClick()
        composeRule.runOnIdle { assertTrue(opened && retried) }
    }

    @Test
    fun startupNoticeCanStillBeDismissed() {
        var dismissed = false
        composeRule.setContent {
            CouponTrackerTheme {
                HomeBannerCard(HomeBanner(HomeBannerKind.STARTUP_NOTICE, "Notice", true)) { dismissed = true }
            }
        }
        composeRule.onNodeWithContentDescription("Dismiss message").performClick()
        composeRule.runOnIdle { assertTrue(dismissed) }
    }

    @Test
    fun everyLiveSessionHasStatusAndNoDraftOrRecoveryAction() {
        val status = mutableStateOf("ACCEPTED")
        composeRule.setContent {
            CouponTrackerTheme {
                CandidateSessionCard(
                    CandidateSessionUiModel("live", null, status.value, 0, 0),
                    onOpen = { error("Live work cannot open a draft") },
                    onRetry = { error("Live work cannot retry") },
                )
            }
        }
        for (value in ProcessingHomePolicy.liveStatuses) {
            composeRule.runOnIdle { status.value = value }
            val label = if (value == "AWAITING_LAYOUT") "Finding coupon region" else "Extracting coupon"
            composeRule.onNodeWithText(label).assertExists()
            listOf("Open coupon", "Retry", "Code ••••••", "No code").forEach {
                composeRule.onNodeWithText(it).assertDoesNotExist()
            }
        }
    }

    @Test
    fun activeCardShowsStatusWithoutActions() {
        renderCard(status = "EXTRACTING", readyCandidateCount = 0, sourceUri = "content://fixture")

        composeRule.onNodeWithText("Extracting coupon").assertExists()
        listOf("Review", "Open coupon", "Retry", "Crop").forEach {
            composeRule.onNodeWithText(it).assertDoesNotExist()
        }
    }

    @Test
    fun readyCardExposesOnlyPolicyActions() {
        var opened = false
        renderCard(status = "REVIEW_REQUIRED", readyCandidateCount = 1, sourceUri = "content://fixture") {
            opened = true
        }
        composeRule.onNodeWithText("Open coupon").assertExists().performClick()
        composeRule.runOnIdle { assertTrue(opened) }
        composeRule.onNodeWithText("Review").assertDoesNotExist()
        composeRule.onNodeWithText("Crop").assertDoesNotExist()
        composeRule.onNodeWithText("Retry").assertDoesNotExist()
        composeRule.onNodeWithText("Dismiss").assertDoesNotExist()
    }

    @Test
    fun unresolvedCardExposesOnlyPolicyActions() {
        renderCard(status = "REVIEW_REQUIRED", readyCandidateCount = 0, sourceUri = "content://fixture")
        composeRule.onNodeWithText("Open coupon").assertDoesNotExist()
        composeRule.onNodeWithText("Retry").assertExists()
        composeRule.onNodeWithText("Crop").assertDoesNotExist()
        composeRule.onNodeWithText("Review").assertDoesNotExist()
        composeRule.onNodeWithText("Dismiss").assertDoesNotExist()
    }

    private fun renderCard(status: String, readyCandidateCount: Int, sourceUri: String?, onOpen: () -> Unit = {}) {
        composeRule.setContent {
            CouponTrackerTheme {
                CandidateSessionCard(
                    session = CandidateSessionUiModel(
                        sessionId = "session",
                        sourceUri = sourceUri,
                        status = status,
                        layoutRevision = 0,
                        readyCandidateCount = readyCandidateCount
                    ),
                    onOpen = onOpen,
                    onRetry = {},
                )
            }
        }
    }
}
