package com.example.coupontracker.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.example.coupontracker.BuildConfig
import com.example.coupontracker.R
import com.example.coupontracker.ui.theme.BrandSpacing
import com.example.coupontracker.ui.theme.BrandTypography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun PrivacyPolicyScreen(navController: NavController) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.privacy_policy_unavailable)
    val policyText by produceState(initialValue = "", context, unavailable) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("privacy_policy.txt").bufferedReader().use { it.readText() }
            }.getOrDefault(unavailable)
        }
    }
    val externalUrl = BuildConfig.PRIVACY_POLICY_URL.trim()

    SettingsPage(
        title = stringResource(R.string.privacy_policy_title),
        onBack = { navController.popBackStack() },
        actions = {
            if (externalUrl.isNotBlank()) {
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(externalUrl)))
                }) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null)
                    Text(stringResource(R.string.privacy_policy_open), modifier = Modifier.padding(start = BrandSpacing.Tiny))
                }
            }
        },
    ) {
        Text(policyText, style = BrandTypography.BodyMedium)
    }
}
