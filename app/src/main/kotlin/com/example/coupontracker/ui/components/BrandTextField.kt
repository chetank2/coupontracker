package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.LocalBrandPalette
import com.example.coupontracker.ui.theme.BrandDimensions
import com.example.coupontracker.ui.theme.BrandOpacity
import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.theme.CouponTrackerTheme

/** Keeps the spoken label separate from the field's native editable semantics. */
@Composable
fun BrandTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    contained: Boolean = false,
    labelHint: String? = null,
    inputModifier: Modifier = Modifier,
    fieldActions: (@Composable () -> Unit)? = null,
) {
    val visibleLabel = if (labelHint == null) label else "$label · $labelHint"
    val sanitisedLabel = remember(visibleLabel) { visibleLabel.lowercase() }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val focused = enabled && isFocused
    val disabledContent = LocalBrandPalette.current.Disabled
    val labelColor = if (enabled) colors.onSurfaceVariant else disabledContent
    val borderColor = when {
        !enabled -> colors.onSurface.copy(alpha = BrandOpacity.DisabledContainer)
        focused -> colors.primary
        contained -> colors.outlineVariant
        else -> colors.outline
    }
    val panel = Modifier
        .clip(BrandShapes.InputShape)
        .background(if (enabled) colors.surface else colors.surfaceVariant)
        .border(
            BorderStroke(if (focused) BrandStroke.Focused else BrandStroke.Hairline, borderColor),
            BrandShapes.InputShape,
        )
        .padding(
            PaddingValues(
                horizontal = if (contained) BrandSpacing.Small else BrandSpacing.Medium,
                vertical = if (contained) BrandSpacing.ExtraSmall else BrandSpacing.Small,
            )
        )
    Column(modifier = if (contained) modifier.heightIn(min = BrandDimensions.FormField).then(panel) else modifier) {
        Text(
            text = if (contained) visibleLabel else label.uppercase(),
            maxLines = if (labelHint == null) Int.MAX_VALUE else 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = if (contained) BrandTypography.BodySmall else BrandTypography.LabelMedium,
            color = labelColor,
            modifier = Modifier
                .padding(bottom = if (contained) BrandSpacing.Related else BrandSpacing.ExtraSmall)
                .semantics { contentDescription = sanitisedLabel },
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            readOnly = readOnly,
            singleLine = singleLine,
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            interactionSource = interactionSource,
            cursorBrush = SolidColor(colors.primary),
            textStyle = BrandTypography.BodyLarge.copy(color = if (enabled) colors.onSurface else disabledContent),
            modifier = inputModifier.fillMaxWidth().then(if (contained) Modifier.heightIn(min = BrandDimensions.InputLine) else Modifier.heightIn(min = BrandDimensions.FormField).then(panel)),
            decorationBox = { innerTextField ->
                val content: @Composable () -> Unit = {
                    if (value.isEmpty() && placeholder != null) {
                        Text(
                            text = placeholder,
                            style = BrandTypography.BodyLarge,
                            color = if (contained && enabled) colors.onSurface else labelColor,
                        )
                    }
                    innerTextField()
                }
                if (contained) Box(contentAlignment = Alignment.CenterStart) { content() } else content()
            },
        )
        fieldActions?.invoke()
    }
}

@Preview(name = "BrandTextField - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "BrandTextField - Light", uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun BrandTextFieldPreview() {
    CouponTrackerTheme {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(BrandSpacing.ContentEdge),
        ) {
            BrandTextField(
                value = "",
                onValueChange = {},
                label = "Email",
                placeholder = "you@example.com",
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
