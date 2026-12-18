package com.example.coupontracker.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.input.VisualTransformation
import com.example.coupontracker.ui.theme.*

/** Slot equivalent of BrandButton for actions with progress, icons or formatted labels. */
@Composable
internal fun BrandAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tier: BrandButtonTier = BrandButtonTier.Primary,
    shape: Shape = BrandShapes.ButtonShape,
    contentPadding: PaddingValues = if (tier == BrandButtonTier.Tertiary) {
        PaddingValues(horizontal = BrandSpacing.Inline, vertical = BrandSpacing.Inline)
    } else PaddingValues(horizontal = BrandSpacing.ButtonHorizontal, vertical = BrandSpacing.ButtonPadding),
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    insetFocus: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val palette = LocalBrandPalette.current
    val scheme = MaterialTheme.colorScheme
    val resolved = colors ?: when (tier) {
        BrandButtonTier.Primary -> ButtonDefaults.buttonColors(
            disabledContainerColor = scheme.onSurface.copy(alpha = BrandOpacity.DisabledContainer),
            disabledContentColor = palette.Disabled,
        )
        BrandButtonTier.Secondary -> ButtonDefaults.outlinedButtonColors(
            contentColor = scheme.onSurface, disabledContentColor = palette.Disabled,
        )
        BrandButtonTier.Tertiary -> ButtonDefaults.textButtonColors(disabledContentColor = palette.Disabled)
    }
    val outline = if (tier == BrandButtonTier.Secondary) {
        BorderStroke(BrandStroke.Hairline, if (enabled) scheme.outline else palette.Divider)
    } else null
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = BrandDimensions.PrimaryAction)
            .brandFocus(
                shape, source, enabled, stateInk = resolved.contentColor,
                insetInk = if (insetFocus) resolved.contentColor else null,
            ),
        enabled = enabled,
        shape = shape,
        colors = resolved,
        border = border ?: outline,
        elevation = null,
        contentPadding = contentPadding,
        interactionSource = source,
    ) {
        ProvideTextStyle(BrandType.Action) { content() }
    }
}

@Composable
internal fun BrandIconAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    overMedia: Boolean = false,
    insetFocus: Boolean = false,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val foreground = if (overMedia) MediaOverlay.OnScrim else ink
    IconButton(
        onClick = onClick,
        modifier = modifier.sizeIn(minWidth = BrandDimensions.TouchTarget, minHeight = BrandDimensions.TouchTarget)
            .brandFocus(
                BrandShapes.PillShape, source, enabled, stateInk = foreground,
                focusInk = foreground, insetInk = if (insetFocus) foreground else null,
                focusBacking = if (overMedia) MediaOverlay.Backdrop else null,
            ),
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            contentColor = foreground,
            disabledContentColor = if (overMedia) BrandColors.Dark.OnSurfaceVariant else LocalBrandPalette.current.Disabled,
        ),
        interactionSource = source,
        content = content,
    )
}

/** Trace just the glyph over unpredictable camera pixels, leaving the button face clear. */
@Composable
internal fun MediaIcon(
    imageVector: ImageVector,
    contentDescription: String,
    size: Dp = BrandDimensions.Icon,
) {
    val painter = rememberVectorPainter(imageVector)
    val outline = remember { ColorFilter.tint(MediaOverlay.Backdrop) }
    Icon(
        imageVector, contentDescription,
        Modifier.size(size).drawBehind {
            val width = BrandStroke.Hairline.toPx()
            val glyph = this.size
            for (x in -1..1) for (y in -1..1) {
                if (x != 0 || y != 0) translate(width * x, width * y) {
                    with(painter) { draw(glyph, colorFilter = outline) }
                }
            }
        },
    )
}

/** Material label and supporting-text slots retain the platform's native field and cursor semantics. */
@Composable
internal fun BrandOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = false,
    shape: Shape = BrandShapes.InputShape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(
        disabledTextColor = LocalBrandPalette.current.Disabled,
        disabledLabelColor = LocalBrandPalette.current.Disabled,
    ),
) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange,
        modifier = modifier.heightIn(min = BrandDimensions.FormField),
        enabled = enabled, textStyle = BrandTypography.BodyLarge,
        label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        supportingText = supportingText, isError = isError, visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions, singleLine = singleLine, shape = shape, colors = colors,
    )
}

@Composable
internal fun BrandAssistChip(
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    colors: ChipColors = AssistChipDefaults.assistChipColors(),
) {
    val source = remember { MutableInteractionSource() }
    AssistChip(
        onClick = onClick, label = label,
        modifier = Modifier.heightIn(min = BrandDimensions.TouchTarget)
            .brandFocus(BrandShapes.PillShape, source),
        shape = BrandShapes.PillShape, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        colors = colors, interactionSource = source,
    )
}

@Composable
internal fun BrandShutter(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    BrandIconAction(
        onClick = onClick, modifier = modifier.size(BrandDimensions.Shutter),
        enabled = enabled, overMedia = true, content = content,
    )
}

@Composable
internal fun BrandFloatingAction(
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    text: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    ExtendedFloatingActionButton(
        onClick = onClick, interactionSource = source,
        modifier = Modifier.heightIn(min = BrandDimensions.PrimaryAction)
            .brandFocus(BrandShapes.ButtonShape, source),
        shape = BrandShapes.ButtonShape,
        containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        icon = icon, text = { ProvideTextStyle(BrandType.Action) { text() } },
    )
}

@Composable
internal fun BrandMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    // The menu owns traversal and indication. Its popup clips outside rings.
    DropdownMenuItem(
        text = { ProvideTextStyle(BrandType.Support) { text() } }, onClick = onClick, enabled = enabled,
        modifier = Modifier.heightIn(min = BrandDimensions.TouchTarget),
        colors = MenuDefaults.itemColors(
            textColor = MaterialTheme.colorScheme.onSurface,
            disabledTextColor = LocalBrandPalette.current.Disabled,
        ),
    )
}

/** Null callbacks leave interaction and focus with the containing selectable row. */
@Composable
internal fun BrandSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    Switch(
        checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
        ),
    )
}
