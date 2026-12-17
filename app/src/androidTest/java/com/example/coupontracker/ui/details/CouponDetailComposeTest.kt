package com.example.coupontracker.ui.details

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.ui.components.DateFormatter
import com.example.coupontracker.ui.components.ScreenRead
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import com.example.coupontracker.worker.CouponVerificationQueueState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 28)
class CouponDetailComposeTest {
    @get:Rule val compose = createComposeRule()
    private val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
    private val item = Coupon(
        id = 13, storeName = "Atlas Outdoors", description = "₹300 off trail shoes",
        redeemCode = "TRAIL-3o0", imageUri = null, expiryDate = Date(System.currentTimeMillis() + TimeUnit.DAYS.toMillis(12)),
    )
    private val records = MutableStateFlow<ScreenRead<Coupon?>>(ScreenRead.Loaded(item))
    private val screenshots = MutableStateFlow<DetailViewModel.OriginalScreenshot?>(null)
    private var night by mutableStateOf(false)
    private var narrow by mutableStateOf(false)
    private val model = mockk<DetailViewModel>(relaxUnitFun = true) {
        every { lookup } returns records
        every { originalScreenshot } returns screenshots
        every { verificationQueueState } returns MutableStateFlow(CouponVerificationQueueState.IDLE)
        every { debugSnapshot } returns MutableStateFlow(null)
    }

