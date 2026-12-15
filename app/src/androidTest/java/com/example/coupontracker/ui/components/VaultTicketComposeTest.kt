package com.example.coupontracker.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.ui.home.CandidateSessionCard
import com.example.coupontracker.ui.home.CandidateSessionUiModel
import com.example.coupontracker.ui.model.toCouponCardModel
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VaultTicketComposeTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 6, 10)
    private fun date(days: Long) = Date.from(today.plusDays(days).atStartOfDay(ZoneId.systemDefault()).toInstant())
    private val coupon = Coupon(
        id = 1, storeName = "Atlas", description = "₹300 off on orders above ₹1,499",
        redeemCode = "DEMO300", imageUri = null, expiryDate = date(3),
    )

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun lifecycleTicketsInBothThemes() {
        val dark = mutableStateOf(false)
        val sample = mutableStateOf<Coupon?>(null)
        val large = mutableStateOf(false)
        compose.setContent {
            CouponTrackerTheme(darkTheme = dark.value) {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, if (large.value) 1.6f else 1f)) {
                    Box(
                        Modifier.testTag("sample").width(if (large.value) 320.dp else 382.dp)
                            .background(MaterialTheme.colorScheme.background).padding(16.dp),
                    ) {
                        val item = sample.value
                        if (item == null) {
                            CandidateSessionCard(
                                CandidateSessionUiModel("test", null, "EXTRACTING", 0, 0),
                                onOpen = {}, onRetry = {},
                            )
                        } else {
                            WalletStack(
                                coupons = listOf(item.toCouponCardModel(now = date(0)).copy(canDelete = true)),
                                ticketWallet = true, onCouponTap = {}, onDelete = {},
                            )
                        }
                    }
                }
            }
        }
        for (night in listOf(false, true)) {
            val palette = if (night) BrandColors.Dark else BrandColors.Light
            val theme = if (night) "dark" else "light"
            compose.runOnIdle { dark.value = night; large.value = false; sample.value = null }
            compose.onNodeWithText("Extracting coupon").assertIsDisplayed()
            assertTicket(capture("$theme-live"), palette, CouponCardState.Loading)
            for ((state, item) in listOf(
                "Expires in 3 days" to coupon,
                "Expired" to coupon.copy(expiryDate = date(-1)),
                "Used" to coupon.copy(expiryDate = date(-1), status = Coupon.Status.USED),
            )) {
                compose.runOnIdle { sample.value = item }
                compose.onNodeWithText(state).assertIsDisplayed()
                compose.onNodeWithText("₹300 off").assertIsDisplayed()
                compose.onNodeWithText("on orders above ₹1,499").assertIsDisplayed()
                compose.onNodeWithText("Code ••••••").assertIsDisplayed()
                compose.onNodeWithText("DEMO300").assertDoesNotExist()
                val image = capture("$theme-${state.substringBefore(' ')}")
                assertTicket(image, palette, when (state) {
                    "Expired" -> CouponCardState.Expired
                    "Used" -> CouponCardState.Redeemed
                    else -> CouponCardState.Default
                }, state)
                compose.onNodeWithText("Code ••••••").performClick()
                compose.onNodeWithText("DEMO300").assertIsDisplayed()
                capture("$theme-${state.substringBefore(' ')}-revealed")
                compose.runOnIdle { sample.value = null }
                compose.onNodeWithText("Extracting coupon").assertIsDisplayed()
            }
            compose.runOnIdle {
                large.value = true
                sample.value = coupon.copy(storeName = "Atlas Outdoor Supplies", status = Coupon.Status.USED)
            }
            compose.onNodeWithText("Used").assertIsDisplayed()
            compose.onNodeWithText("Code ••••••").assertIsDisplayed()
            capture("$theme-large")
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    private fun capture(name: String): Bitmap {
        val image = compose.onNodeWithTag("sample").captureToImage().asAndroidBitmap()
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        File(cache, "vault-ticket-$name.png").outputStream().use {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        return image
    }

    @SdkSuppress(minSdkVersion = 26)
    private fun assertTicket(
        image: Bitmap,
        palette: BrandColors.Palette,
        state: CouponCardState,
        badgeLabel: String? = null,
    ) {
        val pixels = image.pixels()
        val body = if (state == CouponCardState.Expired) palette.SurfaceVariant else palette.Surface
        val stub = if (state == CouponCardState.Redeemed) palette.SurfaceVariant else body
        val middle = pixels.size / 2
        val stubBand = pixels.size * 7 / 10 until pixels.size * 8 / 10
        assertTrue("$state body", (0 until middle).count { pixels[it] == body.toArgb() } > middle / 3)
        assertTrue("$state stub", stubBand.count { pixels[it] == stub.toArgb() } > stubBand.count() / 3)
        assertTicketEdges(image, palette.Background.toArgb())
        if (badgeLabel == null) {
            assertTrue("Live caption", palette.OnBackground.toArgb() in pixels)
            return
        }

        val badge = compose.onNodeWithText(badgeLabel, useUnmergedTree = true).captureToImage().asAndroidBitmap().pixels()
        val badgeFill = when (state) {
            CouponCardState.Default -> palette.OnSurface
            CouponCardState.Expired -> palette.Surface
            else -> palette.SurfaceVariant
        }
        val ink = if (state == CouponCardState.Default) palette.Surface else palette.OnSurfaceVariant
        assertTrue("$state badge", badgeFill != body && badgeFill.toArgb() in badge)
        assertTrue("$state badge text", ink.toArgb() in badge)
        val menu = compose.onNodeWithContentDescription("Coupon actions for Atlas")
            .captureToImage().asAndroidBitmap().pixels()
        assertTrue("$state menu icon", palette.OnSurface.toArgb() in menu)
        assertTrue("$state supporting text", palette.OnSurfaceVariant.toArgb() in pixels)
        val offer = compose.onNodeWithText("₹300 off", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        assertTrue("$state offer", palette.OnSurface.toArgb() in offer.pixels())
    }

    private fun Bitmap.pixels() = IntArray(width * height).also {
        getPixels(it, 0, width, 0, 0, width, height)
    }

    private fun assertTicketEdges(image: Bitmap, background: Int) = with(compose.density) {
        val inset = 16.dp.roundToPx()
        val inside = inset + 1.dp.roundToPx()
        val shoulder = inset + 14.dp.roundToPx()
        for (right in listOf(false, true)) {
            fun pixel(x: Int, y: Int) = image.getPixel(if (right) image.width - 1 - x else x, y)
            assertEquals("Rounded top corner", background, pixel(inside, inside))
            assertTrue("Top edge", pixel(shoulder, inside) != background)
            // A contour line can match the light background for one pixel.
            // Look for a continuous opening and allow for the tilted stub.
            val span = 5.dp.roundToPx()
            fun gapAfter(x: Int, start: Int) = (start until image.height - span).first { y ->
                (y until y + span).all { pixel(x, it) == background }
            }
            val cut = gapAfter(inside, inset + 80.dp.roundToPx())
            assertTrue("Open side notch", pixel(inside, cut + span) == background)
            assertTrue("Body beside notch", (cut until cut + span).any { pixel(shoulder, it) != background })
            val bottom = gapAfter(shoulder, cut + 26.dp.roundToPx())
            assertTrue("Stub below notch", bottom > cut + 36.dp.roundToPx())
            assertEquals("Rounded bottom corner", background, pixel(inside, bottom - 2.dp.roundToPx()))
        }
    }

    @Test
    fun secondRowAndFilteredResultKeepDetailsMenuAndTimedReveal() {
        val filtered = mutableStateOf(false)
        var tapped = -1
        var marked = -1
        compose.setContent {
            CouponTrackerTheme {
                val second = coupon.copy(id = 2, storeName = "Cedar")
                val rows = if (filtered.value) listOf(second) else listOf(coupon, second)
                WalletStack(
                    coupons = rows.map { it.toCouponCardModel(now = date(0)).copy(canMarkUsed = true, canDelete = true) },
                    couponKey = { rows[it].id }, ticketWallet = true,
                    onCouponTap = { tapped = it }, onMarkUsed = { marked = it }, onDelete = {},
                )
            }
        }
        compose.onAllNodesWithText("Code ••••••").assertCountEquals(2)
        compose.onNodeWithText("Cedar").assertHeightIsAtLeast(146.dp).performClick()
        compose.onNodeWithContentDescription("Coupon actions for Cedar").performClick()
        compose.onNodeWithText("Restore").assertDoesNotExist()
        compose.onNodeWithText("Delete").assertIsDisplayed()
        compose.onNodeWithText("Mark used").performClick()
        compose.runOnIdle { assertEquals(1, tapped); assertEquals(1, marked); filtered.value = true }
        compose.onNodeWithText("Atlas").assertDoesNotExist()
        compose.onNodeWithText("Cedar").assertHeightIsAtLeast(146.dp)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Code ••••••").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("DEMO300").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(3_300)
        compose.onNodeWithText("DEMO300").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("DEMO300").assertDoesNotExist()
        compose.onNodeWithText("Code ••••••").assertIsDisplayed()
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { assertEquals(1, tapped) }
    }

    @Test
    fun usedMenuAndUntrustedOrAbsentCodes() {
        val current = mutableStateOf(coupon.copy(
            status = Coupon.Status.USED, fieldTrustJson = FieldTrustSnapshot.initializeOcrGuess(coupon),
        ))
        var restored = false
        var deleted = false
        compose.setContent {
            CouponTrackerTheme {
                WalletStack(
                    coupons = listOf(current.value.toCouponCardModel(now = date(0)).copy(canRestore = true, canDelete = true)),
                    ticketWallet = true, onCouponTap = {}, onMarkUsed = {},
                    onRestore = { restored = true }, onDelete = { deleted = true },
                )
            }
        }
        compose.onNodeWithText("Check or enter code").assertIsDisplayed()
        compose.onNodeWithText("DEMO300").assertDoesNotExist()
        compose.onNodeWithText("Code ••••••").assertDoesNotExist()
        compose.onNodeWithContentDescription("Coupon actions for Atlas").performClick()
        compose.onNodeWithText("Mark used").assertDoesNotExist()
        compose.onNodeWithText("Restore").performClick()
        compose.onNodeWithContentDescription("Coupon actions for Atlas").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle {
            assertTrue(restored && deleted)
            current.value = coupon.copy(redeemCode = null, codeState = Coupon.CodeState.NO_CODE_NEEDED, expiryDate = null)
        }
        compose.onNodeWithText("No expiry").assertIsDisplayed()
        compose.onNodeWithText("No code needed").assertIsDisplayed()
        compose.runOnIdle { current.value = current.value.copy(codeState = Coupon.CodeState.NOT_VISIBLE) }
        compose.onNodeWithText("Not visible").assertIsDisplayed()
    }
}
