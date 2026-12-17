package com.example.coupontracker.ui.screen

import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.components.BrandIconButton
import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.coupontracker.R
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.components.CouponCardState
import com.example.coupontracker.ui.components.VaultTicket
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.theme.BrandShapes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UploadTaskHeader(title: String, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TopAppBar(
        title = { Text(title, style = BrandTypography.HeadlineSmall, fontWeight = BrandType.Emphasis) },
        navigationIcon = {
            BrandIconButton(
                painter = painterResource(R.drawable.ticket_wallet_back),
                contentDescription = stringResource(R.string.content_back),
                onClick = onBack,
                modifier = Modifier.padding(start = BrandSpacing.Sibling),
                onSurface = true,
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
    )
}

@Composable
internal fun CouponReadingScreen(
    canLeave: Boolean,
    screenshot: Boolean,
    active: Boolean,
    onBack: () -> Unit,
    onVault: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Scaffold(
        topBar = { UploadTaskHeader(stringResource(R.string.reading_coupon), onBack) },
        bottomBar = {
            if (canLeave) {
                Surface(color = colors.surface) {
                    BrandButton(
                        text = stringResource(R.string.back_to_vault),
                        onClick = onVault,
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.Inline)
                    )
                }
            }
        }
    ) { insets ->
        Column(
            Modifier.padding(insets).verticalScroll(rememberScrollState()).padding(horizontal = BrandSpacing.ContentEdge, vertical = BrandSpacing.Section),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Sibling),
        ) {
            val continuing = !active && canLeave
            val status = when {
                continuing -> R.string.reading_leave
                screenshot -> R.string.reading_screenshot
                else -> R.string.reading_image
            }
            Text(
                stringResource(status),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = BrandTypography.TitleLarge, fontWeight = BrandType.Emphasis,
            )
            Text(
                stringResource(if (continuing) R.string.reading_return else R.string.reading_details),
                style = BrandTypography.BodyMedium, color = colors.onSurfaceVariant,
            )
            VaultTicket(state = CouponCardState.Loading, animateLoading = active)
            if (active && canLeave) {
                Surface(color = colors.surfaceVariant, shape = BrandShapes.CardShape) {
                    Column(Modifier.fillMaxWidth().padding(BrandSpacing.SurfaceInset), verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline)) {
                            Icon(painterResource(R.drawable.ticket_wallet_clock), null, Modifier.size(BrandDimensions.IconAction))
                            Text(stringResource(R.string.reading_leave), style = BrandTypography.LabelLarge, fontWeight = BrandType.Emphasis)
                        }
                        Text(stringResource(R.string.reading_return), style = BrandTypography.BodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
