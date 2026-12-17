package com.example.coupontracker.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.size
import com.example.coupontracker.ui.screen.SmartCaptureGuide
import com.example.coupontracker.ui.viewmodel.CaptureMode
import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.compose.rememberNavController
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.camera.CaptureReadiness
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.ui.components.CouponExpiryPanel
import com.example.coupontracker.ui.components.ImagePreviewDialog
import com.example.coupontracker.ui.components.SystemOverviewCards
import com.example.coupontracker.ui.components.ThemeSelector
import com.example.coupontracker.ui.details.CouponOfferTicket
import com.example.coupontracker.ui.home.HomeLifecycleTab
import com.example.coupontracker.ui.home.HomeLifecycleTabs
import com.example.coupontracker.ui.home.HomeTabCounts
import com.example.coupontracker.ui.review.CropPreview
import com.example.coupontracker.ui.review.UserCropUiState
import com.example.coupontracker.ui.screen.CouponFormScreen
import com.example.coupontracker.ui.screen.ReadinessIndicator
import com.example.coupontracker.ui.screen.UseCouponExample
import com.example.coupontracker.ui.settings.VerifierStatus
import com.example.coupontracker.ui.theme.BodyFamily
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import com.example.coupontracker.ui.viewmodel.CandidateFormStage
import com.example.coupontracker.ui.viewmodel.CouponFormUiState
import com.example.coupontracker.ui.viewmodel.CouponFormViewModel
import com.example.coupontracker.util.LearningProgress
import com.example.coupontracker.util.SystemPerformance
import com.example.coupontracker.util.ThemeMode
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 28)
class DesignSystemAuditComposeTest {
    @get:Rule val compose = createComposeRule()
    private val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    @Test
    fun uploadReadingAndReviewInheritSelectedAppearance() {
        val reading = CouponFormUiState(isProcessing = true, candidateStage = CandidateFormStage.PROCESSING)
        val review = CouponFormUiState(candidateId = "candidate", candidateStage = CandidateFormStage.REVIEW)
        val state = MutableStateFlow(reading)
        val model = mockk<CouponFormViewModel> { every { uiState } returns state }
        var systemDark by mutableStateOf(false)
        var selection by mutableStateOf(ThemeMode.DARK)
        lateinit var bars: WindowInsetsControllerCompat
        compose.setContent {
            val view = LocalView.current
            bars = WindowCompat.getInsetsController((view.context as Activity).window, view)
            CouponTrackerTheme(darkTheme = systemDark, themeMode = selection) {
                Box(Modifier.fillMaxSize().testTag("fixture")) {
                    CouponFormScreen(rememberNavController(), imageUri = null, viewModel = model)
                }
            }
        }
        for ((mode, system, dark) in listOf(
            Triple(ThemeMode.DARK, false, true),
            Triple(ThemeMode.LIGHT, true, false),
            Triple(ThemeMode.SYSTEM, true, true),
            Triple(ThemeMode.SYSTEM, false, false),
        )) {
            val palette = if (dark) BrandColors.Dark else BrandColors.Light
            compose.runOnIdle { selection = mode; systemDark = system }
            for ((page, title) in listOf(reading to "Reading coupon", review to "Review coupon")) {
                compose.runOnIdle { state.value = page }
                compose.onNodeWithText(title).assertIsDisplayed()
                val image = fixture()
                val label = "$mode (system dark=$system) $title"
                assertEquals(label, palette.Background.toArgb(), image.getPixel(2, image.height / 2))
                assertInk(title, palette.OnSurface)
                compose.runOnIdle { assertEquals(label, !dark, bars.isAppearanceLightStatusBars) }
            }
        }
    }

