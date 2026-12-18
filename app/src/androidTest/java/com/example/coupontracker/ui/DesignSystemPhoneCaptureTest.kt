package com.example.coupontracker.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.R
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.CouponCard
import com.example.coupontracker.ui.components.CouponCardModel
import com.example.coupontracker.ui.components.CouponCardState
import com.example.coupontracker.ui.components.CouponCardVariant
import com.example.coupontracker.ui.home.CandidateSessionCard
import com.example.coupontracker.ui.home.CandidateSessionUiModel
import com.example.coupontracker.ui.home.HomeLifecycleTab
import com.example.coupontracker.ui.home.HomeLifecycleTabs
import com.example.coupontracker.ui.home.HomeTabCounts
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import java.io.File
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Independent, synthetic fixtures at the device's actual density, locale and font scale. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
@SdkSuppress(minSdkVersion = 26)
class DesignSystemPhoneCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var input: InputModeManager
    private var actions = 0

    private enum class Page(val tab: HomeLifecycleTab, val state: CouponCardState = CouponCardState.Default) {
        TABS(HomeLifecycleTab.ACTIVE),
        BUTTON(HomeLifecycleTab.ACTIVE),
        ACTIVE(HomeLifecycleTab.ACTIVE),
        EXPIRED(HomeLifecycleTab.EXPIRED, CouponCardState.Expired),
        USED(HomeLifecycleTab.EXPIRED, CouponCardState.Redeemed),
        EXTRACTING(HomeLifecycleTab.IN_QUEUE, CouponCardState.Loading),
    }

    @Test fun lightTabs() = capture(Page.TABS, false)
    @Test fun darkTabs() = capture(Page.TABS, true)
    @Test fun lightButton() = capture(Page.BUTTON, false)
    @Test fun darkButton() = capture(Page.BUTTON, true)
    @Test fun lightActive() = capture(Page.ACTIVE, false)
    @Test fun darkActive() = capture(Page.ACTIVE, true)
    @Test fun lightExpired() = capture(Page.EXPIRED, false)
    @Test fun darkExpired() = capture(Page.EXPIRED, true)
    @Test fun lightUsed() = capture(Page.USED, false)
    @Test fun darkUsed() = capture(Page.USED, true)
    @Test fun lightExtracting() = capture(Page.EXTRACTING, false)
    @Test fun darkExtracting() = capture(Page.EXTRACTING, true)

    @Composable
    private fun Wallet(page: Page) {
        input = LocalInputModeManager.current
        Column(
            Modifier.testTag("wallet").fillMaxSize().background(BrandColors.Background)
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(vertical = BrandSpacing.SurfaceInset),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.SurfaceInset),
        ) {
            Text(
                stringResource(R.string.ticket_wallet_vault),
                modifier = Modifier.padding(horizontal = BrandSpacing.ContentEdge),
                style = BrandType.Title, color = BrandColors.OnSurface,
            )
            HomeLifecycleTabs(page.tab, HomeTabCounts(inQueue = 1, active = 1, expired = 2)) { actions++ }
            Box(Modifier.fillMaxWidth().padding(horizontal = BrandSpacing.ContentEdge)) {
                if (page == Page.EXTRACTING) {
                    Box(Modifier.testTag("passive")) {
                        CandidateSessionCard(
                            CandidateSessionUiModel("sample", null, "EXTRACTING", 0, 0),
                            onOpen = { actions++ }, onRetry = { actions++ },
                        )
                    }
                } else {
                    CouponCard(
                        model = CouponCardModel(
                            brandName = "Atlas", brandInitial = 'A', brandColor = null,
                            valueLabel = "₹300 off", condition = "On orders above ₹1,499",
                            code = "ATLAS300", expiresAt = "Ends tomorrow",
                        ),
                        state = page.state, variant = CouponCardVariant.WalletStack,
                        ticketWallet = true, onTap = { actions++ }, modifier = Modifier.testTag("ticket"),
                    )
                }
            }
            if (page.tab != HomeLifecycleTab.EXPIRED) {
                Spacer(Modifier.weight(1f))
                BrandButton(
                    text = stringResource(R.string.ticket_wallet_add_coupon),
                    leadingPainter = painterResource(R.drawable.ticket_wallet_vault_plus),
                    onClick = { actions++ },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = BrandSpacing.ContentEdge),
                )
            }
        }
    }

    private fun capture(page: Page, dark: Boolean) {
        compose.setContent { CouponTrackerTheme(darkTheme = dark) { Wallet(page) } }
        compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
        val selected = when (page.tab) {
            HomeLifecycleTab.ACTIVE -> context.getString(R.string.ticket_wallet_active_count, 1)
            HomeLifecycleTab.IN_QUEUE -> context.getString(R.string.ticket_wallet_queue_count, 1)
            HomeLifecycleTab.EXPIRED -> context.getString(R.string.ticket_wallet_history_count, 2)
        }
        val tab = compose.onNodeWithText(selected)
        val ticket = compose.onNodeWithTag("ticket")
        val target = when (page) {
            Page.TABS, Page.EXTRACTING -> tab
            Page.BUTTON -> compose.onNodeWithText(context.getString(R.string.ticket_wallet_add_coupon))
            else -> ticket
        }
        if (page == Page.BUTTON) {
            ticket.performSemanticsAction(SemanticsActions.RequestFocus)
            ticket.performKeyInput { pressKey(Key.Tab) }
        } else {
            target.performSemanticsAction(SemanticsActions.RequestFocus)
        }
        val root = compose.onNodeWithTag("wallet")
        val image = root.captureToImage().asAndroidBitmap()
        val theme = if (dark) "dark" else "light"
        val name = "focus-$theme-${page.name.lowercase()}.png"
        val directory = File(context.cacheDir, "phone-focus").apply { mkdirs() }
        File(directory, name).outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }

        tab.assertIsSelected()
        target.assertIsDisplayed().assertIsFocused()
        compose.onAllNodes(isFocused()).assertCountEquals(1)
        if (page == Page.EXTRACTING) {
            compose.onNodeWithTag("passive").assertHasNoClickAction()
            compose.onAllNodes(
                hasAnyAncestor(hasTestTag("passive")) and (hasClickAction() or isFocusable()),
                useUnmergedTree = true,
            ).assertCountEquals(0)
        }
        val palette = if (dark) BrandColors.Dark else BrandColors.Light
        val box = target.fetchSemanticsNode().boundsInRoot.translate(-root.fetchSemanticsNode().boundsInRoot.topLeft)
        val isTicket = target == ticket
        val density = compose.density.density
        val x = (box.left + (if (isTicket) 1 else -4) * density).roundToInt()
        val y = (if (isTicket) box.top + 50 * density else box.center.y).roundToInt()
        assertTrue("$name focus edge missing at ($x, $y) in $box", (-1..1).any { dx ->
            x + dx in 0 until image.width && y in 0 until image.height &&
                image.getPixel(x + dx, y) == palette.OnSurface.toArgb()
        })
        compose.runOnIdle { assertEquals(0, actions) }
        target.performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(1, actions) }
    }
}
