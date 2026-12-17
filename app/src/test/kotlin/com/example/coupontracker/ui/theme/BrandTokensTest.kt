package com.example.coupontracker.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTokensTest {
    @Test fun visibleFacesAndTargetsAreIndependent() {
        assertEquals(36.dp, BrandDimensions.FilterHeight)
        assertEquals(48.dp, BrandDimensions.TouchTarget)
        assertEquals(52.dp, BrandDimensions.PrimaryAction)
        assertEquals(62.dp, BrandDimensions.FormField)
        assertEquals(2.dp, BrandInteraction.FocusWidth)
        assertEquals(3.dp, BrandInteraction.FocusGap)
        assertTrue(BrandDimensions.FilterHeight + (BrandInteraction.FocusWidth + BrandInteraction.FocusGap) * 2 <= BrandDimensions.TouchTarget)
        assertEquals(146.dp, BrandDimensions.TicketBody)
        assertEquals(52.dp, BrandDimensions.TicketCode)
        assertTrue(BrandInteraction.Press > BrandInteraction.Hover)
    }

    @Test fun historyAndControlContrastAcrossThemes() {
        fun contrast(a: Color, b: Color): Float {
            val x = a.luminance() + 0.05f
            val y = b.luminance() + 0.05f
            return maxOf(x, y) / minOf(x, y)
        }
        for (palette in listOf(BrandColors.Light, BrandColors.Dark)) with(palette) {
            for (surface in listOf(Surface, SurfaceVariant)) {
                assertTrue(contrast(HistoryOffer, surface) >= 4.5f)
                assertTrue(contrast(HistoryText, surface) >= 4.5f)
                assertTrue(contrast(OnSurface, surface) >= 3f)
            }
            assertTrue(contrast(Accent, OnAccent) >= 4.5f)
            assertTrue(contrast(OnSurface, Background) >= 3f)
        }
    }
}
