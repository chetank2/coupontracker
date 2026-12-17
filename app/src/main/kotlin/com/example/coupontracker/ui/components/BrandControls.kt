package com.example.coupontracker.ui.components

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
    insetInk: Color? = null,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(
        disabledContentColor = LocalBrandPalette.current.Disabled,
    ),
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    // Constrain the Material face itself, so its circular outline fills the 48 dp target.
    IconButton(
        onClick = onClick,
        modifier = modifier.sizeIn(minWidth = BrandDimensions.TouchTarget, minHeight = BrandDimensions.TouchTarget)
            .brandFocus(BrandShapes.PillShape, source, enabled, insetInk = insetInk),
        enabled = enabled,
        colors = colors,
        interactionSource = source,
        content = content,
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
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    FloatingActionButton(
        onClick = onClick, interactionSource = source,
        modifier = modifier.brandFocus(BrandShapes.PillShape, source),
        shape = BrandShapes.PillShape,
        containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        content = content,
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
