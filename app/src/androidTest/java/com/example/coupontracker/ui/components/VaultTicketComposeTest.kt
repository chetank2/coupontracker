package com.example.coupontracker.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.processing.CandidateSourceArtifact
import com.example.coupontracker.domain.usecase.RemainingArea
import com.example.coupontracker.extraction.candidate.PixelBounds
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
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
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
    fun shortAndLongOffersStartAtTheSameInset() {
        val offer = mutableStateOf("Free")
        val dark = mutableStateOf(false)
        compose.setContent {
            CouponTrackerTheme(darkTheme = dark.value) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    Box(Modifier.testTag("sample").width(360.dp).background(BrandColors.Background).padding(16.dp)) {
                        WalletStack(
                            coupons = listOf(CouponCardModel("Atlas", 'A', null, offer.value, "DEMO", "Today", canDelete = true)),
                            ticketWallet = true, onCouponTap = {}, onDelete = {},
                        )
                    }
                }
            }
        }
        val long = "Complimentary membership with every qualifying purchase"
        val density = compose.density
        for (night in listOf(false, true)) {
            val theme = if (night) "dark" else "light"
            fun offsets(value: String, name: String): List<Offset> {
                compose.runOnIdle { dark.value = night; offer.value = value }
                val origin = compose.onNodeWithTag("sample").fetchSemanticsNode().boundsInRoot.topLeft
                fun text(label: String) = compose.onNodeWithText(label, useUnmergedTree = true)
                    .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val menu = compose.onNodeWithContentDescription("Coupon actions for Atlas").fetchSemanticsNode().boundsInRoot
                val brand = text("Atlas")
                val headline = text(value)
                assertEquals("16dp page + 8dp header", with(density) { 24.dp.toPx() }, menu.top - origin.y, 1f)
                assertEquals("16dp page + 16dp body", with(density) { 32.dp.toPx() }, brand.left - origin.x, 1f)
                assertEquals(brand.left, headline.left, 1f)
                assertTrue(text("DEMO").top > headline.bottom)
                if (value == long) assertTrue(headline.height > with(density) { 32.dp.toPx() })
                capture("$theme-$name")
                return listOf(brand.topLeft - origin, headline.topLeft - origin, menu.topLeft - origin)
            }
            assertEquals(offsets("Free", "short"), offsets(long, "wrapped"))
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun queueStatesShareTicketEdgesAndStub() {
        val dark = mutableStateOf(false)
        val mode = mutableStateOf("loading")
        val area = RemainingArea(
            "s", 0, "panel", CandidateSourceArtifact(
                "fixture", "fixture", 100, 200, 0, "hash", 1, "TEST", 1.0,
            ), PixelBounds(5, 10, 95, 80), mapOf("ticket" to (1L to PixelBounds(5, 100, 95, 190))),
        )
        compose.setContent {
            CouponTrackerTheme(darkTheme = dark.value) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    Box(Modifier.testTag("sample").width(382.dp).background(BrandColors.Background).padding(16.dp)) {
                        CandidateSessionCard(
                            session = CandidateSessionUiModel(
                                "s", area.source.normalizedUri.takeIf { mode.value == "area" },
                                if (mode.value == "failed") "FAILED" else "REVIEW_REQUIRED",
                                0, if (mode.value == "ready") 1 else 0,
                            ),
                            loading = mode.value == "loading",
                            area = area.takeIf { mode.value == "area" },
                            onOpen = {}, onRetry = {}, onRemove = {}, onSkip = {},
                        )
                    }
                }
            }
        }
        val actions = mapOf(
            "loading" to emptyList(), "ready" to listOf("Open coupon"), "area" to listOf("Check remaining area"),
            "failed" to listOf("Retry", "Remove"), "recovery" to listOf("Retry", "Remove"),
        )
        for (night in listOf(false, true)) for ((state, expected) in actions) {
            compose.runOnIdle { dark.value = night; mode.value = state }
            val image = capture((if (night) "dark" else "light") + "-queue-" + state)
            val fill = if (night) Color(0xFF363636) else Color.White
            val canvas = if (night) Color(0xFF141414) else BrandColors.Light.Background
            assertTicketEdges(image, canvas.toArgb())
            val frame = compose.onNodeWithTag("sample").fetchSemanticsNode().boundsInRoot
            val inset = with(compose.density) { 16.dp.roundToPx() }
            val stub = with(compose.density) { 52.dp.roundToPx() }
            val seam = image.height - inset - stub
            assertTrue(seam - inset >= with(compose.density) { 146.dp.roundToPx() })
            val width = image.width - inset * 2
            val notch = with(compose.density) { 9.dp.toPx() }
            val span = width - notch * 2
            val holes = (span / with(compose.density) { 8.dp.toPx() }).roundToInt()
            for (i in 0 until holes) {
                val x = inset + floor(notch + (i + 0.5f) * span / holes).toInt()
                assertEquals("$state seam", canvas.toArgb(), image.getPixel(x, seam))
            }
            for (y in listOf(inset + inset / 2, seam + stub / 2)) {
                val paper = (inset until image.width - inset).count { image.getPixel(it, y) == fill.toArgb() }
                assertTrue("$state fill at $y", paper > width / 3)
            }
            for (action in actions.values.flatten().distinct()) {
                val node = compose.onNodeWithText(action)
                if (action in expected) {
                    val bounds = node.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                    assertTrue("$action in stub", bounds.top >= frame.top + seam - 1f && bounds.bottom <= frame.bottom - inset + 1f)
                } else node.assertDoesNotExist()
            }
        }
    }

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
            assertEquals(palette.OnSurface.copy(alpha = if (night) 0.08f else 0.06f), palette.CardKeyline)
            assertTrue(palette.CardKeyline != palette.Stroke && palette.CardKeyline != palette.Divider)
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
                compose.onNodeWithText("DEMO300").assertIsDisplayed()
                compose.onNodeWithText("Code ••••••").assertDoesNotExist()
                val image = capture("$theme-${state.substringBefore(' ')}")
                assertTicket(image, palette, when (state) {
                    "Expired" -> CouponCardState.Expired
                    "Used" -> CouponCardState.Redeemed
                    else -> CouponCardState.Default
                }, state)
                compose.runOnIdle { sample.value = null }
                compose.onNodeWithText("Extracting coupon").assertIsDisplayed()
            }
            compose.runOnIdle {
                large.value = true
                sample.value = coupon.copy(storeName = "Atlas Outdoor Supplies", status = Coupon.Status.USED)
            }
            compose.onNodeWithText("Used").assertIsDisplayed()
            compose.onNodeWithText("DEMO300").assertIsDisplayed()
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
        val body = when (state) {
            CouponCardState.Expired -> palette.tickets.history
            CouponCardState.Redeemed -> palette.tickets.usedBody
            else -> palette.tickets.active
        }
        val stub = if (state == CouponCardState.Redeemed) palette.tickets.history else body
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
        val history = state == CouponCardState.Expired || state == CouponCardState.Redeemed
        val supporting = if (history) palette.HistoryText else palette.OnSurfaceVariant
        val headline = if (history) palette.HistoryOffer else palette.OnSurface
        assertTrue("$state supporting text", supporting.toArgb() in pixels)
        val offer = compose.onNodeWithText("₹300 off", useUnmergedTree = true).captureToImage().asAndroidBitmap()
        assertTrue("$state offer", headline.toArgb() in offer.pixels())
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
            assertTrue("Lift outside ticket", pixel(inset - 1.dp.roundToPx(), inset + 60.dp.roundToPx()) != background)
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
    @SdkSuppress(minSdkVersion = 26)
    fun perforationsExposeTheParentAcrossBothEdges() {
        val state = mutableStateOf<CouponCardState>(CouponCardState.Default)
        val bodyHeight = mutableStateOf(146.dp)
        val dark = mutableStateOf(false)
        val left = Color.Magenta
        val right = Color.Cyan
        compose.setContent {
            CouponTrackerTheme(darkTheme = dark.value) {
                Box(
                    Modifier.testTag("sample").width(362.dp).drawBehind {
                        drawRect(left)
                        drawRect(right, topLeft = Offset(size.width / 2f, 0f))
                    }.padding(12.dp),
                ) {
                    VaultTicket(
                        state = state.value,
                        inVault = true,
                        body = {
                            check(state.value != CouponCardState.Loading) { "Loading leaked the offer slot" }
                            Box(Modifier.height(bodyHeight.value))
                        },
                        stub = { check(state.value != CouponCardState.Loading) { "Loading leaked the code slot" } },
                    )
                }
            }
        }
        with(compose.density) {
            val inset = 12.dp.roundToPx()
            val states = listOf(
                "active" to CouponCardState.Default,
                "expired" to CouponCardState.Expired,
                "loading" to CouponCardState.Loading,
                "used" to CouponCardState.Redeemed,
            )
            for (night in listOf(false, true)) for ((label, current) in states) {
                compose.runOnIdle { dark.value = night; state.value = current }
                val name = if (night) "dark-$label" else label
                val image = capture("holes-$name")
                val width = image.width - 2 * inset
                val body = 146.dp.roundToPx()
                val used = current == CouponCardState.Redeemed
                val angle = if (used) Math.toRadians(1.8) else 0.0
                val gap = if (used) 2.dp.roundToPx() else 0
                val drop = ceil(width * sin(angle)).toInt()
                val stub = image.height - 2 * inset - body - gap - drop
                assertEquals(name, 52.dp.roundToPx(), stub)

                // Sample in each piece's local coordinates, including the detached edge.
                fun checkPixel(x: Float, lower: Boolean, opening: Boolean, distance: Float = 0.8.dp.toPx()) {
                    val radians = if (lower) angle else 0.0
                    val y = if (lower) distance else -distance
                    val px = inset + floor(x * cos(radians) - y * sin(radians)).toInt()
                    val py = inset + body + (if (lower) gap else 0) +
                        floor(x * sin(radians) + y * cos(radians)).toInt()
                    val expected = if (px < image.width / 2) left else right
                    val actual = image.getPixel(px, py)
                    val location = "$name ($px, $py) lower=$lower opening=$opening"
                    if (opening) {
                        assertEquals(location, expected.toArgb(), actual)
                    } else {
                        assertTrue(location, actual != left.toArgb() && actual != right.toArgb())
                    }
                }
                val notch = 9.dp.toPx()
                val span = width - 2 * notch
                val count = (span / 8.dp.toPx()).roundToInt()
                for (lower in listOf(false, true)) {
                    // A shadow can close the mouth outside the card while the inner cut stays clear.
                    for (edge in listOf(0f, width.toFloat())) {
                        for (offset in -2..2) for (depth in listOf(1, 3, 5)) {
                            checkPixel(edge + offset.dp.toPx(), lower, opening = true, distance = depth.dp.toPx())
                        }
                    }
                    for (index in 0 until count) {
                        checkPixel(notch + (index + 0.5f) * span / count, lower, opening = true)
                        if (index > 0) checkPixel(notch + index * span / count, lower, opening = false)
                    }
                }
            }
            // A taller body must leave the code minimum unchanged.
            for (height in listOf(182.dp, 260.dp)) {
                compose.runOnIdle {
                    state.value = CouponCardState.Default
                    bodyHeight.value = height
                }
                val ticket = compose.onNodeWithTag("sample").fetchSemanticsNode().boundsInRoot
                val stub = ticket.height.roundToInt() - 2 * inset - height.roundToPx()
                assertEquals(52.dp.roundToPx(), stub)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun centeredCodeUsesWholeStubAndLongCodesGrowAboveNextRow() {
        val enlarged = mutableStateOf(false)
        val longCode = "AB72Z-".repeat(14)
        var detailTaps = 0
        compose.setContent {
            CouponTrackerTheme(darkTheme = false) {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, if (enlarged.value) 1.6f else 1f)) {
                    Column(Modifier.testTag("sample").width(320.dp).background(BrandColors.Background).padding(12.dp)) {
                        val model = coupon.toCouponCardModel(now = date(0)).let {
                            if (enlarged.value) it.copy(brandName = "Atlas Outdoor Supplies", code = longCode)
                            else it.copy(condition = null)
                        }
                        CouponCard(
                            model = model,
                            state = if (enlarged.value) CouponCardState.Redeemed else CouponCardState.Default,
                            variant = CouponCardVariant.WalletStack,
                            ticketWallet = true,
                            onTap = { detailTaps++ },
                            modifier = Modifier.testTag("ticket"),
                        )
                        Box(Modifier.testTag("next").fillMaxWidth().height(12.dp).background(BrandColors.Stroke))
                    }
                }
            }
        }
        val ticket = compose.onNodeWithTag("ticket")
        val frame = ticket.fetchSemanticsNode().boundsInRoot
        val seam = with(compose.density) { 146.dp.roundToPx() }
        val stub = with(compose.density) { 52.dp.roundToPx() }
        assertEquals(seam + stub, frame.height.roundToInt())
        fun assertCentered(label: String) {
            val text = compose.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertEquals(frame.center.x, text.center.x, 1f)
            assertEquals(frame.top + seam + stub / 2f, text.center.y, 1f)
        }
        capture("code-centered")
        assertCentered("DEMO300")
        compose.mainClock.autoAdvance = false
        val inset = with(compose.density) { 8.dp.toPx() }
        for (y in listOf(seam + inset, frame.height - inset)) {
            ticket.performTouchInput { click(Offset(center.x, y)) }
            compose.mainClock.advanceTimeBy(500)
            assertCentered("DEMO300")
            compose.mainClock.advanceTimeBy(4_100)
            compose.onNodeWithText("DEMO300").assertIsDisplayed()
        }
        compose.mainClock.autoAdvance = true
        compose.runOnIdle {
            assertEquals(2, detailTaps)
            enlarged.value = true
        }
        compose.onNodeWithText(longCode).assertIsDisplayed()
        capture("code-wrapped-used")
        val code = compose.onNodeWithText(longCode, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val terms = compose.onNodeWithText("on orders above ₹1,499", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val next = compose.onNodeWithTag("next").fetchSemanticsNode().boundsInRoot
        assertTrue(code.height > with(compose.density) { 124.dp.toPx() })
        assertTrue(terms.bottom < code.top && code.bottom < next.top)
        assertTrue(ticket.fetchSemanticsNode().boundsInRoot.bottom <= next.top)
    }

    @Test
    fun secondRowAndFilteredResultKeepDetailsMenuAndVisibleCode() {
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
        compose.onAllNodesWithText("DEMO300").assertCountEquals(2)
        compose.onNodeWithText("Cedar").assertHeightIsAtLeast(146.dp).performClick()
        compose.onNodeWithContentDescription("Coupon actions for Cedar").performClick()
        compose.onNodeWithText("Restore").assertDoesNotExist()
        compose.onNodeWithText("Delete").assertIsDisplayed()
        compose.onNodeWithText("Mark used").performClick()
        compose.runOnIdle { assertEquals(1, tapped); assertEquals(1, marked); filtered.value = true }
        compose.onNodeWithText("Atlas").assertDoesNotExist()
        compose.onNodeWithText("Cedar").assertHeightIsAtLeast(146.dp)
        compose.onNodeWithText("DEMO300").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(0, tapped) }
    }

    @Test
    fun bothRenderersWrapAtTheSameOfferSizeAndAlwaysShowTheCode() {
        val vault = mutableStateOf(true)
        val offer = mutableStateOf("Free")
        val code = "LONGCODE42".repeat(3)
        compose.setContent {
            CouponTrackerTheme {
                Box(Modifier.width(268.dp)) {
                    CouponCard(
                        model = coupon.toCouponCardModel(now = date(0)).copy(
                            valueLabel = offer.value, condition = null, code = code
                        ),
                        state = CouponCardState.Default, variant = CouponCardVariant.List,
                        ticketWallet = vault.value, onTap = {},
                    )
                }
            }
        }
        fun layout(label: String): TextLayoutResult {
            val results = mutableListOf<TextLayoutResult>()
            val node = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val result = results.single()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            val info = "vault=${vault.value} length=${label.length} node=$bounds text=${result.size}"
            assertEquals(info, label, result.layoutInput.text.text)
            assertTrue(info, bounds.width >= result.size.width && bounds.height >= result.size.height)
            assertTrue(info, !result.didOverflowHeight)
            // Semantics can return a paragraph wider than a short wrap-content Text.
            // Check the actual lines, including the last character, inside the visible node.
            var end = 0
            for (i in 0 until result.lineCount) {
                val left = result.getLineLeft(i)
                val right = result.getLineRight(i)
                val top = result.getLineTop(i)
                val bottom = result.getLineBottom(i)
                val line = "$info line=$i x=$left..$right y=$top..$bottom"
                assertEquals(line, end, result.getLineStart(i))
                assertTrue(line, !result.isLineEllipsized(i))
                assertTrue(line, left >= 0 && right <= result.size.width && right > left)
                assertTrue(line, top >= 0 && bottom <= result.size.height && bottom > top)
                end = result.getLineEnd(i)
            }
            assertEquals(info, label.length, end)
            return result
        }
        for (wallet in listOf(true, false)) {
            for (text in listOf("Free", "Save on essentials", "Complimentary membership with every qualifying purchase")) {
                compose.runOnIdle { vault.value = wallet; offer.value = text }
                val measured = layout(text)
                assertEquals(26.sp, measured.layoutInput.style.fontSize)
                assertEquals(32.sp, measured.layoutInput.style.lineHeight)
                if (text.length > 36) assertTrue(measured.lineCount > 1)
                assertTrue(layout(code).lineCount > 1)
                compose.onNodeWithText("••••••", useUnmergedTree = true).assertDoesNotExist()
            }
        }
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
