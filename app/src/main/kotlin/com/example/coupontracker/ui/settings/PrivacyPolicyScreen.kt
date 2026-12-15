package com.example.coupontracker.ui.settings

import com.example.coupontracker.ui.components.*
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.flow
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
    var attempt by remember { mutableStateOf(0) }
    var blocked by remember { mutableStateOf(false) }
    val policy by produceState<ScreenRead<String>>(ScreenRead.Loading, context, attempt) {
        screenReads {
            flow {
                val text = withContext(Dispatchers.IO) {
                    context.assets.open("privacy_policy.txt").bufferedReader().use { it.readText() }
                }
                check(text.isNotBlank())
                emit(text)
            }
        }.collect { value = it }
    }
    val externalUrl = BuildConfig.PRIVACY_POLICY_URL.trim()

    fun openPolicy() {
        blocked = !launchAvailable {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(externalUrl)))
        }
    }

    SettingsPage(
        title = stringResource(R.string.privacy_policy_title),
        onBack = { navController.popBackStack() },
        actions = {
            if (externalUrl.isNotBlank()) {
                TextButton(onClick = ::openPolicy) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null)
                    Text(stringResource(R.string.privacy_policy_open), modifier = Modifier.padding(start = BrandSpacing.Tiny))
                }
            }
        },
    ) {
        if (blocked) ScreenMessage("Couldn’t open the browser", "Check your browser settings and try again.", onAction = ::openPolicy)
        when (val current = policy) {
            ScreenRead.Loading -> Text("Loading privacy policy…")
            ScreenRead.Failed -> ScreenMessage(unavailable, onAction = { attempt++ })
            is ScreenRead.Loaded -> Text(current.value, style = BrandTypography.BodyMedium)
        }
    }
}