    private fun screen() {
        compose.setContent {
            CouponTrackerTheme(darkTheme = night) {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, if (narrow) 1.6f else 1f)) {
                    Box(Modifier.width(if (narrow) 320.dp else 460.dp).fillMaxHeight().testTag("details")) {
                        CouponDetailScreen(rememberNavController(), item.id, model)
                    }
                }
            }
        }
    }

    private fun capture(name: String) {
        val bitmap = compose.onNodeWithTag("details").captureToImage().asAndroidBitmap()
        File(cache, "details-$name.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun image(name: String): String {
        val bitmap = Bitmap.createBitmap(720, 420, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF193C30.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF35644A.toInt() }
        canvas.drawCircle(665f, 165f, 244f, paint)
        paint.color = 0xFFAEDB95.toInt()
        paint.textSize = 30f
        canvas.drawText("ATLAS    /    OUTDOORS", 48f, 74f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = 86f
        paint.isFakeBoldText = true
        canvas.drawText("₹300 off", 48f, 220f, paint)
        paint.textSize = 36f
        paint.isFakeBoldText = false
        canvas.drawText("Trail shoes", 48f, 294f, paint)
        if (name == "crop") canvas.drawText("TRAIL-3o0", 48f, 375f, paint)
        val file = File(cache, "synthetic-$name.png")
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        return Uri.fromFile(file).toString()
    }

    private fun waitForImage(label: String) {
        compose.waitUntil(8_000) {
            compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun imageLeadsOfferThenCodeInBothThemes() {
        val saved = image("crop")
        val original = image("original")
        records.value = ScreenRead.Loaded(item.copy(imageUri = saved))
        screenshots.value = DetailViewModel.OriginalScreenshot(item.id, saved, original)
        screen()
        for (dark in listOf(false, true)) {
            val theme = if (dark) "dark" else "light"
            compose.runOnIdle { night = dark; narrow = false }
            waitForImage("Original screenshot")
            val source = compose.onNodeWithContentDescription("Original screenshot").assertHasClickAction()
            val store = compose.onNodeWithText(item.storeName)
            val offer = compose.onNodeWithText(item.description)
            val code = compose.onNodeWithText(item.redeemCode!!)
            val copy = compose.onNodeWithContentDescription("Copy code")
            val positions = listOf(source, store, offer, compose.onNodeWithText("Expiry date"), code)
                .map { it.fetchSemanticsNode().positionInRoot.y }
            assertTrue(positions.toString(), positions.zipWithNext().all { (a, b) -> a < b })
            compose.onNodeWithText("Copy code").assertDoesNotExist()
            compose.onNodeWithText("Set reminder").assertDoesNotExist()
            compose.onNodeWithText("Mark used").assertIsDisplayed()
            capture(theme)
            compose.runOnIdle { narrow = true }
            source.assertIsDisplayed()
            capture("$theme-narrow")
            val title = compose.onNodeWithText("Details", useUnmergedTree = true).assertIsDisplayed()
            val layout = mutableListOf<TextLayoutResult>()
            title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            assertFalse(layout.single().multiParagraph.didExceedMaxLines)
            val alarm = compose.onNodeWithContentDescription("Set reminder").assertIsDisplayed().assertIsEnabled()
            val icons = listOf(alarm, compose.onNodeWithContentDescription("Edit Coupon"),
                compose.onNodeWithContentDescription("More coupon actions"))
                .map { it.assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
            assertTrue(icons.zipWithNext().all { (a, b) -> a.right <= b.left })
            assertTrue(title.fetchSemanticsNode().boundsInRoot.right <= icons.first().left)
            copy.performScrollTo().assertIsDisplayed().assertIsEnabled()
            capture("$theme-narrow-code")
            val footer = compose.onNodeWithText("Mark used").fetchSemanticsNode().boundsInRoot
            assertTrue(copy.fetchSemanticsNode().boundsInRoot.bottom <= footer.top)
            assertEquals(icons.first(), alarm.fetchSemanticsNode().boundsInRoot)
            source.performScrollTo()
        }
        verify(exactly = 1) { model.loadCoupon(item.id) }
    }

    @Test
    fun matchingSourceAndOnlySavedImageCanBeShared() {
        val saved = image("crop")
        val original = image("original")
        records.value = ScreenRead.Loaded(item.copy(imageUri = saved))
        screen()
        for (wrong in listOf(
            DetailViewModel.OriginalScreenshot(item.id + 1, saved, original),
            DetailViewModel.OriginalScreenshot(item.id, original, original),
        )) {
            compose.runOnIdle { screenshots.value = wrong }
            compose.onNodeWithText("View coupon crop").assertDoesNotExist()
            compose.onNodeWithContentDescription("Original screenshot").assertDoesNotExist()
        }
        compose.runOnIdle { screenshots.value = DetailViewModel.OriginalScreenshot(item.id, saved, original) }
        waitForImage("Original screenshot")
        compose.onNodeWithContentDescription("Original screenshot").performClick()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed()
        compose.onNodeWithContentDescription("Share").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("View coupon crop").performClick()
        waitForImage("Coupon crop")
        compose.onNodeWithContentDescription("Share").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.runOnIdle { screenshots.value = DetailViewModel.OriginalScreenshot(item.id, saved, null) }
        waitForImage("Saved coupon image")
        compose.onNodeWithText("Original screenshot unavailable").assertIsDisplayed()
        compose.onNodeWithContentDescription("Saved coupon image").performClick()
        compose.onNodeWithContentDescription("Share").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.runOnIdle { records.value = ScreenRead.Loaded(item) }
        compose.onNodeWithContentDescription("Saved coupon image").assertDoesNotExist()
        compose.onNodeWithText("Original screenshot unavailable").assertDoesNotExist()
        compose.onNodeWithText(item.storeName).assertIsDisplayed()
        capture("manual")
    }

    @Test
    fun copyUsesExactCodeAndPreservesTrustAndAbsenceStates() {
        var current by mutableStateOf(item)
        val copies = mutableListOf<String>()
        compose.setContent {
            CouponTrackerTheme {
                Column { CouponCode(current) { copies += it } }
            }
        }
        val copy = compose.onNodeWithContentDescription("Copy code")
        copy.assertIsEnabled().performClick()
        assertEquals(listOf(item.redeemCode), copies)
        val guesses = FieldTrustSnapshot.initializeOcrGuess(item)
        for ((record, text) in listOf(
            item.copy(fieldTrustJson = guesses) to "Scanned from image. Check code first.",
            item.copy(cleanupStatus = Coupon.CleanupStatus.FAILED) to item.redeemCode!!,
            item.copy(redeemCode = null, codeState = Coupon.CodeState.NO_CODE_NEEDED) to "No code needed",
            item.copy(redeemCode = "", codeState = Coupon.CodeState.NOT_VISIBLE) to "Not visible",
            item.copy(redeemCode = "  ", fieldTrustJson = guesses) to "No code saved",
        )) {
            compose.runOnIdle { current = record }
            compose.onNodeWithText(text).assertIsDisplayed()
            copy.assertDoesNotExist()
        }
        compose.onNodeWithText("Scanned from image. Check code first.").assertDoesNotExist()
        assertEquals(1, copies.size)
    }

    @Test
    fun reminderKeepsEligibilitySheetCallbacksAndUsageSummary() {
        screen()
        val alarm = compose.onNodeWithContentDescription("Set reminder")
        alarm.assertIsEnabled().performClick()
        compose.onNodeWithText("Expiry reminder").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").performClick()
        verify(exactly = 0) { model.setReminderLeadTime(any()) }
        alarm.performClick()
        compose.onNodeWithText("1 day before").performClick()
        compose.onNodeWithText("Set reminder").performClick()
        verify(exactly = 1) { model.setReminderLeadTime(1440) }
        val expired = item.copy(expiryDate = Date(0L))
        compose.runOnIdle { records.value = ScreenRead.Loaded(expired) }
        compose.onNodeWithText("Expired").assertIsDisplayed()
        alarm.assertIsNotEnabled()
        val used = expired.copy(
            status = Coupon.Status.USED, usageCount = 1, usageLimit = 2,
            reminderLeadTimeMinutes = 60, reminderDate = Date(0L),
        )
        compose.runOnIdle { records.value = ScreenRead.Loaded(used) }
        compose.onNodeWithText("Expired").assertDoesNotExist()
        compose.onNodeWithText("Used").assertIsDisplayed()
        compose.onNodeWithText("Used 1 time • Limit 2").assertIsDisplayed()
        compose.onNodeWithText("Used again").assertIsEnabled()
        capture("used")
        compose.onNodeWithContentDescription("Manage reminder for ${DateFormatter.formatShort(used.reminderDate)}")
            .assertIsEnabled().performClick()
        compose.onNodeWithText("Set reminder").assertIsNotEnabled()
        compose.onNodeWithText("Remove reminder").performScrollTo().performClick()
        verify(exactly = 1) { model.cancelReminder() }
        compose.runOnIdle { records.value = ScreenRead.Loaded(item.copy(expiryDate = null)) }
        alarm.assertIsNotEnabled()
        compose.onNodeWithText("Unknown").assertIsDisplayed()
        compose.runOnIdle { records.value = ScreenRead.Loaded(item.copy(id = item.id + 1)) }
        alarm.assertDoesNotExist()
        compose.onNodeWithContentDescription("Copy code").assertDoesNotExist()
        compose.onNodeWithText("Mark used").assertDoesNotExist()
        verify(exactly = 0) { model.trackUsage() }
    }
}
