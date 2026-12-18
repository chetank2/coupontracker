package com.example.coupontracker.ui.settings

import com.example.coupontracker.ui.theme.brandClickable
import com.example.coupontracker.ui.theme.BrandDimensions
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.navigation.NavController
import com.example.coupontracker.R
import com.example.coupontracker.ui.navigation.Screen
import com.example.coupontracker.ui.theme.BrandShapes
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography

@Composable
fun PrivacyAndDataScreen(navController: NavController) {
    val colors = MaterialTheme.colorScheme
    SettingsPage(
        title = stringResource(R.string.settings_privacy_and_data),
        onBack = { navController.popBackStack() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(BrandSpacing.Related)) {
            Text(
                stringResource(R.string.privacy_device_title),
                style = BrandTypography.TitleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.privacy_device_hint),
                style = BrandTypography.BodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        PrivacyTopic(
            icon = R.drawable.ticket_wallet_privacy_image,
            title = stringResource(R.string.privacy_camera_title),
            description = stringResource(R.string.privacy_camera_hint),
        )
        PrivacyTopic(
            icon = R.drawable.ticket_wallet_privacy_clock,
            title = stringResource(R.string.notifications),
            description = stringResource(R.string.privacy_notifications_hint),
        )
        PrivacyTopic(
            icon = R.drawable.ticket_wallet_privacy_shield,
            title = stringResource(R.string.privacy_backup_title),
            description = stringResource(R.string.privacy_backup_hint),
        )
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = BrandDimensions.TouchTarget).brandClickable(role = Role.Button) {
                navController.navigate(Screen.PrivacyPolicy.route)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            Text(
                stringResource(R.string.privacy_policy_link),
                style = BrandTypography.TitleSmall,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painterResource(R.drawable.ticket_wallet_add_right),
                contentDescription = null,
                modifier = Modifier.size(BrandDimensions.IconSmall),
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PrivacyTopic(@DrawableRes icon: Int, title: String, description: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = BrandShapes.CardShape,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(BrandSpacing.Small),
            verticalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(BrandSpacing.Inline),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(BrandDimensions.IconAction))
                Text(title, style = BrandTypography.TitleSmall)
            }
            Text(description, style = BrandTypography.BodyMedium, color = colors.onSurfaceVariant)
        }
    }
}
