package com.example.coupontracker.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntSize
import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.coupontracker.R

/** Shared Ticket Wallet palette and compatibility aliases. */
object BrandColors {
    @Immutable
    data class TicketSurfaces(
        val active: Color,
        val history: Color,
        val usedBody: Color = history,
    )

    @Immutable
    data class Palette(
        val Background: Color,
        val Surface: Color,
        val SurfaceVariant: Color,
        val SurfaceElevated: Color,
        val OnBackground: Color,
        val OnSurface: Color,
        val OnSurfaceVariant: Color,
        val Muted: Color,
        val HistoryOffer: Color,
        val Disabled: Color,
        val Stroke: Color,
        val Divider: Color,
        val Highlight: Color,
        val Accent: Color,
        val AccentVariant: Color,
        val OnAccent: Color,
        val AccentContainer: Color,
        val Success: Color,
        val Warning: Color,
        val Error: Color,
        val OnError: Color,
        val ErrorContainer: Color,
        val OnErrorContainer: Color,
        val Info: Color,
        val depth: CardDepth,
        val tickets: TicketSurfaces = TicketSurfaces(active = Surface, history = SurfaceVariant, usedBody = Surface),
    ) {
        val HistoryText: Color get() = Muted
        val CardKeyline: Color get() = OnSurface.copy(alpha = depth.keyline)

        // Legacy aliases for any consumer that still references "Primary".
        val Primary: Color get() = Accent
        val PrimaryVariant: Color get() = AccentVariant
        val OnPrimary: Color get() = OnAccent
        val PrimaryButton: Color get() = Accent
        val SecondaryButton: Color get() = SurfaceVariant
        val OnSecondaryButton: Color get() = OnSurface
        val TertiaryButton: Color get() = Color.Transparent
        val OnTertiaryButton: Color get() = Accent
    }

    val Dark = Palette(
        Background = Color(0xFF141414),
        Surface = Color(0xFF1F1F1F),
        SurfaceVariant = Color(0xFF222222),
        SurfaceElevated = Color(0xFF292929),
        OnBackground = Color(0xFFF3F3F3),
        OnSurface = Color(0xFFF3F3F3),
        OnSurfaceVariant = Color(0xFFC4C4C4),
        Muted = Color(0xFFA0A0A0),
        HistoryOffer = Color(0xFFB2B2B2),
        tickets = TicketSurfaces(active = Color(0xFF363636), history = Color(0xFF303030)),
        Disabled = Color(0xFF818181),
        Stroke = Color(0xFF848484),
        Divider = Color(0xFF383838),
        Highlight = Color(0xFF343434),
        Accent = Color(0xFFF4F4F4),
        AccentVariant = Color(0xFFD4D4D4),
        OnAccent = Color(0xFF141414),
        AccentContainer = Color(0xFF303030),
        Success = Color(0xFF80DAB2),
        Warning = Color(0xFFEFC575),
        Error = Color(0xFFFF899B),
        OnError = Color(0xFF141414),
        ErrorContainer = Color(0xFF5C2630),
        OnErrorContainer = Color(0xFFFFCAD3),
        Info = Color(0xFF7BB9F2),
        depth = CardDepth.Dark,
    )

    val Light = Palette(
        Background = Color(0xFFF6F6F6),
        Surface = Color(0xFFFFFFFF),
        SurfaceVariant = Color(0xFFF0F0F0),
        SurfaceElevated = Color(0xFFFFFFFF),
        OnBackground = Color(0xFF171717),
        OnSurface = Color(0xFF171717),
        OnSurfaceVariant = Color(0xFF494949),
        Muted = Color(0xFF656565),
        HistoryOffer = Color(0xFF535353),
        Disabled = Color(0xFF737373),
        Stroke = Color(0xFF808080),
        Divider = Color(0xFFDDDDDD),
        Highlight = Color(0xFFE7E7E7),
        Accent = Color(0xFF171717),
        AccentVariant = Color(0xFF414141),
        OnAccent = Color(0xFFFFFFFF),
        AccentContainer = Color(0xFFE9E9E9),
        Success = Color(0xFF006B46),
        Warning = Color(0xFF775200),
        Error = Color(0xFFB4233C),
        OnError = Color(0xFFFFFFFF),
        ErrorContainer = Color(0xFFFCE5E8),
        OnErrorContainer = Color(0xFF76172A),
        Info = Color(0xFF225EA8),
        depth = CardDepth.Light,
    )

    /** Neutral highlight for the existing featured-card border and halo. */
    val SunsetGradient: Brush = Brush.linearGradient(
        0.0f to Color(0xFF737373),
        0.5f to Color(0xFF828282),
        1.0f to Color(0xFF737373),
    )

