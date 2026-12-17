package com.example.coupontracker.ui.theme

import androidx.compose.foundation.selection.toggleable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role

internal data class ControlState(val focused: Boolean = false, val ink: Float = 0f)

/** Observe the control's own source. Never register a second focus or click target. */
@Composable
internal fun InteractionSource.controlState(enabled: Boolean = true): ControlState {
    if (!enabled) return ControlState()
    val focused by collectIsFocusedAsState()
    val pressed by collectIsPressedAsState()
    val hovered by collectIsHoveredAsState()
    val ink by animateFloatAsState(
        targetValue = when {
            pressed -> BrandInteraction.Press
            hovered -> BrandInteraction.Hover
            else -> BrandOpacity.Clear
        },
        animationSpec = tween(BrandInteraction.TransitionMillis),
        label = "Control state",
    )
    return ControlState(focused, ink)
}

/** Keep the gap inside the face when the host clips the outer edge. Use its contrasting ink. */
@Composable
internal fun Modifier.brandFocus(
    shape: Shape,
    source: InteractionSource,
    enabled: Boolean = true,
    stateInk: Color? = null,
    insetInk: Color? = null,
    focusInk: Color = BrandColors.OnSurface,
    focusBacking: Color? = null,
): Modifier {
    val state = if (stateInk != null) source.controlState(enabled) else {
        ControlState(focused = source.collectIsFocusedAsState().value)
    }
    val (focused, ink) = state
    if (!enabled || (!focused && ink == BrandOpacity.Clear)) return this
    val color = insetInk ?: focusInk
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val stroke = Stroke(BrandInteraction.FocusWidth.toPx())
        val distance = BrandInteraction.FocusGap.toPx() + stroke.width / 2
        val offset = if (insetInk == null) distance else -distance
        val radius = when (outline) {
            is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
            else -> 0f
        }
        onDrawWithContent {
            drawContent()
            if (stateInk != null && ink > 0f) drawOutline(outline, stateInk.copy(alpha = ink))
            if (focused) {
                val origin = Offset(-offset, -offset)
                val bounds = Size(size.width + 2 * offset, size.height + 2 * offset)
                val corner = CornerRadius((radius + offset).coerceAtLeast(0f))
                if (focusBacking != null) {
                    drawRoundRect(focusBacking, origin, bounds, corner, style = Stroke(stroke.width * 2))
                }
                drawRoundRect(color, origin, bounds, corner, style = stroke)
            }
        }
    }
}

@Composable
internal fun Modifier.brandClickable(
    shape: Shape = BrandShapes.InputShape,
    role: Role? = null,
    onClickLabel: String? = null,
    inPanel: Boolean = false,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val face = if (inPanel) panelRowFocus(source) else brandFocus(shape, source, stateInk = BrandColors.OnSurface)
    return face.clickable(source, indication = null, role = role, onClickLabel = onClickLabel, onClick = onClick)
}

@Composable
internal fun Modifier.brandSelectable(
    selected: Boolean,
    enabled: Boolean = true,
    role: Role,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return brandFocus(BrandShapes.InputShape, source, enabled, stateInk = BrandColors.OnSurface)
        .selectable(selected, source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

@Composable
private fun Modifier.panelRowFocus(source: InteractionSource, enabled: Boolean = true) =
    brandFocus(BrandShapes.CardShape, source, enabled, stateInk = BrandColors.OnSurface, insetInk = BrandColors.OnSurface)

@Composable
internal fun Modifier.brandToggleable(
    value: Boolean,
    enabled: Boolean = true,
    role: Role,
    inPanel: Boolean = false,
    onValueChange: (Boolean) -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val face = if (inPanel) panelRowFocus(source, enabled) else {
        brandFocus(BrandShapes.InputShape, source, enabled, stateInk = BrandColors.OnSurface)
    }
    return face.toggleable(value, source, indication = null, enabled = enabled, role = role, onValueChange = onValueChange)
}
