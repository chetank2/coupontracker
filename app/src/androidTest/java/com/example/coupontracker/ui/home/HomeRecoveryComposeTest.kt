package com.example.coupontracker.ui.home

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import com.example.coupontracker.ui.theme.BrandType
import org.junit.Assert.assertEquals
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.data.processing.CandidateSourceArtifact
import com.example.coupontracker.domain.usecase.RemainingArea
import com.example.coupontracker.extraction.candidate.PixelBounds
import java.io.File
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
    fun vaultSectionHeadingsHaveOneGutterAndMatchingType() {
        composeRule.setContent {
            CouponTrackerTheme {
                Column {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        VaultCouponHeading("Saved coupons", "Date added") {}
                        QueueHeading(2)
                        VaultStateHeading("Coupon history", "Past coupons")
                    }
                    VaultSearchResultsHeading(2, true, false) {}
                }
            }
        }
        for (label in listOf("Saved coupons", "2 items in queue", "Coupon history", "2 matching coupons")) {
            val layout = mutableListOf<TextLayoutResult>()
            val node = composeRule.onNodeWithText(label, useUnmergedTree = true)
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            val style = layout.single().layoutInput.style
            assertEquals(label, BrandType.Heading.fontSize, style.fontSize)
            assertEquals(label, BrandType.Heading.fontFamily, style.fontFamily)
            assertEquals(label, BrandType.Heading.fontWeight, style.fontWeight)
            assertEquals(label, with(composeRule.density) { 20.dp.roundToPx().toFloat() },
                node.fetchSemanticsNode().boundsInRoot.left, 1f)
        }
    }

    @Test
    fun remainingAreaRequiresExplicitConfirmation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("preview", ".png", context.cacheDir)
        val image = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            val uri = Uri.fromFile(file).toString()
            val source = mutableStateOf(uri + ".missing")
            var skips = 0
            composeRule.setContent {
                CouponTrackerTheme {
                    val area = RemainingArea(
                        "s", 0, "panel", CandidateSourceArtifact(
                            source.value, source.value, 100, 200, 0, "hash", 1, "TEST", 1.0
                        ), PixelBounds(5, 10, 95, 80), mapOf("ticket" to (1L to PixelBounds(5, 100, 95, 190)))
                    )
                    CandidateSessionCard(
                        CandidateSessionUiModel("s", source.value, "REVIEW_REQUIRED", 0, 0),
                        onOpen = { error("no draft") }, onRetry = { error("no retry") }, area = area,
                        onSkip = { check(it == area); skips++ }
                    )
                }
            }
            val checkArea = composeRule.onNodeWithText("Check remaining area")
            val skip = composeRule.onNodeWithText("Skip this area")
            checkArea.performClick()
            skip.assertIsNotEnabled()
            composeRule.onNodeWithText("Cancel").performClick()
            composeRule.runOnIdle { check(skips == 0); source.value = uri }
            checkArea.performClick()
            composeRule.waitUntil(10_000) { SemanticsProperties.Disabled !in skip.fetchSemanticsNode().config }
            composeRule.onNodeWithText("Cancel").performClick()
            composeRule.runOnIdle { check(skips == 0) }
            checkArea.performClick()
            composeRule.waitUntil(10_000) { SemanticsProperties.Disabled !in skip.fetchSemanticsNode().config }
            skip.performClick()
            composeRule.runOnIdle { check(skips == 1) }
        } finally {
            image.recycle()
            file.delete()
        }
    }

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
