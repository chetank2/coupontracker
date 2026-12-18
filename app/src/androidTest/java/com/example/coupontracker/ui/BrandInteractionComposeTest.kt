package com.example.coupontracker.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.input.key.Key
import com.example.coupontracker.R
import com.example.coupontracker.ui.home.CandidateSessionCard
import com.example.coupontracker.ui.home.CandidateSessionUiModel
import com.example.coupontracker.ui.settings.SettingsLinkRow
import com.example.coupontracker.ui.settings.SettingsPanel
import kotlin.math.sqrt
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.ui.components.*
import com.example.coupontracker.ui.home.HomeLifecycleTab
import com.example.coupontracker.ui.home.HomeLifecycleTabs
import com.example.coupontracker.ui.home.HomeTabCounts
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
@SdkSuppress(minSdkVersion = 26)
class BrandInteractionComposeTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var input: InputModeManager
    private val fixture get() = compose.onNodeWithTag("fixture")
    private val density get() = compose.density.density

    // This fixture measures the unwrapped ticket. VaultTicketComposeTest exercises larger type.
    @Composable
    private fun GeometryTheme(night: Boolean, content: @Composable () -> Unit) {
        val base = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1f)) {
            CouponTrackerTheme(darkTheme = night) {
                input = LocalInputModeManager.current
                content()
            }
        }
    }

    private fun capture(name: String): Bitmap {
        val image = fixture.captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "focus-$name.png")
            .outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return image
    }

    private fun SemanticsNodeInteraction.focus(): Rect {
        compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
        performSemanticsAction(SemanticsActions.RequestFocus)
        assertIsFocused()
        return fetchSemanticsNode().boundsInRoot.translate(-fixture.fetchSemanticsNode().boundsInRoot.topLeft)
    }

    @Test fun visibleFacesGetRingsWithoutChangingSelection() {
        var night by mutableStateOf(false)
        var clicks = 0
        compose.setContent {
            GeometryTheme(night) {
                Column(
                    Modifier.testTag("fixture").width(352.dp).background(BrandColors.Background).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    HomeLifecycleTabs(HomeLifecycleTab.ACTIVE, HomeTabCounts(2, 4, 1)) { clicks++ }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        BrandButton("Save", { clicks++ })
                        BrandButton("Retry", { clicks++ }, enabled = false)
                        BrandIconButton(Icons.Default.Add, "Add", { clicks++ })
                    }
                }
            }
        }
        val tab = compose.onNodeWithText("Active 4")
        val button = compose.onNodeWithText("Save")
        val disabled = compose.onNodeWithText("Retry")
        val icon = compose.onNodeWithContentDescription("Add")
        for (dark in listOf(false, true)) {
            compose.runOnIdle { night = dark }
            val palette = if (dark) BrandColors.Dark else BrandColors.Light
            val theme = if (dark) "dark" else "light"
            for ((name, node) in listOf("pill" to tab, "button" to button, "icon" to icon)) {
                if (node == icon) {
                    // A focused Material icon has a state layer even with a transparent container.
                    val resting = icon.assert(!isFocused()).captureToImage().asAndroidBitmap()
                    assertEquals("Transparent ghost face", palette.Background.toArgb(),
                        resting.getPixel((8 * density).roundToInt(), resting.height / 2))
                }
                val bounds = node.focus()
                val image = capture("$theme-$name")
                val left = bounds.left.roundToInt()
                val center = bounds.center.y.roundToInt()
                val ring = left - (4 * density).roundToInt()
                val face = if (node == tab) center - (18 * density).roundToInt() else bounds.top.roundToInt()
                val bg = palette.Background.toArgb()
                assertEquals("ring $name", palette.OnSurface.toArgb(), image.getPixel(ring, center))
                assertEquals("clearance $name", bg, image.getPixel(left - density.roundToInt(), center))
                assertEquals("square corner $name", bg, image.getPixel(ring, face))
                // (left, face) intersects a 12 dp button's ring. Move outward on both axes
                // and independently check the curved stroke midway around the corner.
                val outside = (2 * density).roundToInt()
                assertEquals("outside arc $name", bg, image.getPixel(left - outside, face - outside))
                val radius = when (node) {
                    tab -> 18 * density
                    button -> 12 * density
                    else -> bounds.height / 2
                }
                val arc = radius - (radius + 4 * density) / sqrt(2f)
                val x = (left + arc).toInt()
                val y = (face + arc).toInt()
                assertTrue("curved ring $name", (-1..1).any { dx ->
                    (-1..1).any { dy -> image.getPixel(x + dx, y + dy) == palette.OnSurface.toArgb() }
                })
                tab.assertIsSelected()
                disabled.assertIsNotEnabled().assert(!isFocused())
                run {
                    val pressX = left + (8 * density).roundToInt()
                    node.performTouchInput { down(this.center) }
                    // A scrollable tab strip can defer delivery of the press.
                    compose.waitUntil(2_000) {
                        compose.mainClock.advanceTimeBy(180)
                        fixture.captureToImage().asAndroidBitmap().getPixel(pressX, center) != image.getPixel(pressX, center)
                    }
                    capture("$theme-$name-pressed")
                    node.performTouchInput { cancel() }
                }
            }
            compose.runOnIdle { assertEquals(0, clicks) }
        }
        button.focus()
        button.performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun iconActionsHaveNoPersistentFillEvenWhenDisabledOrOverMedia() {
        var dark by mutableStateOf(false)
        var clicks = 0
        compose.setContent {
            GeometryTheme(dark) {
                val backdrop = if (dark) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
                Row(
                    Modifier.testTag("fixture").background(backdrop).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BrandIconButton(Icons.Default.Add, "Add", { clicks++ })
                    BrandIconButton(Icons.Default.Add, "Unavailable", { clicks++ }, enabled = false)
                    BrandShutter(onClick = { clicks++ }) { MediaIcon(Icons.Default.Add, "Shutter") }
                }
            }
        }
        for (night in listOf(false, true)) {
            compose.runOnIdle { dark = night }
            val image = capture(if (night) "dark-ghost" else "light-ghost")
            val background = image.getPixel(0, 0)
            for (label in listOf("Add", "Unavailable", "Shutter")) {
                val icon = compose.onNodeWithContentDescription(label)
                val target = if (label == "Shutter") 72.dp else 48.dp
                icon.assertWidthIsAtLeast(target).assertHeightIsAtLeast(target)
                val bitmap = icon.captureToImage().asAndroidBitmap()
                val line = bitmap.height / 2
                assertEquals(label, background, bitmap.getPixel((6 * density).roundToInt(), line))
                assertTrue(label, (0 until bitmap.width).any { bitmap.getPixel(it, line) != background })
            }
            compose.onNodeWithContentDescription("Unavailable").assertIsNotEnabled()
        }
        compose.onNodeWithContentDescription("Shutter").performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun clippedRowsAndRetryStubShowAllFourFocusEdges() {
        var night by mutableStateOf(false)
        var clicks = 0
        compose.setContent {
            GeometryTheme(night) {
                Column(
                    Modifier.testTag("fixture").width(344.dp).background(BrandColors.Background).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SettingsPanel {
                        SettingsLinkRow("Privacy", "Preferences", R.drawable.ticket_wallet_settings_shield) { clicks++ }
                    }
                    CandidateSessionCard(
                        CandidateSessionUiModel("test", null, "FAILED", 0, 0),
                        onOpen = { clicks++ }, onRetry = { clicks++ }, onRemove = { clicks++ },
                    )
                }
            }
        }
        for (dark in listOf(false, true)) {
            compose.runOnIdle { night = dark }
            val theme = if (dark) "dark" else "light"
            val palette = if (dark) BrandColors.Dark else BrandColors.Light
            for (label in listOf("Privacy", "Retry", "Remove")) {
                val node = compose.onNodeWithText(label)
                val bounds = node.focus()
                val image = capture("$theme-$label")
                val expected = if (label == "Privacy") palette.OnSurface else palette.Accent
                val inset = (4 * density).roundToInt()
                val x = bounds.center.x.roundToInt()
                val y = bounds.center.y.roundToInt()
                val left = bounds.left.roundToInt() + inset
                val top = bounds.top.roundToInt() + inset
                assertEquals("$label top", expected.toArgb(), image.getPixel(x, top))
                assertEquals("$label bottom", expected.toArgb(), image.getPixel(x, bounds.bottom.roundToInt() - inset))
                assertEquals("$label left", expected.toArgb(), image.getPixel(left, y))
                assertEquals("$label right", expected.toArgb(), image.getPixel(bounds.right.roundToInt() - inset, y))
                assertNotEquals("$label corner", expected.toArgb(), image.getPixel(left, top))
            }
            compose.runOnIdle { assertEquals(0, clicks) }
        }
    }

    @Test fun focusFollowsBothTicketPiecesWithoutFillingCuts() {
        var night by mutableStateOf(false)
        var state by mutableStateOf<CouponCardState>(CouponCardState.Default)
        var taps = 0
        compose.setContent {
            GeometryTheme(night) {
                Column(Modifier.testTag("fixture").width(344.dp).background(BrandColors.Background).padding(12.dp)) {
                    BrandButton("Other", {})
                    Spacer(Modifier.height(16.dp))
                    CouponCard(
                        CouponCardModel("Atlas", 'A', null, "30% off", "DEMO", "Tomorrow"),
                        state, CouponCardVariant.WalletStack, onTap = { taps++ },
                        modifier = Modifier.testTag("ticket"), ticketWallet = true,
                    )
                }
            }
        }
        val ticket = compose.onNodeWithTag("ticket")
        for (dark in listOf(false, true)) for (used in listOf(false, true)) {
            val palette = if (dark) BrandColors.Dark else BrandColors.Light
            val theme = if (dark) "dark" else "light"
            val name = if (used) "used" else "active"
            compose.runOnIdle {
                night = dark
                state = if (used) CouponCardState.Redeemed else CouponCardState.Default
            }
            compose.onNodeWithText("Other").focus()
            val resting = capture("$theme-$name-resting")
            val bounds = ticket.focus()
            val focused = capture("$theme-$name")
            val bg = palette.Background.toArgb()
            val ink = palette.OnSurface.toArgb()
            fun px(dp: Float) = (dp * density).roundToInt()
            val left = bounds.left.roundToInt()
            val top = bounds.top.roundToInt()
            val seam = top + px(146f)
            val y = seam - px(1f)
            val firstHole = px(9f) + ((bounds.width - 2 * px(9f)) / (2 * ((bounds.width / density - 18f) / 8).roundToInt())).roundToInt()
            val body = if (used) palette.tickets.usedBody else palette.tickets.active
            assertNotEquals("soft lip", body.toArgb(), resting.getPixel(left + px(10.5f), y))
            assertEquals("corner", bg, focused.getPixel(left + px(1f), top + px(1f)))
            assertEquals("side", ink, focused.getPixel(left + px(1f), top + px(50f)))
            assertEquals("notch", bg, focused.getPixel(left + px(2f), y))
            assertEquals("arc", ink, focused.getPixel(left + px(10f), y))
            assertEquals("perforation", bg, focused.getPixel(left + firstHole, y))
            for (fraction in listOf(0.25f, 0.75f)) {
                val dx = bounds.width * fraction
                val drop = if (used) px(2f) + (dx * sin(Math.toRadians(1.8))).roundToInt() else 0
                val bottom = seam + drop + px(52f)
                val x = left + dx.roundToInt()
                assertEquals("lower edge", ink, focused.getPixel(x, bottom - px(1f)))
                if (used) assertEquals("tilted gap", bg, focused.getPixel(x, seam + drop / 2))
            }
            compose.runOnIdle { assertEquals(0, taps) }
        }
        ticket.performClick()
        compose.runOnIdle { assertEquals(1, taps) }
    }
}