    @Test
    fun sharedTypeAndStatusRolesAcrossThemes() {
        var night by mutableStateOf(false)
        var page by mutableStateOf("type")
        var large by mutableStateOf(false)
        val code = "O0 I1l B8 · ₹1,499 · कूपन"
        val coupon = Coupon(storeName = "Atlas", description = "On orders over ₹1,499", redeemCode = null, imageUri = null)
        compose.setContent {
            CouponTrackerTheme(darkTheme = night) {
                val density = Density(LocalDensity.current.density, if (large) 1.6f else 1f)
                CompositionLocalProvider(LocalDensity provides density) {
                    Surface(Modifier.testTag("fixture").fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            when (page) {
                                "type" -> {
                                    HomeLifecycleTabs(HomeLifecycleTab.ACTIVE, HomeTabCounts(2, 4, 1)) {}
                                    ThemeSelector(if (night) ThemeMode.DARK else ThemeMode.LIGHT, {})
                                    Text(code, style = MaterialTheme.typography.titleMedium)
                                    CouponOfferTicket(coupon, coupon.description, "₹300 off", false)
                                }
                                "onboarding" -> UseCouponExample()
                                "status" -> {
                                    VerifierStatus("Ready — verification enabled", true)
                                    VerifierStatus("Installed — runtime unavailable", false)
                                    CouponExpiryPanel("", Modifier.fillMaxWidth(), true, null) {}
                                    CaptureReadiness.values().forEach { ReadinessIndicator(it) }
                                }
                                "dashboard" -> {
                                    for (rate in listOf(0.81f, 0.8f)) {
                                        SystemOverviewCards(SystemPerformance(
                                            100, rate, emptyMap(), null, LearningProgress(0, 0, 0f), emptyList(),
                                        ))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        assertEquals(20.dp, BrandSpacing.ContentEdge)
        assertEquals(48.dp, BrandDimensions.TouchTarget)
        assertEquals(52.dp, BrandDimensions.TicketCode)
        assertEquals(26.sp, BrandTypography.HeadlineMedium.fontSize)
        assertEquals(32.sp, BrandTypography.HeadlineMedium.lineHeight)
        assertEquals(BodyFamily, BrandTypography.DisplayHero.fontFamily)
        for (dark in listOf(false, true)) {
            val theme = if (dark) "dark" else "light"
            val palette = if (dark) BrandColors.Dark else BrandColors.Light
            compose.runOnIdle { night = dark }
            for (enlarged in listOf(false, true)) {
                compose.runOnIdle { page = "type"; large = enlarged }
                save("$theme-type-${if (enlarged) "large" else "standard"}", fixture())
                val tab = layout("Active 4")
                assertEquals(0.1.sp, tab.layoutInput.style.letterSpacing)
                val mode = layout("Light")
                assertEquals(0.2.sp, mode.layoutInput.style.letterSpacing)
                layout(code)
                layout("₹300 off")
            }
            compose.runOnIdle { page = "onboarding"; large = false }
            save("$theme-onboarding", fixture())
            layout("₹300 off")
            compose.runOnIdle { page = "status" }
            save("$theme-status", fixture())
            assertInk("Ready — verification enabled", palette.Success)
            assertInk("Installed — runtime unavailable", palette.OnSurfaceVariant)
            assertInk("Add date", palette.Warning)
            compose.onNodeWithText("Ready to capture").assertIsDisplayed()
            compose.onNodeWithText("No text detected").assertIsDisplayed()
            compose.runOnIdle { page = "dashboard" }
            save("$theme-dashboard", fixture())
            assertInk("81%", palette.Success)
            assertInk("80%", palette.Warning)
        }
    }

    @Test
    fun cameraGuideShowsForegroundAndBacking() {
        var night by mutableStateOf(false)
        var mode by mutableStateOf<CaptureMode?>(null)
        compose.setContent {
            CouponTrackerTheme(darkTheme = night) {
                Box(Modifier.size(314.dp).testTag("fixture").drawBehind {
                    drawRect(Color.White)
                    val half = size.width / 2
                    drawRect(Color.Black, Offset(half, 0f), Size(half, size.height))
                }) {
                    SmartCaptureGuide(mode)
                }
            }
        }
        for (dark in listOf(false, true)) {
            val palette = if (dark) BrandColors.Dark else BrandColors.Light
            val theme = if (dark) "dark" else "light"
            compose.runOnIdle { night = dark; mode = null }
            val background = fixture()
            compose.runOnIdle { mode = CaptureMode.MANUAL }
            assertTrue("No guide on manual entry", background.sameAs(fixture()))
            for ((capture, ink) in listOf(
                CaptureMode.SINGLE_COUPON to palette.Accent,
                CaptureMode.MULTIPLE_COUPONS to palette.Warning,
                CaptureMode.QR_CODE to palette.Success,
            )) {
                compose.runOnIdle { mode = capture }
                val image = fixture()
                save("$theme-guide-${capture.name.lowercase()}", image)
                val padding = with(compose.density) { 32.dp.roundToPx() }
                val side = minOf(image.height - 2 * padding, with(compose.density) { 250.dp.roundToPx() })
                val top = (image.height - side + 1) / 2
                val foreground = top + with(compose.density) { 1.dp.roundToPx() }
                val backing = top + with(compose.density) { 3.dp.roundToPx() }
                for (x in listOf(image.width / 3, 2 * image.width / 3)) {
                    assertEquals("$theme $capture ink", ink.toArgb(), image.getPixel(x, foreground))
                    assertEquals("$theme $capture backing", palette.Surface.toArgb(), image.getPixel(x, backing))
                    val center = image.height / 2
                    assertEquals("Uncovered center", background.getPixel(x, center), image.getPixel(x, center))
                }
            }
        }
    }

    @Test
    fun previewAndCropRemainVisibleOverBrightAndDarkMedia() {
        val images = listOf(Color.White, Color.Black).mapIndexed { index, color ->
            val file = File(cache, "audit-source-$index.png")
            val bitmap = Bitmap.createBitmap(240, 480, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color.toArgb())
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            Uri.fromFile(file).toString()
        }
        var night by mutableStateOf(false)
        var source by mutableStateOf(0)
        var open by mutableStateOf(false)
        compose.setContent {
            CouponTrackerTheme(darkTheme = night) {
                CropPreview(
                    UserCropUiState(sourceUri = images[source], sourceWidth = 240, sourceHeight = 480),
                    Modifier.testTag("fixture").height(340.dp),
                )
                if (open) ImagePreviewDialog(images[source], onDismiss = { open = false })
            }
        }
        for (dark in listOf(false, true)) {
            for (index in images.indices) {
                val expected = if (index == 0) Color.White.toArgb() else Color.Black.toArgb()
                val sample = "${if (dark) "dark" else "light"}-$index"
                compose.runOnIdle { night = dark; source = index }
                compose.waitUntil(8_000) {
                    val crop = fixture()
                    crop.getPixel(crop.width / 2, crop.height / 2) == expected
                }
                val crop = fixture()
                save("$sample-crop", crop)
                assertTrue(crop.hasColor(Color.Black) && crop.hasColor(Color.White))
                compose.runOnIdle { open = true }
                compose.onNodeWithText("Double-tap to zoom").assertIsDisplayed()
                compose.waitUntil(8_000) {
                    val preview = dialog()
                    preview.getPixel(preview.width / 2, preview.height / 3) == expected
                }
                save("$sample-preview", dialog())
                assertInk("Double-tap to zoom", Color.White)
                compose.onNodeWithContentDescription("Zoom in").performClick()
                compose.onNodeWithText("Double-tap to zoom").assertDoesNotExist()
                compose.onNodeWithContentDescription("Reset zoom").performClick()
                compose.onNodeWithText("Double-tap to zoom").assertIsDisplayed()
                compose.onNodeWithContentDescription("Close").performClick()
            }
        }
    }

    private fun layout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().also {
            assertEquals(text, BodyFamily, it.layoutInput.style.fontFamily)
            // Semantics can return a paragraph as wide as the incoming constraints
            // (unbounded for scrolling tabs). Check each rendered line against its own box.
            assertFalse(text, it.multiParagraph.didExceedMaxLines)
            assertTrue(text, it.lineCount > 0)
            assertEquals(text, text.length, it.getLineEnd(it.lineCount - 1))
            for (line in 0 until it.lineCount) {
                val left = it.getLineLeft(line)
                val right = it.getLineRight(line)
                val top = it.getLineTop(line)
                val bottom = it.getLineBottom(line)
                val bounds = "$text line $line ($left, $top)–($right, $bottom) in ${it.size}"
                assertFalse(bounds, it.isLineEllipsized(line))
                assertTrue(bounds, left >= 0 && right > left && right <= it.size.width)
                assertTrue(bounds, top >= 0 && bottom > top && bottom <= it.size.height)
            }
        }
    }

    private fun assertInk(text: String, color: Color) {
        val bitmap = compose.onNodeWithText(text, useUnmergedTree = true).captureToImage().asAndroidBitmap()
        assertTrue(text, bitmap.hasColor(color))
    }

    private fun Bitmap.hasColor(color: Color): Boolean {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return color.toArgb() in pixels
    }

    private fun fixture() = compose.onNodeWithTag("fixture").captureToImage().asAndroidBitmap()
    private fun dialog() = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()

    private fun save(name: String, image: Bitmap) {
        File(cache, "design-system-$name.png").outputStream().use {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
