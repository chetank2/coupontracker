package com.example.coupontracker.ui.components

import com.example.coupontracker.ui.theme.BrandType
import com.example.coupontracker.ui.theme.brandFocus
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.example.coupontracker.R
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.example.coupontracker.ui.theme.BrandElevation
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandStroke
import com.example.coupontracker.ui.theme.BrandTypography
import kotlinx.coroutines.launch

/** Camera, upload, and manual capture methods. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimplifiedCaptureBottomSheet(
    onDismiss: () -> Unit,
    onCameraCapture: () -> Unit,
    onUpload: () -> Unit,
    onManualEntry: () -> Unit,
    onScreenshotUpload: (() -> Unit)? = null // Optional screenshot upload for multi-coupon
) {
    val sheetState = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    fun dismissSheet() {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            if (!sheetState.isVisible) onDismiss()
        }
    }

    fun selectMethod(action: () -> Unit) {
        action()
        dismissSheet()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        tonalElevation = BrandElevation.None,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .brandGutter()
                .padding(top = BrandSpacing.Inline, bottom = BrandSpacing.Large),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Medium),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.ticket_wallet_add_coupon),
                    style = BrandType.Title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                BrandIconButton(
                    painterResource(R.drawable.ticket_wallet_add_close),
                    stringResource(R.string.ticket_wallet_close_add),
                    onClick = ::dismissSheet,
                )
            }
            CaptureMethodRow(
                title = stringResource(R.string.ticket_wallet_upload),
                subtitle = stringResource(R.string.ticket_wallet_upload_hint),
                icon = painterResource(R.drawable.ticket_wallet_add_image),
                emphasized = true,
                onClick = { selectMethod(onUpload) },
            )
            CaptureMethodRow(
                title = stringResource(R.string.ticket_wallet_scan),
                subtitle = stringResource(R.string.ticket_wallet_scan_hint),
                icon = painterResource(R.drawable.ticket_wallet_add_scan),
                onClick = { selectMethod(onCameraCapture) },
            )
            CaptureMethodRow(
                title = stringResource(R.string.ticket_wallet_manual),
                icon = painterResource(R.drawable.ticket_wallet_add_edit),
                onClick = { selectMethod(onManualEntry) },
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
            ) {
                Icon(painterResource(R.drawable.ticket_wallet_add_shield), null, Modifier.size(BrandDimensions.IconSmall), tint = colors.onSurfaceVariant)
                Text(stringResource(R.string.ticket_wallet_capture_on_device), style = BrandTypography.BodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CaptureMethodRow(
    title: String,
    icon: Painter,
    onClick: () -> Unit,
    subtitle: String? = null,
    emphasized: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Surface(
        interactionSource = source,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().brandFocus(BrandShapes.CardShape, source),
        shape = BrandShapes.CardShape,
        color = if (emphasized) colors.secondaryContainer else colors.surface,
        contentColor = if (emphasized) colors.onSecondaryContainer else colors.onSurface,
        border = if (emphasized) null else BorderStroke(BrandStroke.Hairline, colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier.heightIn(min = BrandDimensions.SettingsRow).padding(BrandSpacing.Small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            Box(
                modifier = Modifier.size(BrandDimensions.IconTile).background(
                    color = if (emphasized) colors.surface else colors.secondaryContainer,
                    shape = BrandShapes.Small,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    tint = if (emphasized) colors.onSurface else colors.onSecondaryContainer,
                    modifier = Modifier.size(BrandDimensions.IconNavigation),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(BrandSpacing.Related),
            ) {
                Text(text = title, style = BrandTypography.TitleMedium)
                if (subtitle != null) {
                    Text(text = subtitle, style = BrandTypography.BodySmall, color = colors.onSurfaceVariant)
                }
            }
            Icon(
                painter = painterResource(R.drawable.ticket_wallet_add_right),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(BrandDimensions.IconChevron),
            )
        }
    }
}
