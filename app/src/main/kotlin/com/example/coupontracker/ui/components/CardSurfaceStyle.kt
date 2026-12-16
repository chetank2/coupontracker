package com.example.coupontracker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.LocalBrandPalette

/** Decorative panels only. Inputs, selection and warning strokes retain their own contrast. */
@Composable
internal fun decorativeCardBorder() = BorderStroke(
    BrandStroke.Hairline,
    LocalBrandPalette.current.CardKeyline,
)
