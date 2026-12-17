package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandOpacity
import com.example.coupontracker.ui.theme.SkeletonGeometry
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import com.example.coupontracker.ui.theme.BrandColors
import com.example.coupontracker.ui.theme.BrandSpacing

/** Both pieces use the same clock. A static ticket has no running transition. */
@Composable
internal fun rememberExtractionPhase(active: Boolean): State<Float>? {
    if (!active) return null
    val lifecycle = LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    if (lifecycle.value != Lifecycle.State.RESUMED || scale <= 0f) return null
    return rememberInfiniteTransition(label = "Extracting coupon").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SkeletonGeometry.SweepMillis, easing = LinearEasing)),
        label = "Field highlight",
    )
}

/** Match the measured piece without contributing text, hit targets or an extra status. */
@Composable
internal fun BoxScope.CouponExtractionSkeleton(stub: Boolean, phase: State<Float>?) {
    val ink = BrandColors.OnSurface
    val surface = BrandColors.Surface
    val base = ink.copy(alpha = BrandOpacity.DisabledContainer).compositeOver(surface)
    val highlight = if (surface.luminance() < ink.luminance()) {
        ink.copy(alpha = BrandOpacity.SkeletonBase)
    } else surface.copy(alpha = BrandOpacity.SkeletonHighlight)
    Spacer(Modifier.matchParentSize().drawWithCache {
        val inset = minOf(BrandSpacing.SurfaceInset.toPx(), size.width / 4)
        val width = size.width - 2 * inset
        val masks = Path()
        fun field(left: Float, right: Float, center: Float, height: Float, radius: Float) {
            masks.addRoundRect(RoundRect(
                inset + width * left, center - height / 2,
                inset + width * right, center + height / 2,
                CornerRadius(radius),
            ))
        }
        if (stub) {
            field(SkeletonGeometry.CodeStart, SkeletonGeometry.CodeEnd, size.height / 2, SkeletonGeometry.LabelHeight.toPx(), SkeletonGeometry.LabelRadius.toPx())
        } else {
            field(0f, SkeletonGeometry.BrandEnd, SkeletonGeometry.HeaderTop.toPx(), SkeletonGeometry.MerchantHeight.toPx(), SkeletonGeometry.RowRadius.toPx())
            field(SkeletonGeometry.BadgeStart, 1f, SkeletonGeometry.HeaderTop.toPx(), SkeletonGeometry.BadgeHeight.toPx(), SkeletonGeometry.BadgeRadius.toPx())
            field(0f, SkeletonGeometry.OfferEnd, SkeletonGeometry.OfferTop.toPx(), SkeletonGeometry.OfferHeight.toPx(), SkeletonGeometry.OfferRadius.toPx())
            field(0f, SkeletonGeometry.DescriptionEnd, SkeletonGeometry.FooterTop.toPx(), SkeletonGeometry.FooterHeight.toPx(), SkeletonGeometry.RowRadius.toPx())
        }
        val spread = size.width * SkeletonGeometry.Spread
        val clear = highlight.copy(alpha = BrandOpacity.Clear)
        val light = Brush.linearGradient(
            listOf(clear, highlight, clear),
            start = Offset(-spread, 0f),
            end = Offset(spread, 0f),
        )
        onDrawBehind {
            drawPath(masks, base)
            if (phase != null) {
                val x = phase.value * (size.width + 2 * spread) - spread
                clipPath(masks) {
                    translate(left = x) {
                        drawRect(light, topLeft = Offset(-spread, 0f), size = size.copy(width = 2 * spread))
                    }
                }
            }
        }
    })
}
