package com.example.coupontracker.ui.theme

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.Spring
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandTokensTest {
    @Test fun redeemBandIsBlackWithHighContrastCopyInk() {
        assertEquals(Color.Black, RedeemBand.Surface)
        assertEquals(Color.White, RedeemBand.Ink)
        assertTrue(contrast(RedeemBand.Surface, RedeemBand.Ink) >= 7f)
    }

    @Test fun cameraAndTicketTimingRemainIndependent() {
        assertEquals(1_000L, CaptureHints.ModeDelayMillis)
        assertEquals(5_000L, CaptureHints.DismissMillis)
        assertEquals(800L, CaptureHints.PulseMillis)
        assertEquals(-100, CaptureHints.ModeOffsetPx)
        assertEquals(10f, CaptureHints.Layer, 0f)
        assertEquals(500, BrandMotion.HintScrim.durationMillis)
        assertEquals(Spring.StiffnessMediumLow, BrandMotion.ContentSize.stiffness, 0f)
        assertEquals(Spring.StiffnessLow, BrandMotion.HintPulse.stiffness, 0f)
        assertEquals(Spring.DampingRatioMediumBouncy, BrandMotion.HintPulse.dampingRatio, 0f)
        assertEquals(1_536, (BrandMotion.ExtractionSweep.animation as TweenSpec).durationMillis)
        assertEquals(RepeatMode.Restart, BrandMotion.ExtractionSweep.repeatMode)
        assertEquals(1_200, (BrandMotion.CouponPulse.animation as TweenSpec).durationMillis)
        assertEquals(RepeatMode.Reverse, BrandMotion.CouponPulse.repeatMode)
        assertTrue(BrandMotion.ImageCrossfade)
    }

    @Test fun presentationThresholdsPreserveBoundaryValues() {
        assertEquals(1.2f, BrandLayout.LogoMaxFontScale, 0f)
        assertEquals(0f, PreviewZoom.progress(1f), 0f)
        assertEquals(1f, PreviewZoom.progress(5f), 0f)
        assertEquals(2.5f, PreviewZoom.DoubleTap, 0f)
        assertEquals(0.8f, PreviewZoom.StepOut, 0f)
        assertEquals(1.2f, PreviewZoom.StepIn, 0f)
        for (palette in listOf(BrandColors.Light, BrandColors.Dark)) with(palette) {
            assertEquals(Warning, rateInk(0.8f))
            assertEquals(Success, rateInk(0.81f))
            assertEquals(Error, trendInk(0f))
            assertEquals(Success, trendInk(0.01f))
            assertTrue(contrast(Success, Surface) >= 3f)
            assertTrue(contrast(Warning, Surface) >= 3f)
            assertTrue(contrast(Accent, Surface) >= 3f)
        }
    }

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

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance() + 0.05f
        val y = b.luminance() + 0.05f
        return maxOf(x, y) / minOf(x, y)
    }

    @Test fun vaultFillRolesAreIndependentOfNeutralSurfaces() {
        with(BrandColors.Dark) {
            assertEquals(Color(0xFF141414), Background)
            assertEquals(Color(0xFF1F1F1F), Surface)
            assertEquals(Color(0xFF222222), SurfaceVariant)
            assertEquals(Color(0xFF363636), tickets.active)
            assertEquals(Color(0xFF303030), tickets.history)
            assertEquals(tickets.history, tickets.usedBody)
        }
        with(BrandColors.Light) {
            assertEquals(Surface, tickets.active)
            assertEquals(SurfaceVariant, tickets.history)
            assertEquals(Surface, tickets.usedBody)
        }
        for (palette in listOf(BrandColors.Light, BrandColors.Dark)) with(palette) {
            for (text in listOf(OnSurface, OnSurfaceVariant, Accent, Error)) {
                assertTrue(contrast(text, tickets.active) >= 4.5f)
            }
            for (paper in listOf(tickets.history, tickets.usedBody)) {
                for (text in listOf(HistoryOffer, HistoryText, OnSurface, OnSurfaceVariant)) {
                    assertTrue(contrast(text, paper) >= 4.5f)
                }
            }
        }
    }

    @Test fun historyAndControlContrastAcrossThemes() {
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