    private val current: Palette @Composable get() = LocalBrandPalette.current

    val Background: Color @Composable get() = current.Background
    val Surface: Color @Composable get() = current.Surface
    val SurfaceVariant: Color @Composable get() = current.SurfaceVariant
    val SurfaceElevated: Color @Composable get() = current.SurfaceElevated
    val OnBackground: Color @Composable get() = current.OnBackground
    val OnSurface: Color @Composable get() = current.OnSurface
    val OnSurfaceVariant: Color @Composable get() = current.OnSurfaceVariant
    val Muted: Color @Composable get() = current.Muted
    val Stroke: Color @Composable get() = current.Stroke
    val Divider: Color @Composable get() = current.Divider
    val Highlight: Color @Composable get() = current.Highlight
    val Accent: Color @Composable get() = current.Accent
    val AccentVariant: Color @Composable get() = current.AccentVariant
    val OnAccent: Color @Composable get() = current.OnAccent
    val AccentContainer: Color @Composable get() = current.AccentContainer
    val Success: Color @Composable get() = current.Success
    val Warning: Color @Composable get() = current.Warning
    val Error: Color @Composable get() = current.Error
    val Info: Color @Composable get() = current.Info
    val Primary: Color @Composable get() = current.Primary
    val PrimaryVariant: Color @Composable get() = current.PrimaryVariant
    val OnPrimary: Color @Composable get() = current.OnPrimary
    val PrimaryButton: Color @Composable get() = current.PrimaryButton
    val SecondaryButton: Color @Composable get() = current.SecondaryButton
    val OnSecondaryButton: Color @Composable get() = current.OnSecondaryButton
    val TertiaryButton: Color @Composable get() = current.TertiaryButton
    val OnTertiaryButton: Color @Composable get() = current.OnTertiaryButton
}

internal val LocalBrandPalette = staticCompositionLocalOf { BrandColors.Dark }

@OptIn(ExperimentalTextApi::class)
private fun variableFont(resourceId: Int, weight: FontWeight) = Font(
    resourceId,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

/** The redeem band is independent of the page theme. */
internal object RedeemBand {
    val Surface = Color.Black
    val Ink = Color.White
}

/** Fixed contrast over user images, independent of the surrounding theme. */
internal object MediaOverlay {
    val Backdrop = Color.Black
    val Scrim = Backdrop.copy(alpha = 0.82f)
    val OnScrim = Color.White
}

val BodyFamily: FontFamily = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    FontFamily(
        variableFont(R.font.dm_sans_variable, FontWeight.Normal),
        variableFont(R.font.dm_sans_variable, FontWeight.Medium),
        variableFont(R.font.dm_sans_variable, FontWeight.SemiBold),
        variableFont(R.font.dm_sans_variable, FontWeight.Bold),
    )
} else {
    // Earlier Android ignores variation settings. Let Compose synthesize bold from the regular face.
    FontFamily(Font(R.font.dm_sans_variable))
}

/** Request tabular figures when supported by the resolved face. */
fun TextStyle.tabularNumerals(): TextStyle = copy(fontFeatureSettings = "tnum")

object BrandTypography {
    val DisplayHero = TextStyle(
        fontFamily = BodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 72.sp,
        lineHeight = 76.sp,
        letterSpacing = (-2.0).sp,
    )
    val DisplayLarge = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Normal,
        fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-1.5).sp,
    )
    val DisplayMedium = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Normal,
        fontSize = 44.sp, lineHeight = 48.sp, letterSpacing = (-1.0).sp,
    )
    val DisplaySmall = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Normal,
        fontSize = 36.sp, lineHeight = 40.sp, letterSpacing = (-0.75).sp,
    )
    val HeadlineLarge = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Normal,
        fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.5).sp,
    )
    val HeadlineMedium = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Normal,
        fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.25).sp,
    )
    val HeadlineSmall = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Normal,
        fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = 0.sp,
    )
    val TitleLarge = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.1).sp,
    )
    val TitleMedium = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp, lineHeight = 24.sp, letterSpacing = 0.sp,
    )
    val TitleSmall = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp,
    )
    val BodyLarge = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Normal,
        fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp,
    )
    val BodyMedium = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.15.sp,
    )
    val BodySmall = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp,
    )
    val LabelLarge = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.4.sp,
    )
    val LabelMedium = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Medium,
        fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.1.sp,
    )
    val LabelSmall = TextStyle(
        fontFamily = BodyFamily, fontWeight = FontWeight.Medium,
        fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.2.sp,
    )
}

