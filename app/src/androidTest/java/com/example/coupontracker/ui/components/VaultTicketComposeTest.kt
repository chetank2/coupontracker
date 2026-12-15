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
            val theme = if (night) "dark" else "light"
            compose.runOnIdle { dark.value = night; large.value = false; sample.value = null }
            compose.onNodeWithText("Extracting coupon").assertIsDisplayed()
            assertPalette(capture("$theme-live"), CouponCardState.Loading)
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
                assertPalette(image, when (state) {
                    "Expired" -> CouponCardState.Expired
                    "Used" -> CouponCardState.Redeemed
                    else -> CouponCardState.Default
                })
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

    // Check areas of solid fill rather than font or contour edge pixels.
    private fun assertPalette(image: Bitmap, state: CouponCardState) {
        val pixels = IntArray(image.width * image.height)
        image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        val expired = state == CouponCardState.Expired
        val body = if (expired) 0xFF273141.toInt() else 0xFF272727.toInt()
        val stub = if (state == CouponCardState.Redeemed) 0xFF545454.toInt() else body
        val middle = pixels.size / 2
        // Sample inside the stub, clear of the live caption and the rotated used edge.
        val stubBand = pixels.size * 7 / 10 until pixels.size * 8 / 10
        assertTrue("$state body", (0 until middle).count { pixels[it] == body } > middle / 3)
        assertTrue("$state stub", stubBand.count { pixels[it] == stub } > stubBand.count() / 3)
        assertEquals("$state rose badge", expired, 0xFFFFDAD6.toInt() in pixels)
        assertEquals("$state cream badge", !expired && state != CouponCardState.Loading, 0xFFFBEBD6.toInt() in pixels)
        if (expired) {
            assertTrue("Expired badge text", 0xFF642C30.toInt() in pixels)
            assertTrue("Expired supporting text", 0xFFC3CDDC.toInt() in pixels)
            assertTrue("Expired primary text", 0xFFFFFFFF.toInt() in pixels)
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
