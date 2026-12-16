package com.example.coupontracker.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.CandidateFieldReview
import com.example.coupontracker.domain.usecase.CandidateReviewFields
import com.example.coupontracker.domain.usecase.FieldReviewLabel
import com.example.coupontracker.domain.usecase.ReviewField
import com.example.coupontracker.ui.home.CandidateSessionCard
import com.example.coupontracker.ui.home.CandidateSessionUiModel
import com.example.coupontracker.ui.home.ProcessingHomePolicy
import com.example.coupontracker.ui.screen.CouponReadingScreen
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
@SdkSuppress(minSdkVersion = 26)
class CouponExtractionComposeTest {
    private val motion = object : MotionDurationScale {
        override var scaleFactor by mutableFloatStateOf(1f)
    }
    @get:Rule val compose = createComposeRule(effectContext = motion)

    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
    private val frame get() = compose.onNodeWithTag("frame")

    private fun capture(name: String? = null): Bitmap {
        val image = frame.captureToImage().asAndroidBitmap()
        if (name != null) {
            val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            File(dir, "shimmer-$name.png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        return image
    }

    @Test fun editableStoreAndOfferReadingsRequireExplicitTaps() {
        val offer = "Weekend travel essentials with complimentary delivery on the entire collection"
        fun suggestion(role: ReviewField, value: String? = null) =
            CandidateFieldReview(role, FieldReviewLabel.CHECK_THIS, null, "CONFIRM_CROP_READING", value)
        val hints = CandidateReviewFields(
            suggestion(ReviewField.STORE, "Luna"), suggestion(ReviewField.OFFER, offer),
            suggestion(ReviewField.EXPIRY), suggestion(ReviewField.CODE), CandidateCodeReviewClass.Unreadable, false
        )
        var fields by mutableStateOf<CandidateReviewFields?>(null)
        var saving by mutableStateOf(false)
        var store by mutableStateOf("")
        var description by mutableStateOf("")
        compose.setContent {
            CouponTrackerTheme {
                UnifiedCouponForm(
                    store, { store = it }, description, { description = it }, "", {}, "", {}, "", {},
                    null, { error("A reading must never save") }, isSaving = saving, reviewFields = fields,
                    onUseStoreReading = { store = it }, onUseOfferReading = { description = it },
                    stackedFields = true, modifier = Modifier.width(280.dp)
                )
            }
        }
        val storeAction = compose.onNodeWithText("Use reading · Luna")
        val offerAction = compose.onNodeWithText("Use reading · $offer")
        storeAction.assertDoesNotExist()
        compose.runOnIdle {
            fields = hints
            saving = true
        }
        offerAction.assertDoesNotExist()
        compose.runOnIdle {
            saving = false
            store = "Typed"
        }
        storeAction.assertDoesNotExist()
        offerAction.performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("Typed", store)
            assertEquals(offer, description)
            store = ""
        }
        offerAction.assertDoesNotExist()
        storeAction.performScrollTo().performClick()
        storeAction.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals("Luna", store)
            store = ""
            fields = hints.copy(store = hints.store.copy(label = FieldReviewLabel.STRONG_MATCH))
        }
        storeAction.assertDoesNotExist()
    }

    @Test fun lightCycle() = cycle(false)
    @Test fun darkCycle() = cycle(true)

