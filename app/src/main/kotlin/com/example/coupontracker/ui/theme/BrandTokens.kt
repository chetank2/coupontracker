package com.example.coupontracker.ui.theme

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Visual roles shared across controls, independent of touch bounds. */
internal object BrandInteraction {
    val FocusWidth = 2.dp
    val FocusGap = 3.dp
    const val Hover = 0.08f
    const val Press = 0.14f
    const val PressScale = 0.97f
    const val TransitionMillis = 140
    const val HintOpacity = 0.9f
    const val PulseStart = 0.9f
    const val PulseEnd = 1.1f
}

internal object TicketStyle {
    const val Tilt = 1.8f
    const val ArtworkRatio = 1.618033988749895
    const val ContourOpacityScale = 3f
    val BodyShape = BrandShapes.CouponCard.copy(
        bottomStart = BrandShapes.Sharp.bottomStart, bottomEnd = BrandShapes.Sharp.bottomEnd,
    )
    val StubShape = BrandShapes.CouponCard.copy(
        topStart = BrandShapes.Sharp.topStart, topEnd = BrandShapes.Sharp.topEnd,
    )
}

internal object BrandType {
    val Emphasis = FontWeight.SemiBold
    val Medium = FontWeight.Medium
    val Regular = FontWeight.Normal
    val Offer = BrandTypography.HeadlineMedium.copy(fontWeight = FontWeight.Medium)
    val Heading = BrandTypography.TitleMedium
    val Title = BrandTypography.TitleLarge
    val Support = BrandTypography.BodyMedium
    val Action = BrandTypography.LabelLarge
    val Code = Action.tabularNumerals()
    val Label = BrandTypography.LabelMedium.copy(fontWeight = FontWeight.SemiBold)
}


/** Opacities for the clipped ticket edges and surface keylines. */
data class CardDepth(val keyline: Float, val ambient: Float, val contact: Float, val rim: Float) {
    companion object {
        val Light = CardDepth(keyline = 0.06f, ambient = 0.055f, contact = 0.12f, rim = 0.15f)
        val Dark = CardDepth(keyline = 0.08f, ambient = 0.22f, contact = 0.32f, rim = 0.36f)
        val RimWidth = 0.6.dp
    }
}

internal object BrandLayout {
    const val ActionSheet = 0.34f
    const val ChoiceSheet = 0.54f
    const val FilterSheet = 0.82f
    const val FeedbackWeight = 2f
    const val LogoMaxFontScale = 1.2f
    const val EmptyWidth = 0.9f
    const val HintWidth = 0.8f
    const val PrimaryWeight = 1.65f
    const val SourceAspect = 350f / 270f
    const val StampAngle = -18f
    val DashLength = 4.dp
}


internal object CaptureHints {
    const val ModeDelayMillis = 1_000L
    const val DismissMillis = 5_000L
    const val PulseMillis = 800L
    const val Layer = 10f
    // TooltipOverlay forwards this physical offset to IntOffset. Do not scale it again.
    const val ModeOffsetPx = -100
}

internal object PreviewZoom {
    const val Fit = 1f
    const val Max = 5f
    const val DoubleTap = 2.5f
    const val StepIn = 1.2f
    const val StepOut = 0.8f

    fun progress(scale: Float) = (scale - Fit) / (Max - Fit)
}
