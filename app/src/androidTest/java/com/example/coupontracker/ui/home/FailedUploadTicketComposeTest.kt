package com.example.coupontracker.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.coupontracker.domain.usecase.FailedUploadKey
import com.example.coupontracker.domain.usecase.FailedUploadPreview
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FailedUploadTicketComposeTest {
    @get:Rule val compose = createComposeRule()

    private val preview = FailedUploadPreview(FailedUploadKey("id", "FAILED", 1, 2), emptyList(), true)
    private val dialog = mutableStateOf<UploadRemoval?>(null)
    private val retry = "Retry"
    private val remove = "Remove"
    private var retried = 0
    private var confirmed = 0

    private fun display(status: String, dark: Boolean, fontScale: Float = 1f) {
        compose.setContent {
            CouponTrackerTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.padding(20.dp)) {
                            CandidateSessionCard(
                                session = CandidateSessionUiModel("id", null, status, 1, 0),
                                onOpen = { error("No draft") },
                                onRetry = { retried++ },
                                onRemove = { dialog.value = UploadRemoval.Confirm(preview) },
                                pending = dialog.value != null,
                            )
                        }
                    }
                    UploadRemovalDialog(dialog.value, { dialog.value = null }) {
                        confirmed++
                        dialog.value = UploadRemoval.Pending
                    }
                }
            }
        }
    }

    @Test fun darkTicketOffersRetryBeforeRemoveAndRequiresConfirmation() {
        display("FAILED", dark = true)
        compose.onNodeWithText("Extraction failed").assertIsDisplayed()
        val first = compose.onNodeWithText(retry).assertIsDisplayed()
        val second = compose.onNodeWithText(remove).assertIsDisplayed()
        assertTrue(first.fetchSemanticsNode().boundsInRoot.right <= second.fetchSemanticsNode().boundsInRoot.left)
        first.performClick()
        second.performClick()
        compose.onNodeWithText("Remove this upload?").assertIsDisplayed()
        compose.onNodeWithText("Other uploads", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(1, retried); assertEquals(0, confirmed) }
        second.performClick()
        compose.onNode(hasText(remove) and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(1, confirmed) }
        first.assertIsNotEnabled()
        second.assertIsNotEnabled()
    }

    @Test fun noDraftTicketKeepsBothActionsVisibleInLargeText() {
        display("REVIEW_REQUIRED", dark = true, fontScale = 1.8f)
        compose.onNodeWithText("Couldn’t read a complete coupon").assertIsDisplayed()
        compose.onNodeWithText(retry).assertIsDisplayed()
        compose.onNodeWithText(remove).assertIsDisplayed()
    }

    @Test fun lightTicketAllowsRetryingOnlyTheFailedCleanup() {
        display("FAILED", dark = false)
        compose.onNodeWithText(retry).assertIsDisplayed()
        compose.onNodeWithText(remove).assertIsDisplayed()
        compose.runOnIdle { dialog.value = UploadRemoval.Changed }
        compose.onNodeWithText("This upload changed", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle { dialog.value = UploadRemoval.Cleanup(preview) }
        compose.onNodeWithText("Some private files", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Retry cleanup").performClick()
        compose.runOnIdle { assertEquals(1, confirmed); assertEquals(0, retried) }
    }

    @Test fun loadingOrEditableDraftNeverExposesRemove() {
        val loading = mutableStateOf(true)
        compose.setContent {
            CouponTrackerTheme {
                CandidateSessionCard(
                    CandidateSessionUiModel("test", null, "REVIEW_REQUIRED", 0, if (loading.value) 0 else 1),
                    loading = loading.value, onRetry = {}, onOpen = {}, onRemove = {},
                )
            }
        }
        compose.onNodeWithText(remove).assertDoesNotExist()
        compose.runOnIdle { loading.value = false }
        compose.onNodeWithText("Open coupon").assertIsDisplayed()
        compose.onNodeWithText(remove).assertDoesNotExist()
    }
}
