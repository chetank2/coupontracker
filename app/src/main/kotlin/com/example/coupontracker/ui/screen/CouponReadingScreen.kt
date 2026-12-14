package com.example.coupontracker.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.example.coupontracker.R
import com.example.coupontracker.ui.components.BrandButton
import com.example.coupontracker.ui.theme.BrandTypography
import com.example.coupontracker.ui.theme.CouponTrackerTheme

@Composable
internal fun UploadTaskTheme(enabled: Boolean, content: @Composable () -> Unit) {
    if (!enabled) return content()
    val view = LocalView.current
    val parentBackground = MaterialTheme.colorScheme.background
    DisposableEffect(view, parentBackground) {
        val window = (view.context as android.app.Activity).window
        val controller = WindowCompat.getInsetsController(window, view)
        onDispose {
            window.statusBarColor = parentBackground.toArgb()
            controller.isAppearanceLightStatusBars = parentBackground.luminance() > 0.5f
        }
    }
    CouponTrackerTheme(darkTheme = false, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UploadTaskHeader(title: String, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TopAppBar(
        title = { Text(title, style = BrandTypography.HeadlineSmall, fontSize = 24.sp, fontWeight = FontWeight.Bold) },
        navigationIcon = {
            IconButton(
                onClick = onBack,
                modifier = Modifier.padding(start = 12.dp),
                colors = IconButtonDefaults.iconButtonColors(containerColor = colors.surface),
            ) {
                Icon(painterResource(R.drawable.ticket_wallet_back), stringResource(R.string.content_back), Modifier.size(20.dp))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
    )
}

@Composable
internal fun CouponReadingScreen(canLeave: Boolean, screenshot: Boolean, onBack: () -> Unit, onVault: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Scaffold(
        topBar = { UploadTaskHeader(stringResource(R.string.reading_coupon), onBack) },
        bottomBar = {
            if (canLeave) {
                Surface(color = colors.surface) {
                    BrandButton(
                        text = stringResource(R.string.back_to_vault),
                        onClick = onVault,
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            }
        }
    ) { insets ->
        Column(
            Modifier.padding(insets).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 58.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, colors.outlineVariant)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Surface(color = colors.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
                        Icon(painterResource(R.drawable.ticket_wallet_add_scan), null, Modifier.padding(13.dp).size(22.dp))
                    }
                    Text(
                        stringResource(if (screenshot) R.string.reading_screenshot else R.string.reading_image),
                        style = BrandTypography.TitleLarge, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                    )
                    Text(stringResource(R.string.reading_details), style = BrandTypography.BodyMedium, color = colors.onSurfaceVariant)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), trackColor = colors.surfaceVariant)
                }
            }
            if (canLeave) {
                Surface(color = colors.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(painterResource(R.drawable.ticket_wallet_clock), null, Modifier.size(18.dp))
                            Text(stringResource(R.string.reading_leave), style = BrandTypography.LabelLarge, fontWeight = FontWeight.Bold)
                        }
                        Text(stringResource(R.string.reading_return), style = BrandTypography.BodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