object BrandShapes {
    val Sharp        = RoundedCornerShape(0.dp)
    val ExtraSmall   = RoundedCornerShape(4.dp)
    val Small        = RoundedCornerShape(8.dp)
    val Medium       = RoundedCornerShape(12.dp)
    val Large        = RoundedCornerShape(16.dp)
    val XLarge       = RoundedCornerShape(20.dp)
    val CouponCard   = RoundedCornerShape(BrandDimensions.CardRadius)
    val Pill         = RoundedCornerShape(percent = 50)

    // Backwards compatibility for existing consumers
    val SmallCornerShape      = Small
    val MediumCornerShape     = Medium
    val LargeCornerShape      = Large
    val ExtraLargeCornerShape = XLarge
    val ButtonShape           = Medium
    val PillShape             = Pill
    val CardShape             = Large
    val CardShapeSmall        = Medium
    val InputShape            = Medium
    val DialogShape           = Large
}

/** One grid. Use relationship tokens for layouts and let the parent own each gap. */
object BrandSpacing {
    val Tiny = 4.dp
    val ExtraSmall = 8.dp
    val Small = 12.dp
    val Medium = 16.dp
    val Gutter = 20.dp
    val Large = 24.dp
    val ExtraLarge = 32.dp
    val Huge = 48.dp
    val Giant = 64.dp

    val Related = Tiny
    val Inline = ExtraSmall
    val Sibling = Small
    val SurfaceInset = Medium
    val Section = Large
    val Major = ExtraLarge
    val ButtonPadding = Small
    val ContentEdge = Gutter
    val ButtonHorizontal = Gutter
    val CameraTrayClearance = 96.dp
}

object BrandStroke {
    val Hairline = 1.dp
    val Focused = BrandInteraction.FocusWidth
    val Selected = 2.dp
}

object BrandElevation {
    val None       = 0.dp
    val Subtle     = 1.dp
    val Lifted     = 2.dp
    val Hero       = 4.dp

    // Component-specific
    val CardElevation             = None
    val RaisedCard                = Lifted
    val FabElevation              = Hero
    val FloatingActionButtonElevation = FabElevation
    val BottomSheetElevation      = Subtle
    val DialogElevation           = Lifted
    val ModalElevation            = DialogElevation
    val AppBarElevation           = None

    // Backwards compatibility
    val Tiny       = Subtle
    val Small      = Lifted
    val Medium     = Hero
    val Large      = 8.dp
    val ExtraLarge = 16.dp
}

object BrandAnimationDuration {
    const val VeryFast = 80
    const val Fast     = 180
    const val Medium   = 280
    const val Slow     = 420
    const val VerySlow = 600
    const val Hint = 500
    const val CouponPulse = 1_200
    const val ExtractionSweep = 1_536
}

object BrandEasing {
    val Standard   = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
    val Emphasized = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val Decelerate = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f)
}

object BrandSpring {
    val Press = spring<Float>(
        dampingRatio = 0.65f,
        stiffness = Spring.StiffnessMediumLow,
    )
    val Reveal = spring<IntOffset>(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessLow,
    )
}


/** Shared animation specs. Screens still own when each transition runs. */
internal object BrandMotion {
    const val ImageCrossfade = true
    val ContentSize = spring<IntSize>(stiffness = Spring.StiffnessMediumLow)
    val FadeIn = fadeIn()
    val FadeOut = fadeOut()
    val Expand = FadeIn + expandVertically()
    val Collapse = FadeOut + shrinkVertically()
    val HintScrim = tween<Float>(BrandAnimationDuration.Hint)
    val HintEnter = fadeIn(HintScrim) + slideInVertically(spring(stiffness = Spring.StiffnessLow))
    val HintExit = fadeOut(HintScrim) + slideOutVertically(tween(BrandAnimationDuration.Hint))
    val HintPulse = spring<Float>(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessLow,
    )
    val CouponPulse = infiniteRepeatable(
        animation = tween<Float>(BrandAnimationDuration.CouponPulse),
        repeatMode = RepeatMode.Reverse,
    )
    val ExtractionSweep = infiniteRepeatable(
        animation = tween<Float>(BrandAnimationDuration.ExtractionSweep, easing = LinearEasing),
        repeatMode = RepeatMode.Restart,
    )
}

/** Presentation only. No contribution to review eligibility or extraction scoring. */
internal fun BrandColors.Palette.rateInk(rate: Float) = if (rate > 0.8f) Success else Warning

internal fun BrandColors.Palette.trendInk(change: Float) = if (change > 0f) Success else Error
