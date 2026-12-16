package com.example.coupontracker.ui.components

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
import androidx.compose.ui.unit.dp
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
        animationSpec = infiniteRepeatable(tween(1536, easing = LinearEasing)),
        label = "Field highlight",
    )
}

/** Match the measured piece without contributing text, hit targets or an extra status. */
@Composable
internal fun BoxScope.CouponExtractionSkeleton(stub: Boolean, phase: State<Float>?) {
    val ink = BrandColors.OnSurface
    val surface = BrandColors.Surface
    val base = ink.copy(alpha = 0.12f).compositeOver(surface)
    val highlight = if (surface.luminance() < ink.luminance()) {
        ink.copy(alpha = 0.11f)
    } else surface.copy(alpha = 0.74f)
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
            field(0.28f, 0.72f, size.height / 2, 18.dp.toPx(), 6.dp.toPx())
        } else {
            field(0f, 0.38f, 29.dp.toPx(), 16.dp.toPx(), 5.dp.toPx())
            field(0.73f, 1f, 29.dp.toPx(), 28.dp.toPx(), 14.dp.toPx())
            field(0f, 0.61f, 73.dp.toPx(), 30.dp.toPx(), 7.dp.toPx())
            field(0f, 0.76f, 115.dp.toPx(), 14.dp.toPx(), 5.dp.toPx())
        }
        val spread = size.width * 0.24f
        val clear = highlight.copy(alpha = 0f)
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
