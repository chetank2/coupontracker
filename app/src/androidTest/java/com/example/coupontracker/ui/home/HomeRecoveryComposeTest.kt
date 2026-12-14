package com.example.coupontracker.ui.home

import androidx.compose.ui.test.junit4.createComposeRule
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
    fun actionRequiredBannerProvidesViewUploadsAction() {
        var clicked = false
        composeRule.setContent {
            CouponTrackerTheme {
                HomeBannerCard(
                    banner = HomeBanner(
                        kind = HomeBannerKind.PROCESSING_ACTION_REQUIRED,
                        message = "Uploads need attention",
                        dismissible = true
                    ),
                    onViewUploads = { clicked = true },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("View uploads").assertExists().performClick()
        composeRule.runOnIdle { assertTrue(clicked) }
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
