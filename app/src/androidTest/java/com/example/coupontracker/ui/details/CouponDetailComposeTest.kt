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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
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
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.ui.components.DateFormatter
import com.example.coupontracker.ui.components.ScreenRead
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import com.example.coupontracker.worker.CouponVerificationQueueState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
@SdkSuppress(minSdkVersion = 28)
class CouponDetailComposeTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val cache = context.cacheDir
    private val openImage get() = compose.onNodeWithContentDescription(context.getString(R.string.ticket_wallet_view_source))
    private val fitWidth get() = compose.onNodeWithContentDescription(context.getString(R.string.review_fit_width))
    private val fitWhole get() = compose.onNodeWithContentDescription(context.getString(R.string.review_fit_height))
    private val item = Coupon(
        id = 13, storeName = "Atlas Outdoors", description = "₹300 off trail shoes",
        redeemCode = "TRAIL-3o0", imageUri = null, expiryDate = Date(System.currentTimeMillis() + TimeUnit.DAYS.toMillis(12)),
    )
    private val records = MutableStateFlow<ScreenRead<Coupon?>>(ScreenRead.Loaded(item))
    private val screenshots = MutableStateFlow<DetailViewModel.OriginalScreenshot?>(null)
    private var night by mutableStateOf(false)
    private var narrow by mutableStateOf(false)
    private lateinit var input: InputModeManager
    private val model = mockk<DetailViewModel>(relaxUnitFun = true) {
        every { lookup } returns records
        every { originalScreenshot } returns screenshots
        every { verificationQueueState } returns MutableStateFlow(CouponVerificationQueueState.IDLE)
        every { debugSnapshot } returns MutableStateFlow(null)
    }

    private fun screen() {
        compose.setContent {
            CouponTrackerTheme(darkTheme = night) {
                input = LocalInputModeManager.current
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, if (narrow) 1.6f else 1f)) {
                    Box(Modifier.width(if (narrow) 320.dp else 460.dp).fillMaxHeight().testTag("details")) {
                        CouponDetailScreen(rememberNavController(), item.id, model)
                    }
                }
            }
        }
    }

    private fun capture(name: String): Bitmap {
        val bitmap = compose.onNodeWithTag("details").captureToImage().asAndroidBitmap()
        File(cache, "details-$name.png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        return bitmap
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
            val source = compose.onNodeWithContentDescription("Original screenshot")
            openImage.assertIsDisplayed().assertHasClickAction()
            fitWidth.assertIsDisplayed().assertHasClickAction()
            compose.onNodeWithText("Redeem code").assertDoesNotExist()
            compose.onNodeWithContentDescription("Redeem code, ${item.redeemCode}").assertExists()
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
            assertTicketSeam(capture(theme), source)
            compose.runOnIdle { narrow = true }
            source.assertIsDisplayed()
            assertTicketSeam(capture("$theme-narrow"), source)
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
            assertCodeBand(capture("$theme-narrow-code"), copy)
            val footer = compose.onNodeWithText("Mark used").fetchSemanticsNode().boundsInRoot
            assertTrue(copy.fetchSemanticsNode().boundsInRoot.bottom <= footer.top)
            assertEquals(icons.first(), alarm.fetchSemanticsNode().boundsInRoot)
            source.performScrollTo()
        }
        verify(exactly = 1) { model.loadCoupon(item.id) }
    }

    private fun assertTicketSeam(image: Bitmap, source: SemanticsNodeInteraction) = with(compose.density) {
        val frame = compose.onNodeWithTag("details").fetchSemanticsNode().boundsInRoot
        val media = source.fetchSemanticsNode().boundsInRoot.translate(-frame.topLeft)
        val inset = 12.dp.roundToPx()
        val store = compose.onNodeWithText(item.storeName).fetchSemanticsNode().boundsInRoot
        val seam = (store.top - frame.top).roundToInt() - 16.dp.roundToPx()
        val left = media.left.roundToInt() - inset
        val right = media.right.roundToInt() + inset
        val span = right - left - 2 * 9.dp.toPx()
        val count = (span / 8.dp.toPx()).roundToInt()
        val start = left + 9.dp.toPx()
        val background = image.getPixel(0, seam)
        for (side in listOf(-1, 1)) {
            val y = seam + floor(side * 0.8.dp.toPx()).toInt()
            for (edge in listOf(left, right)) {
                for (dx in -1..1) {
                    assertEquals("Open notch at $edge", background, image.getPixel(edge + dx.dp.roundToPx(), y))
                }
            }
            var bridges = 0
            for (i in 0 until count) {
                val x = floor(start + (i + 0.5f) * span / count).toInt()
                assertEquals("Perforation $i at ($x,$y)", background, image.getPixel(x, y))
                if (i > 0 && image.getPixel(floor(start + i * span / count).toInt(), y) != background) bridges++
            }
            assertTrue("Attached paper on side $side", bridges > count * 3 / 4)
        }
    }

    private fun assertCodeBand(
        image: Bitmap,
        copy: SemanticsNodeInteraction,
        focused: Boolean = false,
    ) = with(compose.density) {
        copy.assert(if (focused) isFocused() else !isFocused())
        val frame = compose.onNodeWithTag("details").fetchSemanticsNode().boundsInRoot
        val icon = copy.fetchSemanticsNode().boundsInRoot.translate(-frame.topLeft)
        val y = icon.center.y.roundToInt()
        val inside = 22.dp.roundToPx()
        for (x in listOf(inside, image.width - inside)) {
            assertEquals("Black strip at $x", android.graphics.Color.BLACK, image.getPixel(x, y))
        }
        // Material draws transient ink inside a focused icon. Sample the resting
        // face separately while checking the band edges and glyph in both states.
        if (!focused) {
            assertEquals("Transparent Copy face", android.graphics.Color.BLACK,
                image.getPixel(icon.left.roundToInt() + 6.dp.roundToPx(), y))
        }
        val glyph = copy.captureToImage().asAndroidBitmap()
        assertTrue("White copy glyph", (0 until glyph.width).any { x ->
            (0 until glyph.height).any { row -> glyph.getPixel(x, row) == android.graphics.Color.WHITE }
        })
    }

    @Test
    fun usedTicketFitsTallOriginalAndLeavesRoomForFocus() {
        val tall = Bitmap.createBitmap(300, 960, Bitmap.Config.ARGB_8888)
        val markers = listOf(android.graphics.Color.RED, android.graphics.Color.GREEN,
            android.graphics.Color.BLUE, android.graphics.Color.YELLOW)
        val canvas = Canvas(tall)
        canvas.drawColor(android.graphics.Color.BLACK)
        for ((index, color) in markers.withIndex()) {
            val x = if (index % 2 == 0) 0f else 236f
            val y = if (index < 2) 0f else 896f
            canvas.drawRect(x, y, x + 64f, y + 64f, Paint().apply { this.color = color })
        }
        val file = File(cache, "synthetic-tall.png")
        file.outputStream().use { assertTrue(tall.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val saved = image("crop")
        records.value = ScreenRead.Loaded(item.copy(imageUri = saved, status = Coupon.Status.USED))
        screenshots.value = DetailViewModel.OriginalScreenshot(item.id, saved, Uri.fromFile(file).toString())
        screen()
        waitForImage("Original screenshot")
        val source = compose.onNodeWithContentDescription("Original screenshot")
        val open = openImage
        val copy = compose.onNodeWithContentDescription("Copy code")
        val frame = compose.onNodeWithTag("details")
        compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
        for (dark in listOf(false, true)) {
            val theme = if (dark) "dark" else "light"
            compose.runOnIdle { night = dark }
            source.performScrollTo()
            open.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            val image = capture("$theme-tall")
            assertTicketSeam(image, source)
            val media = source.captureToImage().asAndroidBitmap()
            val scale = media.height / 960f
            for ((index, marker) in markers.withIndex()) {
                val x = media.width / 2f + (if (index % 2 == 0) -118 else 118) * scale
                val y = (if (index < 2) 32 else 928) * scale
                assertEquals("Fitted corner $index", marker, media.getPixel(x.roundToInt(), y.roundToInt()))
            }
            fun assertFocus(bitmap: Bitmap, node: SemanticsNodeInteraction) {
                val bounds = node.fetchSemanticsNode().boundsInRoot.translate(-frame.fetchSemanticsNode().boundsInRoot.topLeft)
                val x = (bounds.left - 4 * compose.density.density).roundToInt()
                val ink = if (node == copy) androidx.compose.ui.graphics.Color.White
                    else if (dark) BrandColors.Dark.OnSurface else BrandColors.Light.OnSurface
                assertEquals("Focus inside ticket", ink.toArgb(), bitmap.getPixel(x, bounds.center.y.roundToInt()))
            }
            assertFocus(image, open)
            copy.performScrollTo().assertIsDisplayed()
            assertCodeBand(capture("$theme-copy-resting"), copy)
            copy.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            val focused = capture("$theme-copy-focus")
            assertFocus(focused, copy)
            assertCodeBand(focused, copy, focused = true)
        }
        compose.runOnIdle {
            narrow = true
            records.value = ScreenRead.Loaded(item.copy(imageUri = saved, redeemCode = "TRAIL-AB03-".repeat(4)))
        }
        copy.performScrollTo().assertIsDisplayed()
        val code = compose.onNodeWithText("TRAIL-AB03-".repeat(4))
        val layout = mutableListOf<TextLayoutResult>()
        code.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertTrue(layout.single().lineCount > 1)
        assertFalse(layout.single().multiParagraph.didExceedMaxLines)
        assertTrue(code.fetchSemanticsNode().boundsInRoot.right <= copy.fetchSemanticsNode().boundsInRoot.left)
        capture("long-code")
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
            waitForImage("Saved coupon image")
        }
        compose.runOnIdle { screenshots.value = DetailViewModel.OriginalScreenshot(item.id, saved, original) }
        waitForImage("Original screenshot")
        compose.onNodeWithContentDescription("Saved coupon image").assertDoesNotExist()
        fitWidth.performScrollTo().assertIsDisplayed().performClick()
        fitWhole.performScrollTo().assertIsDisplayed().performClick()
        openImage.performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed()
        compose.onNodeWithContentDescription("Share").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("View coupon crop").performScrollTo().performClick()
        waitForImage("Coupon crop")
        compose.onNodeWithContentDescription("Share").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.runOnIdle { screenshots.value = DetailViewModel.OriginalScreenshot(item.id, saved, null) }
        waitForImage("Saved coupon image")
        compose.onNodeWithText("Original screenshot unavailable").performScrollTo().assertIsDisplayed()
        openImage.performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Share").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.runOnIdle { records.value = ScreenRead.Loaded(item) }
        compose.onNodeWithContentDescription("Saved coupon image").assertDoesNotExist()
        openImage.assertDoesNotExist()
        compose.onNodeWithText("Original screenshot unavailable").assertDoesNotExist()
        compose.onNodeWithText(item.storeName).assertIsDisplayed()
        val manual = capture("manual")
        val store = compose.onNodeWithText(item.storeName).fetchSemanticsNode().boundsInRoot
        val code = compose.onNodeWithText(item.redeemCode!!).fetchSemanticsNode().boundsInRoot
        val header = compose.onNodeWithContentDescription("Edit Coupon").fetchSemanticsNode().boundsInRoot
        assertTrue("No empty media area", store.top - header.bottom < with(compose.density) { 80.dp.toPx() })
        assertTrue(code.top > store.bottom)
        assertTrue(manual.height > code.top)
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
    fun expiryBadgeMatchesVaultAcrossWarningWindowAndHistoryStates() {
        val zone = ZoneId.systemDefault()
        val evening = LocalDateTime.of(2026, 12, 17, 20, 0)
        val now = Date.from(evening.atZone(zone).toInstant())
        fun afterDays(days: Long) = Date.from(evening.toLocalDate().plusDays(days).atStartOfDay(zone).toInstant())
        var current by mutableStateOf(item.copy(expiryDate = afterDays(3)))
        compose.setContent {
            CouponTrackerTheme {
                CouponOfferTicket(current, "Offer", null, false, now)
            }
        }
        compose.onNodeWithText(context.getString(R.string.ticket_wallet_in_days, 3)).assertIsDisplayed()
        compose.runOnIdle { current = item.copy(expiryDate = afterDays(8)) }
        compose.onNodeWithText(context.getString(R.string.ticket_wallet_in_days, 8)).assertIsDisplayed()
        compose.runOnIdle { current = item.copy(expiryDate = now) }
        compose.onNodeWithText("Expired").assertIsDisplayed()
        compose.runOnIdle { current = current.copy(status = Coupon.Status.USED) }
        compose.onNodeWithText("Used").assertIsDisplayed()
        compose.onNodeWithText("Expired").assertDoesNotExist()
        compose.runOnIdle { current = item.copy(expiryDate = null) }
        compose.onAllNodes(hasText(item.storeName) or hasText("Offer")).assertCountEquals(2)
        compose.onAllNodes(hasText("", substring = true)).assertCountEquals(2)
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