    private fun cycle(dark: Boolean) {
        val theme = if (dark) "dark" else "light"
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CouponTrackerTheme(darkTheme = dark) {
                Box(Modifier.testTag("frame").width(356.dp).background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                    CandidateSessionCard(
                        CandidateSessionUiModel("test", null, "EXTRACTING", 0, 0),
                        onOpen = { error("Unexpected open") }, onRetry = { error("Unexpected retry") },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onAllNodes(polite).assertCountEquals(1)
        compose.onNodeWithText("Extracting coupon").assertIsDisplayed()
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        compose.onAllNodes(hasTextExactly("Extracting coupon").not() and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).assertCountEquals(0)

        val first = capture("$theme-00")
        val pixels = IntArray(first.width * first.height)
        val sample = IntArray(pixels.size)
        val changed = BooleanArray(pixels.size)
        first.getPixels(pixels, 0, first.width, 0, 0, first.width, first.height)
        // 32 equally spaced frames form one cycle, excluding the repeated end frame.
        for (index in 1..31) {
            compose.mainClock.advanceTimeBy(48)
            val current = capture("$theme-${index.toString().padStart(2, '0')}")
            current.getPixels(sample, 0, first.width, 0, 0, first.width, first.height)
            for (i in pixels.indices) if (pixels[i] != sample[i]) changed[i] = true
        }
        compose.mainClock.advanceTimeBy(48)
        assertTrue("Cycle returns to its starting point", first.sameAs(capture()))

        // Every changed pixel must be inside a field. The artwork, holes and caption stay still.
        val density = compose.density.density
        val contentWidth = first.width / density - 68f
        val counts = IntArray(5)
        for (i in changed.indices) {
            if (!changed[i]) continue
            val x = ((i % first.width) / density - 34f) / contentWidth
            val y = (i / first.width) / density - 16f
            val field = when {
                y in 19f..39f && x in -0.01f..0.39f -> 0
                y in 13f..45f && x in 0.72f..1.01f -> 1
                y in 56f..90f && x in -0.01f..0.62f -> 2
                y in 106f..124f && x in -0.01f..0.77f -> 3
                y in 171f..193f && x in 0.27f..0.73f -> 4
                else -> error("Unexpected motion at x=$x y=$y")
            }
            counts[field]++
        }
        counts.forEachIndexed { index, n -> assertTrue("Motion in field $index", n > 100) }
    }

    private fun compareFrames(moving: Boolean) {
        compose.mainClock.advanceTimeBy(80)
        val first = capture()
        compose.mainClock.advanceTimeBy(512)
        assertEquals("Same rendering at different phases", !moving, first.sameAs(capture()))
    }

    @Test
    fun reducedMotionAndInactiveScreenFreezeWithoutChangingActions() {
        var status by mutableStateOf("EXTRACTING")
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CouponTrackerTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides owner,
                    LocalDensity provides Density(LocalDensity.current.density, 1.6f),
                ) {
                    Box(Modifier.testTag("frame").width(315.dp).background(MaterialTheme.colorScheme.background)) {
                        if (status == "SAVED") {
                            CouponCard(
                                CouponCardModel("Atlas", 'A', null, "30% off", "DEMO", "Tomorrow"),
                                CouponCardState.Default, CouponCardVariant.WalletStack,
                                ticketWallet = true, onTap = { error("Unexpected tap") },
                            )
                        } else {
                            CandidateSessionCard(
                                CandidateSessionUiModel("test", null, status, 1, 1),
                                onOpen = { error("Unexpected open") }, onRetry = { error("Unexpected retry") },
                            )
                        }
                    }
                }
            }
        }
        for (live in ProcessingHomePolicy.liveStatuses.sortedBy { it == "EXTRACTING" }) {
            compose.runOnIdle { status = live }
            compareFrames(moving = true)
            compose.onAllNodes(polite).assertCountEquals(1)
            compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        }
        compose.runOnIdle { motion.scaleFactor = 0f }
        compareFrames(moving = false)
        compose.onNodeWithText("Extracting coupon").assertIsDisplayed()
        capture("large-static")
        compose.runOnIdle {
            motion.scaleFactor = 1f
            owner.lifecycle.currentState = Lifecycle.State.STARTED
        }
        compareFrames(moving = false)
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compareFrames(moving = true)
        for ((state, text) in listOf("REVIEW_REQUIRED" to "Open coupon", "FAILED" to "Retry", "SAVED" to "Atlas")) {
            compose.runOnIdle { status = state }
            compareFrames(moving = false)
            compose.onAllNodes(polite).assertCountEquals(0)
            compose.onNodeWithText(text).assertIsDisplayed()
        }
    }

    @Test
    fun unconfirmedTicketCannotOpenOrRevealAValue() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CouponTrackerTheme(darkTheme = false) {
                Box(Modifier.testTag("frame")) {
                    CouponCard(
                        CouponCardModel("Atlas", 'A', null, "30% off", "DEMO", "Tomorrow"),
                        CouponCardState.Loading, CouponCardVariant.WalletStack,
                        ticketWallet = true, onTap = { error("Unconfirmed ticket opened") },
                        headerAction = { error("Unexpected action") },
                    )
                }
            }
        }
        compareFrames(moving = false)
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).assertCountEquals(0)
    }

    @Test
    fun readingDeadlineStopsMotionAndKeepsVaultAvailable() {
        var active by mutableStateOf(true)
        var exits = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CouponTrackerTheme(darkTheme = false) {
                Box(Modifier.testTag("frame")) {
                    CouponReadingScreen(
                        canLeave = true, screenshot = true, active = active,
                        onBack = { error("Unexpected back") }, onVault = { exits++ },
                    )
                }
            }
        }
        compareFrames(moving = true)
        compose.onAllNodes(polite).assertCountEquals(1)
        compose.onNodeWithText("Reading your screenshot").assertIsDisplayed()
        capture("reading")
        compose.runOnIdle { active = false }
        compareFrames(moving = false)
        compose.onAllNodes(polite).assertCountEquals(1)
        compose.onNodeWithText("Reading your screenshot").assertDoesNotExist()
        compose.onNodeWithText("You can leave this screen").assertIsDisplayed()
        capture("continuing")
        assertEquals(0, exits)
        compose.onNodeWithText("Back to Vault").performClick()
        compose.runOnIdle { assertEquals(1, exits) }
    }
}
