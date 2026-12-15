package com.example.coupontracker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.LocalBrandPalette

/** Decorative panels only. Inputs, selection and warning strokes retain their own contrast. */
@Composable
internal fun decorativeCardBorder() = BorderStroke(
    BrandSpacing.Hairline,
    LocalBrandPalette.current.CardKeyline,
)
