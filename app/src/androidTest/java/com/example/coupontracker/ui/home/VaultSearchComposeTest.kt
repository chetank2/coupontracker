package com.example.coupontracker.ui.home

import android.graphics.Bitmap
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.data.SortOrder
import com.example.coupontracker.ui.components.FilterSortBottomSheet
import com.example.coupontracker.ui.model.FilterState
import com.example.coupontracker.ui.theme.CouponTrackerTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 28)
class VaultSearchComposeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun allOriginsSupportFocusedSearchFiltersAndBack() {
        var selected by mutableStateOf(HomeLifecycleTab.ACTIVE)
        var query by mutableStateOf("")
        var sheet by mutableStateOf(false)
        var filtered by mutableStateOf(false)
        var count by mutableStateOf(0)
        var details by mutableStateOf(false)
        var settings = 0
        var night by mutableStateOf(false)
        lateinit var back: OnBackPressedDispatcher
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            CouponTrackerTheme(darkTheme = night) {
                val density = Density(LocalDensity.current.density, if (night) 1.6f else 1f)
                CompositionLocalProvider(LocalDensity provides density) {
                    val entries = rememberSaveableStateHolder()
                    if (!details) entries.SaveableStateProvider("home") {
                        val search = rememberVaultSearch(selected, sheet, { selected = it }, { query = it })
                        Surface(Modifier.testTag("sample").fillMaxSize()) {
                            Column {
                                VaultHeader(selected, search, filtered, { sheet = true }, { settings++ })
                                if (search.active) {
                                    VaultSearchControls(search, query, { query = it }, 0, filtered) { sheet = true }
                                    VaultEmptyState(search.scope, count, query, filtered, true,
                                        { query = "" }, { filtered = false }, search.close)
                                } else {
                                    HomeLifecycleTabs(selected, HomeTabCounts()) { selected = it }
                                }
                            }
                        }
                    }
                    if (sheet) {
                        FilterSortBottomSheet({ sheet = false }, SortOrder.NAME, FilterState(),
                            emptyList(), emptyList(), onApply = { _, _ -> sheet = false }, onReset = { sheet = false })
                    }
                }
            }
        }
        for (tab in HomeLifecycleTab.values()) {
            compose.runOnIdle { selected = tab; night = tab == HomeLifecycleTab.EXPIRED; count = 0 }
            compose.onNodeWithText("Search coupons").assertDoesNotExist()
            compose.onNodeWithContentDescription("Settings").performClick()
            val filters = compose.onNodeWithContentDescription("Filters")
            if (tab == HomeLifecycleTab.IN_QUEUE) filters.assertDoesNotExist() else filters.assertIsDisplayed()
            capture("search-header-$tab")
            compose.onNodeWithContentDescription("Search coupons").assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp).performClick()
            val box = compose.onNode(hasSetTextAction()).assertIsFocused()
            val history = tab == HomeLifecycleTab.EXPIRED
            compose.onNodeWithText(if (history) "No coupon history" else "No active coupons").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(if (history) HomeLifecycleTab.EXPIRED else HomeLifecycleTab.ACTIVE, selected)
                count = 2
            }
            box.performTextInput("Atlas")
            compose.onNodeWithText("No matching coupons").assertIsDisplayed()
            capture("search-empty-$tab")
            compose.onNodeWithText("Filters").performClick()
            compose.onNodeWithText("Filter and sort").assertIsDisplayed()
            compose.onNodeWithContentDescription("Close filters").performClick()
            compose.waitForIdle()
            box.assertTextContains("Atlas")
            // Details temporarily removes Home from composition. The same owner returns.
            compose.runOnIdle { details = true }
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            compose.runOnIdle { details = false }
            box.assertTextContains("Atlas").assertIsNotFocused()
            compose.runOnIdle { filtered = true }
            compose.onNodeWithContentDescription("Clear search").performClick()
            compose.onNodeWithText("No coupons match your filters").assertIsDisplayed()
            compose.onNodeWithText("Clear filters").performClick()
            compose.runOnIdle { assertTrue(!filtered && query.isEmpty()) }
            box.performTextInput("Keep")
            compose.runOnIdle { filtered = true }
            if (history) compose.onNodeWithContentDescription("Back").performClick()
            else compose.runOnIdle { back.onBackPressed() }
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(tab, selected)
                assertTrue(query.isEmpty() && filtered)
                filtered = false
            }
        }
        assertEquals(3, settings)
    }

    private fun capture(name: String) {
        val bitmap = compose.onNodeWithTag("sample").captureToImage().asAndroidBitmap()
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        File(cache, "$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
